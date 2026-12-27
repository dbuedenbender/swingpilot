/*
 * Copyright 2026 SwingPilot contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.github.dbuedenbender.swingpilot.mcp;

import io.github.dbuedenbender.swingpilot.internal.Json;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * The whole way of a recording with {@code source=user}: the demo with the agent in one JVM, the MCP server on stdio in
 * another, input of a person, and the replay of the plan in a fresh demo. Needs a display; {@code -Pheadless} skips it.
 */
class UserRecordingDemoTest {

    private static final String DEMO = "io.github.dbuedenbender.swingpilot.demo.DemoApp";
    private static final String PASSWORD = "Tr0ub4dor";

    @TempDir
    Path temp;

    private final List<Process> processes = new ArrayList<>();
    private Jvm server;
    private int requests;

    /** A child JVM that answers every line with a line. */
    private static final class Jvm {
        final PrintStream in;
        final BufferedReader out;

        Jvm(Process p) {
            in = new PrintStream(p.getOutputStream(), true, StandardCharsets.UTF_8);
            out = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8));
        }

        String ask(String line) throws Exception {
            in.print(line + "\n");
            in.flush();
            return out.readLine();
        }

        void does(String... command) throws Exception {
            assertEquals("done", ask(String.join("\t", command)), String.join(" ", command));
        }
    }

    @BeforeEach
    void compileTheDemo() throws Exception {
        assumeFalse(Boolean.parseBoolean(System.getProperty("swingpilot.test.headless", "true")), "needs a display");
        JavaCompiler javac = ToolProvider.getSystemJavaCompiler();
        assumeTrue(javac != null, "needs a JDK");
        // from the source, because a dependency on the example module would be one for this test only
        Path source = Path.of("..", "examples", "swing-demo", "src", "main", "java", DEMO.replace('.', '/') + ".java");
        Path classes = Files.createDirectory(temp.resolve("classes"));
        assertEquals(0, javac.run(null, null, null, "-nowarn", "-d", classes.toString(), source.toString()));
    }

    @AfterEach
    void stopTheProcesses() throws Exception {
        for (Process p : processes) {
            p.destroyForcibly();
            assertTrue(p.waitFor(20, TimeUnit.SECONDS));
        }
    }

    private Jvm start(String mainClass, Map<String, String> environment, String... args) throws Exception {
        List<String> command = new ArrayList<>(List.of(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-Djava.awt.headless=false", "-cp", temp.resolve("classes") + File.pathSeparator
                        + System.getProperty("surefire.test.class.path", System.getProperty("java.class.path")), mainClass));
        command.addAll(List.of(args));
        // the server writes only below its working directory; not temp itself, because Windows can keep the working
        // directory of a killed process locked for a moment
        ProcessBuilder pb = new ProcessBuilder(command).directory(temp.getParent().toFile())
                .redirectError(ProcessBuilder.Redirect.DISCARD);
        pb.environment().keySet().removeIf(name -> name.startsWith("SWINGPILOT_"));
        pb.environment().putAll(environment);
        Process p = pb.start();
        processes.add(p);
        return new Jvm(p);
    }

    private Jvm startDemo(int port) throws Exception {
        Jvm demo = start(DemoUser.class.getName(), Map.of(), String.valueOf(port), DEMO);
        assertEquals("ready", demo.out.readLine());
        return demo;
    }

    private static int freePort() throws Exception {
        try (ServerSocket socket = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            return socket.getLocalPort();
        }
    }

    private Map<?, ?> tool(String name, Map<String, Object> args) throws Exception {
        String answer = server.ask(Json.write(Map.of("jsonrpc", "2.0", "id", ++requests, "method", "tools/call",
                "params", Map.of("name", name, "arguments", args))));
        assertFalse(answer.contains(PASSWORD), answer);
        return (Map<?, ?>) ((Map<?, ?>) Json.parse(answer)).get("result");
    }

    private void succeeds(String name, Map<String, Object> args) throws Exception {
        Map<?, ?> result = tool(name, args);
        assertFalse(Boolean.TRUE.equals(result.get("isError")), name + ": " + result);
    }

    @Test
    @Timeout(120)
    void aRecordedPersonCanBeReplayed() throws Exception {
        int port = freePort();
        Jvm person = startDemo(port);
        server = start(SwingPilotMcpServer.class.getName(), Map.of("SWINGPILOT_URL", "http://127.0.0.1:" + port));
        server.ask("{\"jsonrpc\":\"2.0\",\"id\":0,\"method\":\"initialize\",\"params\":{\"protocolVersion\":\"2025-06-18\","
                + "\"capabilities\":{},\"clientInfo\":{\"name\":\"test\",\"version\":\"1\"}}}");

        succeeds("swing_record_start", Map.of("source", "user", "name", "customer"));
        person.does("click", "nameField");
        person.does("type", "nameField", "Ada");
        person.does("click", "password");
        person.does("type", "password", PASSWORD);
        person.does("click", "newsletterCheck");
        person.does("tab", "2");
        person.does("cell", "nestedTable", "1", "1", "2");
        person.does("typeInCell", "nestedTable", "9");
        person.does("click", "openDialogButton");
        person.does("click", "OK");

        succeeds("swing_record_pause", Map.of());
        person.does("tab", "1");
        person.does("tab", "0");
        person.does("click", "newsletterCheck");
        person.does("click", "newsletterCheck");
        succeeds("swing_record_resume", Map.of());
        person.does("tab", "0");
        person.does("tab", "2");
        person.does("tab", "0");
        // an agent's own call in between is no step
        succeeds("swing_focus", Map.of("selector", "nameField"));
        person.does("click", "saveButton");

        Path occupied = Files.createFile(temp.resolve("occupied"));
        Map<?, ?> failed = tool("swing_record_stop", Map.of("file", occupied.resolve("plan.json").toString()));
        assertEquals(true, failed.get("isError"));
        assertTrue(failed.toString().contains("The recording is kept"), failed.toString());
        Path file = temp.resolve("plan.json");
        succeeds("swing_record_stop", Map.of("file", file.toString()));

        String json = Files.readString(file, StandardCharsets.UTF_8);
        assertFalse(json.contains(PASSWORD), json);
        List<String> steps = new ArrayList<>();
        Map<?, ?> plan = (Map<?, ?>) Json.parse(json);
        for (Object step : (List<?>) plan.get("steps")) {
            // the focus moves only while no other window of the desktop has it
            steps.add((((Map<?, ?>) step).get("tool") + " " + ((Map<?, ?>) step).get("args")).replace(", commit=focus", ""));
        }
        assertEquals(String.join("\n",
                "swing_set_text {selector=nameField, text=Ada}",
                "swing_set_text {selector=label=Password, text=${password}, sensitive=true}",
                "swing_set_checked {selector=newsletterCheck, checked=true}",
                "swing_tab {selector=tabs, action=select, tab=Nested}",
                "swing_table {selector=nestedTable, action=edit, row=Key=B, column=Value, value=29}",
                "swing_click {selector=openDialogButton}",
                "swing_wait_for {selector=text=OK, visible=true, timeoutMs=10000}",
                "swing_click {selector=text=OK}",
                "swing_tab {selector=tabs, action=select, tab=Nested}",
                "swing_tab {selector=tabs, action=select, tab=Customer}",
                "swing_click {selector=saveButton}"), String.join("\n", steps));

        int freshPort = freePort();
        Jvm fresh = startDemo(freshPort);
        succeeds("swing_replay", Map.of("file", file.toString(), "port", freshPort, "delayMs", 0,
                "variables", Map.of("password", PASSWORD)));
        String expected = "Ada|true|Saved Ada (Germany) with newsletter|" + PASSWORD + "|A=1|B=29";
        assertEquals(expected, person.ask("state"));
        assertEquals(expected, fresh.ask("state"));
    }
}
