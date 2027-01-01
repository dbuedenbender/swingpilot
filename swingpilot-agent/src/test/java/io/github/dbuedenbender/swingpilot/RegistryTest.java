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
package io.github.dbuedenbender.swingpilot;

import io.github.dbuedenbender.swingpilot.internal.Json;
import io.github.dbuedenbender.swingpilot.internal.TokenFiles;
import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** Per-process registry files: metadata, permissions, port 0, cleanup and stale-file handling. */
public class RegistryTest {

    @Rule
    public TemporaryFolder temp = new TemporaryFolder();

    @After
    public void cleanup() {
        SwingPilotServer.stop();
        System.clearProperty("swingpilot.tokenDir");
    }

    private Path useTempDir(String name) throws Exception {
        Path dir = temp.newFolder(name).toPath();
        System.setProperty("swingpilot.tokenDir", dir.toString());
        return dir;
    }

    private static Map<?, ?> readJson(Path file) throws Exception {
        return (Map<?, ?>) Json.parse(new String(Files.readAllBytes(file), StandardCharsets.UTF_8));
    }

    private static Path writeRegistry(Path dir, long pid, int port, String token) throws Exception {
        Map<String, Object> entry = new LinkedHashMap<>();
        entry.put("pid", Long.valueOf(pid));
        entry.put("port", Integer.valueOf(port));
        entry.put("mainClass", "com.example.Main");
        entry.put("javaVersion", "1.8.0_514");
        entry.put("agentVersion", "0.3.0");
        entry.put("startedAt", "2027-01-01T00:00:00.000Z");
        entry.put("startTime", Long.valueOf(1704067200000L));
        if (token != null) {
            entry.put("token", token);
        }
        Path file = dir.resolve(pid + ".json");
        Files.write(file, Json.write(entry).getBytes(StandardCharsets.UTF_8));
        return file;
    }

    @Test
    public void autoTokenWritesRegistryWithMetadataAndPortZero() throws Exception {
        Path dir = useTempDir("registry-auto");
        SwingPilotServer.start(0, "auto");
        int port = SwingPilotServer.port();
        assertTrue(port > 0);
        Path file = TokenFiles.registryFile(TokenFiles.currentPid());
        assertTrue(Files.exists(file));
        Map<?, ?> m = readJson(file);
        assertEquals(TokenFiles.currentPid(), ((Number) m.get("pid")).longValue());
        assertEquals(port, ((Number) m.get("port")).intValue());
        assertTrue(m.get("mainClass") instanceof String);
        assertEquals(System.getProperty("java.version"), m.get("javaVersion"));
        assertEquals(SwingPilotServer.version(), m.get("agentVersion"));
        assertTrue(String.valueOf(m.get("startedAt")).matches("\\d{4}-\\d{2}-\\d{2}T.*Z"));
        assertTrue(((Number) m.get("startTime")).longValue() > 0);
        String token = new String(Files.readAllBytes(TokenFiles.file(port)), StandardCharsets.UTF_8).trim();
        assertEquals(token, m.get("token"));
        if (Files.getFileStore(dir).supportsFileAttributeView("posix")) {
            Set<PosixFilePermission> permissions = Files.getPosixFilePermissions(file);
            assertTrue(permissions.contains(PosixFilePermission.OWNER_READ));
            assertFalse(permissions.contains(PosixFilePermission.GROUP_READ));
            assertFalse(permissions.contains(PosixFilePermission.OTHERS_READ));
        }
        SwingPilotServer.stop();
        assertFalse(Files.exists(file));
        assertFalse(Files.exists(TokenFiles.file(port)));
    }

    @Test
    public void tokenNoneWritesOnlyMetadataWithoutAToken() throws Exception {
        Path dir = useTempDir("registry-none");
        SwingPilotServer.start(0, "none");
        int port = SwingPilotServer.port();
        Path file = TokenFiles.registryFile(TokenFiles.currentPid());
        assertTrue(Files.exists(file));
        assertFalse(Files.exists(TokenFiles.file(port)));
        Map<?, ?> m = readJson(file);
        assertEquals(port, ((Number) m.get("port")).intValue());
        assertFalse(m.containsKey("token"));
        SwingPilotServer.stop();
        assertFalse(Files.exists(file));
    }

