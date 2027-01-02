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

/**
 * Stable, machine-readable error codes. Agents can branch on {@code code} instead of parsing
 * messages, which are meant for humans and may change. The codes follow FxPilot; JavaFX-only codes are
 * left out, and the event-thread timeout is called {@code EDT_TIMEOUT}.
 */
final class Codes {

    private Codes() {
    }

    // transport, auth and protocol
    static final String BAD_REQUEST = "BAD_REQUEST";
    static final String INVALID_NUMBER = "INVALID_NUMBER";
    static final String UNAUTHORIZED = "UNAUTHORIZED";
    static final String FORBIDDEN = "FORBIDDEN";
    static final String HOST_REJECTED = "HOST_REJECTED";
    static final String ORIGIN_REJECTED = "ORIGIN_REJECTED";
    static final String READ_ONLY = "READ_ONLY";
    static final String DANGEROUS_DISABLED = "DANGEROUS_DISABLED";
    static final String HOTRELOAD_DISABLED = "HOTRELOAD_DISABLED";
    static final String HOTRELOAD_REJECTED = "HOTRELOAD_REJECTED";
    static final String NODE_DENIED = "NODE_DENIED";
    static final String UNKNOWN_ENDPOINT = "UNKNOWN_ENDPOINT";
    static final String METHOD_NOT_ALLOWED = "METHOD_NOT_ALLOWED";
    static final String BODY_TOO_LARGE = "BODY_TOO_LARGE";
    static final String CONFLICT = "CONFLICT";
    static final String INTERNAL_ERROR = "INTERNAL_ERROR";

    // selectors and lookups
    static final String INVALID_SELECTOR = "INVALID_SELECTOR";
    static final String NODE_NOT_FOUND = "NODE_NOT_FOUND";
    static final String NODE_AMBIGUOUS = "NODE_AMBIGUOUS";
    static final String STALE_UID = "STALE_UID";
    static final String WINDOW_NOT_FOUND = "WINDOW_NOT_FOUND";
    static final String DIALOG_NOT_FOUND = "DIALOG_NOT_FOUND";
    static final String ITEM_NOT_FOUND = "ITEM_NOT_FOUND";
    static final String ROW_NOT_FOUND = "ROW_NOT_FOUND";
    static final String TAB_NOT_FOUND = "TAB_NOT_FOUND";
    static final String MENU_NOT_FOUND = "MENU_NOT_FOUND";
    static final String TREE_ITEM_NOT_FOUND = "TREE_ITEM_NOT_FOUND";
    static final String FILE_NOT_FOUND = "FILE_NOT_FOUND";

    // actions
    static final String UNSUPPORTED_NODE = "UNSUPPORTED_NODE";
    static final String UNSUPPORTED_OPERATION = "UNSUPPORTED_OPERATION";
    static final String NOT_SCROLLABLE = "NOT_SCROLLABLE";
    static final String INVALID_KEY = "INVALID_KEY";
    static final String INVALID_VALUE = "INVALID_VALUE";
    static final String NODE_DISABLED = "NODE_DISABLED";
    static final String NO_CHILDREN = "NO_CHILDREN";
    static final String ACTION_FAILED = "ACTION_FAILED";
    static final String ACTION_NOT_FOUND = "ACTION_NOT_FOUND";
    static final String INTERRUPTED = "INTERRUPTED";
    static final String NODE_HIDDEN = "NODE_HIDDEN";
    static final String NODE_OFFSCREEN = "NODE_OFFSCREEN";
    static final String NODE_COVERED = "NODE_COVERED";
    static final String FOCUS_REJECTED = "FOCUS_REJECTED";
    static final String NATIVE_DRAG = "NATIVE_DRAG";
    static final String UNSUPPORTED_ACTION = "UNSUPPORTED_ACTION";
    static final String WINDOW_ACTION_FAILED = "WINDOW_ACTION_FAILED";
    static final String INVALID_OPERATION = "INVALID_OPERATION";

    // runtime
    static final String TOOLKIT_NOT_RUNNING = "TOOLKIT_NOT_RUNNING";
    static final String EDT_TIMEOUT = "EDT_TIMEOUT";

    /** Fallback code for exceptions that were thrown without an explicit one. */
    static String forStatus(int status) {
        switch (status) {
            case 400: return BAD_REQUEST;
            case 401: return UNAUTHORIZED;
            case 403: return FORBIDDEN;
            case 404: return NODE_NOT_FOUND;
            case 405: return METHOD_NOT_ALLOWED;
            case 409: return CONFLICT;
            case 413: return BODY_TOO_LARGE;
            case 503: return TOOLKIT_NOT_RUNNING;
            case 504: return EDT_TIMEOUT;
            default: return status >= 500 ? INTERNAL_ERROR : BAD_REQUEST;
        }
    }
}
