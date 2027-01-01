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
import java.util.Set;

/** Error response of the endpoint, carrying its stable SwingPilot error code and its details. */
final class HttpFailure extends Exception {
    private static final long serialVersionUID = 1L;

    /**
     * Codes the endpoint raises only before an action touches a component: access checks, unknown operations and
     * looking up the target. All other codes (ACTION_FAILED, INTERNAL_ERROR, INVALID_VALUE, NODE_DENIED ...) can
     * also come from an action that has already changed something.
     */
    private static final Set<String> BEFORE_ANY_ACTION = Set.of("UNAUTHORIZED", "FORBIDDEN", "HOST_REJECTED",
            "ORIGIN_REJECTED", "READ_ONLY", "DANGEROUS_DISABLED", "UNKNOWN_ENDPOINT", "METHOD_NOT_ALLOWED",
            "BODY_TOO_LARGE", "INVALID_OPERATION", "INVALID_SELECTOR", "NODE_NOT_FOUND", "NODE_AMBIGUOUS", "STALE_UID",
            "WINDOW_NOT_FOUND", "NODE_HIDDEN", "NODE_OFFSCREEN", "NODE_COVERED", "FOCUS_REJECTED", "NATIVE_DRAG", "MENU_NOT_FOUND", "TAB_NOT_FOUND",
            "TREE_ITEM_NOT_FOUND");

    /**
     * Codes that some operations raise first and others only after a partial change: table editing opens the cell
     * editor before it looks at items and buttons, selecting several rows clears the old selection first.
     */
    private static final Map<String, Set<String>> BEFORE_THESE_ACTIONS = Map.of(
            "NODE_DISABLED", Set.of("click", "setText", "type", "select", "value", "check", "menu", "contextMenuItem",
                    "tableClick"),
            "ITEM_NOT_FOUND", Set.of("select", "value", "tableClick"),
            "ROW_NOT_FOUND", Set.of("select", "value", "tableClick", "tableEdit", "tableLookup", "tableScroll"));

    final int status;
    final String code;
    /** {@code details} of the error body; empty when the endpoint sent none. */
    final transient Map<String, Object> details;

    HttpFailure(int status, String code, String message, Map<String, Object> details) {
        super((code == null || code.isEmpty() ? "" : code + ": ") + message);
        this.status = status;
        this.code = code;
        this.details = details;
    }

    /**
     * True only when the operation {@code op} certainly changed nothing, so repeating it is safe. The endpoint's
     * own statement ({@code details.executed}) wins; otherwise the code decides, and an unknown code is no proof.
     */
    boolean notExecuted(String op) {
        Object executed = details.get("executed");
        if (executed instanceof Boolean) {
            return !((Boolean) executed);
        }
        if (code == null) {
            return false;
        }
        return BEFORE_ANY_ACTION.contains(code)
                || op != null && BEFORE_THESE_ACTIONS.getOrDefault(code, Set.of()).contains(op);
    }

    /** Code and details for the structured part of a tool error; null when there are no details. */
    Map<String, Object> structured() {
        if (details.isEmpty()) {
            return null;
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("code", code);
        m.put("details", details);
        return m;
    }
}
