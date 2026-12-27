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
import java.awt.Component;
import java.awt.EventQueue;
import java.awt.GridLayout;
import java.awt.datatransfer.Clipboard;
import java.awt.datatransfer.DataFlavor;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.Callable;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.JTree;
import javax.swing.ListCellRenderer;
import javax.swing.TransferHandler;
import javax.swing.table.DefaultTableModel;
import javax.swing.table.TableCellRenderer;
import javax.swing.tree.TreeCellRenderer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** Cells and entries drawn as passwords but edited in a plain text field: answers, errors, keys and the clipboard. */
@Category(UiTest.class)
public class PasswordCellUiTest {

    private static final String SECRET = "s3cret";

    private JFrame frame;
    private JTable table;
    private JList<String> list;
    private JTree tree;
    private volatile long slowMs;
    private volatile boolean fail;
    private volatile String written;
    private final Clipboard clipboard = new Clipboard("test");

    @Before
    public void show() throws Exception {
        EventQueue.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                build();
            }
        });
        Thread.sleep(300);
    }

    private void build() {
        final JPasswordField shown = new JPasswordField();
        table = new JTable(new DefaultTableModel(new Object[][]{{"A", "old"}, {"B", "old"}}, new Object[]{"Id", "Secret"}) {
            private static final long serialVersionUID = 1L;

            @Override
            public void setValueAt(Object value, int row, int column) {
                written = String.valueOf(value);
                if (fail) {
                    throw new IllegalArgumentException("rejected " + value);
                }
                sleep(slowMs);
                super.setValueAt(value, row, column);
            }
        });
        table.setName("table");
        table.getColumnModel().getColumn(1).setCellRenderer(new TableCellRenderer() {
            @Override
            public Component getTableCellRendererComponent(JTable t, Object value, boolean selected, boolean focus, int row, int column) {
                return shown;
            }
        });
        list = new JList<>(new String[]{"old"});
        list.setName("list");
        tree = new JTree(new Object[]{"old"});
        tree.setName("tree");
        JComboBox<String> combo = new JComboBox<>(new String[]{"old"});
        combo.setName("combo");
        combo.setEditable(true);
        combo.setRenderer(new ListCellRenderer<String>() {
            @Override
            public Component getListCellRendererComponent(JList<? extends String> l, String value, int index, boolean selected,
                    boolean focus) {
                return shown;
            }
        });
        combo.getEditor().getEditorComponent().setName("comboEditor");
        for (JComponent c : new JComponent[]{table, list, tree}) {
            copyToTestClipboard(c);
        }
        JPasswordField pw = new JPasswordField(8);
        pw.setName("pw");
        JTextField plain = new JTextField(8);
        plain.setName("plain");
        JPanel fields = new JPanel();
        fields.add(pw);
        fields.add(plain);
        fields.add(combo);
        JPanel center = new JPanel(new GridLayout(1, 3));
        center.add(new JScrollPane(table));
        center.add(new JScrollPane(list));
        center.add(new JScrollPane(tree));
        frame = new JFrame("Password cells");
        frame.add(fields, BorderLayout.NORTH);
        frame.add(center);
        frame.setBounds(100, 100, 700, 300);
        frame.setVisible(true);
    }

    /** The clipboard of the desktop stays untouched. */
    private void copyToTestClipboard(JComponent c) {
        final TransferHandler original = c.getTransferHandler();
        c.setTransferHandler(new TransferHandler() {
            private static final long serialVersionUID = 1L;

            @Override
            public void exportToClipboard(JComponent source, Clipboard ignored, int action) {
                original.exportToClipboard(source, clipboard, action);
            }
        });
    }

    @After
    public void close() throws Exception {
        EventQueue.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                frame.dispose();
            }
        });
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** The answer, or code and message of the error. */
    private static Map<String, Object> op(String name, String... parameters) {
        Map<String, String> p = new HashMap<>();
        for (int i = 0; i < parameters.length; i += 2) {
            p.put(parameters[i], parameters[i + 1]);
        }
        try {
            return Operations.get(name).handler.apply(p);
        } catch (SwingPilotException e) {
            Map<String, Object> error = new LinkedHashMap<>();
            error.put("code", e.code);
            error.put("message", e.getMessage());
            return error;
        }
    }

    private void openEditor(final int column) {
        Edt.query(new Callable<Object>() {
            @Override
            public Object call() {
                if (table.isEditing()) {
                    table.getCellEditor().cancelCellEditing();
                }
                table.editCellAt(0, column);
                table.getEditorComponent().setName("cell");
                return null;
            }
        });
    }

    private static void assertMarked(Map<String, Object> answer) {
        String text = answer.toString();
        assertFalse(text, text.contains(SECRET));
        assertTrue(text, answer.get("node") instanceof Map);
        assertEquals(text, true, ((Map<?, ?>) answer.get("node")).get("redacted"));
    }

    @Test
    public void textForThePlainEditorIsMarkedWithEveryCommit() {
        for (String operation : new String[]{"setText", "type"}) {
            for (String commit : new String[]{"false", "enter", "tab", "focus"}) {
                openEditor(1);
                assertMarked(op(operation, "selector", "name=cell", "text", SECRET, "commit", commit));
            }
        }
        openEditor(1);
        assertMarked(op("setText", "selector", "name=cell", "text", SECRET, "typed", "true", "commit", "enter"));
        assertEquals(SECRET, written);
        openEditor(1);
        assertMarked(op("textAction", "selector", "name=cell", "action", "append", "value", SECRET));
        assertMarked(op("tableEdit", "selector", "name=table", "row", "0", "column", "Secret", "value", SECRET));
    }

    @Test
    public void ordinaryCellsStayReadable() {
        openEditor(0);
        Map<String, Object> answer = op("setText", "selector", "name=cell", "text", "plain", "commit", "enter");
        assertFalse(answer.toString(), answer.toString().contains("redacted"));
        assertEquals("plain", ((Map<?, ?>) answer.get("node")).get("text"));
    }

    @Test
    public void pendingAnswersAreMarked() {
        slowMs = 2600;
        openEditor(1);
        Map<String, Object> answer = op("setText", "selector", "name=cell", "text", SECRET, "commit", "enter");
        assertEquals("pending", answer.get("status"));
        assertMarked(answer);
        Edt.idle();
        answer = op("tableEdit", "selector", "name=table", "row", "0", "column", "Secret", "value", SECRET);
        assertEquals("pending", answer.get("status"));
        assertMarked(answer);
        Edt.idle();
    }

    @Test
    public void errorsDoNotQuoteTheText() {
        fail = true;
        openEditor(1);
        Map<String, Object> error = op("setText", "selector", "name=cell", "text", SECRET, "commit", "enter");
        assertEquals("ACTION_FAILED", error.get("code"));
        assertFalse(error.toString(), error.toString().contains(SECRET));
        openEditor(1);
        error = op("tableEdit", "selector", "name=table", "row", "0", "column", "Secret", "value", SECRET);
        assertEquals("ACTION_FAILED", error.get("code"));
        assertFalse(error.toString(), error.toString().contains(SECRET));
        error = op("select", "selector", "name=combo", "value", SECRET);
        assertEquals("ITEM_NOT_FOUND", error.get("code"));
        assertFalse(error.toString(), error.toString().contains(SECRET));
        openEditor(0);
        error = op("setText", "selector", "name=cell", "text", "plain", "commit", "enter");
        assertTrue("other fields keep the message: " + error, error.toString().contains("rejected plain"));
    }

    @Test
    public void theEditorOfAComboBoxThatShowsPasswordsIsMarked() {
        assertMarked(op("setText", "selector", "name=combo", "text", SECRET, "commit", "enter"));
        assertMarked(op("setText", "selector", "name=comboEditor", "text", SECRET));
        op("textAction", "selector", "name=combo", "action", "selectAll");
        assertEquals("NODE_DENIED", op("textAction", "selector", "name=combo", "action", "copy").get("code"));
    }

    @Test
    public void aKeyThatStillWaitsCountsAsPartOfAPassword() {
        busy(4000);
        Map<String, Object> answer = op("pressKey", "selector", "name=pw", "key", "A");
        assertEquals("pending", answer.get("status"));
        assertEquals(true, answer.get("redacted"));
        assertEquals("pressed A", answer.get("key"));
        assertFalse("the target is not known yet: " + answer, answer.containsKey("target"));
        assertEquals("a", Edt.query(new Callable<String>() {
            @Override
            public String call() {
                return new String(((JPasswordField) Selectors.find("name=pw", null, null)).getPassword());
            }
        }));
    }

    @Test
    public void aPendingKeyForACheckedOrdinaryFieldSaysSo() throws Exception {
        EventQueue.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                Selectors.find("name=plain", null, null).addKeyListener(new java.awt.event.KeyAdapter() {
                    @Override
                    public void keyReleased(java.awt.event.KeyEvent e) {
                        sleep(2600);
                    }
                });
            }
        });
        Map<String, Object> answer = op("pressKey", "selector", "name=plain", "key", "A");
        assertEquals("pending", answer.get("status"));
        assertEquals(false, answer.get("redacted"));
        Edt.idle();
    }

    private static void busy(final long ms) {
        EventQueue.invokeLater(new Runnable() {
            @Override
            public void run() {
                sleep(ms);
            }
        });
    }

    private String copied() throws Exception {
        return clipboard.getContents(null) == null ? "" : String.valueOf(clipboard.getData(DataFlavor.stringFlavor));
    }

    @Test
    public void copyAndCutOfAPasswordCellAreRefused() throws Exception {
        op("selectRows", "selector", "name=table", "indices", "0");
        for (String keys : new String[]{"CTRL+C", "CTRL+X", "CTRL+INSERT"}) {
            Map<String, Object> error = op("hotkey", "selector", "name=table", "keys", keys);
            assertEquals(keys, "NODE_DENIED", error.get("code"));
            assertTrue(error.toString(), String.valueOf(error.get("message")).contains("password cell"));
        }
        assertEquals("NODE_DENIED", op("pressKey", "selector", "name=table", "key", "C", "modifiers", "CTRL").get("code"));
        assertEquals("", copied());
    }

    @Test
    public void copyWithoutAPasswordCellWorks() throws Exception {
        Edt.query(new Callable<Object>() {
            @Override
            public Object call() {
                table.setCellSelectionEnabled(true);
                table.changeSelection(0, 0, false, false);
                list.setSelectedIndex(0);
                tree.setSelectionRow(0);
                return null;
            }
        });
        assertEquals("done", op("hotkey", "selector", "name=table", "keys", "CTRL+C").get("status"));
        assertEquals("A", copied());
        assertEquals("done", op("hotkey", "selector", "name=list", "keys", "CTRL+C").get("status"));
        assertEquals("old", copied());
        assertEquals("done", op("hotkey", "selector", "name=tree", "keys", "CTRL+C").get("status"));
    }

    @Test
    public void copyFromAListOrTreeThatShowsPasswordsIsRefused() throws Exception {
        final JPasswordField shown = new JPasswordField();
        Edt.query(new Callable<Object>() {
            @Override
            public Object call() {
                list.setCellRenderer(new ListCellRenderer<String>() {
                    @Override
                    public Component getListCellRendererComponent(JList<? extends String> l, String value, int index,
                            boolean selected, boolean focus) {
                        return shown;
                    }
                });
                tree.setCellRenderer(new TreeCellRenderer() {
                    @Override
                    public Component getTreeCellRendererComponent(JTree t, Object value, boolean selected, boolean expanded,
                            boolean leaf, int row, boolean focus) {
                        return shown;
                    }
                });
                list.setSelectedIndex(0);
                tree.setSelectionRow(0);
                return null;
            }
        });
        assertEquals("NODE_DENIED", op("hotkey", "selector", "name=list", "keys", "CTRL+C").get("code"));
        assertEquals("NODE_DENIED", op("hotkey", "selector", "name=tree", "keys", "CTRL+C").get("code"));
        assertEquals("", copied());
    }
}
