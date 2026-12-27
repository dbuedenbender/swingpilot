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
        m.put("selector", prop("string", selectorDescription + ". Selectors: a component name (saveButton or "
                + "name=saveButton), a type (JButton, matches subclasses), text=<exact text>, text*=<part>, "
                + "tooltip=<tooltip> (icon-only buttons), title=<caption of a titled-border group, e.g. as within>, "
                + "label=<text of the JLabel pointing at it>, "
                + "accessible=<accessible name or role>, ref=<path from swing_find or swing_get_view>, "
                + "uid=<stable id from swing_get_node/view/find>. No CSS."));
        m.put("within", prop("string", "Only search inside the first match of this selector"));
        m.put("nth", prop("string", "0-based match index or 'last' (default: first match)"));
        return m;
    }

    /** Selector props plus the checks an action can make before it runs. */
    static Map<String, Object> actionProps(String selectorDescription) {
        Map<String, Object> m = selectorProps(selectorDescription);
        m.put("requireVisible", prop("boolean", "Fail when the component is not on screen"));
        m.put("requireEnabled", prop("boolean", "Fail when the component is disabled"));
        m.put("settleMs", settleProp());
        return m;
    }

    /** settleMs of write actions: wait for dialogs that the application opens later through invokeLater. */
    static Map<String, Object> settleProp() {
        return prop("integer", "Wait this long (ms, max 10000) after the action and report modal dialogs that opened "
                + "late (invokeLater) as 'dialogs'; default 0");
    }

    /** A property that accepts either of two JSON types. */
    static Map<String, Object> prop2(String type1, String type2, String description) {
        return Map.of("type", java.util.List.of(type1, type2), "description", description);
    }

    /** commit of swing_set_text and swing_type. */
    static Map<String, Object> commitProp() {
        return prop2("boolean", "string", "How to hand the text to the app: true/enter sends ENTER; tab sends TAB and "
                + "moves the focus on (needs a focused window); focus tells the field's focus listeners it lost the "
                + "focus (also in the background); false (default) does nothing");
    }

    /** The state checks shared by swing_assert and swing_wait_for; {@link NodeAssert} implements them. */
    static void stateProps(Map<String, Object> m) {
        m.put("text", prop("string", "Expected text"));
        m.put("value", prop("string", "Expected value (combo box, spinner, slider, progress bar)"));
        m.put("exists", prop("boolean", "Default true; false expects no match"));
        m.put("count", prop("integer", "Expected number of matching components"));
        m.put("visible", prop("boolean", "Expected to be on screen"));
        m.put("enabled", prop("boolean", "Expected enabled state"));
        m.put("checked", prop("boolean", "Expected selected state of a check box, radio or toggle button"));
        m.put("selected", prop("boolean", "Same as checked"));
        m.put("selectedIndex", prop("integer", "Expected selected index (list, table row, tree row, combo box, tab)"));
        m.put("selectedIndices", prop("string", "Expected selected indices, e.g. 0,2,3"));
        m.put("rowCount", prop("integer", "Expected row count of a table, list or tree"));
        m.put("focused", prop("boolean", "Expected focus"));
        m.put("progress", prop("number", "Expected progress bar fraction 0..1"));
        m.put("tooltip", prop("string", "Expected tooltip text"));
        m.put("accessibleName", prop("string", "Expected accessible name"));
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
        if (spec.length % 3 != 0) {
            throw new IllegalArgumentException("props needs name, type and description for every property");
        }
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < spec.length; i += 3) {
            m.put(spec[i], Map.of("type", spec[i + 1], "description", spec[i + 2]));
        }
        return m;
    }
}
