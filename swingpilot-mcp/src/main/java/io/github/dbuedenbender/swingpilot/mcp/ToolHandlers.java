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

import java.util.*;

/**
 * Endpoint access and the facade for the composite tools. The implementations live in
 * {@link WaitTools}, {@link ImageTools}, {@link BatchTools}, {@link MenuTools} and {@link TableTools}.
 */
final class ToolHandlers {

    static final long MAX_TIMEOUT_MS = WaitTools.MAX_TIMEOUT_MS;

    /** Fallback for endpoints that predate /operations; the endpoint's READ set is authoritative. */
    private static final Set<String> FALLBACK_READ_OPS = Set.of("actionStatus", "idle", "springContext", "springBeans", "tableCell", "tableRows");

    private static final Map<String, Set<String>> READ_OPS = new java.util.concurrent.ConcurrentHashMap<>();

    private ToolHandlers() {
    }

    /** Endpoint operations that only read; fetched once per endpoint and cached. */
    static Set<String> readOps(String base) {
        Set<String> cached = READ_OPS.get(base);
        if (cached != null) {
            return cached;
        }
        Set<String> parsed = null;
        try {
            parsed = parseReadOps(EndpointClient.get("/operations", Map.of(), base));
        } catch (Exception ignored) {
            // older endpoint or unreachable app: the fallback keeps the well-known read ops working
        }
        if (parsed == null || parsed.isEmpty()) {
            return FALLBACK_READ_OPS;
        }
        READ_OPS.put(base, parsed);
        return parsed;
    }

    /** Extracts the {@code read} array of a /operations response; null when it is missing or malformed. */
    static Set<String> parseReadOps(String json) {
        try {
            Object parsed = Json.parse(json);
            Object read = parsed instanceof Map ? ((Map<?, ?>) parsed).get("read") : null;
            if (!(read instanceof List)) {
                return null;
            }
            Set<String> ops = new LinkedHashSet<>();
            for (Object op : (List<?>) read) {
                if (op instanceof String) {
                    ops.add((String) op);
                }
            }
            return Collections.unmodifiableSet(ops);
        } catch (RuntimeException e) {
            return null;
        }
    }

    static Map<String, Object> exec(String op, Map<String, Object> a, String base) throws Exception {
        Map<String, Object> args = new LinkedHashMap<>(a);
        args.put("op", op);
        encodeFileList(op, args);
        return execRaw(args, base);
    }

    static Map<String, Object> execGeneric(Map<String, Object> a, String base) throws Exception {
        String op = Results.str(a.get("op"));
        if (op == null || op.isBlank()) {
            throw new RpcError(-32602, "op is required");
        }
        Map<String, Object> args = a.get("args") instanceof Map
                ? new LinkedHashMap<>(Results.asMap(a.get("args"))) : new LinkedHashMap<>();
        args.put("op", op);
        if (a.get("port") != null) {
            args.put("port", a.get("port"));
        }
        encodeFileList(op, args);
        return execRaw(args, base);
    }

    /** The endpoint accepts form fields only, so a drag file list is sent as a JSON array string. */
    private static void encodeFileList(String op, Map<String, Object> args) {
        if (!"drag".equals(op)) {
            return;
        }
        for (String name : new String[]{"files", "sourceFiles", "sourcePaths", "paths"}) {
            Object value = args.get(name);
            if (value instanceof Collection) {
                args.put(name, Json.write(value));
            }
        }
    }

    private static Map<String, Object> execRaw(Map<String, Object> args, String base) throws Exception {
        String op = Results.str(args.get("op"));
        return Results.text(readOps(base).contains(op)
                ? EndpointClient.get("/exec", args, base)
                : EndpointClient.post("/exec", args, base));
    }

    static Map<String, Object> hotReload(Map<String, Object> a, String base) throws Exception {
        Map<String, Object> args = new LinkedHashMap<>(a);
        args.remove("returnPlan");
        args.remove("confirm");
        args.remove("variables");
        args.remove("delayMs");
        Object classes = args.get("classes");
        if (classes instanceof Collection) {
            StringBuilder joined = new StringBuilder();
            for (Object item : (Collection<?>) classes) {
                if (item == null) {
                    continue;
                }
                if (joined.length() > 0) {
                    joined.append(',');
                }
                joined.append(item);
            }
            args.put("classes", joined.toString());
        }
        try {
            return exec("hotReload", args, base);
        } catch (HttpFailure e) {
            if ("HOTRELOAD_REJECTED".equals(e.code) && "structuralChange".equals(e.details.get("reason"))) {
                Object plan = a.get("returnPlan");
                if (plan == null || String.valueOf(plan).isBlank()) {
                    return RestartTools.offer(e, base);
                }
                return RestartTools.restart(e, a, base);
            }
            throw e;
        }
    }

    static Map<String, Object> selection(Map<String, Object> a, String base) throws Exception {
        return TableTools.selection(a, base);
    }

    static Map<String, Object> table(Map<String, Object> a, String base) throws Exception {
        return TableTools.table(a, base);
    }

    static Map<String, Object> clickMenu(Map<String, Object> a, String base) throws Exception {
        return MenuTools.clickMenu(a, base);
    }

    static Map<String, Object> contextMenu(Map<String, Object> a, String base) throws Exception {
        return MenuTools.contextMenu(a, base);
    }

    static Map<String, Object> retryTool(Map<String, Object> a) throws Exception {
        return BatchTools.retryTool(a);
    }

    static Map<String, Object> batch(Map<String, Object> a) throws Exception {
        return BatchTools.batch(a);
    }

    static Map<String, Object> screenshot(Map<String, Object> a, String base) throws Exception {
        return ImageTools.screenshot(a, base);
    }

    static Map<String, Object> screenshotDiff(Map<String, Object> a, String base) throws Exception {
        return ImageTools.screenshotDiff(a, base);
    }

    static Map<String, Object> waitFor(Map<String, Object> a, String base) throws Exception {
        return WaitTools.waitFor(a, base);
    }

    static Map<String, Object> waitForWindow(Map<String, Object> a, String base) throws Exception {
        return WaitTools.waitForWindow(a, base);
    }

    static long timeoutMs(Map<String, Object> a) {
        return WaitTools.timeoutMs(a);
    }

    /** selector/within/nth plus the named extra arguments, skipping absent ones. */
    static Map<String, Object> withSelector(Map<String, Object> a, String... extra) {
        Map<String, Object> m = pick(a, "selector", "within", "nth");
        for (String k : extra) {
            if (a.get(k) != null) {
                m.put(k, a.get(k));
            }
        }
        return m;
    }

    static Map<String, Object> pick(Map<String, Object> a, String... keys) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (String k : keys) {
            if (a.get(k) != null) {
                m.put(k, a.get(k));
            }
        }
        return m;
    }
}
