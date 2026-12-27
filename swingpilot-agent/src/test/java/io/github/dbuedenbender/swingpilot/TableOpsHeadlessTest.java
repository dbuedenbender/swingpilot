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

import java.awt.Component;
import java.awt.Rectangle;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.AbstractCellEditor;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JPanel;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;
import javax.swing.table.TableCellEditor;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** Table rows by content, lookup editors and the settle step, run without a window (headless). */
public class TableOpsHeadlessTest {

    private Fixture f;

    @Before
    public void build() throws Exception {
        f = Fixture.create();
        DenyList.setDenyPatterns(Collections.<String>emptyList());
    }

    @After
    public void clearDenyList() {
        DenyList.setDenyPatterns(Collections.<String>emptyList());
    }

    private interface Body {
        void run() throws Exception;
    }

    private static void edt(final Body body) {
        Fixture.onEdt(new Callable<Object>() {
            @Override
            public Object call() throws Exception {
                body.run();
                return null;
            }
        });
    }

    private static void fails(String code, Body body) {
        try {
            edt(body);
            fail("expected " + code);
        } catch (SwingPilotException e) {
            assertEquals(e.getMessage(), code, e.code);
        }
    }

    @Test
    public void rowsByContentMatchRenderedText() {
        edt(new Body() {
            @Override
            public void run() {
                assertEquals(1, TableOps.row(f.table, "Order=#1002"));
                assertEquals(1, TableOps.row(f.table, "Qty = 10"));
                assertEquals(0, TableOps.row(f.table, "Order=#1001;Paid=true"));
                assertEquals(1, TableOps.row(f.table, " 1 "));
            }
        });
        edt(new Body() {
            @Override
            public void run() {
                f.table.getModel().setValueAt(Boolean.TRUE, 1, 2);
            }
        });
        fails("NODE_AMBIGUOUS", new Body() {
            @Override
            public void run() {
                TableOps.row(f.table, "Paid=true");
            }
        });
        fails("ROW_NOT_FOUND", new Body() {
            @Override
            public void run() {
                TableOps.row(f.table, "Order=#9999");
            }
        });
        fails("ROW_NOT_FOUND", new Body() {
            @Override
            public void run() {
                TableOps.row(f.table, "5");
            }
        });
        fails("ROW_NOT_FOUND", new Body() {
            @Override
            public void run() {
                TableOps.row(f.table, "-1");
            }
        });
        fails("INVALID_VALUE", new Body() {
            @Override
            public void run() {
                TableOps.conditions(f.table, "Qty");
            }
        });
        fails("INVALID_VALUE", new Body() {
            @Override
            public void run() {
                TableOps.conditions(f.table, "=5");
            }
        });
        fails("INVALID_VALUE", new Body() {
            @Override
            public void run() {
                TableOps.conditions(f.table, " ; ; ");
            }
        });
        fails("ITEM_NOT_FOUND", new Body() {
            @Override
            public void run() {
                TableOps.conditions(f.table, "Nope=1");
            }
        });
    }

    @Test
    public void columnsByHeaderModelNameOrIndex() {
        edt(new Body() {
            @Override
            public void run() {
                assertEquals(0, TableOps.column(f.table, "Order"));
                assertEquals(1, TableOps.column(f.table, "Qty"));
                assertEquals(2, TableOps.column(f.table, "Paid"));
                assertEquals(1, TableOps.column(f.table, " 1 "));
                assertEquals(2, TableOps.column(f.table, "2"));
            }
        });
        fails("ITEM_NOT_FOUND", new Body() {
            @Override
            public void run() {
                TableOps.column(f.table, "Price");
            }
        });
        fails("ITEM_NOT_FOUND", new Body() {
            @Override
            public void run() {
                TableOps.column(f.table, "7");
            }
        });
    }

    @Test
    public void lookupButtonsFindOnlyVisibleButtonsOutsideComboBoxes() {
        final JPanel panel = new JPanel();
        final JTextField field = new JTextField();
        final JButton button = new JButton("...");
        panel.add(field);
        panel.add(button);
        final JPanel hidden = new JPanel();
        final JButton invisible = new JButton("hidden");
        invisible.setVisible(false);
        hidden.add(invisible);
        final JComboBox<String> combo = new JComboBox<>(new String[]{"a"});
        edt(new Body() {
            @Override
            public void run() {
                List<javax.swing.AbstractButton> found = TableOps.lookupButtons(panel);
                assertEquals(1, found.size());
                assertTrue(found.contains(button));
                assertTrue(TableOps.lookupButtons(button).isEmpty());
                assertTrue(TableOps.lookupButtons(invisible).isEmpty());
                assertTrue(TableOps.lookupButtons(combo).isEmpty());
                assertTrue(TableOps.lookupButtons(hidden).isEmpty());
            }
        });
    }

