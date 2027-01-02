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

import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SetupPathsTest {

    @Test
    void resolvesDefaultConfigPathsOnEveryPlatform(@TempDir Path temp) {
        Map<String, String> env = new HashMap<String, String>();
        SetupPaths linux = new SetupPaths(temp, null, "Linux", env, true);
        assertEquals(temp.resolve(".claude.json"), linux.configPath(MavenClient.CLAUDE_CODE));
        assertEquals(temp.resolve(".config/Claude/claude_desktop_config.json"),
                linux.configPath(MavenClient.CLAUDE_DESKTOP));
        assertEquals(temp.resolve(".cursor/mcp.json"), linux.configPath(MavenClient.CURSOR));
        assertEquals(temp.resolve(".codex/config.toml"), linux.configPath(MavenClient.CODEX));
        assertEquals(temp.resolve(".config/opencode/opencode.json"),
                linux.configPath(MavenClient.OPENCODE));
        assertEquals(temp.resolve(".cache/swingpilot"), linux.installDir());
        assertEquals(temp.resolve(".cache/swingpilot/swingpilot.jar"), linux.jarPath());
        assertEquals(temp.resolve(".cache/swingpilot/swingpilot-setup.json"), linux.stateFile());

        SetupPaths windows = new SetupPaths(temp, null, "Windows 11", env, true);
        assertEquals(temp.resolve("AppData/Roaming/Claude/claude_desktop_config.json"),
                windows.configPath(MavenClient.CLAUDE_DESKTOP));
        assertEquals(temp.resolve("AppData/Local/SwingPilot"), windows.installDir());

        SetupPaths mac = new SetupPaths(temp, null, "Mac OS X", env, true);
        assertEquals(temp.resolve("Library/Application Support/Claude/claude_desktop_config.json"),
                mac.configPath(MavenClient.CLAUDE_DESKTOP));
    }

    @Test
    void respectsEnvironmentOverridesUnlessIsolatedAndExplicitPaths(@TempDir Path temp) {
        Path custom = temp.resolve("custom");
        Map<String, String> env = new HashMap<String, String>();
        env.put("CLAUDE_CONFIG_DIR", custom.resolve("claude-config").toString());
        env.put("CODEX_HOME", custom.resolve("codex-home").toString());
        env.put("OPENCODE_CONFIG_DIR", custom.resolve("opencode-config").toString());
        env.put("LOCALAPPDATA", custom.resolve("local-app-data").toString());
        env.put("XDG_CACHE_HOME", custom.resolve("cache").toString());

        SetupPaths windows = new SetupPaths(temp, null, "Windows", env, true);
        assertEquals(custom.resolve("claude-config/.claude.json"),
                windows.configPath(MavenClient.CLAUDE_CODE));
        assertEquals(custom.resolve("codex-home/config.toml"), windows.configPath(MavenClient.CODEX));
        assertEquals(custom.resolve("opencode-config/opencode.json"),
                windows.configPath(MavenClient.OPENCODE));
        assertEquals(custom.resolve("local-app-data/SwingPilot"), windows.installDir());

        SetupPaths unix = new SetupPaths(temp, null, "Linux", env, true);
        assertEquals(custom.resolve("cache/swingpilot"), unix.installDir());

        SetupPaths isolated = new SetupPaths(temp, null, "Windows", env, false);
        assertEquals(temp.resolve(".claude.json"), isolated.configPath(MavenClient.CLAUDE_CODE));
        assertEquals(temp.resolve("AppData/Local/SwingPilot"), isolated.installDir());

        Path explicitInstall = custom.resolve("explicit");
        SetupPaths explicit = new SetupPaths(temp, explicitInstall, "Linux", env, false);
        assertEquals(explicitInstall.toAbsolutePath().normalize(), explicit.installDir());
        assertEquals(explicitInstall.toAbsolutePath().normalize().resolve("swingpilot.jar"),
                explicit.jarPath());
    }

    @Test
    void parsesClientListsAndAliases() {
        assertEquals(Arrays.asList(MavenClient.CLAUDE_CODE, MavenClient.CLAUDE_DESKTOP,
                MavenClient.CURSOR, MavenClient.CODEX, MavenClient.OPENCODE),
                MavenClient.parseList(null));
        assertEquals(MavenClient.all(), MavenClient.parseList("  "));
        assertEquals(MavenClient.all(), MavenClient.parseList("all"));
        List<MavenClient> selected = MavenClient.parseList("CURSOR, codex, Cursor");
        assertEquals(Arrays.asList(MavenClient.CURSOR, MavenClient.CODEX), selected);
        assertEquals(MavenClient.CLAUDE_CODE, MavenClient.parse("claude"));
        assertEquals(MavenClient.CLAUDE_CODE, MavenClient.parse("claude_code"));
        assertEquals(MavenClient.CLAUDE_DESKTOP, MavenClient.parse("claude-desktop"));
        assertEquals(MavenClient.CLAUDE_DESKTOP, MavenClient.parse("claudedesktop"));
        assertEquals(MavenClient.OPENCODE, MavenClient.parse("open-code"));
        assertTrue(MavenClient.supportedNames().contains("claude-code"));
        IllegalArgumentException unknown = assertThrows(IllegalArgumentException.class,
                () -> MavenClient.parse("bogus"));
        assertTrue(unknown.getMessage().contains("claude-code"), unknown.getMessage());
        assertTrue(assertThrows(IllegalArgumentException.class, () -> MavenClient.parseList(" , "))
                .getMessage().contains("No clients selected"));
    }
}
