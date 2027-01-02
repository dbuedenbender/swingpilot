/*
 * Copyright 2026 SwingPilot contributors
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
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Default mouse modes of the MCP tools. A call without a mode uses {@code mode=user} for click and hover, so a
 * test only passes when a user could do the same. The old defaults stay available through
 * {@code swingpilot.clickMode=fire} ({@code SWINGPILOT_CLICK_MODE}) and
 * {@code swingpilot.hoverMode=mouse} ({@code SWINGPILOT_HOVER_MODE}). Recorded plans store the effective mode;
 * replay plans without a mode keep the old defaults ({@code fire} for click, {@code mouse} for hover).
 */
final class InputModes {

    private static final Set<String> WARNED = ConcurrentHashMap.newKeySet();

    private InputModes() {
    }

    static String clickMode() {
        return setting("swingpilot.clickMode", "SWINGPILOT_CLICK_MODE", "clickMode", "user",
                "user", "fire", "mouse");
    }

    static String hoverMode() {
        return setting("swingpilot.hoverMode", "SWINGPILOT_HOVER_MODE", "hoverMode", "user",
                "user", "mouse");
    }

    static Map<String, Object> withDefaults(String tool, Map<String, Object> args) {
        String mode = defaultMode(tool);
        if (mode == null || hasMode(args)) {
            return args;
        }
        Map<String, Object> copy = new LinkedHashMap<>(args);
        copy.put("mode", mode);
        return copy;
    }

    private static String defaultMode(String tool) {
        if ("swing_click".equals(tool)) {
            return clickMode();
        }
        if ("swing_hover".equals(tool)) {
            return hoverMode();
        }
        return null;
    }

    private static boolean hasMode(Map<String, Object> args) {
        Object raw = args.get("mode");
        return raw != null && !String.valueOf(raw).trim().isEmpty();
    }

    /**
     * Adds the old default mode to a replayed step that has none, so existing plans keep their behaviour after
     * the click and hover defaults changed. {@code swing_exec} steps carry the operation arguments nested.
     */
    static void applyLegacyModes(String tool, Map<String, Object> args) {
        if ("swing_click".equals(tool)) {
            if (!hasMode(args)) {
                args.put("mode", "fire");
            }
            return;
        }
        if ("swing_hover".equals(tool)) {
            if (!hasMode(args)) {
                args.put("mode", "mouse");
            }
            return;
        }
        if ("swing_exec".equals(tool) && args.get("args") instanceof Map) {
            Map<String, Object> nested = new LinkedHashMap<>(Results.asMap(args.get("args")));
            String op = Results.str(args.get("op"));
            if ("click".equals(op) && !hasMode(nested)) {
                nested.put("mode", "fire");
                args.put("args", nested);
            } else if ("hover".equals(op) && !hasMode(nested)) {
                nested.put("mode", "mouse");
                args.put("args", nested);
            }
        }
    }

    private static String setting(String property, String environment, String key, String fallback,
                                  String... allowed) {
        String value = System.getProperty(property);
        String source = "system property " + property;
        if (value == null) {
            value = System.getenv(environment);
            source = "environment variable " + environment;
        }
        if (value == null || value.trim().isEmpty()) {
            return fallback;
        }
        String normalized = value.trim().toLowerCase(Locale.ROOT);
        for (String candidate : allowed) {
            if (candidate.equals(normalized)) {
                return normalized;
            }
        }
        if (WARNED.add(key + "=" + value)) {
            System.err.println("[swingpilot] invalid " + source + "='" + value + "' for " + key
                    + "; using " + fallback + " (" + String.join(", ", allowed) + ")");
        }
        return fallback;
    }
}
