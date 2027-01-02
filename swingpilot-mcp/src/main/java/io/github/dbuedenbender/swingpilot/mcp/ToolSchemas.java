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

import java.util.LinkedHashMap;
import java.util.Map;

/** JSON-schema fragments shared by the tool definitions in {@link ToolCatalog}. */
final class ToolSchemas {

    private ToolSchemas() {
    }

    /** Props shared by every selector-based tool. */
    static Map<String, Object> selectorProps(String selectorDescription) {
        Map<String, Object> m = new LinkedHashMap<>();
        // one line per tool; SwingPilotMcpServer.instructions() explains the selectors in detail
        m.put("selector", prop("string", selectorDescription
                + ": name/type,text=,label=,field=,tooltip=,title=,accessible=,ref=/uid=. No CSS."));
        m.put("within", prop("string", "Inside this selector"));
        m.put("nth", prop("string", "0-based or last"));
        return m;
    }

    /** Selector props plus how long an action waits for a ready target and for late dialogs. */
    static Map<String, Object> actionProps(String selectorDescription) {
        Map<String, Object> m = selectorProps(selectorDescription);
        m.put("waitMs", waitProp());
        m.put("settleMs", settleProp());
        m.put("view", viewProp());
        m.put("dialog", dialogProp());
        return m;
    }

    /** dialog of action tools: answer the modal dialog the action opens in the same call. */
    static Map<String, Object> dialogProp() {
        return prop("string", "Dialog answer: role or text");
    }

    /** view of action tools: what the answer says about the screen after the action. */
    static Map<String, Object> viewProp() {
        return prop("string", "changes/full/none");
    }

    /** waitMs of actions: wait for the target to exist, be visible and enabled and unblocked. */
    static Map<String, Object> waitProp() {
        return prop("integer", "Wait ms (2000)");
    }

    /** settleMs of write actions: wait for dialogs that the application opens later through invokeLater. */
    static Map<String, Object> settleProp() {
        return prop("integer", "Late dialog wait ms (10000)");
    }

    /** A property that accepts either of two JSON types. */
    static Map<String, Object> prop2(String type1, String type2, String description) {
        return Map.of("type", java.util.List.of(type1, type2), "description", description);
    }

    /** commit of swing_set_text and swing_type. */
    static Map<String, Object> commitProp() {
        return prop2("boolean", "string", "Give value to app: true/enter sends ENTER, tab sends TAB and moves focus, "
                + "focus tells focus listeners, false (default) does nothing");
    }

    /**
     * The state checks shared by swing_assert and swing_wait_for; {@link NodeAssert} implements them. Those whose
     * name says it all have no description.
     */
    static void stateProps(Map<String, Object> m) {
        m.put("text", prop("string", "Expected text"));
        m.put("value", prop("string", "Expected value (combo box, spinner, slider, progress bar)"));
        m.put("exists", prop("boolean", "Default true; false expects no match"));
        m.put("count", prop("integer", "Number of matches"));
        m.put("visible", Map.of("type", "boolean"));
        m.put("enabled", Map.of("type", "boolean"));
        m.put("checked", prop("boolean", "State of a check box, radio or toggle button"));
        m.put("selected", prop("boolean", "Same as checked"));
        m.put("selectedIndex", prop("integer", "Selected index (list, table, tree, combo box, tab)"));
        m.put("selectedIndices", prop("string", "Selected indices, e.g. 0,2"));
        m.put("rowCount", prop("integer", "Rows of a table, list or tree"));
        m.put("focused", Map.of("type", "boolean"));
        m.put("progress", prop("number", "Progress bar fraction 0..1"));
        m.put("tooltip", Map.of("type", "string"));
        m.put("accessibleName", Map.of("type", "string"));
    }

    static Map<String, Object> prop(String type, String description) {
        return Map.of("type", type, "description", description);
    }

    /** Adds props(name, type, description, ...) to an existing map. */
    static Map<String, Object> with(Map<String, Object> m, String... spec) {
        m.putAll(props(spec));
        return m;
    }

    /** props(name, type, description, name, type, description, ...) */
    static Map<String, Object> props(String... spec) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i + 2 < spec.length; i += 3) {
            m.put(spec[i], Map.of("type", spec[i + 1], "description", spec[i + 2]));
        }
        return m;
    }
}
