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
import java.awt.GridLayout;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Callable;
import javax.swing.InputVerifier;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JFormattedTextField;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.text.NumberFormatter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeFalse;

/**
 * {@code mode=user} moves the focus before the click action: an invalid field blocks the click and the answer
 * names the field that kept the focus, and a formatted field commits before the button's listener runs. Both
 * work while the window is in the background.
 */
@Category(UiTest.class)
public class FocusUiTest {

    private static JFrame frame;
    private static JTextField verifiedField;
    private static JFormattedTextField formattedField;
    private static JButton saveButton;
    private static JLabel status;
    private static int clicks;
    private static final List<String> events = new ArrayList<>();

    @BeforeClass
    public static void showWindow() throws Exception {
        assumeFalse("needs a display; run with -Dtest.headless=false", GraphicsEnvironment.isHeadless());
        EventQueue.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                frame = new JFrame("Focus UI Test");
                verifiedField = new JTextField("OK", 12);
                verifiedField.setName("verifiedField");
                verifiedField.setInputVerifier(new InputVerifier() {
                    @Override
                    public boolean verify(JComponent input) {
                        return "OK".equals(((JTextField) input).getText().trim());
                    }
                });
                NumberFormatter formatter = new NumberFormatter(
                        new DecimalFormat("0.00", DecimalFormatSymbols.getInstance(Locale.ROOT)));
                formatter.setValueClass(Double.class);
                formattedField = new JFormattedTextField(formatter);
                formattedField.setName("formattedField");
                formattedField.setColumns(12);
                formattedField.addFocusListener(new FocusAdapter() {
                    @Override
                    public void focusLost(FocusEvent e) {
                        record("lost");
                    }
                });
                saveButton = new JButton("Save");
                saveButton.setName("saveButton");
                saveButton.addActionListener(new ActionListener() {
                    @Override
                    public void actionPerformed(ActionEvent e) {
                        clicks++;
                        record("action:" + formattedField.getText());
                        status.setText("Saved " + verifiedField.getText() + " / " + formattedField.getText());
                    }
                });
                status = new JLabel("Ready");
                status.setName("status");

                JPanel panel = new JPanel(new GridLayout(0, 1));
                panel.add(verifiedField);
                panel.add(formattedField);
                panel.add(saveButton);
                frame.getContentPane().add(panel, BorderLayout.CENTER);
                frame.getContentPane().add(status, BorderLayout.SOUTH);
                frame.setSize(360, 220);
                frame.setVisible(true);
                frame.validate();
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
        EventQueue.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                clicks = 0;
                status.setText("Ready");
                verifiedField.setText("OK");
                formattedField.setValue(null);
                formattedField.setText("");
            }
        });
        synchronized (events) {
            events.clear();
        }
    }

    @After
    public void stop() {
        SwingPilotServer.stop();
    }

    private static void record(String event) {
        synchronized (events) {
            events.add(event);
        }
    }

    private static List<String> events() {
        synchronized (events) {
            return new ArrayList<>(events);
        }
    }

    private static String q(String value) throws Exception {
        return java.net.URLEncoder.encode(value, "UTF-8");
    }

    private static Map<?, ?> post(String path, String body) throws Exception {
        RawHttp r = RawHttp.post(path, body, "X-SwingPilot-Client: test");
        assertEquals(path + " " + body + " -> " + r, 200, r.status);
        return (Map<?, ?>) Json.parse(r.body);
    }

    private static RawHttp postRaw(String path, String body) throws Exception {
        return RawHttp.post(path, body, "X-SwingPilot-Client: test");
    }

    private static int clicks() {
        return Edt.query(new Callable<Integer>() {
            @Override
            public Integer call() {
                return clicks;
            }
        }).intValue();
    }

    private static String fieldText(final JTextField field) {
        return Edt.query(new Callable<String>() {
            @Override
            public String call() {
                return field.getText();
            }
        });
    }

    @Test
    public void invalidFieldBlocksClickOnSaveAndAnswerNamesTheField() throws Exception {
        post("/click", "selector=verifiedField&mode=user");
        post("/setText", "selector=verifiedField&text=BAD");
        RawHttp r = postRaw("/click", "selector=saveButton&mode=user");
        assertEquals(r.toString(), 409, r.status);
        assertTrue(r.toString(), r.hasCode("FOCUS_REJECTED"));
        assertTrue(r.toString(), r.body.contains("verifiedField"));
        assertTrue(r.toString(), r.body.contains("BAD"));
        assertTrue("the answer names the field that kept the focus: " + r, r.body.contains("\"focusOwner\""));
        assertTrue(r.toString(), r.body.contains("kept the focus"));
        assertEquals("Save did not run", 0, clicks());
        assertEquals("Ready", Edt.query(new Callable<String>() {
            @Override
            public String call() {
                return status.getText();
            }
        }));
    }

    @Test
    public void formattedFieldCommitsBeforeButtonAction() throws Exception {
        post("/click", "selector=formattedField&mode=user");
        post("/type", "selector=formattedField&text=" + q("12.5"));
        assertEquals("12.5", fieldText(formattedField));
        post("/click", "selector=saveButton&mode=user");
        assertEquals(1, clicks());
        assertEquals("Saved OK / 12.50", Edt.query(new Callable<String>() {
            @Override
            public String call() {
                return status.getText();
            }
        }));
        assertEquals("12.50", fieldText(formattedField));
        List<String> events = events();
        int action = events.indexOf("action:12.50");
        assertTrue(events.toString(), action > 0);
        assertTrue(events.toString(), events.subList(0, action).contains("lost"));
    }

    @Test
    public void focusMovesAndValidatesWhileTheWindowIsInTheBackground() throws Exception {
        final JFrame[] other = new JFrame[1];
        post("/click", "selector=verifiedField&mode=user");
        post("/setText", "selector=verifiedField&text=BAD");
        EventQueue.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                other[0] = new JFrame("Focus UI Background");
                other[0].setSize(220, 120);
                other[0].setVisible(true);
                other[0].toFront();
                other[0].requestFocus();
            }
        });
        try {
            long end = System.currentTimeMillis() + 3000;
            while (!other[0].isFocused() && System.currentTimeMillis() < end) {
                Thread.sleep(50);
            }
            assertTrue("the other window has the focus", other[0].isFocused());
            assertFalse("the tested window is in the background", frame.isFocused());

            RawHttp blocked = postRaw("/click", "selector=saveButton&mode=user");
            assertEquals(blocked.toString(), 409, blocked.status);
            assertTrue(blocked.toString(), blocked.hasCode("FOCUS_REJECTED"));
            assertTrue(blocked.toString(), blocked.body.contains("verifiedField"));
            assertEquals(0, clicks());

            post("/setText", "selector=verifiedField&text=OK");
            post("/click", "selector=formattedField&mode=user");
            post("/type", "selector=formattedField&text=" + q("7.5"));
            // A real focus loss (the other window can take it back asynchronously on some desktops)
            // commits the formatted field early to "7.50"; either way Save must see the formatted value.
            String typed = fieldText(formattedField);
            assertTrue("typed text: " + typed, "7.5".equals(typed) || "7.50".equals(typed));
            post("/click", "selector=saveButton&mode=user");
            assertEquals(1, clicks());
            assertEquals("Saved OK / 7.50", Edt.query(new Callable<String>() {
                @Override
                public String call() {
                    return status.getText();
                }
            }));
            List<String> events = events();
            int action = events.indexOf("action:7.50");
            assertTrue(events.toString(), action > 0);
            assertTrue(events.toString(), events.subList(0, action).contains("lost"));
        } finally {
            EventQueue.invokeAndWait(new Runnable() {
                @Override
                public void run() {
                    other[0].dispose();
                }
            });
        }
    }
}
