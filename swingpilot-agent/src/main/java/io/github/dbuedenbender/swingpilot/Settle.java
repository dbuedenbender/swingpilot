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
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;

/**
 * {@code settleMs} on write operations: many applications open their dialogs later through
 * {@code invokeLater}, after the listener of the action has returned. The action then answers {@code done}
 * although a modal dialog is about to block the UI. With {@code settleMs > 0} the endpoint looks for modal
 * dialogs that were not open before and answers as soon as there is one; without one it waits that long.
 */
final class Settle {

    static final int MAX_SETTLE_MS = 10000;
    private static final long POLL_MS = 50;

    private Settle() {
    }

    static Map<String, Object> apply(Operations.Operation op, Map<String, String> p) {
        rememberSensitive(p);
        return UncaughtExceptions.attach(run(op, p));
    }

    private static Map<String, Object> run(Operations.Operation op, Map<String, String> p) {
        int settleMs = op.kind == Operations.Kind.WRITE ? Params.intParam(p, "settleMs", 0, 0, MAX_SETTLE_MS) : 0;
        if (settleMs == 0) {
            return op.handler.apply(p);
        }
        final Set<Window> before = Edt.query(new Callable<Set<Window>>() {
            @Override
            public Set<Window> call() {
                return WindowInfo.modalWindows();
            }
        });
        Map<String, Object> result = op.handler.apply(p);
        if (!"done".equals(result.get("status"))) {
            return result;
        }
        return waitForDialogs(result, settleMs, new Callable<List<Map<String, Object>>>() {
            @Override
            public List<Map<String, Object>> call() {
                return WindowInfo.modalDialogs(before);
            }
        });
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
