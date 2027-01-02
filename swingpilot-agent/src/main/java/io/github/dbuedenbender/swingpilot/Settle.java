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

import java.awt.Window;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;

/**
 * {@code settleMs} on write operations: many applications open their dialogs later through
 * {@code invokeLater}, after the listener of the action has returned. The action then answers {@code done}
 * although a modal dialog is about to block the UI. With {@code settleMs > 0} the endpoint looks for modal
 * dialogs that were not open before and answers as soon as there is one; without one it waits that long.
 *
 * <p>Write operations also return the updated screen: {@code view=changes} (default) compares the compact
 * screen text before and after the action, {@code view=full} returns the full compact text and
 * {@code view=none} leaves it out. The snapshot is taken after {@code settleMs}, so late updates are included.
 */
final class Settle {

    static final int MAX_SETTLE_MS = 10000;
    static final int VIEW_MAX_DEPTH = 50;
    static final int VIEW_LIMIT = 500;
    /** A busy event thread must not make the before-snapshot outlast the action's own time limits. */
    private static final long BEFORE_VIEW_TIMEOUT_MS = 1000;
    private static final long POLL_MS = 50;

    private enum View { NONE, CHANGES, FULL }

    private Settle() {
    }

    static Map<String, Object> apply(Operations.Operation op, Map<String, String> p) {
        rememberSensitive(p);
        Dialogs.Plan plan = op.kind == Operations.Kind.WRITE && !"dialog".equals(op.name)
                ? Dialogs.actionPlan(p) : null;
        if (plan != null) {
            Dialogs.precheck(plan);
        }
        Dialogs.setPlan(plan);
        try {
            return UncaughtExceptions.attach(run(op, p));
        } finally {
            Dialogs.clearPlan();
        }
    }

    private static Map<String, Object> run(Operations.Operation op, Map<String, String> p) {
        boolean write = op.kind == Operations.Kind.WRITE;
        int settleMs = write ? Params.intParam(p, "settleMs", 0, 0, MAX_SETTLE_MS) : 0;
        View view = write ? viewMode(p) : View.NONE;
        boolean explicitView = write && !Config.isBlank(p.get("view"));
        String before = null;
        if (view == View.CHANGES) {
            try {
                before = Edt.query(new Callable<String>() {
                    @Override
                    public String call() {
                        return TextView.formatAll(VIEW_MAX_DEPTH, VIEW_LIMIT);
                    }
                }, BEFORE_VIEW_TIMEOUT_MS);
            } catch (SwingPilotException e) {
                if (!Edt.noAnswer(e)) {
                    throw e;
                }
                view = View.NONE;
            }
        }
        if (settleMs == 0) {
            return addView(op.handler.apply(p), view, before, explicitView);
        }
        final Set<Window> beforeDialogs = Edt.query(new Callable<Set<Window>>() {
            @Override
            public Set<Window> call() {
                return WindowInfo.modalWindows();
            }
        });
        Map<String, Object> result = op.handler.apply(p);
        if (!"done".equals(result.get("status"))) {
            return result;
        }
        result = waitForDialogs(result, settleMs, new Callable<List<Map<String, Object>>>() {
            @Override
            public List<Map<String, Object>> call() {
                return WindowInfo.modalDialogs(beforeDialogs);
            }
        });
        return addView(result, view, before, explicitView);
    }

    private static View viewMode(Map<String, String> p) {
        String raw = p.get("view");
        if (Config.isBlank(raw)) {
            return View.CHANGES;
        }
        String v = raw.trim().toLowerCase(Locale.ROOT);
        if ("changes".equals(v)) {
            return View.CHANGES;
        }
        if ("full".equals(v)) {
            return View.FULL;
        }
        if ("none".equals(v)) {
            return View.NONE;
        }
        throw new SwingPilotException(400, Codes.INVALID_VALUE,
                "view must be changes, full or none, not '" + raw + "'");
    }

    /** Compact text of all showing windows, read on the event dispatch thread. */
    private static String snapshot() {
        return Edt.query(new Callable<String>() {
            @Override
            public String call() {
                return TextView.formatAll(VIEW_MAX_DEPTH, VIEW_LIMIT);
            }
        });
    }

    /**
     * Adds the updated screen to a finished action. A read that fails after the action ran becomes a warning:
     * an error would say {@code executed: false} about an action that happened.
     */
    private static Map<String, Object> addView(Map<String, Object> result, View view, String before,
            boolean explicitView) {
        if (view == View.NONE || !"done".equals(result.get("status"))) {
            return result;
        }
        try {
            String after = snapshot();
            Map<String, Object> details = new LinkedHashMap<>();
            if (view == View.FULL) {
                if (after.isEmpty() && !explicitView) {
                    return result;
                }
                details.put("view", after);
            } else {
                if (before == null || before.isEmpty() && after.isEmpty() && !explicitView) {
                    return result;
                }
                details.put("view", ScreenDiff.diff(before, after));
            }
            return Edt.addDetails(result, details);
        } catch (SwingPilotException e) {
            if (!Edt.noAnswer(e)) {
                throw e;
            }
            Map<String, Object> warning = new LinkedHashMap<>();
            warning.put("warning", "The action was executed, but the updated screen could not be read afterwards ("
                    + e.code + "). Do not repeat the action; check the state of the UI.");
            return Edt.addDetails(result, warning);
        }
    }

    /** Values marked sensitive in a request must not appear in an uncaught exception report later. */
    private static void rememberSensitive(Map<String, String> p) {
        String flag = p.get("sensitive");
        if (flag != null && "true".equalsIgnoreCase(flag.trim())) {
            UncaughtExceptions.rememberSensitive(p.get("text"));
            UncaughtExceptions.rememberSensitive(p.get("value"));
        }
    }

    static Map<String, Object> waitForDialogs(Map<String, Object> result, int settleMs,
            final Callable<List<Map<String, Object>>> lateDialogs) {
        Callable<Map<String, Object>> look = new Callable<Map<String, Object>>() {
            @Override
            public Map<String, Object> call() throws Exception {
                List<Map<String, Object>> late = lateDialogs.call();
                if (late.isEmpty()) {
                    return Collections.emptyMap();
                }
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("dialogs", late);
                m.put("hint", "A modal dialog opened after the action had returned. Read it and answer it (click one of "
                        + "its buttons) before any other action.");
                return m;
            }
        };
        long end = System.nanoTime() + settleMs * 1000000L;
        try {
            for (long left = settleMs; left > 0; left = millisUntil(end)) {
                Map<String, Object> found = Edt.query(look, left);
                if (!found.isEmpty()) {
                    return Edt.addDetails(result, found);
                }
                Thread.sleep(Math.max(0, Math.min(POLL_MS, millisUntil(end))));
            }
        } catch (InterruptedException e) {
            // the action has run, so this must not become an error; withDetails turns it into a warning
            Thread.currentThread().interrupt();
        } catch (SwingPilotException e) {
            if (!Edt.noAnswer(e)) {
                throw e;
            }
            // a listener keeps the EDT busy; the last look waits longer for it
        }
        return Edt.withDetails(result, look);
    }

    /** Rounded up, so the whole time is waited. */
    private static long millisUntil(long end) {
        return (end - System.nanoTime() + 999999) / 1000000;
    }
}
