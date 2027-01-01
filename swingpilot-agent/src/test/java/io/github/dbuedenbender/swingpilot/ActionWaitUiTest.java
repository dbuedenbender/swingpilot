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
import org.junit.experimental.categories.Category;

import java.awt.BorderLayout;
import java.awt.EventQueue;
import java.awt.GraphicsEnvironment;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JPanel;
import javax.swing.Timer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeFalse;

/**
 * Actions wait for their target to exist, become visible and enabled, and for modal dialogs and busy glass panes
 * to clear. Needs a display ({@code -Dtest.headless=false}).
 */
@Category(UiTest.class)
public class ActionWaitUiTest {

    @Before
    public void start() throws Exception {
        assumeFalse("needs a display; run with -Dtest.headless=false", GraphicsEnvironment.isHeadless());
        SwingPilotServer.start(0, "none");
    }

    @After
    public void stop() {
        SwingPilotServer.stop();
    }

    private static RawHttp post(String path, String body) throws Exception {
        return RawHttp.post(path, body, "X-SwingPilot-Client: test");
    }

    private static void show(final JFrame frame) throws Exception {
        EventQueue.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                frame.pack();
                frame.setVisible(true);
            }
        });
    }

    private static void dispose(final JFrame frame) throws Exception {
        if (frame != null) {
            EventQueue.invokeAndWait(new Runnable() {
                @Override
                public void run() {
                    frame.dispose();
                }
            });
        }
    }

    private static void waitUntil(final Callable<Boolean> condition) throws Exception {
        long end = System.currentTimeMillis() + 5000;
        while (!Edt.query(condition).booleanValue() && System.currentTimeMillis() < end) {
            Thread.sleep(20);
        }
        assertTrue("condition not reached in time", Edt.query(condition).booleanValue());
    }

    private static int clicks(final JButton button, final AtomicInteger count) throws Exception {
        return Edt.query(new Callable<Integer>() {
            @Override
            public Integer call() {
                return Integer.valueOf(count.get());
            }
        }).intValue();
    }

    private static JFrame frame(final String title, final JButton button) throws Exception {
        final JFrame[] holder = new JFrame[1];
        EventQueue.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                JFrame frame = new JFrame(title);
                frame.setContentPane(new JPanel(new BorderLayout()));
                frame.getContentPane().add(button, BorderLayout.CENTER);
                holder[0] = frame;
            }
        });
        return holder[0];
    }

    private static JButton countingButton(String name, final AtomicInteger count) {
        final JButton button = new JButton(name);
        button.setName(name);
        button.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                count.incrementAndGet();
            }
        });
        return button;
    }

    @Test
    public void clickWaitsForAButtonThatBecomesEnabledAfterOneSecond() throws Exception {
        final AtomicInteger count = new AtomicInteger();
        final JButton button = countingButton("delayedButton", count);
        button.setEnabled(false);
        final JFrame frame = frame("Wait Enabled Test", button);
        try {
            EventQueue.invokeAndWait(new Runnable() {
                @Override
                public void run() {
                    Timer timer = new Timer(1000, new ActionListener() {
                        @Override
                        public void actionPerformed(ActionEvent e) {
                            button.setEnabled(true);
                        }
                    });
                    timer.setRepeats(false);
                    timer.start();
                }
            });
            show(frame);
            long started = System.currentTimeMillis();
            RawHttp r = post("/click", "selector=delayedButton");
            long took = System.currentTimeMillis() - started;
            assertEquals(r.toString(), 200, r.status);
            assertTrue(r.toString(), r.body.contains("\"status\":\"done\""));
            assertTrue("clicked after enabling, took " + took + " ms", took >= 800);
            assertEquals(1, clicks(button, count));
        } finally {
            dispose(frame);
        }
    }

    @Test
    public void clickWaitsForATargetThatAppearsLater() throws Exception {
        final AtomicInteger count = new AtomicInteger();
        final JButton button = countingButton("lateButton", count);
        final JFrame frame = frame("Wait Appear Test", new JButton("placeholder"));
        try {
            show(frame);
            EventQueue.invokeLater(new Runnable() {
                @Override
                public void run() {
                    Timer timer = new Timer(400, new ActionListener() {
                        @Override
                        public void actionPerformed(ActionEvent e) {
                            frame.getContentPane().removeAll();
                            frame.getContentPane().add(button, BorderLayout.CENTER);
                            frame.validate();
                        }
                    });
                    timer.setRepeats(false);
                    timer.start();
                }
            });
            RawHttp r = post("/click", "selector=lateButton");
            assertEquals(r.toString(), 200, r.status);
            assertTrue(r.toString(), r.body.contains("\"status\":\"done\""));
            assertEquals(1, clicks(button, count));
        } finally {
            dispose(frame);
        }
    }

    @Test
    public void disabledTargetTimesOutWithReasonAndExecutedFalse() throws Exception {
        final AtomicInteger count = new AtomicInteger();
        final JButton button = countingButton("stuckButton", count);
        button.setEnabled(false);
        final JFrame frame = frame("Wait Disabled Test", button);
        try {
            show(frame);
            long started = System.currentTimeMillis();
            RawHttp r = post("/click", "selector=stuckButton&waitMs=200");
            long took = System.currentTimeMillis() - started;
            assertEquals(r.toString(), 409, r.status);
            assertTrue(r.toString(), r.hasCode("NODE_DISABLED"));
            assertTrue(r.toString(), r.body.contains("\"executed\":false"));
            assertTrue(r.toString(), r.body.contains("\"reason\":\"disabled\""));
            assertTrue("waited about 200 ms, took " + took, took >= 150);
            assertEquals(0, clicks(button, count));
        } finally {
            dispose(frame);
        }
    }

    @Test
    public void modalDialogBlocksWithItsNameAndTheActionDoesNotRun() throws Exception {
        final AtomicInteger count = new AtomicInteger();
        final JButton button = countingButton("behindButton", count);
        final JFrame frame = frame("Modal Block Test", button);
        final JDialog[] dialog = new JDialog[1];
        try {
            show(frame);
            EventQueue.invokeAndWait(new Runnable() {
                @Override
                public void run() {
                    JDialog d = new JDialog(frame, "Busy Confirm", true);
                    d.setName("busyDialog");
                    d.setSize(240, 120);
                    d.setLocationRelativeTo(frame);
                    d.setDefaultCloseOperation(JDialog.DISPOSE_ON_CLOSE);
                    dialog[0] = d;
                }
            });
            EventQueue.invokeLater(new Runnable() {
                @Override
                public void run() {
                    dialog[0].setVisible(true);
                }
            });
            waitUntil(new Callable<Boolean>() {
                @Override
                public Boolean call() {
                    return Boolean.valueOf(dialog[0].isShowing());
                }
            });
            RawHttp r = post("/click", "selector=behindButton&waitMs=250");
            assertEquals(r.toString(), 409, r.status);
            assertTrue(r.toString(), r.hasCode("NODE_COVERED"));
            assertTrue(r.toString(), r.body.contains("Busy Confirm"));
            assertTrue(r.toString(), r.body.contains("\"executed\":false"));
            assertTrue(r.toString(), r.body.contains("\"reason\":\"modal-dialog\""));
            assertEquals(0, clicks(button, count));

            EventQueue.invokeLater(new Runnable() {
                @Override
                public void run() {
                    dialog[0].dispose();
                }
            });
            waitUntil(new Callable<Boolean>() {
                @Override
                public Boolean call() {
                    return Boolean.valueOf(!dialog[0].isShowing());
                }
            });
            RawHttp after = post("/click", "selector=behindButton");
            assertEquals(after.toString(), 200, after.status);
            assertEquals(1, clicks(button, count));
        } finally {
            if (dialog[0] != null) {
                EventQueue.invokeLater(new Runnable() {
                    @Override
                    public void run() {
                        dialog[0].dispose();
                    }
                });
            }
            dispose(frame);
        }
    }

    @Test
    public void actionWaitsWhileAModalDialogIsOpenAndRunsAfterItCloses() throws Exception {
        final AtomicInteger count = new AtomicInteger();
        final JButton button = countingButton("waitBehindButton", count);
        final JFrame frame = frame("Modal Wait Test", button);
        final JDialog[] dialog = new JDialog[1];
        try {
            show(frame);
            EventQueue.invokeAndWait(new Runnable() {
                @Override
                public void run() {
                    JDialog d = new JDialog(frame, "Close Me", true);
                    d.setSize(220, 100);
                    d.setLocationRelativeTo(frame);
                    d.setDefaultCloseOperation(JDialog.DISPOSE_ON_CLOSE);
                    dialog[0] = d;
                }
            });
            EventQueue.invokeLater(new Runnable() {
                @Override
                public void run() {
                    dialog[0].setVisible(true);
                }
            });
            waitUntil(new Callable<Boolean>() {
                @Override
                public Boolean call() {
                    return Boolean.valueOf(dialog[0].isShowing());
                }
            });
            Thread closer = new Thread(new Runnable() {
                @Override
                public void run() {
                    try {
                        Thread.sleep(400);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                    EventQueue.invokeLater(new Runnable() {
                        @Override
                        public void run() {
                            dialog[0].dispose();
                        }
                    });
                }
            });
            closer.start();
            RawHttp r = post("/click", "selector=waitBehindButton");
            closer.join();
            assertEquals(r.toString(), 200, r.status);
            assertTrue(r.toString(), r.body.contains("\"status\":\"done\""));
            assertEquals(1, clicks(button, count));
        } finally {
            if (dialog[0] != null) {
                EventQueue.invokeLater(new Runnable() {
                    @Override
                    public void run() {
                        dialog[0].dispose();
                    }
                });
            }
            dispose(frame);
        }
    }

    @Test
    public void busyGlassPaneBlocksWithItsNameAndTheActionDoesNotRun() throws Exception {
        final AtomicInteger count = new AtomicInteger();
        final JButton button = countingButton("underGlassButton", count);
        final JFrame frame = frame("Glass Wait Test", button);
        final JPanel[] glass = new JPanel[1];
        try {
            EventQueue.invokeAndWait(new Runnable() {
                @Override
                public void run() {
                    JPanel pane = new JPanel();
                    pane.setName("busyGlass");
                    pane.setOpaque(false);
                    frame.getRootPane().setGlassPane(pane);
                    pane.setVisible(true);
                    glass[0] = pane;
                }
            });
            show(frame);
            RawHttp r = post("/click", "selector=underGlassButton&waitMs=250");
            assertEquals(r.toString(), 409, r.status);
            assertTrue(r.toString(), r.hasCode("NODE_COVERED"));
            assertTrue(r.toString(), r.body.contains("busyGlass"));
            assertTrue(r.toString(), r.body.contains("\"executed\":false"));
            assertTrue(r.toString(), r.body.contains("\"reason\":\"glass-pane\""));
            assertFalse(r.body.contains("\"status\":\"done\""));
            assertEquals(0, clicks(button, count));

            EventQueue.invokeLater(new Runnable() {
                @Override
                public void run() {
                    glass[0].setVisible(false);
                }
            });
            waitUntil(new Callable<Boolean>() {
                @Override
                public Boolean call() {
                    return Boolean.valueOf(!glass[0].isVisible());
                }
            });
            RawHttp after = post("/click", "selector=underGlassButton");
            assertEquals(after.toString(), 200, after.status);
            assertEquals(1, clicks(button, count));
        } finally {
            dispose(frame);
        }
    }
}
