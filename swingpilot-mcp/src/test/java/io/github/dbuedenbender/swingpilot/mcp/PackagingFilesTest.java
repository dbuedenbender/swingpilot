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
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The Claude Code plugin and the MCPB bundle name only files, settings and tools that exist. */
class PackagingFilesTest {

    private static final Path ROOT = Path.of("..");
    private static final Path PLUGIN = ROOT.resolve("plugins/swingpilot");
    private static final Path MCPB = ROOT.resolve("mcpb");
    private static final String DEFAULT_URL = "http://127.0.0.1:8766";
    /** ToolCatalog of the tag v0.2.0. */
    private static final Set<String> TOOLS_0_2_0 = Set.of(
            "swing_assert", "swing_batch", "swing_click", "swing_click_menu", "swing_context_menu", "swing_exec",
            "swing_find", "swing_focus", "swing_get_node", "swing_get_tree", "swing_get_view", "swing_health",
            "swing_hotkey", "swing_hover", "swing_idle", "swing_list_windows", "swing_press_key",
            "swing_record_start", "swing_record_stop", "swing_replay", "swing_retry", "swing_robot_click",
            "swing_robot_drag", "swing_screenshot", "swing_screenshot_diff", "swing_select", "swing_selection",
            "swing_set_checked", "swing_set_expanded", "swing_set_text", "swing_set_value", "swing_tab",
            "swing_table", "swing_tree", "swing_type", "swing_wait_for", "swing_wait_for_window", "swing_window");

    /** Files that build-release puts next to docs, plans and scripts in the release package. */
    private static final List<String> PACKAGED = List.of("LICENSE", "NOTICE", "README.md", "CHANGELOG.md", "SECURITY.md",
            "CONTRIBUTING.md", "SUPPORT.md", "CODE_OF_CONDUCT.md", "SKILL.md", "llms.txt");

    private static String read(Path file) throws Exception {
        return Files.readString(file, StandardCharsets.UTF_8);
    }

    private static Map<?, ?> json(Path file) throws Exception {
        return (Map<?, ?>) Json.parse(read(file));
    }

    private static Map<?, ?> child(Map<?, ?> parent, String key) {
        assertTrue(parent.get(key) instanceof Map, "no object '" + key + "'");
        return (Map<?, ?>) parent.get(key);
    }

    /** Every setting reaches the server through a variable the server or launcher reads, and none is left over. */
    private static void checkSettings(Map<?, ?> settings, Map<?, ?> env, Path launcher) throws Exception {
        Set<String> used = new TreeSet<>();
        for (Map.Entry<?, ?> e : env.entrySet()) {
            Matcher m = Pattern.compile("\\$\\{user_config\\.(\\w+)}").matcher(String.valueOf(e.getValue()));
            assertTrue(m.matches(), e.toString());
            used.add(m.group(1));
            String name = String.valueOf(e.getKey());
            assertTrue(Set.of("SWINGPILOT_URL", "SWINGPILOT_TOKEN", "SWINGPILOT_TOOLS").contains(name)
                    || read(launcher).contains("env." + name), name + " is read by nobody");
        }
        assertEquals(new TreeSet<Object>(settings.keySet()), used);
        assertEquals(DEFAULT_URL, child(settings, "swingpilot_url").get("default"));
        assertEquals(true, child(settings, "swingpilot_token").get("sensitive"));
    }

    @Test
    void pluginAndMarketplaceBelongTogether() throws Exception {
        Map<?, ?> plugin = json(PLUGIN.resolve(".claude-plugin/plugin.json"));
        List<?> listed = (List<?>) json(ROOT.resolve(".claude-plugin/marketplace.json")).get("plugins");
        assertEquals(1, listed.size());
        Map<?, ?> entry = (Map<?, ?>) listed.get(0);
        assertEquals(plugin.get("name"), entry.get("name"));
        assertEquals(PLUGIN.normalize(), ROOT.resolve(String.valueOf(entry.get("source"))).normalize());

        Map<?, ?> server = child(child(json(PLUGIN.resolve(".mcp.json")), "mcpServers"), "swingpilot");
        assertEquals(List.of("${CLAUDE_PLUGIN_ROOT}/server/index.js"), server.get("args"));
        checkSettings(child(plugin, "userConfig"), child(server, "env"), PLUGIN.resolve("server/index.js"));
    }

