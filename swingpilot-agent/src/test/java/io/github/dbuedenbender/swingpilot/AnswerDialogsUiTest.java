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
import java.awt.Dialog;
import java.awt.EventQueue;
import java.awt.GraphicsEnvironment;
import java.awt.GridLayout;
import java.awt.Window;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Callable;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.UIManager;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeFalse;

/**
 * Answers confirm, input and file dialogs by role in German and English, in the action call and through
 * {@code dialog}; denied dialog buttons are never pressed. Needs a display.
 */
@Category(UiTest.class)
public class AnswerDialogsUiTest {

    private static JFrame frame;
    private static JLabel status;
    private static Locale previousLocale;
    private final List<Path> cleanup = new ArrayList<>();

    @BeforeClass
    public static void showWindow() throws Exception {
        assumeFalse("needs a display; run with -Dtest.headless=false", GraphicsEnvironment.isHeadless());
        EventQueue.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                frame = new JFrame("Dialog Answer UI Test");
                status = new JLabel("Ready");
                status.setName("status");

                JButton confirm = new JButton("Delete row");
                confirm.setName("confirmButton");
                confirm.addActionListener(new ActionListener() {
                    @Override
                    public void actionPerformed(ActionEvent e) {
                        int answer = JOptionPane.showConfirmDialog(frame, "Delete row?", "Confirm delete",
                                JOptionPane.YES_NO_OPTION);
                        status.setText("confirm " + answer);
                    }
                });

                JButton input = new JButton("Enter name");
                input.setName("inputButton");
                input.addActionListener(new ActionListener() {
                    @Override
                    public void actionPerformed(ActionEvent e) {
                        String answer = JOptionPane.showInputDialog(frame, "Name?", "Input",
                                JOptionPane.QUESTION_MESSAGE);
                        status.setText("input " + answer);
                    }
                });

                JButton file = new JButton("Choose file");
                file.setName("fileButton");
                file.addActionListener(new ActionListener() {
                    @Override
                    public void actionPerformed(ActionEvent e) {
                        JFileChooser chooser = new JFileChooser();
                        chooser.setDialogTitle("Pick file");
                        int result = chooser.showOpenDialog(frame);
                        status.setText("file " + result + " "
                                + (chooser.getSelectedFile() == null ? "" : chooser.getSelectedFile().getName()));
                    }
                });

                JButton custom = new JButton("Custom dialog");
                custom.setName("customButton");
                custom.addActionListener(new ActionListener() {
                    @Override
                    public void actionPerformed(ActionEvent e) {
                        final JDialog dialog = new JDialog(frame, "Custom dialog", true);
                        JButton secret = new JButton("Proceed");
                        secret.setName("secretButton");
                        secret.addActionListener(new ActionListener() {
                            @Override
                            public void actionPerformed(ActionEvent e) {
                                status.setText("custom pressed");
                                dialog.dispose();
                            }
                        });
                        JButton cancel = new JButton("Cancel");
                        cancel.addActionListener(new ActionListener() {
                            @Override
                            public void actionPerformed(ActionEvent e) {
                                status.setText("custom cancelled");
                                dialog.dispose();
                            }
                        });
                        JPanel content = new JPanel();
                        content.add(new JTextField("value", 10));
                        content.add(secret);
                        content.add(cancel);
                        dialog.getContentPane().add(content);
                        dialog.pack();
                        dialog.setLocationRelativeTo(frame);
                        dialog.setVisible(true);
                    }
                });

                JPanel panel = new JPanel(new GridLayout(0, 1));
                panel.add(confirm);
                panel.add(input);
                panel.add(file);
                panel.add(custom);
                frame.getContentPane().add(panel, BorderLayout.CENTER);
                frame.getContentPane().add(status, BorderLayout.SOUTH);
                frame.setSize(360, 220);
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
        previousLocale = Locale.getDefault();
        SwingPilotServer.start(0, "none");
        setStatus("Ready");
    }

    @After
    public void stop() throws Exception {
        Locale.setDefault(previousLocale);
        System.clearProperty("swingpilot.deny");
        System.clearProperty("swingpilot.dangerous");
        disposeDialogs();
        SwingPilotServer.stop();
        for (int i = cleanup.size() - 1; i >= 0; i--) {
            Files.deleteIfExists(cleanup.get(i));
        }
        cleanup.clear();
    }

