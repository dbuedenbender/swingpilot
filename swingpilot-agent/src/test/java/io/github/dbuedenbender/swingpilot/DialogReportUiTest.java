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
import org.junit.AfterClass;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Test;
import org.junit.experimental.categories.Category;

import java.awt.BorderLayout;
import java.awt.EventQueue;
import java.awt.GraphicsEnvironment;
import java.awt.SecondaryLoop;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.net.URLEncoder;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JTextField;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeFalse;

/**
 * An action that opens a modal dialog answers {@code pending} as soon as the dialog is showing, for buttons,
 * menu items and keys; an older dialog does not count. Needs a display.
 */
@Category(UiTest.class)
public class DialogReportUiTest {

    private static final long MAX_ANSWER_MS = 300;
    private static JFrame frame;
    private static JTextField keyField;

    @BeforeClass
    public static void showWindow() throws Exception {
        assumeFalse("needs a display; run with -Dtest.headless=false", GraphicsEnvironment.isHeadless());
        EventQueue.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                frame = new JFrame("Dialog Report UI Test");
                JButton prompt = new JButton("Prompt");
                prompt.setName("promptButton");
                prompt.addActionListener(new ActionListener() {
                    @Override
                    public void actionPerformed(ActionEvent e) {
                        JOptionPane.showConfirmDialog(frame, "Continue?", "Button Prompt", JOptionPane.OK_CANCEL_OPTION);
                    }
                });

                JMenuItem menuPrompt = new JMenuItem("Prompt");
                menuPrompt.addActionListener(new ActionListener() {
                    @Override
                    public void actionPerformed(ActionEvent e) {
                        JOptionPane.showMessageDialog(frame, "From menu", "Menu Prompt", JOptionPane.INFORMATION_MESSAGE);
                    }
                });
                JMenu file = new JMenu("File");
                file.add(menuPrompt);
                JMenuBar bar = new JMenuBar();
                bar.add(file);
                frame.setJMenuBar(bar);

                keyField = new JTextField(10);
                keyField.setName("keyField");
                keyField.addKeyListener(new KeyAdapter() {
                    @Override
                    public void keyPressed(KeyEvent e) {
                        if (e.getKeyCode() == KeyEvent.VK_ENTER) {
                            JOptionPane.showMessageDialog(frame, "From key", "Key Prompt", JOptionPane.INFORMATION_MESSAGE);
                        }
                    }
                });

                JPanel panel = new JPanel();
                panel.add(prompt);
                panel.add(keyField);
                frame.getContentPane().add(panel, BorderLayout.CENTER);
                frame.setSize(320, 140);
                frame.setLocationRelativeTo(null);
                frame.setVisible(true);
            }
        });
    }

    @AfterClass
    public static void close() throws Exception {
        if (frame != null) {
            EventQueue.invokeAndWait(new Runnable() {
                @Override
                public void run() {
                    frame.dispose();
                }
            });
        }
    }

    @Before
    public void start() throws Exception {
        SwingPilotServer.start(0, "none");
    }

    @After
    public void stop() throws Exception {
        System.clearProperty("swingpilot.actionTimeoutMs");
        disposeDialogs();
        SwingPilotServer.stop();
    }

    private static String q(String value) throws Exception {
        return URLEncoder.encode(value, "UTF-8");
    }

    private static RawHttp postRaw(String path, String body) throws Exception {
        return RawHttp.post(path, body, "X-SwingPilot-Client: test");
    }

    private static Map<?, ?> post(String path, String body) throws Exception {
        RawHttp r = postRaw(path, body);
        assertEquals(path + " " + body + " -> " + r, 200, r.status);
        return (Map<?, ?>) Json.parse(r.body);
    }

    private static void waitUntil(Callable<Boolean> condition) throws Exception {
        long end = System.currentTimeMillis() + 5000;
        while (!condition.call().booleanValue() && System.currentTimeMillis() < end) {
            Thread.sleep(20);
        }
        assertTrue("condition not reached in time", condition.call().booleanValue());
    }

    private static void disposeDialogs() throws Exception {
        EventQueue.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                for (Window w : Window.getWindows()) {
                    if (w instanceof JDialog) {
                        w.dispose();
                    }
                }
            }
        });
    }

    private Map<?, ?> state(final Object id) throws Exception {
        Map<?, ?> status = (Map<?, ?>) Json.parse(RawHttp.get("/exec?op=actionStatus&id=" + id).body);
        return status;
    }

    private void waitForState(final Object id, final String expected) throws Exception {
        waitUntil(new Callable<Boolean>() {
            @Override
            public Boolean call() throws Exception {
                return Boolean.valueOf(expected.equals(state(id).get("state")));
            }
        });
    }

    /** Starts the action, checks that it answers pending quickly with the dialog, and answers the dialog. */
    private void opensDialogPromptly(String path, String body, String title, String message) throws Exception {
        long started = System.nanoTime();
        Map<?, ?> answer = post(path, body);
        long tookMs = (System.nanoTime() - started) / 1000000;
        assertEquals(answer.toString(), "pending", answer.get("status"));
        assertEquals("modal-dialog", answer.get("pendingReason"));
        assertNotNull(answer.get("actionId"));
        List<?> dialogs = (List<?>) answer.get("dialogs");
        assertNotNull(answer.toString(), dialogs);
        assertEquals(1, dialogs.size());
        Map<?, ?> dialog = (Map<?, ?>) dialogs.get(0);
        assertEquals(title, dialog.get("title"));
        assertEquals(message, dialog.get("message"));
        assertNotNull(dialog.get("defaultButton"));
        assertTrue("answered in " + tookMs + " ms", tookMs < MAX_ANSWER_MS);

        Object id = answer.get("actionId");
        assertEquals("RUNNING", state(id).get("state"));
        RawHttp accepted = postRaw("/exec", "op=window&action=accept&window=" + q("title:" + title));
        assertEquals(accepted.toString(), 200, accepted.status);
        waitForState(id, "DONE");
    }

    @Test
    public void buttonDialogAnswersPromptly() throws Exception {
        opensDialogPromptly("/click", "selector=promptButton", "Button Prompt", "Continue?");
    }

    @Test
    public void menuDialogAnswersPromptly() throws Exception {
        opensDialogPromptly("/menu", "path=" + q("File > Prompt"), "Menu Prompt", "From menu");
    }

    @Test
    public void keyDialogAnswersPromptly() throws Exception {
        opensDialogPromptly("/key", "selector=keyField&key=ENTER", "Key Prompt", "From key");
    }

    @Test
    public void textViewShowsTheOpenModalDialogFirstAndSaysItBlocks() throws Exception {
        Map<?, ?> answer = post("/click", "selector=promptButton");
        assertEquals("pending", answer.get("status"));
        try {
            RawHttp r = RawHttp.get("/view?window=" + q("title:Dialog Report UI Test") + "&format=text");
            assertEquals(r.toString(), 200, r.status);
            assertTrue(r.body, r.body.startsWith("modal dialog \"Button Prompt\" JDialog"));
            assertTrue(r.body, r.body.contains("blocks the other windows"));
            assertTrue(r.body, r.body.contains("Continue?"));
            assertTrue(r.body, r.body.contains("window \"Dialog Report UI Test\""));
            assertTrue("modal comes before the main window",
                    r.body.indexOf("modal dialog") < r.body.indexOf("window \"Dialog Report UI Test\""));
        } finally {
            RawHttp accepted = postRaw("/exec", "op=window&action=accept&window=" + q("title:Button Prompt"));
            assertEquals(accepted.toString(), 200, accepted.status);
            waitForState(answer.get("actionId"), "DONE");
        }
    }

    @Test
    public void aDialogThatWasOpenBeforeDoesNotCount() throws Exception {
        System.setProperty("swingpilot.actionTimeoutMs", "400");
        final JDialog[] old = new JDialog[1];
        EventQueue.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                JDialog d = new JDialog(frame, "Old Dialog", true);
                d.setSize(200, 100);
                d.setLocationRelativeTo(frame);
                old[0] = d;
            }
        });
        EventQueue.invokeLater(new Runnable() {
            @Override
            public void run() {
                old[0].setVisible(true);
            }
        });
        waitUntil(new Callable<Boolean>() {
            @Override
            public Boolean call() {
                return Boolean.valueOf(old[0].isShowing());
            }
        });
        final SecondaryLoop[] loop = new SecondaryLoop[1];
        long started = System.nanoTime();
        Map<?, ?> answer = Edt.interact(new Callable<Map<String, Object>>() {
            @Override
            public Map<String, Object> call() {
                loop[0] = Toolkit.getDefaultToolkit().getSystemEventQueue().createSecondaryLoop();
                assertTrue(loop[0].enter());
                Map<String, Object> done = new LinkedHashMap<>();
                done.put("status", "done");
                return done;
            }
        });
        long tookMs = (System.nanoTime() - started) / 1000000;
        assertEquals("pending", answer.get("status"));
        assertEquals("an older dialog must not be reported as new", "listener", answer.get("pendingReason"));
        assertNull(answer.get("dialogs"));
        assertTrue("waited the full action timeout, took " + tookMs + " ms", tookMs >= 400);
        assertTrue("did not wait long for the old dialog, took " + tookMs + " ms", tookMs < 1500);
        loop[0].exit();
        EventQueue.invokeLater(new Runnable() {
            @Override
            public void run() {
                old[0].dispose();
            }
        });
        waitUntil(new Callable<Boolean>() {
            @Override
            public Boolean call() {
                return Boolean.valueOf(!old[0].isShowing());
            }
        });
    }
}
