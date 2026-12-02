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
import javax.swing.table.DefaultTableModel;
import javax.swing.table.TableCellEditor;

import static org.junit.Assert.assertEquals;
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
    private static final class LookupEditor extends AbstractCellEditor implements TableCellEditor {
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
    private static final class RejectingEditor extends AbstractCellEditor implements TableCellEditor {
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
}
