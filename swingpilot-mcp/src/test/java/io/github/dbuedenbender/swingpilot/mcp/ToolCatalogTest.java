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
import io.github.dbuedenbender.swingpilot.mcp.ToolCatalog.Entry;
import io.github.dbuedenbender.swingpilot.mcp.ToolCatalog.Kind;
import io.github.dbuedenbender.swingpilot.mcp.ToolCatalog.Profile;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ToolCatalogTest {

    @AfterEach
    void restoreDefaults() {
        ToolCatalog.configure(Profile.STANDARD, true);
    }

    private static Set<String> listedNames() {
        Set<String> names = new HashSet<>();
        for (Object o : ToolCatalog.list()) {
            names.add(String.valueOf(((Map<?, ?>) o).get("name")));
        }
        return names;
    }

    @Test
    void everyToolHasADefinitionWithSchemaAndAnnotations() {
        for (Entry e : ToolCatalog.entries()) {
            Map<String, Object> d = e.definition;
            assertEquals(e.name, d.get("name"));
            assertTrue(e.name.startsWith("swing_"), e.name);
            assertTrue(String.valueOf(d.get("description")).length() > 10, e.name);
            Map<?, ?> schema = (Map<?, ?>) d.get("inputSchema");
            assertEquals("object", schema.get("type"));
            assertTrue(((Map<?, ?>) schema.get("properties")).containsKey("port"), e.name);
            Map<?, ?> annotations = (Map<?, ?>) d.get("annotations");
            assertEquals(e.kind == Kind.READ, annotations.get("readOnlyHint"), e.name);
            assertEquals(false, annotations.get("openWorldHint"));
        }
        assertEquals(48, ToolCatalog.entries().size(), "tool count changed; update README and the profiles");
    }

    @Test
    void annotationsMatchWhatTheToolsDo() {
        Map<?, ?> health = annotations("swing_health");
        assertEquals(true, health.get("readOnlyHint"));
        assertEquals(false, health.get("destructiveHint"));
        Map<?, ?> replay = annotations("swing_replay");
        assertEquals(false, replay.get("readOnlyHint"));
        assertEquals(true, replay.get("destructiveHint"));
        assertEquals(false, annotations("swing_record_start").get("destructiveHint"));
    }

    private static Map<?, ?> annotations(String tool) {
        for (Entry e : ToolCatalog.entries()) {
            if (e.name.equals(tool)) {
                return (Map<?, ?>) e.definition.get("annotations");
            }
        }
        throw new AssertionError(tool);
    }

    @Test
    void profilesAreNestedAndCoreStaysSmall() {
        ToolCatalog.configure(Profile.CORE, true);
        Set<String> core = listedNames();
        ToolCatalog.configure(Profile.STANDARD, true);
        Set<String> standard = listedNames();
        ToolCatalog.configure(Profile.ALL, true);
        Set<String> all = listedNames();
        assertTrue(standard.containsAll(core));
        assertTrue(all.containsAll(standard));
        assertTrue(core.size() <= 20, "core has " + core.size() + " tools");
        assertTrue(core.contains("swing_health") && core.contains("swing_list_windows") && core.contains("swing_batch"));
        assertTrue(core.contains("swing_click") && core.contains("swing_set_text") && core.contains("swing_get_view"));
        assertTrue(core.contains("swing_exec"), "swing_exec keeps every operation reachable");
        assertFalse(core.contains("swing_replay"));
        assertFalse(standard.contains("swing_robot_click"), "robot tools stay opt-in with SWINGPILOT_TOOLS=all");
        assertEquals(ToolCatalog.entries().size(), all.size());
    }

    @Test
    void scrollingPopupAndTextToolsAreStandardTheRareOnesOptIn() {
        ToolCatalog.configure(Profile.CORE, true);
        Set<String> core = listedNames();
        ToolCatalog.configure(Profile.STANDARD, true);
        Set<String> standard = listedNames();
        for (String tool : new String[]{"swing_scroll", "swing_scroll_to", "swing_popup", "swing_text"}) {
            assertTrue(standard.contains(tool), tool);
            assertFalse(core.contains(tool), tool);
        }
        for (String tool : new String[]{"swing_wheel", "swing_drag", "swing_step"}) {
            assertFalse(standard.contains(tool), tool);
        }
        for (String tool : new String[]{"swing_scroll", "swing_scroll_to", "swing_popup", "swing_text", "swing_wheel",
                "swing_drag", "swing_step"}) {
            assertTrue(ToolCatalog.isRecorded(tool), tool);
            assertEquals(Kind.WRITE, ToolCatalog.entry(tool).kind, tool);
            Map<?, ?> props = (Map<?, ?>) ((Map<?, ?>) definition(tool).get("inputSchema")).get("properties");
            assertTrue(props.containsKey("settleMs") && props.containsKey("requireVisible"), tool);
        }
    }

    @Test
    void swingExecIsOptIn() throws Exception {
        ToolCatalog.configure(Profile.CORE, true, false);
        Set<String> core = listedNames();
        assertFalse(core.contains("swing_exec"), "raw endpoint operations are hidden by default");
        Map<String, Object> blocked = ToolCatalog.callTool("swing_exec", Map.of("op", "idle"));
        assertTrue(Boolean.TRUE.equals(blocked.get("isError")));
        assertTrue(Results.textOf(blocked).contains("SWINGPILOT_EXEC=true"), Results.textOf(blocked));

        ToolCatalog.configure(Profile.CORE, true, true);
        assertTrue(listedNames().contains("swing_exec"));
    }

    @Test
    void parsesProfileNames() {
        assertEquals(Profile.STANDARD, ToolCatalog.parseProfile(null));
        assertEquals(Profile.STANDARD, ToolCatalog.parseProfile("  "));
        assertEquals(Profile.CORE, ToolCatalog.parseProfile(" core "));
        assertEquals(Profile.STANDARD, ToolCatalog.parseProfile("Standard"));
        assertEquals(Profile.ALL, ToolCatalog.parseProfile("all"));
        assertEquals(Profile.STANDARD, ToolCatalog.parseProfile("everything"));
    }

    @Test
    void theDefaultProfileCoversEverydayWork() {
        ToolCatalog.configure(ToolCatalog.parseProfile(null), true);
        Set<String> names = listedNames();
        assertTrue(names.containsAll(Set.of("swing_health", "swing_list_windows", "swing_wait_for_window", "swing_batch",
                "swing_record_start", "swing_record_stop", "swing_replay", "swing_retry", "swing_get_view",
                "swing_get_tree", "swing_get_node", "swing_find", "swing_screenshot", "swing_screenshot_diff",
                "swing_assert", "swing_wait_for")),
                "default profile is missing everyday tools: " + names);
    }

    @Test
    void hiddenToolsAreRejectedWithAHint() throws Exception {
        ToolCatalog.configure(Profile.CORE, true);
        Map<String, Object> r = ToolCatalog.callTool("swing_replay", Map.of("file", "x.json"));
        assertEquals(true, r.get("isError"));
        assertTrue(Results.textOf(r).contains("SWINGPILOT_TOOLS=core"), Results.textOf(r));
    }

    @Test
    void unknownToolsAreJsonRpcErrors() {
        assertThrows(RpcError.class, () -> ToolCatalog.callTool("swing_nope", Map.of()));
        assertThrows(RpcError.class, () -> ToolCatalog.callTool(null, Map.of()));
        assertThrows(RpcError.class, () -> ToolCatalog.invoke("swing_nope", Map.of(), "http://127.0.0.1:1"));
    }

    @Test
    void anUnreachableAppIsAToolError() throws Exception {
        Map<String, Object> r = ToolCatalog.callTool("swing_list_windows", Map.of("port", 1));
        assertEquals(true, r.get("isError"));
        assertTrue(Results.textOf(r).contains("Cannot reach the app at http://127.0.0.1:1"), Results.textOf(r));
        assertTrue(Results.textOf(r).contains("-javaagent:swingpilot-agent.jar"), Results.textOf(r));
    }

    @Test
    void dangerousSubActionsAreBlocked() {
        ToolCatalog.configure(Profile.ALL, false);
        assertNotNull(ToolPolicy.blockedByPolicy("swing_window", Map.of("action", "close")));
        assertNotNull(ToolPolicy.blockedByPolicy("swing_exec", Map.of("op", "window", "args", Map.of("action", "close"))));
        assertNotNull(ToolPolicy.blockedByPolicy("swing_tab", Map.of("action", "close")));
        assertNotNull(ToolPolicy.blockedByPolicy("swing_exec", Map.of("op", "tab", "args", Map.of("action", "close"))));
        assertNull(ToolPolicy.blockedByPolicy("swing_tab", Map.of("action", "select")));
        assertNull(ToolPolicy.blockedByPolicy("swing_window", Map.of("action", "resize")));
        assertNotNull(ToolPolicy.dangerousBlocked("swing_window", Map.of("action", "close")), "replay must not bypass it");
        assertNull(ToolPolicy.dangerousBlocked("swing_health", Map.of()));
        ToolCatalog.configure(Profile.ALL, true);
        assertNull(ToolPolicy.blockedByPolicy("swing_window", Map.of("action", "close")));
    }

    @Test
    void filesStayBelowTheWorkingDirectoryWhenDangerousIsOff(@TempDir Path outside) {
        ToolCatalog.configure(Profile.ALL, false);
        assertThrows(ToolError.class, () -> ToolPolicy.writablePath(outside.resolve("plan.json").toString()));
        assertThrows(ToolError.class, () -> ToolPolicy.readablePath(outside.resolve("plan.json").toString()));
        assertTrue(ToolPolicy.writablePath("target/plan.json").isAbsolute(), "resolved below the working directory");
        ToolCatalog.configure(Profile.ALL, true);
        assertEquals(outside.resolve("plan.json"), ToolPolicy.writablePath(outside.resolve("plan.json").toString()));
    }

    @Test
    void recordingCoversMutatingToolsOnly() {
        assertFalse(ToolCatalog.isRecorded("swing_health"));
        assertFalse(ToolCatalog.isRecorded("swing_batch"), "batch steps are recorded one by one");
        assertFalse(ToolCatalog.isRecorded("swing_replay"));
        assertFalse(ToolCatalog.isRecorded("swing_unknown"));
        assertFalse(ToolCatalog.isRecorded("swing_get_view"));
        assertFalse(ToolCatalog.isRecorded("swing_assert"), "swing_assert records itself only when it passes");
        assertTrue(ToolCatalog.isRecorded("swing_wait_for"));
        for (Entry e : ToolCatalog.entries()) {
            if (e.kind == Kind.READ && e.recorded) {
                assertEquals("swing_wait_for", e.name);
            }
        }
    }

    @Test
    void mutatingToolsAreRecorded() {
        for (String tool : new String[]{"swing_click", "swing_set_text", "swing_type", "swing_select", "swing_set_value",
                "swing_set_checked", "swing_press_key", "swing_click_menu", "swing_context_menu", "swing_table",
                "swing_window", "swing_exec"}) {
            assertTrue(ToolCatalog.isRecorded(tool), tool);
        }
        assertFalse(ToolCatalog.isRecorded("swing_idle"));
    }

    // ---- the MCP server is a client of the endpoint; both sides must agree on these sets

    @Test
    void readOperationsAreParsedFromTheEndpoint() throws Exception {
        Set<String> endpointRead = endpointOperations("READ");
        String json = "{\"read\":" + Json.write(new java.util.ArrayList<Object>(endpointRead)) + ",\"write\":[]}";
        assertEquals(endpointRead, ToolHandlers.parseReadOps(json));
        assertNull(ToolHandlers.parseReadOps("{}"));
        assertNull(ToolHandlers.parseReadOps("not json"));
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Set<String> endpointOperations(String kind) throws Exception {
        Class<?> ops = Class.forName("io.github.dbuedenbender.swingpilot.Operations");
        Class kindType = Class.forName("io.github.dbuedenbender.swingpilot.Operations$Kind");
        java.lang.reflect.Method names = ops.getDeclaredMethod("names", kindType);
        names.setAccessible(true);
        return (Set<String>) names.invoke(null, Enum.valueOf(kindType, kind));
    }

    @Test
    void swingExecNamesEveryEndpointOperation() throws Exception {
        String description = String.valueOf(definition("swing_exec").get("description"));
        for (String kind : new String[]{"READ", "WRITE"}) {
            for (String op : endpointOperations(kind)) {
                assertTrue(description.contains(op), "swing_exec description misses " + op);
            }
        }
    }

    private static Map<?, ?> definition(String tool) {
        for (Entry e : ToolCatalog.entries()) {
            if (e.name.equals(tool)) {
                return e.definition;
            }
        }
        throw new AssertionError(tool);
    }

    @Test
    public void selectorToolsDescribeTheSwingSelectors() {
        for (Entry e : ToolCatalog.entries()) {
            Map<?, ?> props = (Map<?, ?>) ((Map<?, ?>) e.definition.get("inputSchema")).get("properties");
            if (props.containsKey("selector")) {
                String description = String.valueOf(((Map<?, ?>) props.get("selector")).get("description"));
                assertTrue(description.contains("label=") && description.contains("No CSS"), e.name);
                assertTrue(props.containsKey("within") && props.containsKey("nth"), e.name);
            }
        }
    }
}
