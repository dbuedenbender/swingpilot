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

import org.junit.Test;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** Parameter checks of the drag operation that run before any window or component is needed. */
public class DragHeadlessTest {

    private static Map<String, String> params(String... pairs) {
        Map<String, String> p = new LinkedHashMap<>();
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            p.put(pairs[i], pairs[i + 1]);
        }
        return p;
    }

    private static SwingPilotException fails(String... pairs) {
        try {
            Operations.get("drag").handler.apply(params(pairs));
            fail("expected an error");
            return null;
        } catch (SwingPilotException e) {
            return e;
        }
    }

    @Test
    public void dragIsAWriteOperation() {
        assertTrue(Operations.names(Operations.Kind.WRITE).contains("drag"));
        assertEquals(Operations.Kind.WRITE, Operations.get("drag").kind);
    }

    @Test
    public void dragValidatesSourceDestinationAndModeBeforeWaiting() {
        assertEquals(Codes.BAD_REQUEST, fails("dx", "20").code);
        assertEquals(Codes.BAD_REQUEST, fails("source", "slider").code);
        assertEquals(Codes.BAD_REQUEST, fails("selector", "slider").code);
        assertEquals(Codes.INVALID_VALUE, fails("source", "slider", "dx", "20", "mode", "fire").code);
        assertEquals(Codes.INVALID_VALUE, fails("source", "slider", "target", "other", "mode", "mouse").code);
        assertEquals(Codes.INVALID_VALUE, fails("source", "slider", "dx", "20", "action", "link").code);
    }

    @Test
    public void dragRejectsAMalformedStepCount() {
        try {
            Operations.get("drag").handler.apply(params("source", "slider", "dx", "20", "steps", "many"));
            fail("expected a number error");
        } catch (NumberFormatException e) {
            // reported as INVALID_NUMBER by the endpoint
        }
        // a valid request with waitMs=0 reaches the resolver, which reports no window when there is none
        SwingPilotException none = fails("source", "slider", "dx", "20", "waitMs", "0");
        assertTrue(none.code, Codes.NODE_NOT_FOUND.equals(none.code) || Codes.WINDOW_NOT_FOUND.equals(none.code));
    }

    @Test
    public void dragAcceptsTheSelectorAliasAndModeUser() {
        // only the validation path is checked without a display; the alias is resolved like source
        try {
            Map<String, String> p = new LinkedHashMap<>(Collections.singletonMap("selector", "slider"));
            p.put("dx", "20");
            p.put("mode", "user");
            p.put("waitMs", "0");
            Operations.get("drag").handler.apply(p);
            fail("expected no window");
        } catch (SwingPilotException e) {
            assertTrue(e.code, Codes.NODE_NOT_FOUND.equals(e.code) || Codes.WINDOW_NOT_FOUND.equals(e.code));
        }
    }
}