    @Test
    public void startRemovesStaleAndCorruptRegistriesButKeepsOtherFiles() throws Exception {
        Path dir = useTempDir("registry-stale");
        Path dead = writeRegistry(dir, 2147483647L, 54321, "old-token");
        Path corrupt = dir.resolve("2147483646.json");
        Files.write(corrupt, "{not json".getBytes(StandardCharsets.UTF_8));
        Path unrelated = dir.resolve("notes.txt");
        Files.write(unrelated, "keep".getBytes(StandardCharsets.UTF_8));
        SwingPilotServer.start(0, "none");
        assertFalse(Files.exists(dead));
        assertFalse(Files.exists(corrupt));
        assertTrue(Files.exists(unrelated));
        assertTrue(Files.exists(TokenFiles.registryFile(TokenFiles.currentPid())));
    }

    @Test
    public void registrationsListLiveEntriesAndRemoveDeadOnes() throws Exception {
        Path dir = useTempDir("registry-list");
        Path dead = writeRegistry(dir, 2147483647L, 54321, "old-token");
        Path live = writeRegistry(dir, TokenFiles.currentPid(), 54322, "live-token");
        List<TokenFiles.Registration> apps = TokenFiles.registrations();
        assertEquals(1, apps.size());
        assertEquals(TokenFiles.currentPid(), apps.get(0).pid);
        assertEquals(54322, apps.get(0).port);
        assertEquals("com.example.Main", apps.get(0).mainClass);
        assertEquals("live-token", apps.get(0).token);
        assertFalse(Files.exists(dead));
        assertTrue(Files.exists(live));
    }

    @Test
    public void registrationsForPortFindsTheRunningApp() throws Exception {
        Path dir = useTempDir("registry-port");
        writeRegistry(dir, TokenFiles.currentPid(), 54323, "by-port");
        TokenFiles.Registration app = TokenFiles.registrationForPort(54323);
        assertTrue(app != null);
        assertEquals(TokenFiles.currentPid(), app.pid);
        assertEquals("by-port", app.token);
        assertTrue(TokenFiles.registrationForPort(54324) == null);
    }

    @Test
    public void cleanupStaleRegistriesRemovesAFileOfTheOwnProcess() throws Exception {
        Path dir = useTempDir("registry-own");
        Path own = writeRegistry(dir, TokenFiles.currentPid(), 54325, "old");
        assertEquals(1, TokenFiles.cleanupStaleRegistries(TokenFiles.currentPid()));
        assertFalse(Files.exists(own));
    }

    @Test
    public void deleteRegistryIfOwnedRequiresMatchingPortAndToken() throws Exception {
        Path dir = useTempDir("registry-delete");
        long pid = TokenFiles.currentPid();
        Path file = writeRegistry(dir, pid, 54326, "own-token");
        TokenFile.deleteRegistryIfOwned(pid, 54327, "own-token");
        assertTrue(Files.exists(file));
        TokenFile.deleteRegistryIfOwned(pid, 54326, "other-token");
        assertTrue(Files.exists(file));
        TokenFile.deleteRegistryIfOwned(pid, 54326, "own-token");
        assertFalse(Files.exists(file));
    }

    @Test
    public void mainClassUsesTheJarManifestWithoutArguments() throws Exception {
        String saved = System.getProperty("sun.java.command");
        try {
            System.setProperty("sun.java.command", "com.example.MyApp --password=secret");
            assertEquals("com.example.MyApp", TokenFile.mainClass());
            assertFalse(TokenFile.mainClass().contains("secret"));
            System.setProperty("sun.java.command", "missing-test-app.jar --password=secret");
            assertTrue(TokenFile.mainClass().endsWith(".jar"));
        } finally {
            if (saved == null) {
                System.clearProperty("sun.java.command");
            } else {
                System.setProperty("sun.java.command", saved);
            }
        }
    }
}
