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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AppDiscoveryTest {

    @TempDir
    Path temp;

    @AfterEach
    void clearTokenDir() {
        System.clearProperty("swingpilot.tokenDir");
    }

    private Path writeRegistry(long pid, int port, String token) throws Exception {
        Path dir = temp.resolve("tokens");
        System.setProperty("swingpilot.tokenDir", dir.toString());
        Map<String, Object> entry = new LinkedHashMap<>();
        entry.put("pid", Long.valueOf(pid));
        entry.put("port", Integer.valueOf(port));
        entry.put("mainClass", "com.example.AgentMain");
        entry.put("javaVersion", "1.8.0_514");
        entry.put("agentVersion", "0.3.0");
        entry.put("startedAt", "2027-01-01T00:00:00.000Z");
        entry.put("startTime", Long.valueOf(1704067200000L));
        entry.put("token", token);
        Files.createDirectories(dir);
        Path file = dir.resolve(pid + ".json");
        Files.write(file, Json.write(entry).getBytes(StandardCharsets.UTF_8));
        return file;
    }

    @Test
    void mainClassNeverContainsCommandLineArguments() {
        assertEquals("com.example.Main", AppDiscovery.mainClass("com.example.Main --password=secret"));
        assertEquals("C:\\Apps\\My App.jar", AppDiscovery.mainClass("\"C:\\Apps\\My App.jar\" --token=secret"));
        assertFalse(AppDiscovery.mainClass("com.example.Main --password=secret").contains("secret"));
        assertEquals("", AppDiscovery.mainClass("   "));
        assertEquals("", AppDiscovery.mainClass(null));
    }

    @Test
    void combinesAgentAndNonAgentProcessesAndMarksUnattachableOnes() throws Exception {
        long own = TokenFiles.currentPid();
        writeRegistry(own, 54321, "super-secret-token");
        List<TokenFiles.Registration> registry = TokenFiles.registrations();
        List<AppDiscovery.Jvm> jvms = List.of(
                new AppDiscovery.Jvm(own, "ignored", "17.0.1", true, null),
                new AppDiscovery.Jvm(2222L, "com.example.Plain --password=secret", "11.0.2", true, null),
                new AppDiscovery.Jvm(3333L, "com.example.Blocked --secret=hidden", "1.8.0", false,
                        "AttachNotSupportedException: denied"));
        List<Map<String, Object>> apps = AppDiscovery.combine(registry, jvms, -1L, true);
        String json = Json.write(apps);
        assertFalse(json.contains("super-secret-token"), json);
        assertFalse(json.contains("--password"), json);
        assertFalse(json.contains("--secret"), json);
        assertFalse(json.contains("ignored"), json);

        Map<String, Object> agent = app(apps, own);
        assertEquals("com.example.AgentMain", agent.get("mainClass"));
        assertEquals("1.8.0_514", agent.get("javaVersion"));
        assertEquals("running", agent.get("agentStatus"));
        assertEquals(54321, agent.get("port"));
        assertEquals("0.3.0", agent.get("agentVersion"));
        assertEquals(true, agent.get("attachable"));
        assertFalse(agent.containsKey("token"));
        assertFalse(agent.containsKey("attachError"));

        Map<String, Object> plain = app(apps, 2222L);
        assertEquals("com.example.Plain", plain.get("mainClass"));
        assertEquals("11.0.2", plain.get("javaVersion"));
        assertEquals("none", plain.get("agentStatus"));
        assertEquals(true, plain.get("attachable"));

        Map<String, Object> blocked = app(apps, 3333L);
        assertEquals("com.example.Blocked", blocked.get("mainClass"));
        assertEquals("none", blocked.get("agentStatus"));
        assertEquals(false, blocked.get("attachable"));
        assertTrue(String.valueOf(blocked.get("attachError")).contains("AttachNotSupportedException"));
    }

    @Test
    void hidesTheMcpServersOwnProcessAndMarksRegistryOnlyEntries() throws Exception {
        long own = TokenFiles.currentPid();
        writeRegistry(own, 54322, "token");
        List<TokenFiles.Registration> registry = TokenFiles.registrations();
        assertTrue(AppDiscovery.combine(registry, List.of(), own, true).isEmpty(),
                "the MCP server's own process must not appear");
        List<Map<String, Object>> withoutAttach = AppDiscovery.combine(registry, List.of(), -1L, false);
        assertEquals("running", withoutAttach.get(0).get("agentStatus"));
        assertEquals(false, withoutAttach.get(0).get("attachable"));
        assertTrue(String.valueOf(withoutAttach.get(0).get("attachError")).contains("Attach API"));
    }

    private static Map<String, Object> app(List<Map<String, Object>> apps, long pid) {
        for (Map<String, Object> app : apps) {
            if (((Number) app.get("pid")).longValue() == pid) {
                return app;
            }
        }
        throw new AssertionError("pid " + pid + " not listed");
    }
}
