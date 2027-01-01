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

import java.awt.Component;
import java.awt.EventQueue;
import java.io.IOException;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.JButton;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class EdtTest {

    @Test
    public void actionTimeoutIsConfigurableAndClamped() {
        try {
            System.setProperty("swingpilot.actionTimeoutMs", "50");
            assertEquals(100, Edt.actionTimeoutMs());
            System.setProperty("swingpilot.actionTimeoutMs", "5000");
            assertEquals(5000, Edt.actionTimeoutMs());
            System.setProperty("swingpilot.actionTimeoutMs", "nonsense");
            assertEquals(Edt.ACTION_WAIT_MS, Edt.actionTimeoutMs());
        } finally {
            System.clearProperty("swingpilot.actionTimeoutMs");
        }
    }

    @Test
    public void targetWaitIsConfigurablePerCallAndClamped() {
        Map<String, String> p = new HashMap<>();
        assertEquals(Edt.TARGET_WAIT_MS, Params.waitMs(p));
        p.put("waitMs", "0");
        assertEquals(0, Params.waitMs(p));
        p.put("waitMs", "-20");
        assertEquals(0, Params.waitMs(p));
        p.put("waitMs", "250");
        assertEquals(250, Params.waitMs(p));
        p.put("waitMs", "999999");
        assertEquals(Edt.MAX_TARGET_WAIT_MS, Params.waitMs(p));
        p.put("waitMs", "soon");
        try {
            Params.waitMs(p);
            fail("malformed waitMs must be rejected");
        } catch (NumberFormatException expected) {
            // reported as INVALID_NUMBER by the endpoint
        }
    }

    @Test
    public void anActionWaitsForAMissingTargetAndReportsWhyNothingRan() {
        final AtomicInteger runs = new AtomicInteger();
        long start = System.nanoTime();
        try {
            Edt.action("missing", null, null, false, false, 150, new Edt.Action() {
                @Override
                public void run(Component c) {
                    runs.incrementAndGet();
                }
            });
            fail("the target never existed");
        } catch (SwingPilotException e) {
            assertEquals(404, e.status);
            assertEquals("NODE_NOT_FOUND", e.code);
            assertEquals(false, e.details.get("executed"));
            assertEquals("not-found", e.details.get("reason"));
        }
        long tookMs = (System.nanoTime() - start) / 1000000;
        assertTrue("waited " + tookMs + " ms", tookMs >= 100);
        assertEquals(0, runs.get());
    }

    @Test
    public void ambiguousSelectorsWarnAndStrictModeRejects() {
        final JButton first = new JButton("a");
        final List<Component> two = Arrays.<Component>asList(first, new JButton("b"));
        Edt.Resolved r = resolve(two, null);
        assertSame(first, r.component);
        Map<String, Object> result = new HashMap<>();
        r.warn(result);
        assertEquals(2, result.get("matches"));
        assertTrue(String.valueOf(result.get("warning")).contains("used the first one"));
        for (Edt.Resolved clear : Arrays.asList(resolve(two, "1"), resolve(two.subList(0, 1), null))) {
            result.clear();
            clear.warn(result);
            assertTrue(result.toString(), result.isEmpty());
        }
        System.setProperty("swingpilot.strictSelectors", "true");
        try {
            assertSame(first, resolve(two, "0").component);
            resolve(two, null);
            fail();
        } catch (SwingPilotException e) {
            assertEquals("NODE_AMBIGUOUS", e.code);
            assertEquals(409, e.status);
        } finally {
            System.clearProperty("swingpilot.strictSelectors");
        }
    }

    private static Edt.Resolved resolve(final List<Component> matches, final String nth) {
        return Edt.query(new Callable<Edt.Resolved>() {
            @Override
            public Edt.Resolved call() {
                return Edt.resolved("JButton", null, nth, matches);
            }
        });
    }

    @Test
    public void runsTheTaskOnTheEventDispatchThread() {
        assertTrue(Edt.query(new Callable<Boolean>() {
            @Override
            public Boolean call() {
                return EventQueue.isDispatchThread();
            }
        }));
    }

    @Test
    public void runsDirectlyWhenAlreadyOnTheEventDispatchThread() throws Exception {
        final Object[] inner = new Object[1];
        EventQueue.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                inner[0] = Edt.query(new Callable<String>() {
                    @Override
                    public String call() {
                        return "direct";
                    }
                });
            }
        });
        assertEquals("direct", inner[0]);
    }

    @Test
    public void passesRuntimeExceptionsAndErrorsThrough() {
        final IllegalStateException runtime = new IllegalStateException("boom");
        try {
            Edt.query(new Callable<Object>() {
                @Override
                public Object call() {
                    throw runtime;
                }
            });
            fail();
        } catch (IllegalStateException e) {
            assertSame(runtime, e);
        }
        final NoClassDefFoundError error = new NoClassDefFoundError("missing");
        try {
            Edt.query(new Callable<Object>() {
                @Override
                public Object call() {
                    throw error;
                }
            });
            fail();
        } catch (NoClassDefFoundError e) {
            assertSame(error, e);
        }
    }

    @Test
    public void wrapsCheckedExceptions() {
        try {
            Edt.query(new Callable<Object>() {
                @Override
                public Object call() throws IOException {
                    throw new IOException("io");
                }
            });
            fail();
        } catch (RuntimeException e) {
            assertTrue(e.getCause() instanceof IOException);
        }
    }
}
