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
package io.github.dbuedenbender.swingpilot;

import java.util.Map;

/** Request parameter helpers shared by the endpoint and the operations. */
final class Params {

    private Params() {
    }

    static String req(Map<String, String> p, String name) {
        String v = p.get(name);
        if (v == null) {
            throw new SwingPilotException(400, Codes.BAD_REQUEST, "parameter '" + name + "' is required");
        }
        return v;
    }

    /** A malformed number is a NumberFormatException, which the endpoint reports as INVALID_NUMBER. */
    static int intVal(Map<String, String> p, String name, int def) {
        String v = p.get(name);
        return Config.isBlank(v) ? def : Integer.parseInt(v.trim());
    }

    /** Clamped integer parameter for limits such as maxDepth and limit. */
    static int intParam(Map<String, String> p, String name, int def, int min, int max) {
        String v = p.get(name);
        if (Config.isBlank(v)) {
            return def;
        }
        return Math.max(min, Math.min(max, Integer.parseInt(v.trim())));
    }

    /** NaN and infinity are rejected like other malformed numbers. */
    static double doubleParam(Map<String, String> p, String name, double def) {
        String v = p.get(name);
        if (Config.isBlank(v)) {
            return def;
        }
        double d = Double.parseDouble(v.trim());
        if (Double.isNaN(d) || Double.isInfinite(d)) {
            throw new NumberFormatException(name + " must be a finite number");
        }
        return d;
    }

    static boolean has(Map<String, String> p, String name) {
        return !Config.isBlank(p.get(name));
    }

    /** Strict true/false parser for request parameters; typos are rejected instead of silently becoming false. */
    static boolean bool(Map<String, String> p, String name, boolean def) {
        String v = p.get(name);
        return Config.isBlank(v) ? def : boolValue(v, name);
    }

    static boolean reqBool(Map<String, String> p, String name) {
        return boolValue(req(p, name), name);
    }

    static boolean boolValue(String raw, String name) {
        String v = raw == null ? "" : raw.trim();
        if ("true".equalsIgnoreCase(v)) {
            return true;
        }
        if ("false".equalsIgnoreCase(v)) {
            return false;
        }
        throw new SwingPilotException(400, Codes.INVALID_VALUE,
                "parameter '" + name + "' must be true or false, not '" + raw + "'");
    }

    /** Per-call wait limit for a target to become ready: 0 to 10000 ms, default 2000. */
    static int waitMs(Map<String, String> p) {
        return intParam(p, "waitMs", (int) Edt.TARGET_WAIT_MS, 0, (int) Edt.MAX_TARGET_WAIT_MS);
    }

    /** Resolves selector/within/nth and runs the action through {@link Edt#action}. */
    static Map<String, Object> action(Map<String, String> p, Edt.Action action) {
        return Edt.action(p.get("selector"), p.get("within"), p.get("nth"),
                bool(p, "requireVisible", false), bool(p, "requireEnabled", false), waitMs(p), action);
    }
}
