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

import java.awt.EventQueue;
import java.io.IOException;
import java.util.concurrent.Callable;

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

    /** The message of a failure can quote the typed text, and stderr often ends up in a log file. */
    @Test
    public void lateFailureIsReportedWithoutItsMessage() throws Exception {
        java.io.PrintStream saved = System.err;
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        System.setProperty("swingpilot.actionTimeoutMs", "100");
        System.setErr(new java.io.PrintStream(out, true, "UTF-8"));
        try {
            for (final RuntimeException failure : new RuntimeException[]{new IllegalStateException("typed-secret"),
                new SwingPilotException(400, Codes.INVALID_VALUE, "typed-secret")}) {
                assertEquals("pending", Edt.interact(new Callable<java.util.Map<String, Object>>() {
                    @Override
                    public java.util.Map<String, Object> call() throws Exception {
                        // longer than the action timeout and the search for open dialogs
                        Thread.sleep(1500);
                        throw failure;
                    }
                }).get("status"));
                Edt.idle();
            }
        } finally {
            System.setErr(saved);
            System.clearProperty("swingpilot.actionTimeoutMs");
        }
        String log = out.toString("UTF-8");
        assertTrue(log, log.contains("IllegalStateException") && log.contains(Codes.INVALID_VALUE));
        assertTrue(log, !log.contains("typed-secret"));
    }
}
