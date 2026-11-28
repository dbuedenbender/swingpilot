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

import java.util.Map;

/** Dispatchers for table and selection actions. */
final class TableTools {

    private TableTools() {
    }

    static Map<String, Object> selection(Map<String, Object> a, String base) throws Exception {
        String action = Results.str(a.get("action"));
        if (action == null) {
            throw new RpcError(-32602, "action is required");
        }
        switch (action) {
            case "rows": return ToolHandlers.exec("selectRows", a, base);
            case "clear": return ToolHandlers.exec("clearSelection", a, base);
            default: throw new RpcError(-32602, "Unknown selection action: " + action);
        }
    }

    static Map<String, Object> table(Map<String, Object> a, String base) throws Exception {
        String action = Results.str(a.get("action"));
        if (action == null) {
            throw new RpcError(-32602, "action is required");
        }
        switch (action) {
            case "cell": return ToolHandlers.exec("tableCell", a, base);
            case "rows": return ToolHandlers.exec("tableRows", a, base);
            case "edit": return ToolHandlers.exec("tableEdit", a, base);
            case "sort": return ToolHandlers.exec("tableSort", a, base);
            case "select": return ToolHandlers.exec("tableSelect", a, base);
            case "scroll": return ToolHandlers.exec("tableScroll", a, base);
            default: throw new RpcError(-32602, "Unknown table action: " + action);
        }
    }
}
