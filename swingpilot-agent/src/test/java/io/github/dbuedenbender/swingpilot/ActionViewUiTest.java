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
import java.nio.charset.StandardCharsets;
import java.util.Map;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.Timer;
import javax.swing.table.DefaultTableModel;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeFalse;

/** Action answers that carry the updated screen: changes, full and none, settleMs and the 1 KB budget. */
@Category(UiTest.class)
public class ActionViewUiTest {

    private static JFrame frame;
    private static JTextField nameField;
    private static JLabel status;
    private static DefaultTableModel model;
    private static JButton lateButton;
    private static JFrame child;

    @BeforeClass
    public static void showWindow() throws Exception {
        assumeFalse("needs a display; run with -Dtest.headless=false", GraphicsEnvironment.isHeadless());
        EventQueue.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                frame = new JFrame("Action View UI Test");
                model = new DefaultTableModel(new Object[][]{
                    {"1001", "Gearbox", 2, "Open"},
                    {"1002", "Bearing", 10, "Shipped"},
                }, new Object[]{"Order", "Item", "Quantity", "Status"});
                JTable table = new JTable(model);
                table.setName("ordersTable");
                JScrollPane scroll = new JScrollPane(table);
                scroll.setPreferredSize(new java.awt.Dimension(320, 120));

                nameField = new JTextField(10);
                nameField.setName("nameField");
                JButton save = new JButton("Save");
                save.setName("saveButton");
                save.addActionListener(new ActionListener() {
                    @Override
                    public void actionPerformed(ActionEvent e) {
                        model.addRow(new Object[]{String.valueOf(1001 + model.getRowCount()),
                            nameField.getText(), 1, "Open"});
                        status.setText("Saved " + nameField.getText());
                    }
                });
                lateButton = new JButton("Later");
                lateButton.setName("lateButton");
                lateButton.addActionListener(new ActionListener() {
                    @Override
                    public void actionPerformed(ActionEvent e) {
                        Timer timer = new Timer(120, new ActionListener() {
                            @Override
                            public void actionPerformed(ActionEvent ignored) {
                                status.setText("Late done");
                            }
                        });
                        timer.setRepeats(false);
                        timer.start();
                    }
                });
                JButton openChild = new JButton("Child");
                openChild.setName("childButton");
                openChild.addActionListener(new ActionListener() {
                    @Override
                    public void actionPerformed(ActionEvent e) {
                        child = new JFrame("Child Window");
                        child.setName("childWindow");
                        child.getContentPane().add(new JLabel("Child text"));
                        child.setSize(200, 100);
                        child.setVisible(true);
                    }
                });
                JPanel top = new JPanel();
                top.add(nameField);
                top.add(save);
                top.add(lateButton);
                top.add(openChild);

                JPanel many = new JPanel(new GridLayout(20, 20));
                for (int i = 0; i < 400; i++) {
                    many.add(new JLabel("field" + i));
                }
                status = new JLabel("Ready");
                status.setName("status");

                frame.getContentPane().add(top, BorderLayout.NORTH);
                frame.getContentPane().add(scroll, BorderLayout.WEST);
                frame.getContentPane().add(many, BorderLayout.CENTER);
                frame.getContentPane().add(status, BorderLayout.SOUTH);
                frame.setSize(900, 700);
                frame.setLocationRelativeTo(null);
                frame.setVisible(true);
            }
        });
    }

    @AfterClass
    public static void close() throws Exception {
        EventQueue.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                if (child != null) {
                    child.dispose();
                    child = null;
                }
                if (frame != null) {
                    frame.dispose();
                }
            }
        });
    }

    @Before
    public void start() throws Exception {
        SwingPilotServer.start(0, "none");
        EventQueue.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                if (child != null) {
                    child.dispose();
                    child = null;
                }
                model.setRowCount(0);
                model.addRow(new Object[]{"1001", "Gearbox", 2, "Open"});
                model.addRow(new Object[]{"1002", "Bearing", 10, "Shipped"});
                nameField.setText("");
                status.setText("Ready");
            }
        });
    }

    @After
    public void stop() {
        SwingPilotServer.stop();
    }

    private static RawHttp post(String path, String form) throws Exception {
        return RawHttp.post(path, form, "X-SwingPilot-Client: test");
    }

    private static Map<?, ?> json(RawHttp response) {
        assertEquals(response.body, 200, response.status);
        return (Map<?, ?>) Json.parse(response.body);
    }

    @Test
    public void savingTheFormReturnsTheNewTableRowAndTheNewStatusText() throws Exception {
        post("/setText", "selector=nameField&text=Ada&view=none");
        RawHttp response = post("/click", "selector=saveButton&mode=fire&view=changes");
        Map<?, ?> answer = json(response);
        assertEquals("done", answer.get("status"));
        Map<?, ?> view = (Map<?, ?>) answer.get("view");
        assertNotNull(answer.toString(), view);
        String text = Json.write(view);
        assertTrue(text, text.contains("row 2: 1003 | Ada | 1 | Open"));
        assertTrue(text, text.contains("Saved Ada"));
    }

    @Test
    public void changesStayUnderOneKilobyteOnAScreenWith400Components() throws Exception {
        RawHttp response = post("/setText", "selector=nameField&text=A&view=changes");
        Map<?, ?> answer = json(response);
        Map<?, ?> view = (Map<?, ?>) answer.get("view");
        assertNotNull(answer.toString(), view);
        assertTrue(view.toString().contains("value=\"A\""));
        byte[] bytes = response.body.getBytes(StandardCharsets.UTF_8);
        assertTrue("view=changes answer was " + bytes.length + " bytes: " + response.body,
                bytes.length < 1024);
    }

    @Test
    public void fullAndNoneModesAndInvalidValues() throws Exception {
        Map<?, ?> full = json(post("/setText", "selector=nameField&text=Full&view=full"));
        assertTrue(full.get("view") instanceof String);
        assertTrue(String.valueOf(full.get("view")).contains("ordersTable"));
        assertTrue(String.valueOf(full.get("view")).contains("value=\"Full\""));

        Map<?, ?> none = json(post("/setText", "selector=nameField&text=None&view=none"));
        assertFalse(none.containsKey("view"));

        RawHttp bad = post("/setText", "selector=nameField&text=Bad&view=everything");
        assertEquals(400, bad.status);
        assertTrue(bad.hasCode("INVALID_VALUE"));
        assertEquals("the invalid view must not run the action", "None", Edt.query(new java.util.concurrent.Callable<String>() {
            @Override
            public String call() {
                return nameField.getText();
            }
        }));
    }

    @Test
    public void aNewWindowIsPartOfTheViewChanges() throws Exception {
        RawHttp response = post("/click", "selector=childButton&mode=fire&view=changes");
        Map<?, ?> answer = json(response);
        Map<?, ?> view = (Map<?, ?>) answer.get("view");
        assertNotNull(answer.toString(), view);
        String text = Json.write(view);
        assertTrue(text, text.contains("Child Window"));
        assertTrue(text, text.contains("Child text"));
    }

    @Test
    public void settleMsIncludesLateUpdatesInTheView() throws Exception {
        RawHttp response = post("/click", "selector=lateButton&mode=fire&view=changes&settleMs=800");
        Map<?, ?> answer = json(response);
        Map<?, ?> view = (Map<?, ?>) answer.get("view");
        assertNotNull(answer.toString(), view);
        assertTrue(Json.write(view), Json.write(view).contains("Late done"));
    }
}
