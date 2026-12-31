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
package io.github.dbuedenbender.swingpilot;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The actions that were answered with {@code pending}, for {@code actionStatus}. An entry holds no component, so
 * closed windows can be collected, and no text of the UI or the request, which may be a password.
 */
final class PendingActions {

    static final int MAX_ENTRIES = 100;

    /** Ids of an earlier run of the application must not name an action of this one. */
    private static final String PREFIX = Long.toString(System.currentTimeMillis(), 36) + "-";

    private static final Map<String, Entry> ENTRIES = new LinkedHashMap<>();
    private static long count;

    private PendingActions() {
    }

    static final class Entry {
        final String id;
        private EdtTask.State state = EdtTask.State.RUNNING;
        private Map<String, Object> result;
        private Map<String, Object> error;

        Entry(String id) {
            this.id = id;
        }

        void finish(Object value, Throwable failure) {
            Map<String, Object> reduced = failure == null ? reduce(value) : describe(failure);
            synchronized (ENTRIES) {
                state = failure == null ? EdtTask.State.DONE : EdtTask.State.FAILED;
                if (failure == null) {
                    result = reduced;
                } else {
                    error = reduced;
                }
            }
            if (failure != null) {
                System.err.println("[swingpilot] pending action " + id + " failed later: " + reduced.get("code") + " ("
                        + failure.getClass().getName() + ")");
            }
        }
    }

    static Entry add() {
        synchronized (ENTRIES) {
            if (ENTRIES.size() >= MAX_ENTRIES) {
                evict();
            }
            Entry e = new Entry(PREFIX + ++count);
            ENTRIES.put(e.id, e);
            return e;
        }
    }

    /** The oldest finished entry; the oldest of all when everything still runs. */
    private static void evict() {
        for (Iterator<Entry> it = ENTRIES.values().iterator(); it.hasNext();) {
            if (it.next().state != EdtTask.State.RUNNING) {
                it.remove();
                return;
            }
        }
        Iterator<Entry> it = ENTRIES.values().iterator();
        it.next();
        it.remove();
    }

    static void clear() {
        synchronized (ENTRIES) {
            ENTRIES.clear();
        }
    }

    /** Does not need the event dispatch thread, so it answers while a listener blocks it. */
    static Map<String, Object> status(String id) {
        synchronized (ENTRIES) {
            Entry e = ENTRIES.get(id);
            if (e == null) {
                throw new SwingPilotException(404, Codes.ACTION_NOT_FOUND, "no action '" + id + "'; ids come from answers "
                        + "with status=pending, and only the last " + MAX_ENTRIES + " are kept until the endpoint stops");
            }
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("actionId", e.id);
            m.put("state", e.state.name());
            if (e.result != null) {
                m.put("result", e.result);
            }
            if (e.error != null) {
                m.put("error", e.error);
            }
            if (e.state == EdtTask.State.RUNNING) {
                m.put("hint", "The action is still running: it waits for a modal dialog or is in a long-running listener. "
                        + "Do not repeat it.");
            }
            return m;
        }
    }

    /** Only what identifies the action; node data and window titles contain what is shown or typed. */
    private static Map<String, Object> reduce(Object value) {
        Map<String, Object> out = new LinkedHashMap<>();
        if (value instanceof Map) {
            Map<?, ?> from = (Map<?, ?>) value;
            copy(from, out, "status", "matches", "stillOpen");
            if (from.get("node") instanceof Map) {
                Map<String, Object> node = new LinkedHashMap<>();
                copy((Map<?, ?>) from.get("node"), node, "type", "name");
                out.put("node", node);
            }
        }
        return out;
    }

    private static void copy(Map<?, ?> from, Map<String, Object> to, String... keys) {
        for (String key : keys) {
            Object v = from.get(key);
            if (v instanceof String || v instanceof Number || v instanceof Boolean) {
                to.put(key, v);
            }
        }
    }

    private static Map<String, Object> describe(Throwable t) {
        String code = t instanceof SwingPilotException ? ((SwingPilotException) t).code
                : t instanceof NumberFormatException ? Codes.INVALID_NUMBER : Codes.ACTION_FAILED;
        Map<String, Object> error = new LinkedHashMap<>();
        error.put("code", code);
        error.put("message", (t instanceof SwingPilotException ? "The action failed after it had started"
                : "The action failed with " + t.getClass().getName()) + ". The original message is left out, because it can "
                + "contain entered text. Part of the action may have taken effect; check the UI.");
        return error;
    }
}
