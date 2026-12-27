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

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What an agent sees of the tools: schemas and instructions. */
class ToolSchemaTest {

    @AfterEach
    void restoreDefaults() {
        ToolCatalog.configure(ToolCatalog.Profile.STANDARD, true);
    }

    private static Map<?, ?> schema(ToolCatalog.Entry e) {
        return (Map<?, ?>) e.definition.get("inputSchema");
    }

    private static Map<?, ?> properties(String tool) {
        return (Map<?, ?>) schema(ToolCatalog.entry(tool)).get("properties");
    }

    @Test
    void requiredPropertiesExistAndEveryPropertyIsDescribed() {
        for (ToolCatalog.Entry e : ToolCatalog.entries()) {
            Map<?, ?> properties = properties(e.name);
            for (Map.Entry<?, ?> property : properties.entrySet()) {
                Map<?, ?> spec = (Map<?, ?>) property.getValue();
                assertNotNull(spec.get("type"), e.name + "." + property.getKey() + " has no type");
                assertFalse(String.valueOf(spec.get("description")).isBlank(), e.name + "." + property.getKey());
            }
            if (schema(e).get("required") != null) {
                for (Object name : (List<?>) schema(e).get("required")) {
                    assertTrue(properties.containsKey(name), e.name + " requires unknown property " + name);
                }
            }
        }
    }

    @Test
    void propsRejectsIncompleteTriples() {
        assertTrue(ToolSchemas.props("a", "string", "A").containsKey("a"));
        assertEquals(0, ToolSchemas.props().size());
        assertThrows(IllegalArgumentException.class, () -> ToolSchemas.props("a", "string", "A", "b", "string"));
    }

    @Test
    void actionsOnAComponentListTheirOptionalChecks() {
        for (ToolCatalog.Entry e : ToolCatalog.entries()) {
            if (e.kind == ToolCatalog.Kind.WRITE && properties(e.name).containsKey("selector")) {
                assertTrue(properties(e.name).containsKey("settleMs"), e.name + " accepts settleMs");
            }
        }
        for (String tool : List.of("swing_tree", "swing_tab", "swing_selection", "swing_focus", "swing_hover", "swing_table")) {
            assertTrue(properties(tool).containsKey("requireVisible"), tool);
            assertTrue(properties(tool).containsKey("requireEnabled"), tool);
        }
        assertTrue(properties("swing_replay").containsKey("dryRun"));
        assertTrue(properties("swing_replay").containsKey("listSteps"));
    }

    @Test
    void instructionsNameEveryToolTheProfileHides() {
        ToolCatalog.configure(ToolCatalog.Profile.CORE, true);
        String core = note(SwingPilotMcpServer.instructions());
        assertTrue(core.contains("SWINGPILOT_TOOLS=standard"), core);
        ToolCatalog.configure(ToolCatalog.Profile.STANDARD, true);
        String standard = note(SwingPilotMcpServer.instructions());
        assertFalse(standard.contains("SWINGPILOT_TOOLS=standard"), standard);
        for (ToolCatalog.Entry e : ToolCatalog.entries()) {
            boolean hiddenByStandard = e.profile == ToolCatalog.Profile.ALL;
            assertEquals(hiddenByStandard || e.profile == ToolCatalog.Profile.STANDARD, names(core, e.name), e.name);
            assertEquals(hiddenByStandard, names(standard, e.name), e.name);
        }
    }

    /** The part about the profile, without the sentence about swing_exec. */
    private static String note(String instructions) {
        return instructions.substring(instructions.indexOf("This session offers"), instructions.lastIndexOf(" swing_exec "));
    }

    private static boolean names(String text, String tool) {
        return Pattern.compile("\\b" + tool + "\\b").matcher(text).find();
    }

    @Test
    void instructionsNameOnlyExistingToolsInEveryProfile() {
        for (ToolCatalog.Profile profile : ToolCatalog.Profile.values()) {
            ToolCatalog.configure(profile, true);
            Matcher m = Pattern.compile("swing_[a-z_]+").matcher(SwingPilotMcpServer.instructions());
            while (m.find()) {
                assertNotNull(ToolCatalog.entry(m.group()), profile + " names unknown tool " + m.group());
            }
        }
    }
}
