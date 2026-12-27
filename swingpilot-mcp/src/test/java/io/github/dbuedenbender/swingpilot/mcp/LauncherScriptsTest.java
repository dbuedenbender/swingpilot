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

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The launchers, the Claude Code plugin and the docs pin the same version and SHA-256; pin-release must update all of them. */
class LauncherScriptsTest {

    private static String value(String script, String regex) throws Exception {
        return value(Path.of("..", "scripts", script), regex);
    }

    private static String value(Path file, String regex) throws Exception {
        String text = Files.readString(file, StandardCharsets.UTF_8);
        Matcher m = Pattern.compile(regex, Pattern.MULTILINE).matcher(text);
        assertTrue(m.find(), file + " has no match for " + regex);
        return m.group(1);
    }

    @Test
    void launchersPinTheSameVersionAndChecksum() throws Exception {
        String version = value("swingpilot-mcp.sh", "^DEFAULT_VERSION=\"([^\"]+)\"");
        String sha256 = value("swingpilot-mcp.sh", "^DEFAULT_SHA256=\"([0-9a-f]{64})\"");
        assertEquals(version, value("swingpilot-mcp.cmd", "^set \"DEFAULT_VERSION=([^\"]+)\""));
        assertEquals(sha256, value("swingpilot-mcp.cmd", "^set \"DEFAULT_SHA256=([0-9a-f]{64})\""));
        assertEquals(version, value("swingpilot-jar.ps1", "^\\$SwingPilotDefaultVersion = \"([^\"]+)\""));
        assertEquals(sha256, value("swingpilot-jar.ps1", "^\\$SwingPilotDefaultSha256 = \"([0-9a-f]{64})\""));
    }

    @Test
    void pluginPinsTheSameVersionAndChecksum() throws Exception {
        String version = value("swingpilot-mcp.sh", "^DEFAULT_VERSION=\"([^\"]+)\"");
        Path plugin = Path.of("..", "plugins", "swingpilot");
        Path launcher = plugin.resolve("server").resolve("index.js");
        assertEquals(version, value(launcher, "^const VERSION = \"([^\"]+)\""));
        assertEquals(value("swingpilot-mcp.sh", "^DEFAULT_SHA256=\"([0-9a-f]{64})\""),
                value(launcher, "^const SHA256 = \"([0-9a-f]{64})\""));
        // the same patterns as in pin-release
        assertEquals(version, value(plugin.resolve(".claude-plugin").resolve("plugin.json"), "^  \"version\": \"([^\"]*)\""));
        assertEquals(version, value(Path.of("..", ".claude-plugin", "marketplace.json"), "^      \"version\": \"([^\"]*)\""));
    }

    @Test
    void docsNameThePinnedVersionAndChecksum() throws Exception {
        String version = value("swingpilot-mcp.sh", "^DEFAULT_VERSION=\"([^\"]+)\"");
        for (String doc : List.of("README.md", "SKILL.md", "llms.txt", "docs/configuration.md", "docs/tools.md",
                "docs/use-with-claude.md", "docs/use-with-other-clients.md")) {
            assertEquals(version, value(Path.of("..", doc), "download version (\\d[\\d.]*\\d)"), doc);
            for (String script : List.of("pin-release.sh", "pin-release.ps1", "build-release.sh", "build-release.ps1")) {
                String text = Files.readString(Path.of("..", "scripts", script), StandardCharsets.UTF_8);
                assertTrue(text.replace('\\', '/').contains(doc), script + " does not update " + doc);
            }
        }
        Path clients = Path.of("..", "docs", "use-with-other-clients.md");
        assertEquals(version, value(clients, "releases/download/v([\\d.]+)/"));
        assertEquals(version, value(clients, "swingpilot-([\\d.]+)\\.jar"));
        assertEquals(value("swingpilot-mcp.sh", "^DEFAULT_SHA256=\"([0-9a-f]{64})\""),
                value(clients, "SHA-256 of this file is `([0-9a-f]{64})`"));
    }

    @Test
    void readmesNameNoPinnedVersion() throws Exception {
        for (Path readme : new Path[] {Path.of("..", "scripts", "README.md"), Path.of("..", "plugins", "swingpilot", "README.md")}) {
            Matcher m = Pattern.compile("swingpilot-\\d+\\.\\d+\\.\\d+\\.jar|[0-9a-f]{64}")
                    .matcher(Files.readString(readme, StandardCharsets.UTF_8));
            assertFalse(m.find(), readme + " names a version or checksum that pin-release does not update");
        }
    }
}
