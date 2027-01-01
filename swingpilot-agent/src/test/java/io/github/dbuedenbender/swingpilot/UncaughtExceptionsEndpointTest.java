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
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import javax.swing.JButton;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/** Uncaught EDT and worker exceptions in endpoint answers, without a display. */
public class UncaughtExceptionsEndpointTest {

    private Thread.UncaughtExceptionHandler original;

    @Before
    public void saveHandler() {
        original = Thread.getDefaultUncaughtExceptionHandler();
        SwingPilotServer.stop();
    }

    @After
    public void cleanup() {
        SwingPilotServer.stop();
        Thread.setDefaultUncaughtExceptionHandler(original);
    }

    @Test
    public void listenerAndInvokeLaterExceptionsAppearOnceInTheNextActionAndAreMasked() throws Exception {
        final List<Throwable> appSeen = new CopyOnWriteArrayList<>();
        final CountDownLatch both = new CountDownLatch(2);
        Thread.UncaughtExceptionHandler appHandler = new Thread.UncaughtExceptionHandler() {
            @Override
            public void uncaughtException(Thread t, Throwable e) {
                appSeen.add(e);
                both.countDown();
            }
        };
        Thread.setDefaultUncaughtExceptionHandler(appHandler);
        SwingPilotServer.start(0, "none");
        assertFalse("endpoint wraps the application handler",
                Thread.getDefaultUncaughtExceptionHandler() == appHandler);

        final String secret = "s3cret-value";
        RawHttp sensitive = RawHttp.post("/setText",
                "selector=missing&text=" + secret + "&sensitive=true&waitMs=0", "X-SwingPilot-Client: test");
        assertEquals(404, sensitive.status);

        EventQueue.invokeLater(new Runnable() {
            @Override
            public void run() {
                JButton button = new JButton("Throw");
                button.addActionListener(new ActionListener() {
                    @Override
                    public void actionPerformed(ActionEvent e) {
                        throw new IllegalStateException("listener failed with " + secret);
                    }
                });
                button.doClick(0);
            }
        });
        EventQueue.invokeLater(new Runnable() {
            @Override
            public void run() {
                throw new IllegalArgumentException("later failed with " + secret);
            }
        });
        assertTrue("application handler still receives both", both.await(10, TimeUnit.SECONDS));
        assertEquals(2, appSeen.size());

        RawHttp next = RawHttp.get("/exec?op=idle");
        assertEquals(next.toString(), 200, next.status);
        assertFalse("sensitive value leaked: " + next.body, next.body.contains(secret));
        Map<?, ?> body = (Map<?, ?>) Json.parse(next.body);
        List<?> uncaught = (List<?>) body.get("uncaughtExceptions");
        assertEquals(next.toString(), 2, uncaught.size());
        int listener = 0;
        int later = 0;
        for (Object raw : uncaught) {
            Map<?, ?> entry = (Map<?, ?>) raw;
            String message = String.valueOf(entry.get("message"));
            assertTrue(message, message.contains("***"));
            assertFalse(message, message.contains(secret));
            assertFalse(String.valueOf(entry.get("stackTrace")).contains(secret));
            assertTrue(String.valueOf(entry.get("stackTrace")).length() > 0);
            if (message.contains("listener failed")) {
                listener++;
                assertEquals("java.lang.IllegalStateException", entry.get("type"));
            }
            if (message.contains("later failed")) {
                later++;
                assertEquals("java.lang.IllegalArgumentException", entry.get("type"));
            }
        }
        assertEquals("listener exception exactly once", 1, listener);
        assertEquals("invokeLater exception exactly once", 1, later);

        RawHttp following = RawHttp.post("/click", "selector=missing&waitMs=0", "X-SwingPilot-Client: test");
        assertFalse(following.body, following.body.contains("uncaughtExceptions"));

        Thread.getDefaultUncaughtExceptionHandler().uncaughtException(Thread.currentThread(),
                new IllegalStateException("before failing action with " + secret));
        RawHttp failing = RawHttp.post("/click", "selector=missing&waitMs=0", "X-SwingPilot-Client: test");
        assertEquals(failing.toString(), 404, failing.status);
        assertFalse("sensitive value leaked: " + failing.body, failing.body.contains(secret));
        Map<?, ?> failingBody = (Map<?, ?>) Json.parse(failing.body);
        assertEquals(1, ((List<?>) failingBody.get("uncaughtExceptions")).size());

        SwingPilotServer.stop();
        assertSame(appHandler, Thread.getDefaultUncaughtExceptionHandler());
        assertFalse("uninstall clears recorded exceptions", SwingPilotServer.isRunning());
    }
}