    private static String q(String value) throws Exception {
        return URLEncoder.encode(value, "UTF-8");
    }

    private static Map<?, ?> post(String path, String body) throws Exception {
        RawHttp r = RawHttp.post(path, body, "X-SwingPilot-Client: test");
        assertEquals(path + " " + body + " -> " + r, 200, r.status);
        return (Map<?, ?>) Json.parse(r.body);
    }

    private static RawHttp postRaw(String path, String body) throws Exception {
        return RawHttp.post(path, body, "X-SwingPilot-Client: test");
    }

    private static void setStatus(final String text) throws Exception {
        EventQueue.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                status.setText(text);
            }
        });
    }

    private static String status() throws Exception {
        return Edt.query(new Callable<String>() {
            @Override
            public String call() {
                return status.getText();
            }
        });
    }

    private static void waitForStatus(String expected) throws Exception {
        long end = System.currentTimeMillis() + 5000;
        while (!expected.equals(status()) && System.currentTimeMillis() < end) {
            Thread.sleep(50);
        }
        assertEquals(expected, status());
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

    private static int windowCount() throws Exception {
        return ((List<?>) Json.parse(RawHttp.get("/windows").body)).size();
    }

    private static String localized(String key, Locale locale) {
        String value = UIManager.getString(key, locale);
        return value == null ? "" : value.trim();
    }

    /** Reloads the look and feel defaults so the new dialogs really use the requested language. */
    private static void useLocale(final Locale locale) throws Exception {
        Locale.setDefault(locale);
        UIManager.setLookAndFeel(new javax.swing.plaf.metal.MetalLookAndFeel());
        javax.swing.JComponent.setDefaultLocale(locale);
        if (frame != null) {
            EventQueue.invokeAndWait(new Runnable() {
                @Override
                public void run() {
                    frame.setLocale(locale);
                }
            });
        }
    }

    @Test
    public void confirmDialogsAnswerByRoleInEnglishAndGerman() throws Exception {
        for (Locale locale : new Locale[]{Locale.ENGLISH, Locale.GERMAN}) {
            useLocale(locale);
            setStatus("Ready");
            Map<?, ?> yes = post("/click", "selector=confirmButton&dialog=yes");
            assertEquals(String.valueOf(yes), "done", yes.get("status"));
            assertEquals("Confirm delete", yes.get("title"));
            assertEquals("Delete row?", yes.get("message"));
            assertEquals(localized("OptionPane.yesButtonText", locale), yes.get("button"));
            assertNotNull(yes.get("dialog"));
            waitForStatus("confirm 0");
            assertEquals(1, windowCount());

            Map<?, ?> no = post("/exec", "op=click&selector=confirmButton&dialog=no");
            assertEquals("done", no.get("status"));
            assertEquals(localized("OptionPane.noButtonText", locale), no.get("button"));
            waitForStatus("confirm 1");
            assertEquals(1, windowCount());
        }
    }

    @Test
    public void inputDialogsTakeTextInEnglishAndGerman() throws Exception {
        for (Locale locale : new Locale[]{Locale.ENGLISH, Locale.GERMAN}) {
            useLocale(locale);
            setStatus("Ready");
            Map<?, ?> answer = post("/click", "selector=inputButton&dialog=ok&dialogText=" + q("Ada"));
            assertEquals(String.valueOf(answer), "done", answer.get("status"));
            assertEquals("Input", answer.get("title"));
            assertEquals("Name?", answer.get("message"));
            assertEquals(localized("OptionPane.okButtonText", locale), answer.get("button"));
            waitForStatus("input Ada");
            assertEquals(1, windowCount());
        }
    }

    @Test
    public void openDialogAnswersAnAlreadyOpenInputDialog() throws Exception {
        useLocale(Locale.GERMAN);
        Map<?, ?> pending = post("/click", "selector=inputButton");
        assertEquals("pending", pending.get("status"));
        Map<?, ?> answer = post("/exec", "op=dialog&button=ok&text=" + q("Ada"));
        assertEquals("done", answer.get("status"));
        assertEquals("Input", answer.get("title"));
        assertEquals("Name?", answer.get("message"));
        assertEquals(localized("OptionPane.okButtonText", Locale.GERMAN), answer.get("button"));
        waitForStatus("input Ada");
    }

    @Test
    public void fileChooserTakesAnInsidePathInEnglishAndGermanAndRejectsOutsideWithoutDangerous() throws Exception {
        for (Locale locale : new Locale[]{Locale.ENGLISH, Locale.GERMAN}) {
            useLocale(locale);
            setStatus("Ready");
            Path inside = insideFile("inside-" + locale.getLanguage() + ".txt");
            Map<?, ?> answer = post("/click", "selector=fileButton&dialog=open&dialogPath=" + q(inside.toString()));
            assertEquals(String.valueOf(answer), "done", answer.get("status"));
            assertEquals("Pick file", answer.get("title"));
            assertEquals(localized("FileChooser.openButtonText", locale), answer.get("button"));
            assertNotNull(answer.get("message"));
            waitForStatus("file 0 " + inside.getFileName());
            assertEquals(1, windowCount());
        }

        setStatus("Ready");
        Path outside = outsideFile();
        RawHttp blocked = postRaw("/click", "selector=fileButton&dialog=open&dialogPath=" + q(outside.toString()));
        assertTrue(blocked.toString(), blocked.hasCode("DANGEROUS_DISABLED"));
        assertEquals("the action did not run when its path is denied", "Ready", status());
        assertEquals(1, windowCount());
    }

    @Test
    public void openDialogTakesOutsidePathOnlyWithDangerous() throws Exception {
        Path outside = outsideFile();
        Map<?, ?> pending = post("/click", "selector=fileButton");
        assertEquals("pending", pending.get("status"));
        RawHttp blocked = postRaw("/exec", "op=dialog&button=open&path=" + q(outside.toString()));
        assertTrue(blocked.toString(), blocked.hasCode("DANGEROUS_DISABLED"));
        disposeDialogs();
        Thread.sleep(100);
        SwingPilotServer.stop();
        System.setProperty("swingpilot.dangerous", "true");
        SwingPilotServer.start(0, "none");
        setStatus("Ready");
        Map<?, ?> answer = post("/click", "selector=fileButton&dialog=open&dialogPath=" + q(outside.toString()));
        assertEquals(String.valueOf(answer), "done", answer.get("status"));
        waitForStatus("file 0 " + outside.getFileName());
    }

    @Test
    public void deniedDialogButtonIsNeverPressedBeforeTheActionOrAfterTheDialogOpens() throws Exception {
        useLocale(Locale.ENGLISH);
        SwingPilotServer.stop();
        System.setProperty("swingpilot.deny", "text=Yes");
        SwingPilotServer.start(0, "none");
        setStatus("Ready");
        RawHttp denied = postRaw("/click", "selector=confirmButton&dialog=yes");
        assertTrue(denied.toString(), denied.hasCode("NODE_DENIED"));
        assertEquals("denied before the action ran", "Ready", status());
        assertEquals(1, windowCount());

        System.clearProperty("swingpilot.deny");
        SwingPilotServer.stop();
        System.setProperty("swingpilot.deny", "secretButton");
        SwingPilotServer.start(0, "none");
        setStatus("Ready");
        RawHttp opened = postRaw("/click", "selector=customButton&dialog=Proceed");
        assertTrue(opened.toString(), opened.hasCode("NODE_DENIED"));
        disposeDialogs();
        Thread.sleep(50);
        assertTrue("the denied button must not have run", !"custom pressed".equals(status()));
        assertEquals(1, windowCount());
    }

    private Path insideFile(String name) throws IOException {
        Path cwd = Paths.get("").toAbsolutePath();
        Path file = Files.createTempFile(cwd, "swingpilot-dialog-", "-" + name);
        cleanup.add(file);
        return file;
    }

    private Path outsideFile() throws IOException {
        Path dir = Files.createTempDirectory("swingpilot-dialog-outside-");
        cleanup.add(dir);
        Path file = dir.resolve("outside.txt");
        Files.write(file, "outside".getBytes(StandardCharsets.UTF_8));
        cleanup.add(file);
        assertTrue(!file.toRealPath().startsWith(FileDrag.workingDirectory()));
        return file;
    }
}
