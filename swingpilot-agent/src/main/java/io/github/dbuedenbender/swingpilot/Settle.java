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
 * although a modal dialog is about to block the UI. With {@code settleMs > 0} the endpoint waits that long
 * after a {@code done}, lets the event queue run and reports modal dialogs that were not open before.
 */
final class Settle {

    static final int MAX_SETTLE_MS = 10000;

    private Settle() {
    }

    static Map<String, Object> apply(Operations.Operation op, Map<String, String> p) {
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
        try {
            Thread.sleep(settleMs);
        } catch (InterruptedException e) {
            // the action has run, so this must not become an error; withDetails turns it into a warning
            Thread.currentThread().interrupt();
        }
        return Edt.withDetails(result, new Callable<Map<String, Object>>() {
            @Override
            public Map<String, Object> call() {
                List<Map<String, Object>> late = WindowInfo.modalDialogs(before);
                if (late.isEmpty()) {
                    return Collections.emptyMap();
                }
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("dialogs", late);
                m.put("hint", "A modal dialog opened after the action had returned. Read it and answer it (click one of "
                        + "its buttons) before any other action.");
                return m;
            }
        });
    }
}
