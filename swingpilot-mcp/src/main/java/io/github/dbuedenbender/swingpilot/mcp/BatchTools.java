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
import java.util.List;
import java.util.Map;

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
        Object lastView = null;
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
            } else if (ToolCatalog.hasViewArgument(tool)) {
                // Only the view of the last action is returned: intermediate screens are already past.
                lastView = viewOf(result);
            }
            log.append(i + 1).append(' ').append(tool).append(": ").append(ok ? "ok" : "FAIL").append('\n');
            if (!ok) {
                log.append("  ").append(Results.textOf(result)).append('\n');
            }
        }
        String summary = "Batch: " + calls.size() + " call(s), failed=" + failed + "\n" + log;
        if (lastView != null) {
            summary += renderView(lastView);
        }
        return failed == 0 ? Results.text(summary) : Results.toolError(summary);
    }

    private static Object viewOf(Map<String, Object> result) {
        try {
            Object parsed = Json.parse(Results.textOf(result));
            return parsed instanceof Map ? ((Map<?, ?>) parsed).get("view") : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static String renderView(Object view) {
        if (view instanceof String) {
            return "Screen view:\n" + view + (String.valueOf(view).endsWith("\n") ? "" : "\n");
        }
        if (!(view instanceof Map)) {
            return "Screen view: " + view + "\n";
        }
        Map<?, ?> m = (Map<?, ?>) view;
        StringBuilder out = new StringBuilder("Screen changes:\n");
        appendLines(out, "+ ", m.containsKey("new") ? m.get("new") : m.get("added"));
        appendLines(out, "- ", m.get("removed"));
        Object changed = m.get("changed");
        if (changed instanceof List) {
            for (Object entry : (List<?>) changed) {
                if (entry instanceof Map) {
                    Map<?, ?> pair = (Map<?, ?>) entry;
                    out.append("  ~ ").append(pair.get("before")).append(" -> ").append(pair.get("after")).append('\n');
                } else {
                    out.append("  ~ ").append(entry).append('\n');
                }
            }
        }
        return out.toString();
    }

    private static void appendLines(StringBuilder out, String marker, Object list) {
        if (!(list instanceof List)) {
            return;
        }
        for (Object line : (List<?>) list) {
            out.append("  ").append(marker).append(line).append('\n');
        }
    }

    static Map<String, Object> retryTool(Map<String, Object> a) throws Exception {
        String tool = Results.str(a.get("tool"));
        if (tool == null || tool.isBlank() || "swing_retry".equals(tool)) {
            throw new RpcError(-32602, "tool must name a non-retry tool");
        }
        boolean force = Boolean.TRUE.equals(a.get("force"));
        ToolCatalog.Entry entry = ToolCatalog.entry(tool);
        if (!force && entry != null && entry.kind != ToolCatalog.Kind.READ) {
            return Results.toolError(tool + " changes the UI or writes files and is not idempotent; "
                    + "pass force=true to retry it anyway");
        }
        Map<String, Object> args = a.get("args") instanceof Map
                ? new LinkedHashMap<>(Results.asMap(a.get("args"))) : new LinkedHashMap<>();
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
            if (i < attempts - 1) {
                Thread.sleep(Math.max(0, delay));
            }
        }
        return result;
    }
}
