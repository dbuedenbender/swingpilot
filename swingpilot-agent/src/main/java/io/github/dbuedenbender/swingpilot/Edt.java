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
import java.awt.EventQueue;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Runs component work on the event dispatch thread and waits for it with a timeout. Swing components are
 * not thread-safe, so every read and every action goes through here. Uses {@code invokeLater} rather than
 * {@code invokeAndWait}, so a blocked EDT (e.g. a modal dialog opened by a handler) ends in a timeout instead
 * of blocking the HTTP thread for good.
 */
final class Edt {

    static final long QUERY_TIMEOUT_MS = 10000;

    private Edt() {
    }

    static <T> T query(final Callable<T> task) {
        return query(task, QUERY_TIMEOUT_MS);
    }

    private static <T> T query(final Callable<T> task, long timeoutMs) {
        if (EventQueue.isDispatchThread()) {
            return call(task);
        }
        final Object[] result = new Object[1];
        final Throwable[] failure = new Throwable[1];
        final CountDownLatch done = new CountDownLatch(1);
        EventQueue.invokeLater(new Runnable() {
            @Override
            public void run() {
                try {
                    result[0] = task.call();
                } catch (Throwable t) {
                    failure[0] = t;
                } finally {
                    done.countDown();
                }
            }
        });
        try {
            if (!done.await(timeoutMs, TimeUnit.MILLISECONDS)) {
                throw new SwingPilotException(504, Codes.EDT_TIMEOUT,
                        "event dispatch thread did not respond within " + timeoutMs + " ms");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new SwingPilotException(500, Codes.INTERRUPTED, "interrupted");
        }
        // the latch publishes the writes made on the EDT
        if (failure[0] != null) {
            rethrow(failure[0]);
        }
        @SuppressWarnings("unchecked")
        T value = (T) result[0];
        return value;
    }

    static final long ACTION_WAIT_MS = 2000;

    /** Configurable wait before an action answers {@code pending}; 100 ms to 60 s. */
    static long actionTimeoutMs() {
        String raw = Config.get("swingpilot.actionTimeoutMs", "SWINGPILOT_ACTION_TIMEOUT_MS");
        if (Config.isBlank(raw)) {
            return ACTION_WAIT_MS;
        }
        try {
            long value = Long.parseLong(raw.trim());
            return Math.max(100, Math.min(60000, value));
        } catch (NumberFormatException e) {
            return ACTION_WAIT_MS;
        }
    }

    /** An action on one component, run on the EDT after the component was resolved and checked. */
    interface Action {
        void run(Component c) throws Exception;
    }

    /**
     * Like {@link #query}, for work that fires listeners (buttons, menu items, keys). A listener that opens a
     * modal dialog does not return until the dialog closes; Swing keeps dispatching events in a nested loop
     * meanwhile, so reads still work, and this returns {@code status: pending} after {@link #ACTION_WAIT_MS}.
     */
    static Map<String, Object> interact(final Callable<Map<String, Object>> task) {
        if (EventQueue.isDispatchThread()) {
            return call(task);
        }
        final Object[] result = new Object[1];
        final Throwable[] failure = new Throwable[1];
        final CountDownLatch done = new CountDownLatch(1);
        final AtomicBoolean abandoned = new AtomicBoolean();
        EventQueue.invokeLater(new Runnable() {
            @Override
            public void run() {
                try {
                    result[0] = task.call();
                } catch (Throwable t) {
                    failure[0] = t;
                    if (abandoned.get()) {
                        // the caller got "pending" and no longer waits; the failure would otherwise vanish
                        System.err.println("[swingpilot] pending action failed later: " + t);
                    }
                } finally {
                    done.countDown();
                }
            }
        });
        try {
            if (!done.await(actionTimeoutMs(), TimeUnit.MILLISECONDS)) {
                abandoned.set(true);
                return pending();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new SwingPilotException(500, Codes.INTERRUPTED, "interrupted");
        }
        Throwable t = failure[0];
        if (t instanceof SwingPilotException) {
            throw (SwingPilotException) t;
        }
        if (t instanceof NumberFormatException) {
            throw new SwingPilotException(400, Codes.INVALID_NUMBER, "invalid number: " + t.getMessage());
        }
        if (t != null) {
            throw new SwingPilotException(500, Codes.ACTION_FAILED, "Action failed: " + t);
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> value = (Map<String, Object>) result[0];
        return value;
    }

    static final long DIALOG_QUERY_MS = 1000;

    /**
     * The answer for an action that has not returned. A modal dialog keeps a nested event loop running, so its
     * title, text and buttons can still be read; they go into the answer, so an agent sees the dialog (often an
     * error) before it sends the next action.
     */
    static Map<String, Object> pending() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("status", "pending");
        List<Map<String, Object>> dialogs = null;
        try {
            dialogs = query(new Callable<List<Map<String, Object>>>() {
                @Override
                public List<Map<String, Object>> call() {
                    return WindowInfo.modalDialogs();
                }
            }, DIALOG_QUERY_MS);
        } catch (SwingPilotException e) {
            // the EDT is busy in a listener, not in a dialog
        }
        if (dialogs != null && !dialogs.isEmpty()) {
            result.put("pendingReason", "modal-dialog");
            result.put("dialogs", dialogs);
            result.put("hint", "The action opened a modal dialog and is waiting for it. Read the dialog and answer it "
                    + "(click one of its buttons) before any other action.");
        } else {
            result.put("pendingReason", "listener");
            result.put("hint", "The event dispatch thread is still inside the action, probably a modal dialog or a "
                    + "long-running listener. Call list_windows or screenshot to see what is open.");
        }
        return result;
    }

    /** The component of a selector, and how many the selector matched when the caller did not pick one. */
    static final class Resolved {
        final Component component;
        private final int ambiguous;

        Resolved(Component component, int ambiguous) {
            this.component = component;
            this.ambiguous = ambiguous;
        }

        /** Adds {@code matches} and {@code warning} when the first of several matches was used. */
        void warn(Map<String, Object> result) {
            if (ambiguous > 1) {
                result.put("matches", ambiguous);
                result.put("warning", "Selector matched " + ambiguous + " components, used the first one. "
                        + "Add name=, text=, label=, within= or nth=<index> to be specific, or call swing_find.");
            }
        }
    }

    /**
     * The one way for actions to find their component: several matches without {@code nth} are a warning, or
     * NODE_AMBIGUOUS in strict mode. Must be called on the EDT.
     */
    static Resolved resolve(String selector, String within, String nth) {
        return resolved(selector, within, nth, Selectors.findAll(selector, within));
    }

    static Resolved resolved(String selector, String within, String nth, List<Component> all) {
        Component c = Selectors.pickMatch(selector, all, nth);
        if (all.size() < 2 || !Config.isBlank(nth)) {
            return new Resolved(c, 0);
        }
        if (strictSelectors()) {
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("selector", selector);
            details.put("within", within);
            details.put("nth", nth);
            details.put("matches", all.size());
            details.put("candidates", Selectors.candidates(all, 5));
            details.put("hint", "Use a more specific selector, nth=<index>, or call swing_find to list them.");
            throw new SwingPilotException(409, Codes.NODE_AMBIGUOUS, "Selector '" + selector + "' matches "
                    + all.size() + " components: " + Selectors.describe(all, 5)
                    + ". Use a more specific selector, nth=<index>, or call swing_find to list them.", details);
        }
        return new Resolved(c, all.size());
    }

    /**
     * Resolves the component, checks it (visible, enabled, ambiguity, deny list) and runs the action in one
     * step on the EDT, so the checks see the same components the action works on.
     */
    static Map<String, Object> action(final String selector, final String within, final String nth,
            final boolean requireVisible, final boolean requireEnabled, final Action action) {
        return interact(new Callable<Map<String, Object>>() {
            @Override
            public Map<String, Object> call() throws Exception {
                Resolved resolved = resolve(selector, within, nth);
                Component c = resolved.component;
                if (requireVisible && !c.isShowing()) {
                    throw new SwingPilotException(409, Codes.NODE_HIDDEN, "Component '" + selector + "' is not on screen");
                }
                if (requireEnabled && !c.isEnabled()) {
                    throw new SwingPilotException(409, Codes.NODE_DISABLED, "Component '" + selector + "' is disabled");
                }
                DenyList.checkDenied(selector, c);
                action.run(c);
                Map<String, Object> result = new LinkedHashMap<>();
                result.put("status", "done");
                result.put("node", NodeInfo.info(c));
                resolved.warn(result);
                return result;
            }
        });
    }

    /** Fixed when the endpoint starts, like the other switches; without an endpoint read from the configuration. */
    static boolean strictSelectors() {
        Boolean strict = Policy.strictSelectors();
        return strict != null ? strict : Config.strictSelectors(Collections.<String, String>emptyMap());
    }

    /** Waits until the EDT has processed what was queued when the call arrived. */
    static Map<String, Object> idle() {
        query(new Callable<Object>() {
            @Override
            public Object call() {
                return null;
            }
        });
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("status", "done");
        return result;
    }

    private static <T> T call(Callable<T> task) {
        try {
            return task.call();
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    /** Errors stay errors, so the endpoint reports them as INTERNAL_ERROR with their real type. */
    private static void rethrow(Throwable t) {
        if (t instanceof RuntimeException) {
            throw (RuntimeException) t;
        }
        if (t instanceof Error) {
            throw (Error) t;
        }
        throw new RuntimeException(t);
    }
}
