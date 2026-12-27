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
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Client-side batching and retry. */
final class BatchTools {

    private BatchTools() {
    }

    static Map<String, Object> batch(Map<String, Object> a) throws Exception {
        Object raw = a.get("calls");
        if (!(raw instanceof List)) {
            throw new RpcError(-32602, "calls must be an array of {tool, args} objects");
        }
        List<?> calls = (List<?>) raw;
        StringBuilder log = new StringBuilder();
        int failed = 0;
        for (int i = 0; i < calls.size(); i++) {
            Map<String, Object> call = Results.asMap(calls.get(i));
            String tool = Results.str(call.get("tool"));
            Map<String, Object> args = call.get("args") instanceof Map
                    ? new LinkedHashMap<>(Results.asMap(call.get("args")))
                    : new LinkedHashMap<>();
            if (a.get("port") != null && args.get("port") == null) {
                args.put("port", a.get("port"));
            }
            Map<String, Object> result;
            try {
                result = "swing_batch".equals(tool)
                        ? Results.toolError("nested swing_batch is not supported")
                        : ToolCatalog.callTool(tool, args);
            } catch (InterruptedException e) {
                throw e; // the client cancelled the batch
            } catch (Exception e) {
                result = Results.toolError(tool + " failed: " + e);
            }
            boolean ok = !Boolean.TRUE.equals(result.get("isError"));
            if (!ok) {
                failed++;
            }
            log.append(i + 1).append(' ').append(tool).append(": ").append(ok ? "ok" : "FAIL").append('\n');
            if (!ok) {
                log.append("  ").append(Results.textOf(result)).append('\n');
            }
        }
        String summary = "Batch: " + calls.size() + " call(s), failed=" + failed + "\n" + log;
        return failed == 0 ? Results.text(summary) : Results.toolError(summary);
    }

    static Map<String, Object> retryTool(Map<String, Object> a) throws Exception {
        String tool = Results.str(a.get("tool"));
        if (tool == null || tool.isBlank() || "swing_retry".equals(tool)) {
            throw new RpcError(-32602, "tool must name a non-retry tool");
        }
        ToolCatalog.Entry entry = ToolCatalog.entry(tool);
        boolean mayHaveActed = entry != null && entry.kind != ToolCatalog.Kind.READ && !Boolean.TRUE.equals(a.get("force"));
        Map<String, Object> args = a.get("args") instanceof Map
                ? new LinkedHashMap<>(Results.asMap(a.get("args"))) : new LinkedHashMap<>();
        if (a.get("port") != null && args.get("port") == null) {
            args.put("port", a.get("port"));
        }
        int attempts = a.get("attempts") instanceof Number ? ((Number) a.get("attempts")).intValue() : 3;
        attempts = Math.max(1, Math.min(20, attempts));
        long delay = a.get("delayMs") instanceof Number ? ((Number) a.get("delayMs")).longValue() : 300;
        delay = Math.max(0, Math.min(10_000, delay));
        Map<String, Object> result = null;
        for (int i = 0; i < attempts; i++) {
            result = ToolCatalog.callTool(tool, args);
            if (!Boolean.TRUE.equals(result.get("isError"))) {
                return result;
            }
            if (mayHaveActed && !notStarted(tool, args, Results.textOf(result))) {
                return Results.toolError(Results.textOf(result) + "\nswing_retry stopped after attempt " + (i + 1) + ": "
                        + tool + " changes the UI or writes files, and this error does not prove that nothing happened. "
                        + "Check the UI, or pass force=true to retry after every error.");
            }
            if (i < attempts - 1) {
                Thread.sleep(Math.max(0, delay));
            }
        }
        return !mayHaveActed ? result : Results.toolError(Results.textOf(result) + "\nswing_retry gave up after "
                + attempts + " attempt(s); none of them started the action (force=true would also retry after other errors).");
    }

    /** Read operations of tools that can also change the UI count as reads. */
    static boolean changesUi(String tool, Map<String, Object> args) {
        ToolCatalog.Entry entry = ToolCatalog.entry(tool);
        if (entry == null || entry.kind != ToolCatalog.Kind.WRITE) {
            return false;
        }
        if ("swing_table".equals(tool)) {
            return !Set.of("cell", "rows", "diff").contains(String.valueOf(args.get("action")));
        }
        return !"swing_exec".equals(tool) || !Set.of("idle", "tableCell", "tableRows").contains(String.valueOf(args.get("op")));
    }

    /** Errors the endpoint reports before it touches the UI: the target was not found, not unique or not ready. */
    private static final Set<String> NOT_STARTED = Set.of("NODE_NOT_FOUND", "NODE_AMBIGUOUS", "STALE_UID",
            "WINDOW_NOT_FOUND", "ITEM_NOT_FOUND", "ROW_NOT_FOUND", "TAB_NOT_FOUND", "MENU_NOT_FOUND",
            "TREE_ITEM_NOT_FOUND", "NODE_DISABLED", "NODE_HIDDEN");

    /** True when the error proves that the action did not start, so a retry cannot repeat it. */
    static boolean notStarted(String tool, Map<String, Object> args, String error) {
        boolean exec = "swing_exec".equals(tool);
        String op = exec ? String.valueOf(args.get("op")) : "";
        Map<?, ?> opArgs = exec && args.get("args") instanceof Map ? (Map<?, ?>) args.get("args") : args;
        boolean opensMenuFirst = "swing_context_menu".equals(tool) && args.get("item") != null;
        if (error.startsWith("Cannot reach the app")) {
            return !opensMenuFirst;
        }
        String code = error.substring(0, Math.max(0, error.indexOf(':')));
        if (!NOT_STARTED.contains(code)) {
            return false;
        }
        if (opensMenuFirst) {
            // the entry is looked up in the menu that the first of the two requests has opened
            return !Set.of("MENU_NOT_FOUND", "NODE_DISABLED").contains(code);
        }
        if ("swing_table".equals(tool) || op.startsWith("table")) {
            // edit and lookup click into the cell before they look for the entry or button; select with a column
            // or several rows changes the selection before it reports a wrong one
            return !Set.of("ITEM_NOT_FOUND", "NODE_DISABLED").contains(code)
                    && !("ROW_NOT_FOUND".equals(code) && opArgs.get("rows") != null);
        }
        // selectRows clears the selection of a table before it checks the indices
        return !("ROW_NOT_FOUND".equals(code) && ("swing_selection".equals(tool) || "selectRows".equals(op)));
    }
}
