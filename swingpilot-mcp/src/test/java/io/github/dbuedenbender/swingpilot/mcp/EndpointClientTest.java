/*
 * Copyright 2026 SwingPilot contributors
 * Derived from FxPilot 1.1.1 (https://github.com/dbuedenbender/fxpilot), Copyright 2026 FxPilot contributors.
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

class EndpointClientTest {

    @TempDir
    Path temp;

    @AfterEach
    void clearTokenDir() {
        System.clearProperty("swingpilot.tokenDir");
    }

    private Path useTempDir() {
        Path dir = temp.resolve("tokens");
        System.setProperty("swingpilot.tokenDir", dir.toString());
        return dir;
    }

    private static Path writeRegistry(Path dir, long pid, int port, String token) throws Exception {
        Map<String, Object> entry = new LinkedHashMap<>();
        entry.put("pid", Long.valueOf(pid));
        entry.put("port", Integer.valueOf(port));
        entry.put("mainClass", "com.example.Main");
        entry.put("javaVersion", "17.0.1");
        entry.put("agentVersion", "0.3.0");
        entry.put("startedAt", "2027-01-01T00:00:00.000Z");
        entry.put("startTime", Long.valueOf(1704067200000L));
        if (token != null) {
            entry.put("token", token);
        }
        Path file = dir.resolve(pid + ".json");
        Files.createDirectories(dir);
        Files.write(file, Json.write(entry).getBytes(StandardCharsets.UTF_8));
        return file;
    }

    @Test
    void treatsLoopbackAliasesAsTheSameEndpoint() {
        assertTrue(EndpointClient.sameEndpoint("http://127.0.0.1:8765", "http://localhost:8765"));
        assertTrue(EndpointClient.sameEndpoint("http://localhost:8765", "http://[::1]:8765"));
        assertTrue(EndpointClient.sameEndpoint("http://localhost", "http://127.0.0.1:80"));
        assertTrue(EndpointClient.sameEndpoint("https://localhost:443", "https://127.0.0.1"));
    }

    @Test
    void requiresSchemeAndPortToMatch() {
        assertFalse(EndpointClient.sameEndpoint("http://127.0.0.1:8765", "http://127.0.0.1:8766"));
        assertFalse(EndpointClient.sameEndpoint("http://127.0.0.1:8765", "https://127.0.0.1:8765"));
        assertFalse(EndpointClient.sameEndpoint("http://example.com:8765", "http://127.0.0.1:8765"));
        assertFalse(EndpointClient.sameEndpoint("http://127.0.0.1:8765", "not a url"));
        assertFalse(EndpointClient.sameEndpoint(null, "http://127.0.0.1:8765"));
    }

    @Test
    void readsTheTokenFromThePerProcessRegistryWhenThereIsNoPortTokenFile() throws Exception {
        Path dir = useTempDir();
        writeRegistry(dir, TokenFiles.currentPid(), 54321, "registry-token");
        assertEquals("registry-token", EndpointClient.token("http://127.0.0.1:54321"));
    }

    @Test
    void portTokenFileStillWorksAndWinsOverTheRegistry() throws Exception {
        Path dir = useTempDir();
        writeRegistry(dir, TokenFiles.currentPid(), 54322, "registry-token");
        Files.write(TokenFiles.file(54322), "port-token".getBytes(StandardCharsets.UTF_8));
        assertEquals("port-token", EndpointClient.token("http://127.0.0.1:54322"));
    }

    @Test
    void singleRegisteredAppIsUsedWithoutAPortOrUrl() throws Exception {
        Path dir = useTempDir();
        writeRegistry(dir, TokenFiles.currentPid(), 54323, "single-token");
        if (System.getenv("SWINGPILOT_URL") == null) {
            assertEquals("http://127.0.0.1:54323", EndpointClient.baseUrl(null));
        }
        assertEquals("http://127.0.0.1:54323", EndpointClient.baseUrl(54323));
        assertEquals("single-token", EndpointClient.token("http://127.0.0.1:54323"));
    }

    @Test
    void severalRegisteredAppsAreAddressedByPortAndDeadEntriesAreRemoved() throws Exception {
        Path dir = useTempDir();
        long otherPid = ProcessHandle.current().parent().map(ProcessHandle::pid).orElse(-1L);
        writeRegistry(dir, TokenFiles.currentPid(), 54324, "first-token");
        Path dead = writeRegistry(dir, 2147483647L, 54325, "stale-token");
        List<TokenFiles.Registration> one = TokenFiles.registrations();
        assertEquals(1, one.size());
        assertFalse(Files.exists(dead), "a leftover file of a dead process must be removed");
        if (otherPid > 0 && otherPid != TokenFiles.currentPid()) {
            writeRegistry(dir, otherPid, 54326, "second-token");
            assertEquals(2, TokenFiles.registrations().size());
            if (System.getenv("SWINGPILOT_URL") == null) {
                assertEquals(EndpointClient.BASE_URL, EndpointClient.baseUrl(null),
                        "several apps without a port fall back to SWINGPILOT_URL");
            }
            assertEquals("http://127.0.0.1:54324", EndpointClient.baseUrl(54324));
            assertEquals("http://127.0.0.1:54326", EndpointClient.baseUrl(54326));
            assertEquals("first-token", EndpointClient.token("http://127.0.0.1:54324"));
            assertEquals("second-token", EndpointClient.token("http://127.0.0.1:54326"));
        }
    }
}
