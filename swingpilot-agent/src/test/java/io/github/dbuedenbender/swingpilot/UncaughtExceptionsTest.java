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

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.awt.EventQueue;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import javax.swing.JButton;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class UncaughtExceptionsTest {

    private Thread.UncaughtExceptionHandler original;

    @Before
    public void saveHandler() {
        original = Thread.getDefaultUncaughtExceptionHandler();
        UncaughtExceptions.uninstall();
    }

    @After
    public void restoreHandler() {
        UncaughtExceptions.uninstall();
        Thread.setDefaultUncaughtExceptionHandler(original);
    }

    private static void throwOnNewThread(final RuntimeException failure) throws Exception {
        Thread thread = new Thread(new Runnable() {
            @Override
            public void run() {
                throw failure;
            }
        }, "swingpilot-test-worker");
        thread.start();
        thread.join(5000);
        assertFalse("worker thread finished", thread.isAlive());
    }

    private static final class RecordingHandler implements Thread.UncaughtExceptionHandler {
        final List<Throwable> seen = new CopyOnWriteArrayList<>();
        final CountDownLatch count;

        RecordingHandler(int expected) {
            count = new CountDownLatch(expected);
        }

        @Override
        public void uncaughtException(Thread t, Throwable e) {
            seen.add(e);
            count.countDown();
        }
    }

    @Test
    public void wrapsTheHandlerPassesExceptionsOnAndRestoresItOnUninstall() throws Exception {
        RecordingHandler appHandler = new RecordingHandler(1);
        Thread.setDefaultUncaughtExceptionHandler(appHandler);
        UncaughtExceptions.install();
        assertFalse("handler is wrapped", Thread.getDefaultUncaughtExceptionHandler() == appHandler);
        RuntimeException failure = new IllegalStateException("worker failed");
        throwOnNewThread(failure);
        assertEquals(1, appHandler.seen.size());
        assertSame(failure, appHandler.seen.get(0));
        List<Map<String, Object>> drained = UncaughtExceptions.drain();
        assertEquals(1, drained.size());
        assertEquals("java.lang.IllegalStateException", drained.get(0).get("type"));
        assertEquals("worker failed", drained.get(0).get("message"));
        assertTrue(String.valueOf(drained.get(0).get("stackTrace")).contains("UncaughtExceptionsTest"));
        assertTrue("each exception is reported once", UncaughtExceptions.drain().isEmpty());
        UncaughtExceptions.uninstall();
        assertSame(appHandler, Thread.getDefaultUncaughtExceptionHandler());
    }

    @Test
    public void listenerAndInvokeLaterExceptionsAppearOnceAndReachTheOriginalHandler() throws Exception {
        RecordingHandler appHandler = new RecordingHandler(2);
        Thread.setDefaultUncaughtExceptionHandler(appHandler);
        UncaughtExceptions.install();
        EventQueue.invokeLater(new Runnable() {
            @Override
            public void run() {
                JButton button = new JButton("Throw");
                button.addActionListener(new ActionListener() {
                    @Override
                    public void actionPerformed(ActionEvent e) {
                        throw new IllegalStateException("listener broke");
                    }
                });
                button.doClick(0);
            }
        });
        EventQueue.invokeLater(new Runnable() {
            @Override
            public void run() {
                throw new IllegalArgumentException("later broke");
            }
        });
        assertTrue("both reached the application handler", appHandler.count.await(10, TimeUnit.SECONDS));
        assertEquals(2, appHandler.seen.size());
        List<Map<String, Object>> drained = UncaughtExceptions.drain();
        assertEquals(2, drained.size());
        List<String> messages = new ArrayList<>();
        for (Map<String, Object> entry : drained) {
            messages.add(String.valueOf(entry.get("message")));
            assertNotNull(entry.get("type"));
            assertTrue(String.valueOf(entry.get("stackTrace")).length() > 0);
        }
        assertEquals(1, occurrences(messages, "listener broke"));
        assertEquals(1, occurrences(messages, "later broke"));
        assertTrue("no duplicates in the next answer", UncaughtExceptions.drain().isEmpty());
    }

    private static int occurrences(List<String> values, String expected) {
        int count = 0;
        for (String value : values) {
            if (expected.equals(value)) {
                count++;
            }
        }
        return count;
    }

    @Test
    public void masksValuesThatWerePassedAsSensitive() throws Exception {
        RecordingHandler appHandler = new RecordingHandler(1);
        Thread.setDefaultUncaughtExceptionHandler(appHandler);
        UncaughtExceptions.install();
        UncaughtExceptions.rememberSensitive("masksValuesThatWerePassedAsSensitive");
        UncaughtExceptions.rememberSensitive("s3cret-Pass ");
        throwOnNewThread(new IllegalStateException("failed for s3cret-Pass and s3cret-Pass "));
        assertEquals(1, appHandler.seen.size());
        Map<String, Object> entry = UncaughtExceptions.drain().get(0);
        String message = String.valueOf(entry.get("message"));
        String trace = String.valueOf(entry.get("stackTrace"));
        assertFalse(message, message.contains("s3cret-Pass"));
        assertTrue(message, message.contains("***"));
        assertFalse("stack trace masks sensitive values too", trace.contains("masksValuesThatWerePassedAsSensitive"));
        assertTrue(trace, trace.contains("***"));
    }

    @Test
    public void keepsABoundedListOfTheMostRecentExceptions() throws Exception {
        RecordingHandler appHandler = new RecordingHandler(UncaughtExceptions.MAX_EXCEPTIONS + 5);
        Thread.setDefaultUncaughtExceptionHandler(appHandler);
        UncaughtExceptions.install();
        for (int i = 0; i < UncaughtExceptions.MAX_EXCEPTIONS + 5; i++) {
            throwOnNewThread(new IllegalStateException("boom-" + i));
        }
        assertTrue(appHandler.count.await(10, TimeUnit.SECONDS));
        List<Map<String, Object>> drained = UncaughtExceptions.drain();
        assertEquals(UncaughtExceptions.MAX_EXCEPTIONS, drained.size());
        assertEquals("boom-5", drained.get(0).get("message"));
        assertEquals("boom-" + (UncaughtExceptions.MAX_EXCEPTIONS + 4), drained.get(drained.size() - 1).get("message"));
    }

    @Test
    public void shortStackTraceIsTruncated() throws Exception {
        RecordingHandler appHandler = new RecordingHandler(1);
        Thread.setDefaultUncaughtExceptionHandler(appHandler);
        UncaughtExceptions.install();
        try {
            recurse(30);
        } catch (IllegalStateException expected) {
            throwOnNewThread(expected);
        }
        assertEquals(1, appHandler.seen.size());
        String trace = String.valueOf(UncaughtExceptions.drain().get(0).get("stackTrace"));
        String[] lines = trace.split("\n");
        assertEquals(UncaughtExceptions.MAX_STACK_FRAMES + 1, lines.length);
        assertTrue(lines[lines.length - 1], lines[lines.length - 1].startsWith("... "));
    }

    private static void recurse(int depth) {
        if (depth == 0) {
            throw new IllegalStateException("deep");
        }
        recurse(depth - 1);
    }

    @Test
    public void attachAddsPendingExceptionsToAnAnswerOnlyOnce() throws Exception {
        RecordingHandler appHandler = new RecordingHandler(1);
        Thread.setDefaultUncaughtExceptionHandler(appHandler);
        UncaughtExceptions.install();
        throwOnNewThread(new IllegalStateException("attach me"));
        assertEquals(1, appHandler.seen.size());
        java.util.Map<String, Object> answer = new java.util.LinkedHashMap<>();
        answer.put("status", "done");
        Map<String, Object> attached = UncaughtExceptions.attach(answer);
        assertEquals("done", attached.get("status"));
        assertEquals(1, ((List<?>) attached.get("uncaughtExceptions")).size());
        assertFalse(UncaughtExceptions.attach(answer).containsKey("uncaughtExceptions"));
    }

    @Test
    public void operationAnswerCarriesPendingExceptionsOnlyOnce() throws Exception {
        RecordingHandler appHandler = new RecordingHandler(1);
        Thread.setDefaultUncaughtExceptionHandler(appHandler);
        UncaughtExceptions.install();
        throwOnNewThread(new IllegalStateException("settle boom"));
        assertEquals(1, appHandler.seen.size());
        Operations.Handler done = new Operations.Handler() {
            @Override
            public Map<String, Object> apply(Map<String, String> p) {
                Map<String, Object> result = new java.util.LinkedHashMap<>();
                result.put("status", "done");
                return result;
            }
        };
        Operations.Operation write = new Operations.Operation("write", Operations.Kind.WRITE, done);
        Map<String, Object> answer = Settle.apply(write, new java.util.HashMap<String, String>());
        List<?> uncaught = (List<?>) answer.get("uncaughtExceptions");
        assertNotNull(uncaught);
        assertEquals(1, uncaught.size());
        assertEquals("settle boom", ((Map<?, ?>) uncaught.get(0)).get("message"));
        assertFalse(Settle.apply(write, new java.util.HashMap<String, String>()).containsKey("uncaughtExceptions"));
    }

    @Test
    public void withoutAnOriginalHandlerTheExceptionIsStillPrinted() throws Exception {
        Thread.setDefaultUncaughtExceptionHandler(null);
        UncaughtExceptions.install();
        java.io.ByteArrayOutputStream err = new java.io.ByteArrayOutputStream();
        java.io.PrintStream saved = System.err;
        System.setErr(new java.io.PrintStream(err, true, "UTF-8"));
        try {
            throwOnNewThread(new IllegalStateException("default printing"));
        } finally {
            System.setErr(saved);
        }
        String printed = err.toString("UTF-8");
        assertTrue(printed, printed.contains("Exception in thread \"swingpilot-test-worker\""));
        assertTrue(printed, printed.contains("default printing"));
        assertEquals(1, UncaughtExceptions.drain().size());
    }
}
