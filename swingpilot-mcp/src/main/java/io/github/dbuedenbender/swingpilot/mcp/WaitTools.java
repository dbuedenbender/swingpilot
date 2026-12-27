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

import java.util.List;
import java.util.Map;

/** Polling tools: wait for a component state or a window title. */
final class WaitTools {

    static final long MAX_TIMEOUT_MS = 120_000;

    private WaitTools() {
    }

    static long timeoutMs(Map<String, Object> a) {
        long timeout = a.get("timeoutMs") instanceof Number ? ((Number) a.get("timeoutMs")).longValue() : 5000;
        return Math.max(0, Math.min(MAX_TIMEOUT_MS, timeout));
    }

    static Map<String, Object> waitFor(Map<String, Object> a, String base) throws Exception {
        long timeout = timeoutMs(a);
        long started = System.currentTimeMillis();
        long end = started + Math.max(0, timeout);
        List<String> problems = List.of("no attempt yet");
        while (true) {
            try {
                problems = NodeAssert.evaluate(a).problems;
            } catch (java.io.IOException e) {
                problems = List.of("app not reachable at " + base + " (" + e.getMessage() + ")");
            }
            if (problems.isEmpty()) {
                return Results.text("PASS " + a.get("selector") + " after " + (System.currentTimeMillis() - started) + " ms");
            }
            if (System.currentTimeMillis() >= end) {
                break;
            }
            Thread.sleep(200);
        }
        return Results.toolError("Timeout after " + timeout + " ms: " + String.join("; ", problems));
    }

    static Map<String, Object> waitForWindow(Map<String, Object> a, String base) throws Exception {
        String title = Results.str(a.get("title"));
        if (title == null || title.isBlank()) {
            throw new RpcError(-32602, "title is required");
        }
        long timeout = timeoutMs(a);
        long end = System.currentTimeMillis() + Math.max(0, timeout);
        String last = "";
        while (true) {
            Object parsed = null;
            try {
                last = EndpointClient.get("/windows", a, base);
                parsed = Json.parse(last);
            } catch (java.io.IOException e) {
                last = "app not reachable at " + base + " (" + e + ")";
            } catch (HttpFailure e) {
                if (!stillStarting(e)) {
                    throw e;
                }
                last = e.getMessage();
            }
            if (parsed instanceof List) {
                for (Object item : (List<?>) parsed) {
                    Map<String, Object> window = Results.asMap(item);
                    String windowTitle = Results.str(window.get("title"));
                    if (windowTitle != null && windowTitle.toLowerCase(java.util.Locale.ROOT)
                            .contains(title.toLowerCase(java.util.Locale.ROOT))) {
                        return Results.text(Json.write(window));
                    }
                }
            }
            if (System.currentTimeMillis() >= end) {
                return Results.toolError("Timeout after " + timeout + " ms waiting for window '" + title + "'. Last: " + last);
            }
            Thread.sleep(200);
        }
    }

    /** The endpoint answers, but the event dispatch thread is busy, e.g. while the application loads its data on it. */
    private static boolean stillStarting(HttpFailure e) {
        return "EDT_TIMEOUT".equals(e.code) || "TOOLKIT_NOT_RUNNING".equals(e.code);
    }
}