    @Test
    public void editWritesThroughTheCellEditor() {
        edt(new Body() {
            @Override
            public void run() {
                TableOps.edit(f.table, params("row", "0", "column", "Qty", "value", "5"));
                TableOps.edit(f.table, params("row", "1", "column", "Paid", "value", "true"));
            }
        });
        assertEquals("5", String.valueOf(f.table.getModel().getValueAt(0, 1)));
        assertEquals(Boolean.TRUE, f.table.getModel().getValueAt(1, 2));
        final JTable readOnly = readOnlyTable();
        fails("UNSUPPORTED_ACTION", new Body() {
            @Override
            public void run() {
                TableOps.edit(readOnly, params("row", "0", "column", "0", "value", "x"));
            }
        });
    }

    @Test
    public void editPointsLookupEditorsToTheLookupAction() {
        final JTable table = tableWithEditor(new LookupEditor());
        final SwingPilotException[] failure = new SwingPilotException[1];
        edt(new Body() {
            @Override
            public void run() {
                try {
                    TableOps.edit(table, params("row", "0", "column", "0", "value", "x"));
                } catch (SwingPilotException e) {
                    failure[0] = e;
                }
            }
        });
        assertNotNull(failure[0]);
        assertEquals("UNSUPPORTED_NODE", failure[0].code);
        assertTrue(failure[0].getMessage(), failure[0].getMessage().contains("action=lookup"));
    }

    @Test
    public void editReportsARejectedValue() {
        final JTable table = tableWithEditor(new RejectingEditor());
        fails("INVALID_VALUE", new Body() {
            @Override
            public void run() {
                TableOps.edit(table, params("row", "0", "column", "0", "value", "nope"));
            }
        });
    }

    @Test
    public void lookupClicksTheEditorButton() {
        final LookupEditor editor = new LookupEditor();
        final JTable table = tableWithEditor(editor);
        edt(new Body() {
            @Override
            public void run() {
                TableOps.lookup(table, params("row", "0", "column", "0"));
            }
        });
        assertEquals(1, editor.clicks.get());
        fails("ITEM_NOT_FOUND", new Body() {
            @Override
            public void run() {
                TableOps.lookup(table, params("row", "0", "column", "0", "buttonIndex", "1"));
            }
        });
        fails("ITEM_NOT_FOUND", new Body() {
            @Override
            public void run() {
                TableOps.lookup(table, params("row", "0", "column", "0", "buttonIndex", "-1"));
            }
        });
        editor.button.setEnabled(false);
        fails("NODE_DISABLED", new Body() {
            @Override
            public void run() {
                TableOps.lookup(table, params("row", "0", "column", "0"));
            }
        });
        editor.button.setEnabled(true);
        fails("UNSUPPORTED_NODE", new Body() {
            @Override
            public void run() {
                TableOps.lookup(f.table, params("row", "0", "column", "Qty"));
            }
        });
        fails("UNSUPPORTED_ACTION", new Body() {
            @Override
            public void run() {
                TableOps.lookup(readOnlyTable(), params("row", "0", "column", "0"));
            }
        });
    }

    @Test
    public void settleWaitsOnlyForWritesThatAnsweredDone() {
        final Map<String, Object> done = new LinkedHashMap<>();
        done.put("status", "done");
        assertEquals(done, Settle.apply(op(Operations.Kind.WRITE, done), params("settleMs", "0")));
        assertEquals(done, Settle.apply(op(Operations.Kind.WRITE, done), params("settleMs", "1")));
        assertEquals(done, Settle.apply(op(Operations.Kind.READ, done), params("settleMs", "5")));
        // a negative value is clamped to no wait
        assertEquals(done, Settle.apply(op(Operations.Kind.WRITE, done), params("settleMs", "-5")));
        final Map<String, Object> pending = new LinkedHashMap<>();
        pending.put("status", "pending");
        assertEquals(pending, Settle.apply(op(Operations.Kind.WRITE, pending), params("settleMs", "1")));
    }

