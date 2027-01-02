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
package io.github.dbuedenbender.swingpilot.maven;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SetupServiceTest {

    private static final String JAVA = "/opt/jdk-17/bin/java";
    private static final String URL = "http://127.0.0.1:8766";

    private static SetupPaths paths(Path temp) {
        Path home = temp.resolve("home");
        return new SetupPaths(home, home.resolve(".swingpilot"), "Linux", new HashMap<String, String>(), false);
    }

    private static ClientEntry entry(SetupPaths paths, String token) {
        return new ClientEntry(JAVA, paths.jarPath(), URL, token);
    }

    private static void write(Path path, String content) throws IOException {
        Files.createDirectories(path.getParent());
        Files.write(path, content.getBytes(StandardCharsets.UTF_8));
    }

    private static String read(Path path) throws IOException {
        return new String(Files.readAllBytes(path), StandardCharsets.UTF_8);
    }

    private static String existingConfig(MavenClient client) {
        switch (client) {
            case CLAUDE_CODE:
                return "{\n"
                        + "  \"theme\": \"dark\",\n"
                        + "  \"projects\": {\"/work\": {\"allowedTools\": [\"read\"]}},\n"
                        + "  \"mcpServers\": {\n"
                        + "    \"other\": {\"command\": \"other-server\", \"args\": [\"--flag\"]},\n"
                        + "    \"swingpilot\": {\"command\": \"old-java\", \"args\": [\"-jar\", \"old.jar\"]}\n"
                        + "  }\n"
                        + "}\n";
            case CLAUDE_DESKTOP:
                return "{\n"
                        + "  \"globalShortcut\": \"Ctrl+Space\",\n"
                        + "  \"mcpServers\": {\n"
                        + "    \"other\": {\"command\": \"other-server\", \"args\": []}\n"
                        + "  }\n"
                        + "}\n";
            case CURSOR:
                return "{\n"
                        + "  \"mcpServers\": {\n"
                        + "    \"other\": {\"command\": \"other-server\", \"args\": [\"x\"]}\n"
                        + "  },\n"
                        + "  \"custom\": 1.50\n"
                        + "}\n";
            case CODEX:
                return "# keep this comment\n"
                        + "model = \"gpt\"\n\n"
                        + "[mcp_servers.other]\n"
                        + "command = \"other-server\"\n"
                        + "args = []\n\n"
                        + "[mcp_servers.swingpilot]\n"
                        + "command = \"old-java\"\n"
                        + "args = [\"-jar\", \"old.jar\"]\n\n"
                        + "[mcp_servers.swingpilot.env]\n"
                        + "SWINGPILOT_URL = \"http://old\"\n\n"
                        + "[profiles.work]\n"
                        + "approval = \"never\"\n";
            case OPENCODE:
                return "{\n"
                        + "  \"$schema\": \"https://opencode.ai/config.json\",\n"
                        + "  \"theme\": \"dark\",\n"
                        + "  \"mcp\": {\n"
                        + "    \"servers\": {\n"
                        + "      \"other\": {\"type\": \"local\", \"command\": [\"other-server\"]}\n"
                        + "    }\n"
                        + "  }\n"
                        + "}\n";
            default:
                throw new AssertionError(client);
        }
    }

    private static void assertExistingPreserved(MavenClient client, String text) {
        if (client == MavenClient.CODEX) {
            assertTrue(text.contains("# keep this comment"), text);
            assertTrue(text.contains("model = \"gpt\""), text);
            assertTrue(text.contains("[mcp_servers.other]"), text);
            assertTrue(text.contains("command = \"other-server\""), text);
            assertTrue(text.contains("[profiles.work]"), text);
            assertTrue(text.contains("approval = \"never\""), text);
            return;
        }
        Map<?, ?> root = (Map<?, ?>) Json.parse(text);
        Map<?, ?> servers;
        if (client == MavenClient.OPENCODE) {
            assertEquals("https://opencode.ai/config.json", root.get("$schema"));
            assertEquals("dark", root.get("theme"));
            Map<?, ?> mcp = (Map<?, ?>) root.get("mcp");
            servers = (Map<?, ?>) mcp.get("servers");
        } else {
            servers = (Map<?, ?>) root.get("mcpServers");
            if (client == MavenClient.CLAUDE_CODE) {
                assertEquals("dark", root.get("theme"));
                assertNotNull(root.get("projects"));
            }
            if (client == MavenClient.CLAUDE_DESKTOP) {
                assertEquals("Ctrl+Space", root.get("globalShortcut"));
            }
        }
        assertTrue(servers.containsKey("other"), text);
        if (client == MavenClient.OPENCODE) {
            Map<?, ?> other = (Map<?, ?>) servers.get("other");
            assertEquals("local", other.get("type"));
        } else {
            Map<?, ?> other = (Map<?, ?>) servers.get("other");
            assertEquals("other-server", other.get("command"));
        }
        if (client == MavenClient.CURSOR) {
            assertEquals(new java.math.BigDecimal("1.50"), new java.math.BigDecimal(root.get("custom").toString()));
        }
    }

    private static void assertEntryPresent(MavenClient client, String text, Path jar, String javaExecutable,
                                           String token) {
        if (client == MavenClient.CODEX) {
            assertTrue(text.contains("[mcp_servers.swingpilot]"), text);
            assertTrue(text.contains("command = \"" + javaExecutable.replace("\\", "\\\\") + "\""), text);
            assertTrue(text.contains("\"-jar\""), text);
            assertTrue(text.contains(jar.toString().replace("\\", "\\\\")), text);
            assertTrue(text.contains("[mcp_servers.swingpilot.env]"), text);
            assertTrue(text.contains("SWINGPILOT_URL = \"" + URL + "\""), text);
            if (token != null) {
                assertTrue(text.contains("SWINGPILOT_TOKEN = \"" + token + "\""), text);
            }
            assertFalse(text.contains("old-java"), text);
            assertFalse(text.contains("http://old"), text);
            return;
        }
        Map<?, ?> root = (Map<?, ?>) Json.parse(text);
        Map<?, ?> servers;
        if (client == MavenClient.OPENCODE) {
            Map<?, ?> mcp = (Map<?, ?>) root.get("mcp");
            servers = (Map<?, ?>) mcp.get("servers");
            Map<?, ?> entry = (Map<?, ?>) servers.get("swingpilot");
            assertEquals("local", entry.get("type"));
            assertEquals(Arrays.asList(javaExecutable, "-jar", jar.toString()), entry.get("command"));
            Map<?, ?> environment = (Map<?, ?>) entry.get("environment");
            assertEquals(URL, environment.get("SWINGPILOT_URL"));
            assertEquals(token, environment.get("SWINGPILOT_TOKEN"));
        } else {
            servers = (Map<?, ?>) root.get("mcpServers");
            Map<?, ?> entry = (Map<?, ?>) servers.get("swingpilot");
            assertEquals(javaExecutable, entry.get("command"));
            assertEquals(Arrays.asList("-jar", jar.toString()), entry.get("args"));
            Map<?, ?> env = (Map<?, ?>) entry.get("env");
            assertEquals(URL, env.get("SWINGPILOT_URL"));
            assertEquals(token, env.get("SWINGPILOT_TOKEN"));
            if (client == MavenClient.CLAUDE_CODE) {
                assertEquals("stdio", entry.get("type"));
            } else {
                assertFalse(entry.containsKey("type"));
            }
        }
    }

    private static void assertEntryAbsent(MavenClient client, String text) {
        if (client == MavenClient.CODEX) {
            assertFalse(text.contains("[mcp_servers.swingpilot]"), text);
            assertFalse(text.contains("old-java"), text);
            return;
        }
        Map<?, ?> root = (Map<?, ?>) Json.parse(text);
        Map<?, ?> servers;
        if (client == MavenClient.OPENCODE) {
            Map<?, ?> mcp = (Map<?, ?>) root.get("mcp");
            if (mcp == null) {
                return;
            }
            servers = (Map<?, ?>) mcp.get("servers");
        } else {
            servers = (Map<?, ?>) root.get("mcpServers");
        }
        if (servers != null) {
            assertFalse(servers.containsKey("swingpilot"), text);
        }
    }

    @Test
    void setupRepeatAndUninstallEveryClientKeepsOtherServers(@TempDir Path temp) throws Exception {
        for (MavenClient client : MavenClient.all()) {
            Path root = temp.resolve(client.key());
            SetupPaths paths = paths(root);
            Path config = paths.configPath(client);
            String original = existingConfig(client);
            write(config, original);
            ClientEntry entry = entry(paths, "secret-token");

            SetupService service = new SetupService(paths);
            SetupService.SetupPlan plan = service.planSetup(Collections.singletonList(client), entry);
            assertTrue(plan.hasChanges());
            assertTrue(plan.copyJar);
            assertEquals(ClientConfig.Kind.UPDATE, plan.clients.get(0).kind);
            assertFalse(plan.clients.get(0).preview.contains("secret-token"),
                    "token is masked in the preview");
            assertTrue(plan.clients.get(0).preview.contains(URL));

            service.applySetup(plan);
            assertTrue(Files.isRegularFile(paths.jarPath()));
            Path backup = config.resolveSibling(config.getFileName() + ".bak");
            assertEquals(original, read(backup));
            String afterSetup = read(config);
            assertExistingPreserved(client, afterSetup);
            assertEntryPresent(client, afterSetup, paths.jarPath(), JAVA, "secret-token");

            byte[] backupBytes = Files.readAllBytes(backup);
            byte[] configBytes = Files.readAllBytes(config);
            SetupService.SetupPlan again = service.planSetup(Collections.singletonList(client), entry);
            assertFalse(again.hasChanges(), "repeated setup must be a no-op");
            assertFalse(again.copyJar);
            assertEquals(ClientConfig.Kind.UNCHANGED, again.clients.get(0).kind);
            service.applySetup(again);
            assertTrue(Arrays.equals(backupBytes, Files.readAllBytes(backup)));
            assertTrue(Arrays.equals(configBytes, Files.readAllBytes(config)));

            SetupService.UninstallPlan uninstall = service.planUninstall(Collections.singletonList(client));
            assertTrue(uninstall.hasChanges());
            assertTrue(uninstall.deleteJar);
            assertEquals(ClientConfig.Kind.REMOVE, uninstall.clients.get(0).kind);
            service.applyUninstall(uninstall);
            assertFalse(Files.exists(paths.jarPath()));
            assertFalse(Files.exists(paths.stateFile()));
            assertFalse(Files.exists(paths.installDir()), "the install folder created by setup is removed");
            assertTrue(Files.isRegularFile(config), "an existing configuration file is kept");
            assertEquals(afterSetup, read(backup));
            String afterUninstall = read(config);
            assertExistingPreserved(client, afterUninstall);
            assertEntryAbsent(client, afterUninstall);

            SetupService.UninstallPlan againUninstall = service.planUninstall(
                    Collections.singletonList(client));
            assertFalse(againUninstall.hasChanges(), "repeated uninstall must be a no-op");
            assertFalse(againUninstall.deleteJar);
        }
    }

    @Test
    void setupCreatesEveryClientConfigAndUninstallDeletesThem(@TempDir Path temp) throws Exception {
        SetupPaths paths = paths(temp);
        Files.createDirectories(paths.userHome());
        ClientEntry entry = entry(paths, null);
        SetupService service = new SetupService(paths);

        SetupService.SetupPlan plan = service.planSetup(MavenClient.all(), entry);
        assertTrue(plan.hasChanges());
        assertTrue(plan.copyJar);
        for (ClientConfig.Plan clientPlan : plan.clients) {
            assertEquals(ClientConfig.Kind.CREATE, clientPlan.kind);
        }
        service.applySetup(plan);

        assertTrue(Files.isRegularFile(paths.jarPath()));
        assertTrue(Files.isRegularFile(paths.stateFile()));
        for (MavenClient client : MavenClient.all()) {
            Path config = paths.configPath(client);
            assertTrue(Files.isRegularFile(config), "missing " + config);
            assertFalse(Files.exists(config.resolveSibling(config.getFileName() + ".bak")));
            assertEntryPresent(client, read(config), paths.jarPath(), JAVA, null);
        }
        String stateText = read(paths.stateFile());
        for (MavenClient client : MavenClient.all()) {
            assertTrue(stateText.contains(client.key()), stateText);
        }

        SetupService.SetupPlan again = service.planSetup(MavenClient.all(), entry);
        assertFalse(again.hasChanges());
        for (ClientConfig.Plan clientPlan : again.clients) {
            assertEquals(ClientConfig.Kind.UNCHANGED, clientPlan.kind);
        }

        SetupService.UninstallPlan uninstall = service.planUninstall(MavenClient.all());
        for (ClientConfig.Plan clientPlan : uninstall.clients) {
            assertEquals(ClientConfig.Kind.DELETE, clientPlan.kind);
        }
        assertTrue(uninstall.deleteJar);
        service.applyUninstall(uninstall);
        for (MavenClient client : MavenClient.all()) {
            Path config = paths.configPath(client);
            assertFalse(Files.exists(config), "created config should be deleted: " + config);
            assertFalse(Files.exists(config.resolveSibling(config.getFileName() + ".bak")));
        }
        assertFalse(Files.exists(paths.jarPath()));
        assertFalse(Files.exists(paths.stateFile()));
        assertFalse(Files.exists(paths.installDir()));
        assertTrue(Files.isDirectory(paths.userHome()));
        assertFalse(service.planUninstall(MavenClient.all()).hasChanges());
    }

    @Test
    void partialUninstallKeepsSharedJarAndOtherEntries(@TempDir Path temp) throws Exception {
        SetupPaths paths = paths(temp);
        Files.createDirectories(paths.userHome());
        ClientEntry entry = entry(paths, null);
        SetupService service = new SetupService(paths);
        service.applySetup(service.planSetup(Arrays.asList(MavenClient.CURSOR, MavenClient.CODEX), entry));

        Path cursor = paths.configPath(MavenClient.CURSOR);
        Path codex = paths.configPath(MavenClient.CODEX);
        SetupService.UninstallPlan partial = service.planUninstall(
                Collections.singletonList(MavenClient.CURSOR));
        assertTrue(partial.hasChanges());
        assertEquals(ClientConfig.Kind.DELETE, partial.clients.get(0).kind);
        assertFalse(partial.deleteJar, "Codex still uses the jar");
        service.applyUninstall(partial);
        assertFalse(Files.exists(cursor));
        assertFalse(Files.exists(cursor.getParent()));
        assertTrue(Files.isRegularFile(codex));
        assertTrue(Files.isRegularFile(paths.jarPath()));
        assertTrue(Files.isRegularFile(paths.stateFile()));
        assertFalse(read(paths.stateFile()).contains("cursor"));
        assertTrue(read(paths.stateFile()).contains("codex"));

        SetupService.UninstallPlan rest = service.planUninstall(MavenClient.all());
        assertEquals(ClientConfig.Kind.ABSENT, rest.clients.get(0).kind);
        assertTrue(rest.deleteJar);
        service.applyUninstall(rest);
        assertFalse(Files.exists(codex));
        assertFalse(Files.exists(paths.jarPath()));
        assertFalse(Files.exists(paths.stateFile()));
        assertFalse(Files.exists(paths.installDir()));
    }

    @Test
    @SuppressWarnings("unchecked")
    void uninstallKeepsCreatedConfigWhenUserAddedSettings(@TempDir Path temp) throws Exception {
        SetupPaths paths = paths(temp);
        Files.createDirectories(paths.userHome());
        ClientEntry entry = entry(paths, null);
        SetupService service = new SetupService(paths);
        service.applySetup(service.planSetup(Collections.singletonList(MavenClient.CURSOR), entry));
        Path cursor = paths.configPath(MavenClient.CURSOR);
        Map<String, Object> root = (Map<String, Object>) Json.parse(read(cursor));
        Map<String, Object> servers = (Map<String, Object>) root.get("mcpServers");
        Map<String, Object> other = new LinkedHashMap<String, Object>();
        other.put("command", "other");
        servers.put("other", other);
        write(cursor, Json.writePretty(root) + "\n");

        SetupService.UninstallPlan plan = service.planUninstall(
                Collections.singletonList(MavenClient.CURSOR));
        assertEquals(ClientConfig.Kind.REMOVE, plan.clients.get(0).kind);
        service.applyUninstall(plan);
        assertTrue(Files.isRegularFile(cursor), "file with user settings is kept");
        Map<?, ?> after = (Map<?, ?>) Json.parse(read(cursor));
        Map<?, ?> afterServers = (Map<?, ?>) after.get("mcpServers");
        assertTrue(afterServers.containsKey("other"));
        assertFalse(afterServers.containsKey("swingpilot"));
        assertFalse(Files.exists(paths.jarPath()));
        assertFalse(Files.exists(paths.stateFile()));
    }

    @Test
    void invalidConfigurationsAndStateAreRejectedWithoutChanges(@TempDir Path temp) throws Exception {
        SetupPaths paths = paths(temp);
        ClientEntry entry = entry(paths, null);
        Path cursor = paths.configPath(MavenClient.CURSOR);
        write(cursor, "{not json");
        SetupService service = new SetupService(paths);
        IllegalArgumentException setupError = assertThrows(IllegalArgumentException.class,
                () -> service.planSetup(Collections.singletonList(MavenClient.CURSOR), entry));
        assertTrue(setupError.getMessage().contains("cursor") || setupError.getMessage().contains("JSON"),
                setupError.getMessage());
        assertEquals("{not json", read(cursor));
        assertFalse(Files.exists(paths.jarPath()));
        assertThrows(IllegalArgumentException.class,
                () -> service.planUninstall(Collections.singletonList(MavenClient.CURSOR)));
        assertEquals("{not json", read(cursor));

        write(cursor, "[1, 2]");
        assertThrows(IllegalArgumentException.class,
                () -> service.planSetup(Collections.singletonList(MavenClient.CURSOR), entry));

        Files.createDirectories(paths.installDir());
        write(paths.stateFile(), "{broken");
        assertThrows(IOException.class,
                () -> service.planSetup(Collections.singletonList(MavenClient.CURSOR), entry));
    }

    @Test
    void unselectedMalformedConfigKeepsTheJar(@TempDir Path temp) throws Exception {
        SetupPaths paths = paths(temp);
        Files.createDirectories(paths.userHome());
        ClientEntry entry = entry(paths, null);
        SetupService service = new SetupService(paths);
        service.applySetup(service.planSetup(Collections.singletonList(MavenClient.CODEX), entry));
        write(paths.configPath(MavenClient.CURSOR), "{broken json");

        SetupService.UninstallPlan plan = service.planUninstall(
                Collections.singletonList(MavenClient.CODEX));
        assertFalse(plan.deleteJar, "unreadable unselected config keeps the jar conservatively");
        service.applyUninstall(plan);
        assertTrue(Files.isRegularFile(paths.jarPath()));
        assertFalse(Files.exists(paths.configPath(MavenClient.CODEX)));
    }

    @Test
    void overflowAndEscapingInTomlRoundTrip(@TempDir Path temp) throws Exception {
        SetupPaths paths = paths(temp);
        Path codex = paths.configPath(MavenClient.CODEX);
        write(codex, "title = \"\"\"\r\n[mcp_servers.swingpilot]\r\n\"\"\"\r\n\r\n[other]\r\nvalue = 'x'\r\n");
        ClientEntry entry = new ClientEntry("C:\\Program Files\\jdk\\bin\\java.exe",
                temp.resolve("home/.swingpilot/swingpilot.jar"), URL, null);
        SetupService service = new SetupService(paths);
        SetupService.SetupPlan plan = service.planSetup(Collections.singletonList(MavenClient.CODEX), entry);
        service.applySetup(plan);
        String after = read(codex);
        assertTrue(after.contains("\r\n"), "existing CRLF line endings are kept");
        assertTrue(after.contains("title = \"\"\"\r\n[mcp_servers.swingpilot]\r\n\"\"\""), after);
        assertTrue(after.contains("[other]\r\nvalue = 'x'"), after);
        assertTrue(after.contains(
                "command = \"C:\\\\Program Files\\\\jdk\\\\bin\\\\java.exe\""), after);
        assertTrue(after.contains("[mcp_servers.swingpilot.env]"), after);

        SetupService.UninstallPlan uninstall = service.planUninstall(
                Collections.singletonList(MavenClient.CODEX));
        service.applyUninstall(uninstall);
        String removed = read(codex);
        assertTrue(removed.contains("title = \"\"\"\r\n[mcp_servers.swingpilot]\r\n\"\"\""), removed);
        assertTrue(removed.contains("[other]\r\nvalue = 'x'"), removed);
        assertFalse(removed.contains("[mcp_servers.swingpilot]\r\ncommand"), removed);
        assertEquals(1, count(removed, "[mcp_servers.swingpilot]"));
    }

    private static int count(String text, String needle) {
        int count = 0;
        int index = 0;
        while ((index = text.indexOf(needle, index)) >= 0) {
            count++;
            index += needle.length();
        }
        return count;
    }

    @Test
    void emptyAndMissingFilesAreHandled() throws Exception {
        Path temp = Files.createTempDirectory("swingpilot-setup-empty");
        SetupPaths paths = paths(temp);
        SetupService service = new SetupService(paths);
        ClientEntry entry = entry(paths, null);
        SetupService.SetupPlan plan = service.planSetup(Collections.singletonList(MavenClient.CODEX), entry);
        assertEquals(ClientConfig.Kind.CREATE, plan.clients.get(0).kind);
        SetupService.UninstallPlan missing = service.planUninstall(
                Collections.singletonList(MavenClient.CURSOR));
        assertEquals(ClientConfig.Kind.ABSENT, missing.clients.get(0).kind);
        assertFalse(missing.hasChanges());

        write(paths.configPath(MavenClient.CODEX), "");
        SetupService.SetupPlan empty = service.planSetup(
                Collections.singletonList(MavenClient.CODEX), entry);
        assertEquals(ClientConfig.Kind.UPDATE, empty.clients.get(0).kind);
        assertFalse(Files.exists(paths.configPath(MavenClient.OPENCODE)));
        assertTrue(ClientConfig.hasEntry(MavenClient.CODEX, paths.configPath(MavenClient.CURSOR))
                == false);
    }
}
