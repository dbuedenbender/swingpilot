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
import io.github.dbuedenbender.swingpilot.internal.TokenFiles;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AppConnectorTest {

    @TempDir
    Path temp;

    @BeforeEach
    void resetPolicy() {
        ToolPolicy.configure(false);
    }

    @AfterEach
    void cleanup() {
        EndpointClient.clearConnected();
        ToolPolicy.configure(false);
        for (String property : new String[]{"swingpilot.tokenDir", "swingpilot.readonly", "swingpilot.dangerous",
                "swingpilot.strictSelectors", "swingpilot.deny", "swingpilot.notes", "swingpilot.auditFile"}) {
            System.clearProperty(property);
        }
    }

    private Process startTarget(boolean withAgent, long pidWaitMs) throws Exception {
        Path dir = temp.resolve("tokens");
        System.setProperty("swingpilot.tokenDir", dir.toString());
        String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        String classpath = System.getProperty("surefire.test.class.path", System.getProperty("java.class.path"));
        List<String> command = new ArrayList<>();
        command.add(java);
        command.add("-Djava.awt.headless=true");
        command.add("-Dswingpilot.tokenDir=" + dir);
        if (withAgent) {
            command.add("-javaagent:" + AgentJar.locate() + "=port=0,token=auto");
        }
        command.add("-cp");
        command.add(classpath);
        command.add(ConnectTarget.class.getName());
        command.add("--password=supersecret");
        Process process = new ProcessBuilder(command)
                .redirectError(ProcessBuilder.Redirect.DISCARD)
                .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .start();
        if (withAgent) {
            long deadline = System.currentTimeMillis() + 15_000;
            while (System.currentTimeMillis() < deadline) {
                for (TokenFiles.Registration r : TokenFiles.registrations()) {
                    if (r.pid == process.pid()) {
                        return process;
                    }
                }
                Thread.sleep(100);
            }
            process.destroyForcibly();
            throw new AssertionError("the agent target did not register");
        }
        Thread.sleep(pidWaitMs);
        return process;
    }

    private static Map<String, Object> connect(long pid) throws Exception {
        return ToolCatalog.callTool("swing_connect_app", Map.of("pid", pid));
    }

    @Test
    void connectsToAnOpenProcessSelectsItAndIsIdempotent() throws Exception {
        Process target = startTarget(false, 500);
        try {
            Map<String, Object> result = connect(target.pid());
            assertFalse(Boolean.TRUE.equals(result.get("isError")), Results.textOf(result));
            Map<?, ?> connected = (Map<?, ?>) Json.parse(Results.textOf(result));
            int port = ((Number) connected.get("port")).intValue();
            assertTrue(port > 0, connected.toString());
            assertEquals("connected", connected.get("status"));
            assertEquals(true, connected.get("attached"));
            assertEquals("http://127.0.0.1:" + port, EndpointClient.baseUrl(null));

            Map<String, Object> health = ToolCatalog.callTool("swing_health", Map.of());
            assertFalse(Boolean.TRUE.equals(health.get("isError")), Results.textOf(health));
            assertTrue(Results.textOf(health).contains("\"status\":\"ok\""), Results.textOf(health));

            Map<String, Object> again = connect(target.pid());
            assertFalse(Boolean.TRUE.equals(again.get("isError")), Results.textOf(again));
            Map<?, ?> second = (Map<?, ?>) Json.parse(Results.textOf(again));
            assertEquals(port, ((Number) second.get("port")).intValue());
            assertEquals(false, second.get("attached"), "second call must connect directly, not load the agent again");
            int count = 0;
            for (TokenFiles.Registration registration : TokenFiles.registrations()) {
                if (registration.pid == target.pid()) {
                    count++;
                    assertEquals(port, registration.port);
                }
            }
            assertEquals(1, count, "exactly one registration for the process");
        } finally {
            target.destroyForcibly();
            target.waitFor(10, TimeUnit.SECONDS);
        }
    }

    @Test
    void connectsDirectlyWhenTheAgentIsAlreadyRunning() throws Exception {
        Process target = startTarget(true, 0);
        try {
            int expectedPort = -1;
            for (TokenFiles.Registration r : TokenFiles.registrations()) {
                if (r.pid == target.pid()) {
                    expectedPort = r.port;
                }
            }
            Map<String, Object> result = connect(target.pid());
            assertFalse(Boolean.TRUE.equals(result.get("isError")), Results.textOf(result));
            Map<?, ?> connected = (Map<?, ?>) Json.parse(Results.textOf(result));
            assertEquals(false, connected.get("attached"));
            assertEquals(expectedPort, ((Number) connected.get("port")).intValue());
        } finally {
            target.destroyForcibly();
            target.waitFor(10, TimeUnit.SECONDS);
        }
    }

    @Test
    void attachDefaultsToReadOnlyAndPassesSettings() throws Exception {
        System.setProperty("swingpilot.notes", "Attached test system");
        System.setProperty("swingpilot.deny", "text=Exit,postButton");
        System.setProperty("swingpilot.strictSelectors", "true");
        Process target = startTarget(false, 500);
        try {
            Map<String, Object> result = connect(target.pid());
            assertFalse(Boolean.TRUE.equals(result.get("isError")), Results.textOf(result));
            Map<?, ?> health = (Map<?, ?>) Json.parse(Results.textOf(
                    ToolCatalog.callTool("swing_health", Map.of())));
            assertEquals("ok", health.get("status"));
            assertEquals(true, health.get("readonly"));
            assertEquals(true, health.get("strictSelectors"));
            assertEquals("Attached test system", health.get("notes"));
        } finally {
            target.destroyForcibly();
            target.waitFor(10, TimeUnit.SECONDS);
        }
    }

    @Test
    void developerCanAllowActionsWhenAttaching() throws Exception {
        ToolPolicy.configure(true);
        Process target = startTarget(false, 500);
        try {
            Map<String, Object> result = connect(target.pid());
            assertFalse(Boolean.TRUE.equals(result.get("isError")), Results.textOf(result));
            Map<?, ?> health = (Map<?, ?>) Json.parse(Results.textOf(
                    ToolCatalog.callTool("swing_health", Map.of())));
            assertEquals(false, health.get("readonly"));
            assertEquals(true, health.get("dangerous"));
        } finally {
            target.destroyForcibly();
            target.waitFor(10, TimeUnit.SECONDS);
        }
    }

    @Test
    void rejectsInvalidAndOwnProcessIds() throws Exception {
        Map<String, Object> missing = ToolCatalog.callTool("swing_connect_app", Map.of());
        assertTrue(Boolean.TRUE.equals(missing.get("isError")));
        assertTrue(Results.textOf(missing).contains("pid must be"), Results.textOf(missing));

        Map<String, Object> invalid = ToolCatalog.callTool("swing_connect_app", Map.of("pid", "nope"));
        assertTrue(Boolean.TRUE.equals(invalid.get("isError")));
        assertTrue(Results.textOf(invalid).contains("pid must be"), Results.textOf(invalid));

        Map<String, Object> own = connect(TokenFiles.currentPid());
        assertTrue(Boolean.TRUE.equals(own.get("isError")));
        assertTrue(Results.textOf(own).contains("own process"), Results.textOf(own));
        assertTrue(Results.textOf(own).contains("ATTACH_OWN_PROCESS"), Results.textOf(own));
        assertEquals("ATTACH_OWN_PROCESS", Results.asMap(own.get("structuredContent")).get("code"));

        Map<String, Object> dead = connect(2147483647L);
        assertTrue(Boolean.TRUE.equals(dead.get("isError")));
        assertTrue(Results.textOf(dead).contains("ATTACH_PROCESS_NOT_FOUND"), Results.textOf(dead));
    }
}
