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
import java.awt.Component;
import java.awt.EventQueue;
import java.awt.GraphicsEnvironment;
import java.awt.GridLayout;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.net.URLEncoder;
import java.util.Arrays;
import java.util.EventObject;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.AbstractCellEditor;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.table.DefaultTableModel;
import javax.swing.table.TableCellEditor;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeFalse;

/**
 * Table cells by content, cell clicks, lookup editors, commit modes of text actions, the default button of a
 * dialog and dialogs that open late. Needs a display.
 */
@Category(UiTest.class)
public class TableAndCommitUiTest {

    private static JFrame frame;
    private static JLabel status;
    private static JTable table;
    private static JTextField bound;
    private static JTextField filter;
    private static final AtomicInteger TYPED = new AtomicInteger();
    /** Text of the bound field at its last focus loss; kept apart from the status, which other tests check. */
    private static final java.util.concurrent.atomic.AtomicReference<String> LOST =
            new java.util.concurrent.atomic.AtomicReference<>();

    @BeforeClass
    public static void showWindow() throws Exception {
        assumeFalse("needs a display; run with -Dtest.headless=false", GraphicsEnvironment.isHeadless());
        EventQueue.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                frame = new JFrame("Table UI Test");
                status = new JLabel("Ready");
                status.setName("status");

                DefaultTableModel model = new DefaultTableModel(new Object[][]{
                        {"A", "G1", ""}, {"B", "G2", ""}, {"C", "G1", ""}}, new Object[]{"Code", "Group", "Lookup"}) {
                    @Override
                    public boolean isCellEditable(int row, int column) {
                        return column != 0;
                    }
                };
                table = new JTable(model);
                table.setName("table");
                table.getColumnModel().getColumn(2).setCellEditor(new LookupEditor());
                table.addMouseListener(new MouseAdapter() {
                    @Override
                    public void mouseClicked(MouseEvent e) {
                        if (e.getClickCount() == 2) {
                            status.setText("double " + table.rowAtPoint(e.getPoint()) + "/"
                                    + table.columnAtPoint(e.getPoint()));
                        }
                    }
                });

                bound = new JTextField(10);
                bound.setName("bound");
                bound.addFocusListener(new FocusAdapter() {
                    @Override
                    public void focusLost(FocusEvent e) {
                        LOST.set(bound.getText());
                    }
                });
                filter = new JTextField(10);
                filter.setName("filter");
                filter.addKeyListener(new KeyAdapter() {
                    @Override
                    public void keyTyped(KeyEvent e) {
                        TYPED.incrementAndGet();
                    }
                });
                JButton later = new JButton("Later");
                later.setName("later");
                later.addActionListener(new ActionListener() {
                    @Override
                    public void actionPerformed(ActionEvent e) {
                        // like many applications: the dialog comes after the listener has returned
                        SwingUtilities.invokeLater(new Runnable() {
                            @Override
                            public void run() {
                                JOptionPane.showMessageDialog(frame, "Late message", "Late", JOptionPane.INFORMATION_MESSAGE);
                                status.setText("late closed");
                            }
                        });
                    }
                });

                JPanel fields = new JPanel(new GridLayout(1, 3));
                fields.add(bound);
                fields.add(filter);
                fields.add(later);
                frame.getContentPane().add(fields, BorderLayout.NORTH);
                frame.getContentPane().add(new JScrollPane(table), BorderLayout.CENTER);
                frame.getContentPane().add(status, BorderLayout.SOUTH);
                frame.setSize(500, 300);
                frame.setVisible(true);
            }
        });
    }

    /** A text field that cannot be edited plus a button that opens a modal selection dialog, like an LOV panel. */
    static final class LookupEditor extends AbstractCellEditor implements TableCellEditor {
        private static final long serialVersionUID = 1L;
        private final JPanel panel = new JPanel(new BorderLayout());
        private final JTextField text = new JTextField();

        LookupEditor() {
            text.setEditable(false);
            JButton open = new JButton("...");
            open.addActionListener(new ActionListener() {
                @Override
                public void actionPerformed(ActionEvent e) {
                    final JDialog pick = new JDialog(frame, "Pick", true);
                    JButton take = new JButton("Take");
                    take.addActionListener(new ActionListener() {
                        @Override
                        public void actionPerformed(ActionEvent e) {
                            text.setText("picked");
                            pick.dispose();
                            stopCellEditing();
                        }
                    });
                    JButton cancel = new JButton("Cancel");
                    cancel.addActionListener(new ActionListener() {
                        @Override
                        public void actionPerformed(ActionEvent e) {
                            pick.dispose();
                            cancelCellEditing();
                        }
                    });
                    JPanel content = new JPanel();
                    content.add(new JLabel("Choose"));
                    content.add(take);
                    content.add(cancel);
                    pick.getContentPane().add(content);
                    pick.getRootPane().setDefaultButton(cancel);
                    pick.pack();
                    pick.setLocationRelativeTo(frame);
                    pick.setVisible(true);
                }
            });
            panel.add(text, BorderLayout.CENTER);
            panel.add(open, BorderLayout.EAST);
        }

        @Override
        public boolean isCellEditable(EventObject e) {
            return true;
        }

        @Override
        public Object getCellEditorValue() {
            return text.getText();
        }

        @Override
        public Component getTableCellEditorComponent(JTable t, Object value, boolean selected, int row, int column) {
            text.setText(value == null ? "" : String.valueOf(value));
            return panel;
        }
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
                status.setText("Ready");
                if (table.isEditing()) {
                    table.getCellEditor().cancelCellEditing();
                }
            }
        });
    }

    @After
    public void stop() {
        SwingPilotServer.stop();
    }

    private static String q(String value) throws Exception {
        return URLEncoder.encode(value, "UTF-8");
    }

    private static Map<?, ?> post(String body) throws Exception {
        RawHttp r = RawHttp.post("/exec", body, "X-SwingPilot-Client: test");
        assertEquals(body + " -> " + r, 200, r.status);
        return (Map<?, ?>) Json.parse(r.body);
    }

    private static RawHttp postRaw(String body) throws Exception {
        return RawHttp.post("/exec", body, "X-SwingPilot-Client: test");
    }

    private static Map<?, ?> get(String query) throws Exception {
        RawHttp r = RawHttp.get("/exec?" + query);
        assertEquals(query + " -> " + r, 200, r.status);
        return (Map<?, ?>) Json.parse(r.body);
    }

    private static String status() {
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

    private static Object cell(final int row, final int column) {
        return Edt.query(new Callable<Object>() {
            @Override
            public Object call() {
                return table.getValueAt(row, column);
            }
        });
    }

    @Test
    public void rowsCanBeAddressedByContent() throws Exception {
        assertEquals("B", get("op=tableCell&selector=table&row=" + q("Code=B") + "&column=Code").get("text"));
        assertEquals(2L, get("op=tableCell&selector=table&row=" + q("Group=G1;Code=C") + "&column=0").get("row"));
        assertTrue(RawHttp.get("/exec?op=tableCell&selector=table&column=0&row=" + q("Code=Z")).hasCode("ROW_NOT_FOUND"));
        assertTrue(RawHttp.get("/exec?op=tableCell&selector=table&column=0&row=" + q("Group=G1")).hasCode("NODE_AMBIGUOUS"));
        assertTrue(RawHttp.get("/exec?op=tableCell&selector=table&column=0&row=" + q("Nope=1")).hasCode("ITEM_NOT_FOUND"));
        post("op=tableEdit&selector=table&row=" + q("Code=B") + "&column=Group&value=G3");
        assertEquals("G3", cell(1, 1));
        post("op=tableEdit&selector=table&row=" + q("Code=B") + "&column=Group&value=G2");
    }

    @Test
    public void rowsReportMatchesAndCells() throws Exception {
        Map<?, ?> rows = get("op=tableRows&selector=table&settleMs=0&cells=true&where=" + q("Group=G1"));
        assertEquals(Arrays.asList(0L, 2L), rows.get("matches"));
        List<?> cells = (List<?>) rows.get("cells");
        assertEquals(3, cells.size());
        assertEquals(Arrays.asList("B", "G2", ""), cells.get(1));
        Map<?, ?> plain = get("op=tableRows&selector=table&settleMs=0");
        assertNull(plain.get("cells"));
        assertNull(plain.get("matches"));
    }

    @Test
    public void doubleClickIntoACellReachesTheMouseListeners() throws Exception {
        Map<?, ?> r = post("op=tableClick&selector=table&row=" + q("Code=C") + "&column=Code&clicks=2");
        assertEquals("done", r.get("status"));
        waitForStatus("double 2/0");
        assertNull("no editor in a read-only column", r.get("editor"));
    }

    @Test
    public void clickReportsTheActiveEditor() throws Exception {
        Map<?, ?> r = post("op=tableClick&selector=table&row=0&column=Lookup");
        Map<?, ?> editor = (Map<?, ?>) r.get("editor");
        assertNotNull(String.valueOf(r), editor);
        assertEquals("JPanel", editor.get("type"));
        assertEquals("Lookup", editor.get("column"));
        assertNotNull(editor.get("uid"));
    }

    @Test
    public void lookupOpensTheDialogOfTheEditorButton() throws Exception {
        Map<?, ?> r = post("op=tableLookup&selector=table&row=" + q("Code=A") + "&column=Lookup");
        assertEquals("pending", r.get("status"));
        Map<?, ?> dialog = (Map<?, ?>) ((List<?>) r.get("dialogs")).get(0);
        assertEquals("Pick", dialog.get("title"));
        assertEquals("the default button is what accept presses", "Cancel", dialog.get("defaultButton"));
        RawHttp take = RawHttp.post("/click", "selector=" + q("text=Take"), "X-SwingPilot-Client: test");
        assertEquals(take.toString(), 200, take.status);
        long end = System.currentTimeMillis() + 5000;
        while (!"picked".equals(cell(0, 2)) && System.currentTimeMillis() < end) {
            Thread.sleep(50);
        }
        assertEquals("picked", cell(0, 2));
        assertTrue(postRaw("op=tableLookup&selector=table&row=0&column=Group").hasCode("UNSUPPORTED_NODE"));
        RawHttp edit = postRaw("op=tableEdit&selector=table&row=0&column=Lookup&value=x");
        assertTrue(edit.toString(), edit.hasCode("UNSUPPORTED_NODE") && edit.body.contains("action=lookup"));
    }

    private static void waitForLost(String expected) throws Exception {
        long end = System.currentTimeMillis() + 5000;
        while (!expected.equals(LOST.get()) && System.currentTimeMillis() < end) {
            Thread.sleep(50);
        }
        assertEquals(expected, LOST.get());
    }

    @Test
    public void commitFocusNotifiesFocusListeners() throws Exception {
        post("op=setText&selector=bound&text=x1&commit=focus");
        waitForLost("x1");
        post("op=type&selector=bound&text=2&commit=focus");
        waitForLost("x12");
        assertEquals("done", post("op=setText&selector=bound&text=t&commit=tab").get("status"));
        assertTrue(postRaw("op=setText&selector=bound&text=t&commit=later").hasCode("INVALID_VALUE"));
    }

    @Test
    public void typedSetTextClearsAndTypesKeyByKey() throws Exception {
        post("op=setText&selector=filter&text=zz");
        TYPED.set(0);
        post("op=setText&selector=filter&text=abc&typed=true");
        assertEquals(3, TYPED.get());
        assertEquals("abc", Edt.query(new Callable<String>() {
            @Override
            public String call() {
                return filter.getText();
            }
        }));
    }

    @Test
    public void settleMsReportsADialogThatOpensLate() throws Exception {
        Map<?, ?> r = post("op=click&selector=later&settleMs=500");
        assertEquals("done", r.get("status"));
        List<?> dialogs = (List<?>) r.get("dialogs");
        assertNotNull("the late dialog is reported: " + r, dialogs);
        assertEquals("Late", ((Map<?, ?>) dialogs.get(0)).get("title"));
        post("op=window&action=dismiss&window=" + q("title:Late"));
        waitForStatus("late closed");
        assertNull("without a late dialog nothing is added", post("op=click&selector=bound&settleMs=100").get("dialogs"));
    }

    @Test
    public void clickWithModifiersExtendsTheSelection() throws Exception {
        post("op=tableClick&selector=table&row=0&column=Code");
        post("op=tableClick&selector=table&row=2&column=Code&modifiers=SHIFT");
        assertEquals("[0, 1, 2]", selectedRows());
        if (!System.getProperty("os.name", "").startsWith("Mac")) {
            post("op=tableClick&selector=table&row=1&column=Code&modifiers=CTRL");
            assertEquals("[0, 2]", selectedRows());
        }
        assertTrue(postRaw("op=tableClick&selector=table&row=0&column=Code&modifiers=HYPER").hasCode("INVALID_KEY"));
    }

    @Test
    public void selectAllThroughTheEndpoint() throws Exception {
        assertEquals("done", post("op=selectAll&selector=table").get("status"));
        assertEquals("[0, 1, 2]", selectedRows());
        assertNull(get("op=tableCell&selector=table&row=0&column=Code").get("rendererError"));
    }

    private static String selectedRows() {
        return Edt.query(new Callable<String>() {
            @Override
            public String call() {
                return Arrays.toString(table.getSelectedRows());
            }
        });
    }

    @Test
    public void editingAPasswordCellIsAnsweredAsRedacted() throws Exception {
        final javax.swing.table.TableCellEditor[] old = new javax.swing.table.TableCellEditor[1];
        EventQueue.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                old[0] = table.getColumnModel().getColumn(1).getCellEditor();
                table.getColumnModel().getColumn(1).setCellEditor(
                        new javax.swing.DefaultCellEditor(new javax.swing.JPasswordField()));
            }
        });
        Object before = cell(1, 1);
        try {
            RawHttp r = postRaw("op=tableEdit&selector=table&row=1&column=Group&value=s3cret");
            assertEquals(r.toString(), 200, r.status);
            assertTrue(r.body, !r.body.contains("s3cret"));
            Map<?, ?> answer = (Map<?, ?>) Json.parse(r.body);
            assertEquals(true, answer.get("redacted"));
            assertEquals("the recorder looks here", true, ((Map<?, ?>) answer.get("node")).get("redacted"));
            assertEquals("s3cret", cell(1, 1));
            RawHttp read = RawHttp.get("/exec?op=tableCell&selector=table&row=1&column=Group");
            assertTrue(read.body, !read.body.contains("s3cret") && read.body.contains("redacted"));
            RawHttp click = postRaw("op=tableClick&selector=table&row=1&column=Group&clicks=2");
            assertTrue(click.body, !click.body.contains("s3cret"));
            EventQueue.invokeAndWait(new Runnable() {
                @Override
                public void run() {
                    table.removeEditor();
                    table.changeSelection(1, 1, false, false);
                }
            });
            assertEquals("a table passes keys on to the editor", true, post("op=pressKey&selector=table&key=S").get("redacted"));
            EventQueue.invokeAndWait(new Runnable() {
                @Override
                public void run() {
                    table.removeEditor();
                    table.changeSelection(1, 0, false, false);
                }
            });
            assertNull(post("op=pressKey&selector=table&key=DOWN").get("redacted"));
        } finally {
            restore(old[0], before);
        }
        assertNull(post("op=tableEdit&selector=table&row=1&column=Group&value=" + before).get("redacted"));
    }

    @Test
    public void aPendingEditSaysThatTheCellIsNoPasswordCell() throws Exception {
        Object before = cell(1, 1);
        final javax.swing.event.TableModelListener dialog = new javax.swing.event.TableModelListener() {
            @Override
            public void tableChanged(javax.swing.event.TableModelEvent e) {
                table.getModel().removeTableModelListener(this);
                javax.swing.JOptionPane.showMessageDialog(table, "Changed");
            }
        };
        EventQueue.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                table.getModel().addTableModelListener(dialog);
            }
        });
        Map<?, ?> answer = post("op=tableEdit&selector=table&row=1&column=Group&value=pendingValue");
        assertEquals("pending", answer.get("status"));
        assertEquals(false, answer.get("redacted"));
        post("op=window&action=accept");
        restore(null, before);
    }

    private static void restore(final javax.swing.table.TableCellEditor editor, final Object value) throws Exception {
        EventQueue.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                if (table.isEditing()) {
                    table.getCellEditor().cancelCellEditing();
                }
                table.getColumnModel().getColumn(1).setCellEditor(editor);
                table.setValueAt(value, 1, 1);
            }
        });
    }

    /** Reading one cell takes a while, so the search needs several event-thread steps before the action. */
    @Test
    public void actionsFindTheirRowInASlowTable() throws Exception {
        final JTable[] slow = new JTable[1];
        final JFrame[] window = new JFrame[1];
        EventQueue.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                slow[0] = new JTable(new DefaultTableModel(new Object[]{"Code", "Value"}, 1500) {
                    private static final long serialVersionUID = 1L;

                    @Override
                    public Object getValueAt(int row, int column) {
                        long begin = System.nanoTime();
                        while (System.nanoTime() - begin < 300000) {
                            // a slow model
                        }
                        return column == 0 ? "S" + row : super.getValueAt(row, column);
                    }
                });
                slow[0].setName("slow");
                window[0] = new JFrame("Slow Table");
                window[0].getContentPane().add(new JScrollPane(slow[0]));
                window[0].setSize(300, 200);
                window[0].setLocation(520, 0);
                window[0].setVisible(true);
            }
        });
        try {
            String row = "&selector=slow&row=" + q("Code=S1400");
            assertEquals("done", post("op=tableEdit&column=Value&value=x" + row).get("status"));
            assertEquals("x", get("op=tableCell&column=Value" + row).get("text"));
            assertEquals("done", post("op=tableClick&column=Code" + row).get("status"));
            assertEquals("done", post("op=tableSelect" + row).get("status"));
            assertEquals("done", post("op=tableScroll" + row).get("status"));
            assertEquals(1400, (int) Edt.query(new Callable<Integer>() {
                @Override
                public Integer call() {
                    return slow[0].getSelectedRow();
                }
            }));
            assertTrue(postRaw("op=tableSelect&selector=slow&row=" + q("Code=none")).hasCode("ROW_NOT_FOUND"));
        } finally {
            EventQueue.invokeAndWait(new Runnable() {
                @Override
                public void run() {
                    window[0].dispose();
                }
            });
        }
    }
}
