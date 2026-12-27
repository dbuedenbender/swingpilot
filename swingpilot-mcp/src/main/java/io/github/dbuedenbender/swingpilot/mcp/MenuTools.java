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

import java.util.LinkedHashMap;
import java.util.Map;

/** Menu and context-menu wrappers. */
final class MenuTools {

    private static final long POPUP_WAIT_MS = 2000;

    private MenuTools() {
    }

    static Map<String, Object> clickMenu(Map<String, Object> a, String base) throws Exception {
        Map<String, Object> args = new LinkedHashMap<>(a);
        if (a.get("path") == null) {
            String menu = Results.str(a.get("menu"));
            if (menu == null || menu.isBlank()) {
                throw new RpcError(-32602, "menu or path is required");
            }
            String path = menu;
            String item = Results.str(a.get("item"));
            if (item != null && !item.isBlank()) {
                path += " > " + item;
            }
            args.put("path", path);
            args.remove("menu");
            args.remove("item");
        }
        return ToolHandlers.exec("menu", args, base);
    }

    /**
     * Opens the context menu and, when {@code item} is given, fires that entry; without a selector in the
     * open menu. The endpoint waits for a menu that
     * opens late and lists its items; older endpoints look only once, so without items the entry is tried until 2 s
     * after the start. When opening ran into a dialog, that answer comes back and no entry is fired.
     */
    static Map<String, Object> contextMenu(Map<String, Object> a, String base) throws Exception {
        if (isBlank(a.get("selector"))) {
            if (isBlank(a.get("item"))) {
                throw new RpcError(-32602, "selector or item is required");
            }
            return ToolHandlers.exec("contextMenuItem", a, base);
        }
        Map<String, Object> open = new LinkedHashMap<>(a);
        open.remove("item");
        long end = System.currentTimeMillis() + POPUP_WAIT_MS;
        Map<String, Object> first = ToolHandlers.exec("contextMenu", open, base);
        if (Boolean.TRUE.equals(first.get("isError")) || a.get("item") == null) {
            return first;
        }
        Object answer = Json.parse(Results.textOf(first));
        Map<?, ?> opened = answer instanceof Map ? (Map<?, ?>) answer : Map.of();
        if ("pending".equals(opened.get("status")) || opened.get("dialogs") != null) {
            return first;
        }
        Map<String, Object> args = new LinkedHashMap<>(a);
        args.remove("selector");
        args.remove("within");
        args.remove("nth");
        while (true) {
            try {
                return ToolHandlers.exec("contextMenuItem", args, base);
            } catch (HttpFailure e) {
                if (opened.get("items") != null || !"MENU_NOT_FOUND".equals(e.code)
                        || System.currentTimeMillis() >= end) {
                    throw e;
                }
                Thread.sleep(50);
            }
        }
    }

    private static boolean isBlank(Object value) {
        return value == null || String.valueOf(value).isBlank();
    }
}
