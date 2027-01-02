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
import java.awt.Window;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicReference;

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

    /** A query that has not started in time is cancelled, so it cannot move a viewport later. */
    static <T> T query(Callable<T> work, long timeoutMs) {
        if (EventQueue.isDispatchThread()) {
            return call(work);
        }
        EdtTask<T> task = new EdtTask<>(work);
        EventQueue.invokeLater(task);
        if (!await(task, timeoutMs, "the query") && !task.isFinished()) {
            throw new SwingPilotException(504, Codes.EDT_TIMEOUT,
                    "event dispatch thread did not finish the query within " + timeoutMs + " ms");
        }
        if (task.failure() != null) {
            rethrow(task.failure());
        }
        return task.result();
    }

    /**
     * True when the task has finished, false when it is running. A task that has not started, because the EDT is
     * busy with something else, is cancelled and reported as not executed.
     */
    private static boolean await(EdtTask<?> task, long timeoutMs, String what) {
        try {
            if (task.await(timeoutMs)) {
                return true;
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            if (task.cancel()) {
                throw new SwingPilotException(500, Codes.INTERRUPTED, "interrupted before " + what + " started",
                        notExecuted());
            }
            throw new SwingPilotException(500, Codes.INTERRUPTED, "interrupted while " + what
                    + " was running; its outcome is unknown");
        }
        if (task.cancel()) {
            throw new SwingPilotException(504, Codes.EDT_TIMEOUT, "event dispatch thread did not respond within "
                    + timeoutMs + " ms; " + what + " was cancelled before it started and will not run", notExecuted());
        }
        return false;
    }

    private static Map<String, Object> notExecuted() {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("executed", false);
        details.put("hint", "Nothing was executed, so repeating the call is safe. Another listener keeps the event "
                + "dispatch thread busy; wait for it first.");
        return details;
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

    private static final long ACTION_POLL_MS = 20;

    /**
     * Like {@link #query}, for work that fires listeners (buttons, menu items, keys). A listener that opens a
     * modal dialog does not return until the dialog closes; Swing keeps dispatching events in a nested loop
     * meanwhile, so reads and further actions still work. As soon as a modal dialog that was not open before the
     * action is showing, this returns {@code status: pending} with an {@code actionId} and the dialog details.
     * A listener that is busy without opening a dialog is waited for up to {@link #actionTimeoutMs()} first. An
     * action that has not started by then is cancelled and fails with {@code EDT_TIMEOUT} and
     * {@code executed: false}.
     */
    static Map<String, Object> interact(final Callable<Map<String, Object>> work) {
        if (EventQueue.isDispatchThread()) {
            return call(work);
        }
        final Dialogs.Plan plan = Dialogs.currentPlan();
        final AtomicReference<Set<Window>> before = new AtomicReference<>();
        EdtTask<Map<String, Object>> task = new EdtTask<>(new Callable<Map<String, Object>>() {
            @Override
            public Map<String, Object> call() throws Exception {
                before.set(WindowInfo.modalWindows());
                return work.call();
            }
        });
        EventQueue.invokeLater(task);
        long timeoutMs = actionTimeoutMs();
        long deadline = System.nanoTime() + timeoutMs * 1000000L;
        List<Map<String, Object>> opened = null;
        Map<String, Object> answered = null;
        try {
            while (!task.isFinished()) {
                long left = millisUntil(deadline);
                if (left <= 0) {
                    break;
                }
                if (task.await(Math.min(ACTION_POLL_MS, left))) {
                    break;
                }
                Set<Window> baseline = before.get();
                if (baseline == null) {
                    // the action has not started yet; an already open dialog is not its doing
                    continue;
                }
                List<Map<String, Object>> dialogs = newDialogs(baseline, millisUntil(deadline));
                if (task.isFinished()) {
                    break;
                }
                if (!dialogs.isEmpty()) {
                    if (plan == null) {
                        opened = dialogs;
                        break;
                    }
                    if (answered == null) {
                        answered = Dialogs.answerNewDialog(baseline, plan);
                        if (answered != null) {
                            deadline = System.nanoTime() + timeoutMs * 1000000L;
                        }
                    }
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            if (task.cancel()) {
                throw new SwingPilotException(500, Codes.INTERRUPTED, "interrupted before the action started",
                        notExecuted());
            }
            throw new SwingPilotException(500, Codes.INTERRUPTED,
                    "interrupted while the action was running; its outcome is unknown");
        }
        if (opened != null) {
            String id = task.follow();
            if (id != null) {
                return pending(id, before.get(), opened);
            }
        } else if (!task.isFinished()) {
            if (task.cancel()) {
                throw new SwingPilotException(504, Codes.EDT_TIMEOUT, "event dispatch thread did not respond within "
                        + timeoutMs + " ms; the action was cancelled before it started and will not run", notExecuted());
            }
            String id = task.follow();
            if (id != null) {
                return pending(id, before.get());
            }
        }
        Throwable t = task.failure();
        if (t != null) {
            if (t instanceof SwingPilotException) {
                throw (SwingPilotException) t;
            }
            if (t instanceof NumberFormatException) {
                throw new SwingPilotException(400, Codes.INVALID_NUMBER, "invalid number: " + t.getMessage());
            }
            throw new SwingPilotException(500, Codes.ACTION_FAILED, "Action failed: " + t);
        }
        Map<String, Object> result = task.result();
        if (plan != null) {
            if (result != null && result.get(WAITING_KEY) instanceof Problem) {
                return result;
            }
            if (answered == null) {
                answered = waitForLateDialog(before.get(), plan, timeoutMs);
                if (answered == null) {
                    Map<String, Object> details = new LinkedHashMap<>();
                    details.put("executed", Boolean.TRUE);
                    details.put("hint", "The action ran but opened no modal dialog; check the screen before repeating "
                            + "it.");
                    throw new SwingPilotException(409, Codes.DIALOG_NOT_FOUND,
                            "the action did not open a modal dialog", details);
                }
            }
            try {
                idle();
            } catch (SwingPilotException e) {
                if (!noAnswer(e)) {
                    throw e;
                }
            }
            return Dialogs.attach(result, answered);
        }
        return result;
    }

    /** Waits up to {@code timeoutMs} for a dialog that the application opens through invokeLater. */
    private static Map<String, Object> waitForLateDialog(final Set<Window> before, final Dialogs.Plan plan,
            long timeoutMs) {
        long deadline = System.nanoTime() + Math.max(1, timeoutMs) * 1000000L;
        while (true) {
            boolean present;
            try {
                final long wait = Math.max(1, millisUntil(deadline));
                present = query(new Callable<Boolean>() {
                    @Override
                    public Boolean call() {
                        return Boolean.valueOf(Dialogs.hasNewDialog(before));
                    }
                }, wait).booleanValue();
            } catch (SwingPilotException e) {
                if (!noAnswer(e)) {
                    throw e;
                }
                present = false;
            }
            if (present) {
                Map<String, Object> info = Dialogs.answerNewDialog(before, plan);
                if (info != null) {
                    return info;
                }
            }
            long left = millisUntil(deadline);
            if (left <= 0) {
                return null;
            }
            try {
                Thread.sleep(Math.min(ACTION_POLL_MS, left));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                Map<String, Object> details = new LinkedHashMap<>();
                details.put("executed", Boolean.TRUE);
                throw new SwingPilotException(500, Codes.INTERRUPTED,
                        "interrupted while waiting for the dialog the action opens", details);
            }
        }
    }

    /**
     * Adds what a follow-up query finds (e.g. the items of an opened menu) to the answer of an action that is
     * done. When the query cannot run, the answer stays "done" with a warning: an error would say
     * {@code executed: false} about an action that was executed.
     */
    static Map<String, Object> withDetails(Map<String, Object> result, Callable<Map<String, Object>> details) {
        return withDetails(result, details, QUERY_TIMEOUT_MS);
    }

    static Map<String, Object> withDetails(Map<String, Object> result, Callable<Map<String, Object>> details,
            long timeoutMs) {
        if (!"done".equals(result.get("status"))) {
            return result;
        }
        Map<String, Object> found;
        try {
            found = query(details, timeoutMs);
        } catch (SwingPilotException e) {
            if (!noAnswer(e)) {
                throw e;
            }
            found = Collections.<String, Object>singletonMap("warning", "The action was executed, but the UI could not be "
                    + "read afterwards (" + e.code + "). Do not repeat the action; check the state of the UI.");
        }
        return addDetails(result, found);
    }

    /** The query got no answer from the event dispatch thread, as opposed to an answer that is an error. */
    static boolean noAnswer(SwingPilotException e) {
        return Codes.EDT_TIMEOUT.equals(e.code) || Codes.INTERRUPTED.equals(e.code);
    }

    /** A copy of the answer with the details; a second warning is appended to the first. */
    static Map<String, Object> addDetails(Map<String, Object> result, Map<String, Object> found) {
        Map<String, Object> answer = new LinkedHashMap<>(result);
        for (Map.Entry<String, Object> e : found.entrySet()) {
            Object earlier = "warning".equals(e.getKey()) ? answer.get("warning") : null;
            answer.put(e.getKey(), earlier == null ? e.getValue() : earlier + " " + e.getValue());
        }
        return answer;
    }

    static final long DIALOG_QUERY_MS = 1000;

    private static List<Map<String, Object>> newDialogs(final Set<Window> before, long timeoutMs)
            throws InterruptedException {
        try {
            return query(new Callable<List<Map<String, Object>>>() {
                @Override
                public List<Map<String, Object>> call() {
                    return WindowInfo.modalDialogs(before);
                }
            }, Math.max(1, timeoutMs));
        } catch (SwingPilotException e) {
            if (Codes.INTERRUPTED.equals(e.code)) {
                Thread.currentThread().interrupt();
                throw new InterruptedException();
            }
            if (!noAnswer(e)) {
                throw e;
            }
            // the EDT is busy in a listener, not in a dialog
            return Collections.emptyList();
        }
    }

    /** Rounded up, so the whole time is waited. */
    private static long millisUntil(long end) {
        return (end - System.nanoTime() + 999999) / 1000000;
    }

    /**
     * The answer for an action that has not returned. A modal dialog keeps a nested event loop running, so its
     * title, text and buttons can still be read; they go into the answer, so an agent sees the dialog (often an
     * error) before it sends the next action.
     */
    static Map<String, Object> pending(String actionId) {
        return pending(actionId, Collections.<Window>emptySet(), null);
    }

    private static Map<String, Object> pending(String actionId, Set<Window> before) {
        return pending(actionId, before, null);
    }

    private static Map<String, Object> pending(String actionId, Set<Window> before,
            List<Map<String, Object>> knownDialogs) {
        final Set<Window> exclude = before == null ? Collections.<Window>emptySet() : before;
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("status", "pending");
        result.put("actionId", actionId);
        List<Map<String, Object>> dialogs = knownDialogs;
        if (dialogs == null) {
            try {
                dialogs = query(new Callable<List<Map<String, Object>>>() {
                    @Override
                    public List<Map<String, Object>> call() {
                        return WindowInfo.modalDialogs(exclude);
                    }
                }, DIALOG_QUERY_MS);
            } catch (SwingPilotException e) {
                // the EDT is busy in a listener, not in a dialog
            }
        }
        if (dialogs != null && !dialogs.isEmpty()) {
            result.put("pendingReason", "modal-dialog");
            result.put("dialogs", dialogs);
            result.put("hint", "The action opened a modal dialog and is waiting for it. Read the dialog and answer it "
                    + "(click one of its buttons) before any other action. Do not repeat the action.");
        } else {
            result.put("pendingReason", "listener");
            result.put("hint", "The event dispatch thread is still inside the action, probably a modal dialog or a "
                    + "long-running listener. Do not repeat it: ask actionStatus (swing_action_status) with this actionId "
                    + "for its outcome, and list the windows or take a screenshot to see what is open.");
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

    /** How long an action waits for its target to exist, be visible, enabled and unobstructed by default. */
    static final long TARGET_WAIT_MS = 2000;
    static final long MAX_TARGET_WAIT_MS = 10000;
    private static final long TARGET_POLL_MS = 50;
    private static final String WAITING_KEY = "\u0000swingpilot-waiting";

    /**
     * Resolves the component, checks it (visible, enabled, ambiguity, deny list) and runs the action in one
     * step on the EDT, so the checks see the same components the action works on.
     */
    static Map<String, Object> action(final String selector, final String within, final String nth,
            final boolean requireVisible, final boolean requireEnabled, final Action action) {
        return action(selector, within, nth, requireVisible, requireEnabled, TARGET_WAIT_MS, action);
    }

    /**
     * Like {@link #action(String, String, String, boolean, boolean, Action)}, waiting up to {@code waitMs} for
     * the target to exist, be visible and enabled and for no modal dialog or busy glass pane to block it. The
     * waiting happens on the calling (HTTP) thread; each attempt runs on the EDT in one step with the checks.
     */
    static Map<String, Object> action(final String selector, final String within, final String nth,
            final boolean requireVisible, final boolean requireEnabled, final long waitMs, final Action action) {
        return waitForTarget(waitMs, new Callable<Map<String, Object>>() {
            @Override
            public Map<String, Object> call() throws Exception {
                Resolved resolved;
                try {
                    resolved = resolve(selector, within, nth);
                } catch (SwingPilotException e) {
                    if (Codes.NODE_NOT_FOUND.equals(e.code)) {
                        return waiting(Problem.of(e, "not-found"));
                    }
                    throw e;
                }
                Component c = resolved.component;
                DenyList.checkDenied(selector, c);
                Problem problem = readiness(c, selector);
                if (problem != null) {
                    return waiting(problem);
                }
                action.run(c);
                Map<String, Object> result = new LinkedHashMap<>();
                result.put("status", "done");
                result.put("node", NodeInfo.info(c));
                resolved.warn(result);
                return result;
            }
        });
    }

    /** Why a target was not ready to take input; retried until the wait limit. */
    static final class Problem {
        final int status;
        final String code;
        final String message;
        final String reason;
        final Map<String, Object> details;

        Problem(int status, String code, String message, String reason, Map<String, Object> details) {
            this.status = status;
            this.code = code;
            this.message = message;
            this.reason = reason;
            this.details = details;
        }

        static Problem of(SwingPilotException e, String reason) {
            return new Problem(e.status, e.code, e.getMessage(), reason, e.details);
        }

        SwingPilotException failure(long waitMs, long waitedMs) {
            Map<String, Object> d = new LinkedHashMap<>();
            if (details != null) {
                d.putAll(details);
            }
            d.put("executed", false);
            d.put("reason", reason);
            d.put("waitMs", waitMs);
            d.put("waitedMs", waitedMs);
            String suffix = waitedMs > 0 ? " (still not ready after " + waitedMs + " ms)" : "";
            return new SwingPilotException(status, code, message + suffix, d);
        }
    }

    /**
     * Checks that a resolved target can take input now. Hidden, disabled, modal-dialog and glass-pane states are
     * returned as problems so the caller can wait; the deny list of a blocking glass pane is still enforced.
     */
    static Problem readiness(Component c, String what) {
        if (!c.isShowing()) {
            return new Problem(409, Codes.NODE_HIDDEN, "Component '" + what + "' is not on screen", "hidden", null);
        }
        if (!c.isEnabled()) {
            return new Problem(409, Codes.NODE_DISABLED, "Component '" + what + "' is disabled", "disabled", null);
        }
        Blockers.Blocker modal = Blockers.modal(c);
        if (modal != null) {
            return new Problem(409, Codes.NODE_COVERED, "Component '" + what + "' is blocked by modal dialog '"
                    + modal.name + "'", "modal-dialog", modal.details());
        }
        Blockers.Blocker glass = Blockers.glassPane(c);
        if (glass != null) {
            DenyList.checkDenied("blocking glass pane", glass.component);
            return new Problem(409, Codes.NODE_COVERED, "Component '" + what + "' is blocked by busy glass pane '"
                    + glass.name + "'", "glass-pane", glass.details());
        }
        return null;
    }

    /** Wraps a not-ready problem in the marker map that {@link #waitForTarget} recognises. */
    static Map<String, Object> waiting(Problem problem) {
        Map<String, Object> marker = new LinkedHashMap<>();
        marker.put(WAITING_KEY, problem);
        return marker;
    }

    /**
     * Runs an action attempt on the EDT through {@link #interact}. While the attempt answers not-ready, sleeps on
     * the calling thread and retries until {@code waitMs}; the EDT is never blocked by the wait. The first answer
     * that is not a marker is returned, including a pending answer of a running action.
     */
    static Map<String, Object> waitForTarget(long waitMs, Callable<Map<String, Object>> attempt) {
        long start = System.nanoTime();
        long deadline = start + Math.max(0, waitMs) * 1000000L;
        while (true) {
            Map<String, Object> answer = interact(attempt);
            Object marker = answer.get(WAITING_KEY);
            if (!(marker instanceof Problem)) {
                return answer;
            }
            Problem last = (Problem) marker;
            if (EventQueue.isDispatchThread()) {
                throw last.failure(waitMs, 0);
            }
            long left = (deadline - System.nanoTime() + 999999L) / 1000000L;
            if (left <= 0) {
                long waited = Math.max(0, (System.nanoTime() - start) / 1000000L);
                throw last.failure(waitMs, waited);
            }
            try {
                Thread.sleep(Math.min(TARGET_POLL_MS, left));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                Map<String, Object> details = new LinkedHashMap<>();
                details.put("executed", false);
                details.put("hint", "Nothing was executed while waiting for the target; repeating the call is safe.");
                throw new SwingPilotException(500, Codes.INTERRUPTED, "interrupted while waiting for the target", details);
            }
        }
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