    @Test
    public void windowInfoBounds() {
        Map<String, Object> bounds = WindowInfo.bounds(new Rectangle(1, 2, 3, 4));
        assertEquals(1, bounds.get("x"));
        assertEquals(2, bounds.get("y"));
        assertEquals(3, bounds.get("width"));
        assertEquals(4, bounds.get("height"));
    }

    private static Operations.Operation op(final Operations.Kind kind, final Map<String, Object> result) {
        return new Operations.Operation("test", kind, new Operations.Handler() {
            @Override
            public Map<String, Object> apply(Map<String, String> p) {
                return result;
            }
        });
    }

    private static JTable readOnlyTable() {
        return new JTable(new DefaultTableModel(new Object[][]{{"x"}}, new Object[]{"Value"}) {
            private static final long serialVersionUID = 1L;

            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        });
    }

    private static JTable tableWithEditor(TableCellEditor editor) {
        JTable table = new JTable(new DefaultTableModel(new Object[][]{{"a"}, {"b"}}, new Object[]{"Value"}));
        table.getColumnModel().getColumn(0).setCellEditor(editor);
        return table;
    }

    private static Map<String, String> params(String... kv) {
        Map<String, String> p = new HashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            p.put(kv[i], kv[i + 1]);
        }
        return p;
    }

    /** A cell editor that looks like an LOV: a text field plus a button. */
    private static class LookupEditor extends AbstractCellEditor implements TableCellEditor {
        private static final long serialVersionUID = 1L;
        final JPanel panel = new JPanel();
        final JTextField field = new JTextField(5);
        final JButton button = new JButton("...");
        final AtomicInteger clicks = new AtomicInteger();

        LookupEditor() {
            panel.add(field);
            panel.add(button);
            button.addActionListener(new ActionListener() {
                @Override
                public void actionPerformed(ActionEvent e) {
                    clicks.incrementAndGet();
                }
            });
        }

        @Override
        public Component getTableCellEditorComponent(JTable table, Object value, boolean selected, int row, int column) {
            field.setText(value == null ? "" : String.valueOf(value));
            return panel;
        }

        @Override
        public Object getCellEditorValue() {
            return field.getText();
        }
    }

    /** An editor that never accepts its value. */
    private static class RejectingEditor extends AbstractCellEditor implements TableCellEditor {
        private static final long serialVersionUID = 1L;
        private final JTextField field = new JTextField();

        @Override
        public Component getTableCellEditorComponent(JTable table, Object value, boolean selected, int row, int column) {
            field.setText(value == null ? "" : String.valueOf(value));
            return field;
        }

        @Override
        public Object getCellEditorValue() {
            return field.getText();
        }

        @Override
        public boolean stopCellEditing() {
            return false;
        }
    }

    @Test
    public void aFailedLookupClosesTheEditorWithoutWriting() {
        final LookupEditor editor = new LookupEditor() {
            private static final long serialVersionUID = 1L;

            @Override
            public Object getCellEditorValue() {
                return "committed";
            }
        };
        final JTable table = tableWithEditor(editor);
        fails("ITEM_NOT_FOUND", new Body() {
            @Override
            public void run() {
                TableOps.lookup(table, params("row", "0", "column", "0", "buttonIndex", "1"));
            }
        });
        edt(new Body() {
            @Override
            public void run() {
                assertFalse("the editor stays open", table.isEditing());
            }
        });
        fails("ITEM_NOT_FOUND", new Body() {
            @Override
            public void run() {
                TableOps.lookup(table, params("row", "0", "column", "0", "buttonIndex", "-1"));
            }
        });
        edt(new Body() {
            @Override
            public void run() {
                assertFalse("the editor stays open", table.isEditing());
            }
        });
        try {
            edt(new Body() {
                @Override
                public void run() {
                    TableOps.lookup(table, params("row", "0", "column", "0", "buttonIndex", "x"));
                }
            });
            fail("expected a NumberFormatException");
        } catch (NumberFormatException e) {
            edt(new Body() {
                @Override
                public void run() {
                    assertFalse(table.isEditing());
                }
            });
        }
        editor.button.setEnabled(false);
        fails("NODE_DISABLED", new Body() {
            @Override
            public void run() {
                TableOps.lookup(table, params("row", "0", "column", "0"));
            }
        });
        edt(new Body() {
            @Override
            public void run() {
                assertFalse("the editor stays open", table.isEditing());
            }
        });
        editor.button.setEnabled(true);
        DenyList.setDenyPatterns(Collections.singletonList("text=..."));
        fails("NODE_DENIED", new Body() {
            @Override
            public void run() {
                TableOps.lookup(table, params("row", "0", "column", "0"));
            }
        });
        edt(new Body() {
            @Override
            public void run() {
                assertFalse("the editor stays open", table.isEditing());
            }
        });
        assertEquals("a", table.getModel().getValueAt(0, 0));
        assertEquals(0, editor.clicks.get());
    }

    @Test
    public void aFailedEditClosesTheEditorWithoutWriting() {
        fails("INVALID_VALUE", new Body() {
            @Override
            public void run() {
                TableOps.edit(f.table, params("row", "0", "column", "Paid", "value", "maybe"));
            }
        });
        edt(new Body() {
            @Override
            public void run() {
                assertFalse(f.table.isEditing());
            }
        });
        assertEquals(Boolean.TRUE, f.table.getModel().getValueAt(0, 2));
        // an editor that does not even react to cancel must not stay open either
        final JTable stubborn = tableWithEditor(new RejectingEditor() {
            private static final long serialVersionUID = 1L;

            @Override
            public void cancelCellEditing() {
                throw new IllegalStateException("application bug");
            }
        });
        fails("INVALID_VALUE", new Body() {
            @Override
            public void run() {
                TableOps.edit(stubborn, params("row", "0", "column", "0", "value", "nope"));
            }
        });
        edt(new Body() {
            @Override
            public void run() {
                assertFalse(stubborn.isEditing());
            }
        });
        assertEquals("a", stubborn.getModel().getValueAt(0, 0));
    }

    @Test
    public void anEditableComboBoxEditorTakesNewText() {
        final JComboBox<String> combo = new JComboBox<>(new String[]{"x", "y"});
        final JTable table = tableWithEditor(new javax.swing.DefaultCellEditor(combo));
        fails("ITEM_NOT_FOUND", new Body() {
            @Override
            public void run() {
                TableOps.edit(table, params("row", "0", "column", "0", "value", "new"));
            }
        });
        edt(new Body() {
            @Override
            public void run() {
                assertFalse(table.isEditing());
                combo.setEditable(true);
                TableOps.edit(table, params("row", "0", "column", "0", "value", "new"));
                TableOps.edit(table, params("row", "1", "column", "0", "value", "y"));
            }
        });
        assertEquals("new", table.getModel().getValueAt(0, 0));
        assertEquals("y", table.getModel().getValueAt(1, 0));
        try {
            edt(new Body() {
                @Override
                public void run() {
                    Actions.select(combo, "nope", null);
                }
            });
            fail("select stays strict");
        } catch (SwingPilotException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("swing_set_text"));
        }
    }

    @Test
    public void ambiguousRowsAreListedUpToTwenty() {
        final JTable table = numbers(100);
        try {
            edt(new Body() {
                @Override
                public void run() {
                    TableOps.row(table, "Kind=k");
                }
            });
            fail("expected NODE_AMBIGUOUS");
        } catch (SwingPilotException e) {
            assertEquals("NODE_AMBIGUOUS", e.code);
            assertEquals(20, ((List<?>) e.details.get("matches")).size());
            assertEquals(100, e.details.get("matchCount"));
            assertNotNull(e.details.get("hint"));
            assertFalse(e.getMessage(), e.getMessage().contains("21"));
        }
    }

    @Test
    public void aSlowRowSearchEndsWithItsOwnError() {
        final JTable table = numbers(5);
        fails("TABLE_TOO_SLOW", new Body() {
            @Override
            public void run() {
                TableOps.row(table, "Code=R4", false, null, new RowSearch(System.nanoTime() - 1));
            }
        });
    }

    @Test
    public void whereSearchesTheWholeTable() throws Exception {
        Map<String, Object> r = TableOps.tableRows(numbers(1500), params("where", "Code=R1200", "limit", "5"), 10000, 200);
        assertEquals(Collections.singletonList(1200), r.get("matches"));
        assertEquals(true, r.get("matchesComplete"));
        assertEquals(5, ((List<?>) r.get("rows")).size());
        assertEquals(true, r.get("complete"));
        assertEquals(false, r.get("wholeTable"));
        assertFalse(r.containsKey("searchedRows"));
        r = TableOps.tableRows(numbers(1500), params("where", "Code=R2", "from", "1400"), 10000, 200);
        assertEquals("rows before the page count too", Collections.singletonList(2), r.get("matches"));
        r = TableOps.tableRows(numbers(3), params("where", "Code=R2", "from", "50"), 10000, 200);
        assertEquals(Collections.singletonList(2), r.get("matches"));
        assertEquals(true, r.get("matchesComplete"));
        r = TableOps.tableRows(numbers(3), params(), 10000, 200);
        assertEquals(true, r.get("wholeTable"));
        assertFalse(r.containsKey("matches") || r.containsKey("matchesComplete") || r.containsKey("warning"));
    }

    @Test
    public void aSearchThatRanOutOfTimeSaysSo() throws Exception {
        Map<String, Object> r = TableOps.tableRows(numbers(1500),
                params("where", "Code=R1200", "from", "10", "limit", "5"), 0, 200);
        assertEquals(Collections.emptyList(), r.get("matches"));
        assertEquals(false, r.get("matchesComplete"));
        assertEquals("[{from=10, to=14}]", String.valueOf(r.get("searchedRows")));
        assertNotNull(r.get("hint"));
        assertEquals("the page itself is complete", true, r.get("complete"));
    }

    @Test
    public void shortPassesOnTheEventThreadReadEveryRowOnce() throws Exception {
        Map<String, Object> r = TableOps.tableRows(numbers(50), params("cells", "true"), 10000, 0);
        List<?> rows = (List<?>) r.get("rows");
        assertEquals(50, rows.size());
        for (int i = 0; i < 50; i++) {
            assertEquals("R" + i + " | k", rows.get(i));
        }
        assertEquals(50, ((List<?>) r.get("cells")).size());
    }

    @Test
    public void rowsThatDisappearOrStayEmptyAreReported() throws Exception {
        final DefaultTableModel model = new DefaultTableModel(new Object[]{"Code"}, 0);
        for (int i = 0; i < 20; i++) {
            model.addRow(new Object[]{i == 1 ? null : "R" + i});
        }
        final JTable table = new JTable(model);
        table.getColumnModel().getColumn(0).setCellRenderer(new DefaultTableCellRenderer() {
            private static final long serialVersionUID = 1L;

            @Override
            public Component getTableCellRendererComponent(JTable t, Object value, boolean selected, boolean focus,
                    int row, int column) {
                if (row == 5 && model.getRowCount() == 20) {
                    java.awt.EventQueue.invokeLater(new Runnable() {
                        @Override
                        public void run() {
                            model.setRowCount(10);
                        }
                    });
                }
                return super.getTableCellRendererComponent(t, value, selected, focus, row, column);
            }
        });
        Map<String, Object> r = TableOps.tableRows(table, params("where", "Code=R15"), 10000, 0);
        assertEquals(10, r.get("rowCount"));
        assertEquals(false, r.get("complete"));
        assertEquals(false, r.get("matchesComplete"));
        assertEquals(1, r.get("emptyRows"));
        String warning = String.valueOf(r.get("warning"));
        assertTrue(warning, warning.contains("had 20 rows") && warning.contains("larger settleMs"));
    }

    @Test
    public void shownTextWinsAndModelValuesAreOnlyAFallbackForReads() throws Exception {
        final JTable table = names();
        // "1" is shown in row 1, and is the model value of row 0
        Map<String, Object> r = TableOps.tableRows(table, params("where", "Group=1"), 10000, 200);
        assertEquals(Collections.singletonList(1), r.get("matches"));
        assertFalse(r.containsKey("matchedBy"));
        r = TableOps.tableRows(table, params("where", "Group=3"), 10000, 200);
        assertEquals(Collections.singletonList(2), r.get("matches"));
        assertEquals("value", r.get("matchedBy"));
        r = TableOps.tableRows(table, params("where", "Group=1", "raw", "true"), 10000, 200);
        assertEquals(Collections.singletonList(0), r.get("matches"));
        assertEquals("[A | 1, B | 2, C | 3]", String.valueOf(r.get("rows")));
        fails("ROW_NOT_FOUND", new Body() {
            @Override
            public void run() {
                TableOps.select(table, params("row", "Group=3"));
            }
        });
        fails("ROW_NOT_FOUND", new Body() {
            @Override
            public void run() {
                TableOps.edit(table, params("row", "Group=3", "column", "Code", "value", "x"));
            }
        });
        edt(new Body() {
            @Override
            public void run() {
                assertEquals("nothing was selected", -1, table.getSelectedRow());
                TableOps.select(table, params("row", "Group=1"));
                assertEquals(1, table.getSelectedRow());
                TableOps.select(table, params("row", "Group=1", "raw", "true"));
                assertEquals(0, table.getSelectedRow());
                boolean[] byValue = new boolean[1];
                assertEquals(2, TableOps.row(table, "Group=3", false, byValue, RowSearch.current()));
                assertTrue(byValue[0]);
            }
        });
    }

    @Test
    public void aFailingRendererDoesNotBreakTheRead() {
        final JTable table = numbers(3);
        table.getColumnModel().getColumn(0).setCellRenderer(new DefaultTableCellRenderer() {
            private static final long serialVersionUID = 1L;

            @Override
            public Component getTableCellRendererComponent(JTable t, Object value, boolean selected, boolean focus,
                    int row, int column) {
                if (row == 1 || row == -1) {
                    throw new NullPointerException("row not loaded");
                }
                super.getTableCellRendererComponent(t, value, selected, focus, row, column);
                setText("#" + value);
                return this;
            }
        });
        final boolean[] fails = new boolean[1];
        final Object broken = new Object() {
            @Override
            public String toString() {
                throw new IllegalStateException("application bug");
            }
        };
        final javax.swing.ListCellRenderer<Object> failing = new javax.swing.DefaultListCellRenderer() {
            private static final long serialVersionUID = 1L;

            @Override
            public Component getListCellRendererComponent(javax.swing.JList<?> l, Object value, int index,
                    boolean selected, boolean focus) {
                if (index == 1) {
                    throw new NoClassDefFoundError("app class");
                }
                super.getListCellRendererComponent(l, value, index, selected, focus);
                setText("#" + value);
                return this;
            }
        };
        edt(new Body() {
            @Override
            public void run() {
                assertEquals("#R0 | k", CellText.rowText(table, 0));
                assertEquals("R1 | k", CellText.rowText(table, 1));
                table.getColumnModel().getColumn(0).setHeaderRenderer(table.getColumnModel().getColumn(0).getCellRenderer());
                assertEquals("Code", CellText.headerText(table, 0));
                assertEquals(3, NodeInfo.info(table).get("rowCount"));
                table.getModel().setValueAt(null, 1, 0);
                assertEquals("", CellText.cellText(table, 1, 0));
                assertEquals(broken.getClass().getName(), CellText.str(broken));
                f.list.setCellRenderer(failing);
                assertEquals("#one", CellText.listText(f.list, 0));
                assertEquals("two", CellText.listText(f.list, 1));
                JComboBox<Object> combo = new JComboBox<>(new Object[]{"a", "b"});
                combo.setRenderer(failing);
                assertEquals("#a", CellText.comboText(combo, "a", 0));
                assertEquals("b", CellText.comboText(combo, "b", 1));
                f.tree.setCellRenderer(new javax.swing.tree.TreeCellRenderer() {
                    @Override
                    public Component getTreeCellRendererComponent(javax.swing.JTree tree, Object value, boolean selected,
                            boolean expanded, boolean leaf, int row, boolean focus) {
                        if (fails[0]) {
                            throw new NullPointerException("not loaded");
                        }
                        return new JTextField("shown");
                    }
                });
                assertEquals("shown", CellText.treeText(f.tree, 0));
                fails[0] = true;
                assertEquals("Root", CellText.treeText(f.tree, 0));
            }
        });
    }

    @Test
    public void passwordCellsStayMaskedWithRawValues() throws Exception {
        final class Secret extends javax.swing.JPasswordField implements javax.swing.table.TableCellRenderer {
            private static final long serialVersionUID = 1L;

            @Override
            public Component getTableCellRendererComponent(JTable t, Object value, boolean selected, boolean focus,
                    int row, int column) {
                return this;
            }
        }
        final JTable table = numbers(1);
        table.getColumnModel().getColumn(0).setCellRenderer(new Secret());
        assertEquals("[*** | k]", String.valueOf(TableOps.tableRows(table, params("raw", "true"), 1000, 200).get("rows")));
    }

    private static JTable numbers(int rows) {
        DefaultTableModel model = new DefaultTableModel(new Object[]{"Code", "Kind"}, 0);
        for (int i = 0; i < rows; i++) {
            model.addRow(new Object[]{"R" + i, "k"});
        }
        return new JTable(model);
    }

    /** The group column holds an id and shows a name; the name of id 2 is "1". */
    private static JTable names() {
        JTable table = new JTable(new DefaultTableModel(new Object[][]{{"A", 1}, {"B", 2}, {"C", 3}},
                new Object[]{"Code", "Group"}));
        table.getColumnModel().getColumn(1).setCellRenderer(new DefaultTableCellRenderer() {
            private static final long serialVersionUID = 1L;

            @Override
            protected void setValue(Object value) {
                setText(Integer.valueOf(2).equals(value) ? "1" : "Name " + value);
            }
        });
        return table;
    }

    private static final String PASSWORD = "s3cret";

    private static class SecretRenderer extends javax.swing.JPasswordField implements javax.swing.table.TableCellRenderer,
            javax.swing.ListCellRenderer<Object>, javax.swing.tree.TreeCellRenderer {
        private static final long serialVersionUID = 1L;

        @Override
        public Component getTableCellRendererComponent(JTable t, Object value, boolean selected, boolean focus,
                int row, int column) {
            return show(value);
        }

        @Override
        public Component getListCellRendererComponent(javax.swing.JList<?> l, Object value, int index, boolean selected,
                boolean focus) {
            return show(value);
        }

        @Override
        public Component getTreeCellRendererComponent(javax.swing.JTree tree, Object value, boolean selected,
                boolean expanded, boolean leaf, int row, boolean focus) {
            return show(value);
        }

        private Component show(Object value) {
            setText(String.valueOf(value));
            return this;
        }
    }

    private static JTable passwords() {
        return new JTable(new DefaultTableModel(new Object[][]{{"A", PASSWORD}, {"B", PASSWORD}},
                new Object[]{"User", "Password"}));
    }

    private static void assertCellsMasked(final JTable table) throws Exception {
        for (String raw : new String[]{"false", "true"}) {
            Map<String, Object> r = TableOps.tableRows(table, params("cells", "true", "raw", raw), 10000, 200);
            assertEquals("[A | ***, B | ***]", String.valueOf(r.get("rows")));
            assertEquals("[Password]", String.valueOf(r.get("redactedColumns")));
            assertFalse(r.toString(), r.toString().contains(PASSWORD));
            for (String value : new String[]{PASSWORD, "wrong", "***"}) {
                try {
                    TableOps.tableRows(table, params("where", "Password=" + value, "raw", raw), 10000, 200);
                    fail("a condition on a password column is an oracle");
                } catch (SwingPilotException e) {
                    assertEquals("INVALID_VALUE", e.code);
                    assertTrue(e.getMessage(), e.getMessage().contains("holds passwords"));
                }
            }
        }
        edt(new Body() {
            @Override
            public void run() {
                table.setRowSelectionInterval(0, 0);
                Map<String, Object> cell = TableOps.cellInfo(table, params("row", "User=A", "column", "Password"));
                assertEquals("***", cell.get("text"));
                assertEquals("***", cell.get("value"));
                assertEquals(true, cell.get("redacted"));
                String info = String.valueOf(NodeInfo.info(table));
                assertTrue(info, info.contains("redacted=true") && !info.contains(PASSWORD));
            }
        });
        for (final String raw : new String[]{"false", "true"}) {
            fails("INVALID_VALUE", new Body() {
                @Override
                public void run() {
                    TableOps.select(table, params("row", "Password=" + PASSWORD, "raw", raw));
                }
            });
            fails("INVALID_VALUE", new Body() {
                @Override
                public void run() {
                    TableOps.cellInfo(table, params("row", "User=A;Password=x", "column", "User", "raw", raw));
                }
            });
        }
    }

    @Test
    public void passwordRenderersAndEditorsHideTheCell() throws Exception {
        JTable rendered = passwords();
        rendered.getColumnModel().getColumn(1).setCellRenderer(new SecretRenderer());
        assertCellsMasked(rendered);

        JTable edited = passwords();
        edited.getColumnModel().getColumn(1).setCellEditor(
                new javax.swing.DefaultCellEditor(new javax.swing.JPasswordField()));
        assertCellsMasked(edited);

        JTable composite = passwords();
        composite.getColumnModel().getColumn(1).setCellRenderer(new javax.swing.table.TableCellRenderer() {
            @Override
            public Component getTableCellRendererComponent(JTable t, Object value, boolean selected, boolean focus,
                    int row, int column) {
                JPanel inner = new JPanel();
                inner.add(new javax.swing.JPasswordField(String.valueOf(value)));
                JPanel panel = new JPanel();
                panel.add(new javax.swing.JLabel("key"));
                panel.add(inner);
                return panel;
            }
        });
        assertCellsMasked(composite);

        JTable failing = passwords();
        failing.getColumnModel().getColumn(1).setCellRenderer(new javax.swing.table.TableCellRenderer() {
            @Override
            public Component getTableCellRendererComponent(JTable t, Object value, boolean selected, boolean focus,
                    int row, int column) {
                if (value != null) {
                    throw new IllegalStateException("application bug");
                }
                return new javax.swing.JPasswordField();
            }
        });
        assertCellsMasked(failing);
    }

    @Test
    public void aPasswordCellInAMixedColumnIsNoOracle() {
        final JTable table = passwords();
        final SecretRenderer secret = new SecretRenderer();
        table.getColumnModel().getColumn(1).setCellRenderer(new DefaultTableCellRenderer() {
            private static final long serialVersionUID = 1L;

            @Override
            public Component getTableCellRendererComponent(JTable t, Object value, boolean selected, boolean focus,
                    int row, int column) {
                return row == 1 ? secret.show(value)
                        : super.getTableCellRendererComponent(t, "public", selected, focus, row, column);
            }
        });
        fails("INVALID_VALUE", new Body() {
            @Override
            public void run() {
                TableOps.row(table, "Password=" + PASSWORD);
            }
        });
        fails("INVALID_VALUE", new Body() {
            @Override
            public void run() {
                TableOps.row(table, "Password=wrong");
            }
        });
    }

    @Test
    public void editingAPasswordCellShowsNeitherOldNorNewValue() {
        final JTable table = passwords();
        table.getColumnModel().getColumn(1).setCellRenderer(new SecretRenderer());
        edt(new Body() {
            @Override
            public void run() {
                assertTrue(table.editCellAt(0, 1));
                JTextField editor = (JTextField) table.getEditorComponent();
                Map<String, Object> info = NodeInfo.info(editor);
                assertEquals("***", info.get("text"));
                assertEquals(true, info.get("redacted"));
                assertEquals(null, Selectors.textOf(editor));
                table.getCellEditor().cancelCellEditing();
                assertTrue(table.editCellAt(0, 0));
                assertEquals("A", NodeInfo.info(table.getEditorComponent()).get("text"));
                table.getCellEditor().cancelCellEditing();
                TableOps.edit(table, params("row", "0", "column", "Password", "value", "new"));
                assertEquals("new", table.getValueAt(0, 1));
                table.getColumnModel().getColumn(1).setCellEditor(new RejectingEditor());
            }
        });
        try {
            edt(new Body() {
                @Override
                public void run() {
                    TableOps.edit(table, params("row", "0", "column", "Password", "value", "typed"));
                }
            });
            fail("expected INVALID_VALUE");
        } catch (SwingPilotException e) {
            assertEquals("INVALID_VALUE", e.code);
            assertFalse(e.getMessage(), e.getMessage().contains("typed"));
        }
    }

    @Test
    public void passwordItemsOfListComboAndTreeStayHidden() {
        edt(new Body() {
            @Override
            public void run() {
                f.list.setCellRenderer(new SecretRenderer());
                f.country.setRenderer(new SecretRenderer());
                f.tree.setCellRenderer(new SecretRenderer());
                String list = String.valueOf(NodeInfo.info(f.list));
                assertTrue(list, list.contains("redacted=true") && !list.contains("three"));
                String combo = String.valueOf(NodeInfo.info(f.country));
                assertTrue(combo, combo.contains("redacted=true") && !combo.contains("Country["));
                String tree = String.valueOf(NodeInfo.info(f.tree));
                assertTrue(tree, tree.contains("redacted=true") && !tree.contains("Leaf"));
            }
        });
        fails("ITEM_NOT_FOUND", new Body() {
            @Override
            public void run() {
                Actions.select(f.list, "three", null);
            }
        });
        fails("TREE_ITEM_NOT_FOUND", new Body() {
            @Override
            public void run() {
                Actions.select(f.tree, "Leaf", null);
            }
        });
        fails("TREE_ITEM_NOT_FOUND", new Body() {
            @Override
            public void run() {
                Actions.select(f.tree, "Child > Leaf", null);
            }
        });
    }
}
