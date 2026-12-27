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

import java.awt.Component;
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
        return Config.isBlank(v) ? def : integer(v, name);
    }

    /** Integer within [min, max]; other values are rejected, because an action must not do something else silently. */
    static int bounded(Map<String, String> p, String name, int def, int min, int max) {
        int v = intVal(p, name, def);
        if (v < min || v > max) {
            throw new SwingPilotException(400, Codes.INVALID_VALUE, "'" + name + "' must be "
                    + (max == Integer.MAX_VALUE ? "at least " + min : "between " + min + " and " + max));
        }
        return v;
    }

    /** Clamped integer parameter for limits such as maxDepth and limit. */
    static int intParam(Map<String, String> p, String name, int def, int min, int max) {
        String v = p.get(name);
        if (Config.isBlank(v)) {
            return def;
        }
        return Math.max(min, Math.min(max, integer(v, name)));
    }

    private static int integer(String v, String name) {
        try {
            return Integer.parseInt(v.trim());
        } catch (NumberFormatException e) {
            throw new NumberFormatException("'" + name + "' must be an integer, not '" + v + "'");
        }
    }

    /** NaN and infinity are rejected like other malformed numbers. */
    static double doubleParam(Map<String, String> p, String name, double def) {
        String v = p.get(name);
        if (Config.isBlank(v)) {
            return def;
        }
        double d;
        try {
            d = Double.parseDouble(v.trim());
        } catch (NumberFormatException e) {
            d = Double.NaN;
        }
        if (Double.isNaN(d) || Double.isInfinite(d)) {
            throw new NumberFormatException("'" + name + "' must be a finite number, not '" + v + "'");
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

    /** Resolves selector/within/nth and runs the action through {@link Edt#action}; see {@link RowSearch}. */
    static Map<String, Object> action(Map<String, String> p, Edt.Action action) {
        return new RowSearch().action(p, bool(p, "requireVisible", false), bool(p, "requireEnabled", false),
                hidingSecrets(p, action, true));
    }

    /** {@link #action} for a table cell; the action itself hides what an error says about a password in that cell. */
    static Map<String, Object> cellAction(Map<String, String> p, Edt.Action action) {
        return new RowSearch().action(p, bool(p, "requireVisible", false), bool(p, "requireEnabled", false),
                hidingSecrets(p, action, false));
    }

    /** Errors can quote the text of the request, or a listener the content of the field; not for a password. */
    private static Edt.Action hidingSecrets(final Map<String, String> p, final Edt.Action action, final boolean atPoint) {
        return new Edt.Action() {
            @Override
            public void run(Component c) throws Exception {
                // before the action, which can take a cell editor out of its table
                boolean secret = CellText.isSecretTarget(c);
                boolean near = secret || (atPoint ? CellText.receivesSecret(c, intVal(p, "x", c.getWidth() / 2),
                        intVal(p, "y", c.getHeight() / 2)) : CellText.receivesSecret(c));
                try {
                    action.run(c);
                } catch (SwingPilotException e) {
                    throw secret ? withoutText(e, p) : e;
                } catch (Exception | Error e) {
                    // the action can have moved the focus to a password cell
                    if (near || CellText.receivesSecret(c)) {
                        throw secretFailure(e);
                    }
                    throw e;
                }
            }
        };
    }

    private static SwingPilotException withoutText(SwingPilotException e, Map<String, String> p) {
        String message = e.getMessage();
        Map<String, Object> details = e.details;
        for (String name : new String[]{"text", "value"}) {
            String text = p.get(name);
            if (Config.isBlank(text)) {
                continue;
            }
            message = message == null ? null : message.replace(text, CellText.MASK);
            details = details != null && details.toString().contains(text) ? null : details;
        }
        return new SwingPilotException(e.status, e.code, message, details);
    }

    static SwingPilotException secretFailure(Throwable e) {
        return e instanceof NumberFormatException
                ? new SwingPilotException(400, Codes.INVALID_NUMBER, "invalid number; its text is left out for a password")
                : new SwingPilotException(500, Codes.ACTION_FAILED, "Action failed: " + e.getClass().getName()
                        + "; its message is left out for a password");
    }
}
