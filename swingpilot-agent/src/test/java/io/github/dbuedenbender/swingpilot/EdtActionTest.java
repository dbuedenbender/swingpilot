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

import io.github.dbuedenbender.swingpilot.internal.Json;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.awt.EventQueue;
import java.awt.SecondaryLoop;
import java.awt.Toolkit;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** What happens to actions and queries that the event dispatch thread does not finish in time. */
public class EdtActionTest {

    private final AtomicInteger runs = new AtomicInteger();
    private CountDownLatch release = new CountDownLatch(1);

    @Before
    public void shortTimeout() {
        System.setProperty("swingpilot.actionTimeoutMs", "150");
    }

    @After
    public void releaseTheEventThread() throws Exception {
        release.countDown();
        flush();
        SwingPilotServer.stop();
        System.clearProperty("swingpilot.actionTimeoutMs");
    }

    private static void await(CountDownLatch latch) {
        try {
            assertTrue(latch.await(20, TimeUnit.SECONDS));
        } catch (InterruptedException e) {
            throw new AssertionError(e.toString());
        }
    }

    private static void flush() throws Exception {
        EventQueue.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                // everything queued before has run
            }
        });
    }

    /** Keeps the event thread busy until release, like a slow listener; returns when it is busy. */
    private void blockTheEventThread() {
        final CountDownLatch busy = new CountDownLatch(1);
        EventQueue.invokeLater(new Runnable() {
            @Override
            public void run() {
                busy.countDown();
                await(release);
            }
        });
        await(busy);
    }

    private Callable<Map<String, Object>> counting() {
        return new Callable<Map<String, Object>>() {
            @Override
            public Map<String, Object> call() {
                runs.incrementAndGet();
                return done();
            }
        };
    }

    /** An action that hangs until release and then succeeds or throws. */
    private Callable<Map<String, Object>> hanging(final Map<String, Object> result, final RuntimeException failure) {
        return new Callable<Map<String, Object>>() {
            @Override
            public Map<String, Object> call() {
                runs.incrementAndGet();
                await(release);
                if (failure != null) {
                    throw failure;
                }
                return result;
            }
        };
    }

    private static Map<String, Object> done() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("status", "done");
        return result;
    }

    private static Map<String, Object> status(Object id) {
        return Operations.get("actionStatus").handler.apply(Collections.singletonMap("id", String.valueOf(id)));
    }

    private Map<String, Object> statusAfterRelease(Object id) throws Exception {
        assertEquals("RUNNING", status(id).get("state"));
        release.countDown();
        flush();
        return status(id);
    }

    // ---------------------------------------------------------------- not started

    @Test
    public void anActionThatNeverStartedIsCancelledForGood() throws Exception {
        blockTheEventThread();
        for (int i = 0; i < 2; i++) {
            try {
                Edt.interact(counting());
                fail("the action has not started, so there is nothing pending");
            } catch (SwingPilotException e) {
                assertEquals(504, e.status);
                assertEquals("EDT_TIMEOUT", e.code);
                assertEquals(false, e.details.get("executed"));
            }
        }
        release.countDown();
        flush();
        assertEquals("a cancelled action must never run", 0, runs.get());
    }

    @Test
    public void theEndpointReportsACancelledActionOnBothPaths() throws Exception {
        SwingPilotServer.start(0, "none");
        blockTheEventThread();
        for (String[] request : new String[][]{{"/click", "selector=x"}, {"/exec", "op=click&selector=x"}}) {
            RawHttp r = RawHttp.post(request[0], request[1], "X-SwingPilot-Client: test");
            assertEquals(r.toString(), 504, r.status);
            assertTrue(r.toString(), r.hasCode("EDT_TIMEOUT"));
            Map<?, ?> details = (Map<?, ?>) ((Map<?, ?>) Json.parse(r.body)).get("details");
            assertEquals(false, details.get("executed"));
        }
    }

    @Test
    public void anInterruptedRequestCancelsItsQueuedAction() throws Exception {
        blockTheEventThread();
        Thread.currentThread().interrupt();
        try {
            Edt.interact(counting());
            fail();
        } catch (SwingPilotException e) {
            assertEquals("INTERRUPTED", e.code);
            assertEquals(false, e.details.get("executed"));
        } finally {
            assertTrue("the interrupt flag is kept", Thread.interrupted());
        }
        Thread.currentThread().interrupt();
        try {
            Edt.query(counting());
            fail();
        } catch (SwingPilotException e) {
            assertEquals("INTERRUPTED", e.code);
        } finally {
            assertTrue(Thread.interrupted());
        }
        release.countDown();
        flush();
        assertEquals(0, runs.get());
    }

    @Test
    public void aTimedOutQueryHasNoEffectLater() throws Exception {
        blockTheEventThread();
        try {
            Edt.query(counting(), 100);
            fail();
        } catch (SwingPilotException e) {
            assertEquals("EDT_TIMEOUT", e.code);
            assertEquals(false, e.details.get("executed"));
        }
        release.countDown();
        flush();
        assertEquals(0, runs.get());
    }

    @Test
    public void aTimeoutAndAStartNeverBothWin() throws Exception {
        System.setProperty("swingpilot.actionTimeoutMs", "100");
        for (int i = 0; i < 30; i++) {
            runs.set(0);
            final int delay = 95 + i % 11;
            EventQueue.invokeLater(new Runnable() {
                @Override
                public void run() {
                    try {
                        Thread.sleep(delay);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                }
            });
            boolean cancelled = false;
            try {
                Edt.interact(counting());
            } catch (SwingPilotException e) {
                assertEquals("EDT_TIMEOUT", e.code);
                cancelled = true;
            }
            flush();
            assertEquals("round " + i, cancelled ? 0 : 1, runs.get());
        }
    }

    // ---------------------------------------------------------------- running

    @Test
    public void aRunningActionIsPendingAndCanBeFollowed() throws Exception {
        Map<String, Object> node = new LinkedHashMap<>();
        node.put("type", "JTextField");
        node.put("name", "userField");
        node.put("text", "typed-secret");
        Map<String, Object> result = done();
        result.put("node", node);
        result.put("matches", 2);
        result.put("key", "pressed S");
        Map<String, Object> pending = Edt.interact(hanging(result, null));
        assertEquals("pending", pending.get("status"));
        assertTrue(String.valueOf(pending.get("hint")), String.valueOf(pending.get("hint")).contains("not repeat"));
        Object id = pending.get("actionId");
        assertTrue(String.valueOf(id), id instanceof String);

        Map<String, Object> status = statusAfterRelease(id);
        assertEquals(id, status.get("actionId"));
        assertEquals("DONE", status.get("state"));
        String json = Json.write(status);
        assertTrue(json, json.contains("\"name\":\"userField\"") && json.contains("\"matches\":2"));
        assertFalse(json, json.contains("typed-secret") || json.contains("pressed"));
        assertEquals(1, runs.get());
    }

    @Test
    public void aListenerWithoutADialogStillWaitsTheActionTimeout() throws Exception {
        long started = System.nanoTime();
        Map<String, Object> pending = Edt.interact(hanging(done(), null));
        long tookMs = (System.nanoTime() - started) / 1000000;
        assertEquals("pending", pending.get("status"));
        assertEquals("listener", pending.get("pendingReason"));
        assertNull(pending.get("dialogs"));
        assertNotNull(pending.get("actionId"));
        assertTrue("waited the full timeout, took " + tookMs + " ms", tookMs >= 150);
        release.countDown();
        flush();
    }

    @Test
    public void aLaterFailureKeepsItsCodeButNoEnteredText() throws Exception {
        PrintStream original = System.err;
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        System.setErr(new PrintStream(err, true, "UTF-8"));
        try {
            Object id = Edt.interact(hanging(null, new SwingPilotException(400, Codes.INVALID_VALUE,
                    "'typed-secret' is not valid"))).get("actionId");
            Map<String, Object> status = statusAfterRelease(id);
            assertEquals("FAILED", status.get("state"));
            assertEquals("INVALID_VALUE", ((Map<?, ?>) status.get("error")).get("code"));
            assertFalse(Json.write(status), Json.write(status).contains("typed-secret"));

            release = new CountDownLatch(1);
            id = Edt.interact(hanging(null, new IllegalStateException("typed-secret"))).get("actionId");
            status = statusAfterRelease(id);
            assertEquals("ACTION_FAILED", ((Map<?, ?>) status.get("error")).get("code"));
            assertTrue(Json.write(status), Json.write(status).contains("java.lang.IllegalStateException"));
            assertFalse(Json.write(status), Json.write(status).contains("typed-secret"));
            assertTrue(err.toString("UTF-8"), err.toString("UTF-8").contains(String.valueOf(id)));
            assertFalse(err.toString("UTF-8"), err.toString("UTF-8").contains("typed-secret"));
        } finally {
            System.setErr(original);
        }
    }

    @Test
    public void aNestedEventLoopStillAcceptsActions() throws Exception {
        final SecondaryLoop[] loop = new SecondaryLoop[1];
        Map<String, Object> outer = Edt.interact(new Callable<Map<String, Object>>() {
            @Override
            public Map<String, Object> call() {
                // what Dialog.setVisible does for a modal dialog
                loop[0] = Toolkit.getDefaultToolkit().getSystemEventQueue().createSecondaryLoop();
                assertTrue(loop[0].enter());
                return done();
            }
        });
        assertEquals("pending", outer.get("status"));
        assertEquals("done", Edt.interact(counting()).get("status"));
        assertEquals(1, runs.get());
        assertEquals("RUNNING", status(outer.get("actionId")).get("state"));
        loop[0].exit();
        for (int i = 0; i < 100 && "RUNNING".equals(status(outer.get("actionId")).get("state")); i++) {
            Thread.sleep(20);
        }
        assertEquals("DONE", status(outer.get("actionId")).get("state"));
    }

    // ---------------------------------------------------------------- status

    @Test
    public void statusIsAReadOperationThatWorksWhileTheEventThreadIsBusy() throws Exception {
        SwingPilotServer.start(0, "none");
        Object id = Edt.interact(hanging(done(), null)).get("actionId");
        assertNotNull(id);
        RawHttp r = RawHttp.get("/exec?op=actionStatus&id=" + id);
        assertEquals(r.toString(), 200, r.status);
        assertEquals("RUNNING", ((Map<?, ?>) Json.parse(r.body)).get("state"));
        RawHttp unknown = RawHttp.get("/exec?op=actionStatus&id=nope");
        assertEquals(unknown.toString(), 404, unknown.status);
        assertTrue(unknown.hasCode("ACTION_NOT_FOUND"));
        assertTrue(RawHttp.get("/exec?op=actionStatus").hasCode("BAD_REQUEST"));
    }

    @Test
    public void onlyTheLatestActionsAreKeptAndRunningOnesGoLast() {
        String running = PendingActions.add().id;
        String oldest = null;
        for (int i = 0; i < PendingActions.MAX_ENTRIES; i++) {
            PendingActions.Entry e = PendingActions.add();
            e.finish(done(), null);
            oldest = oldest == null ? e.id : oldest;
        }
        assertEquals("RUNNING", status(running).get("state"));
        try {
            status(oldest);
            fail();
        } catch (SwingPilotException e) {
            assertEquals("ACTION_NOT_FOUND", e.code);
        }
        PendingActions.clear();
    }

    // ---------------------------------------------------------------- reads after an action

    @Test
    public void detailsReadAfterAnActionNeverTurnItIntoAnUnexecutedOne() {
        Map<String, Object> result = done();
        result.put("warning", "ambiguous");
        blockTheEventThread();
        Map<String, Object> answer = Edt.withDetails(result, counting(), 100);
        assertEquals("done", answer.get("status"));
        assertTrue(answer.toString(), String.valueOf(answer.get("warning")).startsWith("ambiguous "));
        assertTrue(answer.toString(), String.valueOf(answer.get("warning")).contains("not repeat"));
        Map<String, Object> pending = new LinkedHashMap<>();
        pending.put("status", "pending");
        assertEquals("a pending action has no details yet", pending, Edt.withDetails(pending, counting(), 100));
    }

    /** Answers with a dialog from the given look on; headless there is no real one. */
    private Callable<List<Map<String, Object>>> dialogAtLook(final int number) {
        return new Callable<List<Map<String, Object>>>() {
            @Override
            public List<Map<String, Object>> call() {
                assertTrue(EventQueue.isDispatchThread());
                return runs.incrementAndGet() < number ? Collections.<Map<String, Object>>emptyList()
                        : Collections.singletonList(Collections.<String, Object>singletonMap("title", "Late"));
            }
        };
    }

    @Test
    public void settlingEndsAsSoonAsADialogIsOpen() {
        long start = System.nanoTime();
        Map<String, Object> answer = Settle.waitForDialogs(done(), 10000, dialogAtLook(3));
        long tookMs = (System.nanoTime() - start) / 1000000;
        assertEquals("done", answer.get("status"));
        assertEquals(1, ((List<?>) answer.get("dialogs")).size());
        assertNotNull(answer.get("hint"));
        assertTrue("took " + tookMs + " ms", tookMs < 5000);
    }

    @Test
    public void settlingWithoutADialogWaitsTheWholeTime() {
        long start = System.nanoTime();
        Map<String, Object> answer = Settle.waitForDialogs(done(), 300, dialogAtLook(Integer.MAX_VALUE));
        long tookMs = (System.nanoTime() - start) / 1000000;
        assertEquals(done(), answer);
        assertTrue("took " + tookMs + " ms", tookMs >= 300);
    }

    @Test
    public void settlingStillFindsADialogThatOpensBehindASlowListener() throws Exception {
        blockTheEventThread();
        Thread releaser = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    Thread.sleep(600);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                release.countDown();
            }
        });
        releaser.start();
        Map<String, Object> answer = Settle.waitForDialogs(done(), 200, dialogAtLook(1));
        assertEquals(1, ((List<?>) answer.get("dialogs")).size());
        releaser.join();
    }

    private Operations.Operation write() {
        return new Operations.Operation("test", Operations.Kind.WRITE, new Operations.Handler() {
            @Override
            public Map<String, Object> apply(Map<String, String> p) {
                runs.incrementAndGet();
                Thread.currentThread().interrupt();
                return done();
            }
        });
    }

    private Operations.Operation cleanWrite() {
        return new Operations.Operation("test", Operations.Kind.WRITE, new Operations.Handler() {
            @Override
            public Map<String, Object> apply(Map<String, String> p) {
                runs.incrementAndGet();
                return done();
            }
        });
    }

    @Test
    public void settlingReportsAnExecutedActionAsDoneEvenWhenItCannotLookForDialogs() {
        try {
            Map<String, Object> answer = Settle.apply(write(), Collections.singletonMap("settleMs", "5000"));
            assertEquals("done", answer.get("status"));
            assertTrue(answer.toString(), String.valueOf(answer.get("warning")).contains("was executed"));
            assertEquals(1, runs.get());
        } finally {
            assertTrue(Thread.interrupted());
        }
    }

    @Test
    public void viewModesAreValidatedBeforeTheActionAndEmptyScreensStayOutOfTheAnswer() {
        Map<String, Object> answer = Settle.apply(cleanWrite(), Collections.<String, String>emptyMap());
        assertEquals("done", answer.get("status"));
        if (answer.containsKey("view")) {
            assertTrue(answer.get("view") instanceof Map);
            assertTrue(((List<?>) ((Map<?, ?>) answer.get("view")).get("new")).isEmpty());
        }
        Map<String, String> none = new LinkedHashMap<>();
        none.put("view", "none");
        assertNull(Settle.apply(cleanWrite(), none).get("view"));
        Map<String, String> full = new LinkedHashMap<>();
        full.put("view", "full");
        assertTrue(Settle.apply(cleanWrite(), full).get("view") instanceof String);
        Map<String, String> changes = new LinkedHashMap<>();
        changes.put("view", "changes");
        Map<?, ?> diff = (Map<?, ?>) Settle.apply(cleanWrite(), changes).get("view");
        assertNotNull(diff);
        assertTrue(((List<?>) diff.get("new")).isEmpty());
        int ran = runs.get();
        Map<String, String> bad = new LinkedHashMap<>();
        bad.put("view", "everything");
        try {
            Settle.apply(cleanWrite(), bad);
            fail("invalid view must be rejected");
        } catch (SwingPilotException e) {
            assertEquals(Codes.INVALID_VALUE, e.code);
        }
        assertEquals("the action must not run with an invalid view", ran, runs.get());
    }

    @Test
    public void aFailureBeforeTheActionSaysThatNothingWasExecuted() {
        blockTheEventThread();
        Thread.currentThread().interrupt();
        try {
            Settle.apply(write(), Collections.singletonMap("settleMs", "5000"));
            fail();
        } catch (SwingPilotException e) {
            assertEquals(false, e.details.get("executed"));
            assertEquals(0, runs.get());
        } finally {
            assertTrue(Thread.interrupted());
        }
    }
}