    @Test
    void mcpbManifestMatchesTheBundle() throws Exception {
        Map<?, ?> manifest = json(MCPB.resolve("manifest.json"));
        assertEquals("0.0.0", manifest.get("version"), "build-mcpb replaces this placeholder with the project version");
        Map<?, ?> server = child(manifest, "server");
        assertTrue(Files.isRegularFile(MCPB.resolve(String.valueOf(server.get("entry_point")))));
        checkSettings(child(manifest, "user_config"), child(child(server, "mcp_config"), "env"),
                MCPB.resolve("server/index.js"));
    }

    private static void checkNamedTools(Path file, Set<String> known) throws Exception {
        Matcher m = Pattern.compile("\\bswing_[a-z_]+").matcher(read(file));
        Set<String> unknown = new TreeSet<>();
        int found = 0;
        while (m.find()) {
            found++;
            if (!known.contains(m.group())) {
                unknown.add(m.group());
            }
        }
        assertTrue(found > 0, file + " names no tool");
        assertEquals(Set.of(), unknown, file + " names unknown tools");
    }

    @Test
    void namedToolsExist() throws Exception {
        Set<String> current = ToolCatalog.entries().stream().map(e -> e.name).collect(Collectors.toSet());
        checkNamedTools(MCPB.resolve("manifest.json"), current);
        // the plugin starts the pinned release, which may lack newer tools; the bundle contains the current server
        Object pinned = json(PLUGIN.resolve(".claude-plugin/plugin.json")).get("version");
        checkNamedTools(PLUGIN.resolve("skills/swingpilot/SKILL.md"), "0.2.0".equals(pinned) ? TOOLS_0_2_0 : current);
    }

    @Test
    void everyPluginSettingHasADefault() throws Exception {
        for (Map.Entry<?, ?> e : child(json(PLUGIN.resolve(".claude-plugin/plugin.json")), "userConfig").entrySet()) {
            assertTrue(((Map<?, ?>) e.getValue()).get("default") instanceof String, e.getKey() + " has no default");
        }
    }

    @Test
    void relativeLinksWorkInTheReleasePackage() throws Exception {
        for (String script : List.of("scripts/build-release.sh", "scripts/build-release.ps1")) {
            for (String name : PACKAGED) {
                assertTrue(Pattern.compile("[\" ]" + Pattern.quote(name) + "[\"; ]").matcher(read(ROOT.resolve(script))).find(),
                        script + " does not copy " + name);
            }
        }
        List<Path> files = new ArrayList<>();
        PACKAGED.forEach(name -> files.add(ROOT.resolve(name)));
        for (String dir : List.of("docs", "scripts", "examples/plans")) {
            try (Stream<Path> found = Files.walk(ROOT.resolve(dir))) {
                found.filter(f -> f.toString().endsWith(".md")).forEach(files::add);
            }
        }
        Set<String> broken = new TreeSet<>();
        for (Path file : files) {
            Matcher m = Pattern.compile("]\\(([^)\\s]+)\\)|(?:src|href)=\"([^\"]+)\"").matcher(read(file));
            while (m.find()) {
                String link = m.group(1) != null ? m.group(1) : m.group(2);
                if (link.startsWith("#") || link.matches("[a-z]+:.*")) {
                    continue;
                }
                Path target = file.resolveSibling(link.replaceFirst("#.*", "")).normalize();
                Path inRepo = ROOT.relativize(target);
                // examples/plans becomes plans in the package, so only links within that directory survive
                boolean plans = file.startsWith(ROOT.resolve("examples/plans"));
                boolean packaged = plans ? inRepo.startsWith("examples/plans")
                        : inRepo.startsWith("docs") || inRepo.startsWith("scripts") || PACKAGED.contains(inRepo.toString());
                if (!packaged || !Files.exists(target)) {
                    broken.add(ROOT.relativize(file) + " -> " + link);
                }
            }
        }
        assertEquals(Set.of(), broken, "use a full GitHub URL for files outside the release package");
    }

    @Test
    void descriptionsDoNotPromiseUnpublishedChannels() throws Exception {
        Pattern channels = Pattern.compile("maven central|mcp registry|repo1\\.maven|npm install", Pattern.CASE_INSENSITIVE);
        for (Path file : List.of(MCPB.resolve("manifest.json"), PLUGIN.resolve(".claude-plugin/plugin.json"),
                PLUGIN.resolve("README.md"), PLUGIN.resolve("skills/swingpilot/SKILL.md"),
                ROOT.resolve(".claude-plugin/marketplace.json"))) {
            assertFalse(channels.matcher(read(file)).find(), file + " names a channel SwingPilot does not publish to");
        }
    }
}
