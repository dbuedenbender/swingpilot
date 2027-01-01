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
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProcessToolsTest {

    @TempDir
    Path temp;

    @BeforeEach
    void reset() {
        ToolPolicy.configure(false);
    }

    @AfterEach
    void cleanup() {
        EndpointClient.clearConnected();
        ToolPolicy.configure(false);
        for (String property : new String[]{"swingpilot.tokenDir", "swingpilot.readonly", "swingpilot.dangerous",
                "swingpilot.strictSelectors", "swingpilot.deny", "swingpilot.notes", "swingpilot.auditFile",
                "swingpilot.processTools"}) {
            System.clearProperty(property);
        }
    }

    private static String javaCommand(String... args) {
        String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        String classpath = System.getProperty("surefire.test.class.path", System.getProperty("java.class.path"));
        StringBuilder command = new StringBuilder();
        command.append('"').append(java).append('"').append(" -Djava.awt.headless=true -cp \"")
                .append(classpath).append("\" ");
        String tokenDir = System.getProperty("swingpilot.tokenDir");
        if (tokenDir != null) {
            command.append("-Dswingpilot.tokenDir=\"").append(tokenDir).append("\" ");
        }
        command.append(ConnectTarget.class.getName());
        for (String arg : args) {
            command.append(' ').append(arg);
        }
        return command.toString();
    }

    @Test
    void launchesAJavaApplicationAndStopsItWithItsAgent() throws Exception {
        Path dir = temp.resolve("tokens");
        System.setProperty("swingpilot.tokenDir", dir.toString());
        Map<String, Object> result = ToolCatalog.callTool("swing_launch_app", Map.of(
                "command", javaCommand("--password=secret"),
                "workingDir", Path.of("").toAbsolutePath().toString(),
                "javaVersion", System.getProperty("java.version").split("\\.")[0]));
        assertFalse(Boolean.TRUE.equals(result.get("isError")), Results.textOf(result));
        Map<?, ?> launched = (Map<?, ?>) Json.parse(Results.textOf(result));
        assertEquals("started", launched.get("status"));
        long pid = ((Number) launched.get("pid")).longValue();
        long launchedPid = ((Number) launched.get("launchedPid")).longValue();
        assertTrue(pid > 0);
        assertTrue(((Number) launched.get("port")).intValue() > 0);
        assertFalse(Results.textOf(result).contains("secret"));

        Map<String, Object> health = ToolCatalog.callTool("swing_health", Map.of());
        assertFalse(Boolean.TRUE.equals(health.get("isError")), Results.textOf(health));
        assertTrue(Results.textOf(health).contains("\"status\":\"ok\""), Results.textOf(health));

        Map<String, Object> stopped = ToolCatalog.callTool("swing_stop_app", Map.of());
        assertFalse(Boolean.TRUE.equals(stopped.get("isError")), Results.textOf(stopped));
        assertTrue(Results.textOf(stopped).contains("\"status\":\"stopped\""), Results.textOf(stopped));
        long deadline = System.currentTimeMillis() + 10_000;
        while ((ProcessHandle.of(pid).map(ProcessHandle::isAlive).orElse(false)
                || ProcessHandle.of(launchedPid).map(ProcessHandle::isAlive).orElse(false))
                && System.currentTimeMillis() < deadline) {
            Thread.sleep(100);
        }
        assertFalse(ProcessHandle.of(pid).map(ProcessHandle::isAlive).orElse(false), "app process must be stopped");
        Thread.sleep(200);
    }

    @Test
    void launchesThroughAPlatformScript() throws Exception {
        Path dir = temp.resolve("tokens");
        System.setProperty("swingpilot.tokenDir", dir.toString());
        boolean windows = System.getProperty("os.name", "").toLowerCase().contains("windows");
        Path script = temp.resolve(windows ? "start-app.bat" : "start-app.sh");
        String command = (windows ? "@echo off\r\n" : "#!/bin/sh\n") + javaCommand() + (windows ? "\r\n" : "\n");
        Files.write(script, command.getBytes(StandardCharsets.UTF_8));
        script.toFile().setExecutable(true);
        Map<String, Object> result = ToolCatalog.callTool("swing_launch_app", Map.of(
                "command", script.toString(), "workingDir", temp.toString()));
        assertFalse(Boolean.TRUE.equals(result.get("isError")), Results.textOf(result));
        Map<?, ?> launched = (Map<?, ?>) Json.parse(Results.textOf(result));
        long pid = ((Number) launched.get("pid")).longValue();
        long launchedPid = ((Number) launched.get("launchedPid")).longValue();
        try {
            assertTrue(pid > 0);
        } finally {
            Map<String, Object> stopped = ToolCatalog.callTool("swing_stop_app", Map.of("pid", pid));
            if (Boolean.TRUE.equals(stopped.get("isError"))) {
                ProcessHandle.of(pid).ifPresent(ProcessHandle::destroyForcibly);
            }
            long deadline = System.currentTimeMillis() + 10_000;
            while ((ProcessHandle.of(pid).map(ProcessHandle::isAlive).orElse(false)
                    || ProcessHandle.of(launchedPid).map(ProcessHandle::isAlive).orElse(false))
                    && System.currentTimeMillis() < deadline) {
                Thread.sleep(100);
            }
            Thread.sleep(200);
        }
    }

    @Test
    void reportsLastOutputLinesWhenStartFails() throws Exception {
        Map<String, Object> result = ToolCatalog.callTool("swing_launch_app", Map.of(
                "command", javaCommand("--fail"), "workingDir", temp.toString()));
        assertTrue(Boolean.TRUE.equals(result.get("isError")), Results.textOf(result));
        String text = Results.textOf(result);
        assertTrue(text.contains("boot failed for test") || text.contains("boot line 1"), text);
        assertFalse(text.contains("JAVA_HOME="), "environment values must not be printed: " + text);
    }

    @Test
    void stopRefusesProcessesWithoutAnAgent() throws Exception {
        System.setProperty("swingpilot.tokenDir", temp.resolve("tokens").toString());
        String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        String classpath = System.getProperty("surefire.test.class.path", System.getProperty("java.class.path"));
        Process process = new ProcessBuilder(java, "-cp", classpath, ConnectTarget.class.getName())
                .redirectError(ProcessBuilder.Redirect.DISCARD)
                .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .start();
        try {
            Thread.sleep(300);
            Map<String, Object> result = ToolCatalog.callTool("swing_stop_app", Map.of("pid", process.pid()));
            assertTrue(Boolean.TRUE.equals(result.get("isError")), Results.textOf(result));
            assertTrue(Results.textOf(result).contains("no running SwingPilot agent"), Results.textOf(result));
            assertTrue(process.isAlive(), "a process without an agent must never be stopped");
        } finally {
            process.destroyForcibly();
            process.waitFor(10, TimeUnit.SECONDS);
        }
    }

    @Test
    void processToolsCanBeTurnedOff() throws Exception {
        try {
            System.setProperty("swingpilot.processTools", "false");
            ToolCatalog.configure(ToolCatalog.Profile.STANDARD, false);
            for (Object tool : ToolCatalog.list()) {
                String name = String.valueOf(((Map<?, ?>) tool).get("name"));
                assertFalse(name.equals("swing_launch_app") || name.equals("swing_stop_app"), name);
            }
            Map<String, Object> result = ToolCatalog.callTool("swing_launch_app", Map.of("command", "echo x"));
            assertTrue(Boolean.TRUE.equals(result.get("isError")));
            assertTrue(Results.textOf(result).contains("SWINGPILOT_PROCESS_TOOLS=false"), Results.textOf(result));
        } finally {
            System.clearProperty("swingpilot.processTools");
            ToolCatalog.configure(ToolCatalog.Profile.STANDARD, false);
        }
    }
}
