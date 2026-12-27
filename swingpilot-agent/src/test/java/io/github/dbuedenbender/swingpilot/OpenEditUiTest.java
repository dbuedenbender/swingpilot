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

import java.awt.Component;
import java.awt.GraphicsEnvironment;
import java.awt.Rectangle;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.Callable;
import javax.swing.AbstractCellEditor;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.RowFilter;
import javax.swing.RowSorter;
import javax.swing.SortOrder;
import javax.swing.event.TableModelEvent;
import javax.swing.event.TableModelListener;
import javax.swing.table.DefaultTableModel;
import javax.swing.table.TableCellEditor;
import javax.swing.table.TableRowSorter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeFalse;

/**
 * An edit is open in the sorted column when an action arrives. The action ends the edit, which moves the rows A, B, C,
 * D to B, C, D, Z; it must still reach the row that the caller named.
 */
@Category(UiTest.class)
public class OpenEditUiTest {

    private JFrame frame;
    private JTable table;
    private DefaultTableModel model;
    private TableRowSorter<DefaultTableModel> sorter;

    @Before
    public void show() {
        assumeFalse("needs a display; run with -Dtest.headless=false", GraphicsEnvironment.isHeadless());
        edt(new Runnable() {
            @Override
            public void run() {
                model = new DefaultTableModel(new Object[][]{{"A", "1", ""}, {"B", "2", ""}, {"C", "3", ""}, {"D", "4", ""}},
                        new Object[]{"Id", "Qty", "Lookup"});
                table = new JTable(model);
                table.setName("table");
                sorter = new TableRowSorter<>(model);
                sorter.setSortsOnUpdates(true);
                table.setRowSorter(sorter);
                sorter.setSortKeys(Collections.singletonList(new RowSorter.SortKey(0, SortOrder.ASCENDING)));
                table.getColumnModel().getColumn(2).setCellEditor(new ButtonEditor());
                frame = new JFrame("Open Edit Test");
                frame.getContentPane().add(new JScrollPane(table));
                frame.setSize(400, 250);
                frame.setVisible(true);
            }
        });
        openEdit("Z");
    }

    @After
    public void close() {
        if (frame != null) {
            edt(new Runnable() {
                @Override
                public void run() {
                    frame.dispose();
                }
            });
        }
    }

    /** Writes "found" into its cell when its button is clicked. */
    private static final class ButtonEditor extends AbstractCellEditor implements TableCellEditor {
        private static final long serialVersionUID = 1L;
        private final JPanel panel = new JPanel();
        private String value = "";

        ButtonEditor() {
            JButton button = new JButton("...");
            button.addActionListener(new java.awt.event.ActionListener() {
                @Override
                public void actionPerformed(java.awt.event.ActionEvent e) {
                    value = "found";
                    stopCellEditing();
                }
            });
            panel.add(button);
        }

        @Override
        public Component getTableCellEditorComponent(JTable t, Object v, boolean selected, int row, int column) {
            value = String.valueOf(v);
            return panel;
        }

        @Override
        public Object getCellEditorValue() {
            return value;
        }
    }

    private static void edt(final Runnable body) {
        Edt.query(new Callable<Object>() {
            @Override
            public Object call() {
                body.run();
                return null;
            }
        });
    }

    private void openEdit(final String text) {
        edt(new Runnable() {
            @Override
            public void run() {
                if (table.isEditing()) {
                    // editCellAt would commit it and move the rows
                    table.getCellEditor().cancelCellEditing();
                }
                table.clearSelection();
                assertTrue(table.editCellAt(0, 0));
                ((JTextField) table.getEditorComponent()).setText(text);
            }
        });
    }

    /** The answer's status, or the error code. */
    private static String op(String name, String... kv) {
        Map<String, String> p = new HashMap<>();
        p.put("selector", "name=table");
        for (int i = 0; i < kv.length; i += 2) {
            p.put(kv[i], kv[i + 1]);
        }
        try {
            return String.valueOf(Operations.get(name).handler.apply(p).get("status"));
        } catch (SwingPilotException e) {
            return e.code;
        }
    }

    private String data() {
        return Edt.query(new Callable<String>() {
            @Override
            public String call() {
                return String.valueOf(model.getDataVector());
            }
        });
    }

    private String selectedId() {
        return Edt.query(new Callable<String>() {
            @Override
            public String call() {
                return table.getSelectedRowCount() == 1 ? String.valueOf(table.getValueAt(table.getSelectedRow(), 0)) : "none";
            }
        });
    }

    private String selectedIds() {
        return Edt.query(new Callable<String>() {
            @Override
            public String call() {
                java.util.List<Object> ids = new java.util.ArrayList<>();
                for (int row : table.getSelectedRows()) {
                    ids.add(table.getValueAt(row, 0));
                }
                return ids.toString();
            }
        });
    }

    private boolean isEditing() {
        return Edt.query(new Callable<Boolean>() {
            @Override
            public Boolean call() {
                return table.isEditing();
            }
        });
    }

    private void refuseEveryValue() {
        edt(new Runnable() {
            @Override
            public void run() {
                table.getCellEditor().cancelCellEditing();
                table.getColumnModel().getColumn(0).setCellEditor(new javax.swing.DefaultCellEditor(new JTextField()) {
                    private static final long serialVersionUID = 1L;

                    @Override
                    public boolean stopCellEditing() {
                        return false;
                    }
                });
            }
        });
    }

    /** x and y of the middle of a Qty cell. */
    private String[] point(final int row) {
        return Edt.query(new Callable<String[]>() {
            @Override
            public String[] call() {
                Rectangle r = table.getCellRect(row, 1, false);
                return new String[]{String.valueOf((int) r.getCenterX()), String.valueOf((int) r.getCenterY())};
            }
        });
    }

    @Test
    public void editWritesIntoTheNamedRow() {
        assertEquals("done", op("tableEdit", "row", "Id=B", "column", "Qty", "value", "77"));
        assertEquals("[[Z, 1, ], [B, 77, ], [C, 3, ], [D, 4, ]]", data());
    }

    @Test
    public void editByIndexWritesIntoTheRowTheCallerSaw() {
        assertEquals("done", op("tableEdit", "row", "1", "column", "Qty", "value", "77"));
        assertEquals("[[Z, 1, ], [B, 77, ], [C, 3, ], [D, 4, ]]", data());
        openEdit("Y");
        assertEquals("the row of the open edit itself", "done", op("tableEdit", "row", "0", "column", "Qty", "value", "88"));
        assertEquals("[[Z, 1, ], [Y, 88, ], [C, 3, ], [D, 4, ]]", data());
    }

    @Test
    public void clickSelectsTheNamedRow() {
        assertEquals("done", op("tableClick", "row", "Id=B", "column", "Qty"));
        assertEquals("B", selectedId());
        openEdit("Y");
        assertEquals("done", op("tableClick", "row", "1", "column", "Qty"));
        assertEquals("C", selectedId());
    }

    @Test
    public void lookupOpensTheNamedRow() {
        assertEquals("done", op("tableLookup", "row", "Id=B", "column", "Lookup"));
        assertEquals("[[Z, 1, ], [B, 2, found], [C, 3, ], [D, 4, ]]", data());
        openEdit("Y");
        assertEquals("done", op("tableLookup", "row", "1", "column", "Lookup"));
        assertEquals("[[Z, 1, ], [Y, 2, found], [C, 3, found], [D, 4, ]]", data());
    }

    @Test
    public void selectingEndsTheEditAndFollowsTheRow() {
        assertEquals("done", op("tableSelect", "row", "Id=B"));
        assertEquals("[[Z, 1, ], [B, 2, ], [C, 3, ], [D, 4, ]]", data());
        assertEquals("B", selectedId());
        openEdit("Y");
        assertEquals("done", op("tableSelect", "row", "1", "column", "Qty"));
        assertEquals("C", selectedId());
        openEdit("X");
        assertEquals("done", op("select", "index", "1"));
        assertEquals("D", selectedId());
        assertEquals("[[Z, 1, ], [Y, 2, ], [X, 3, ], [D, 4, ]]", data());
        openEdit("W");
        assertEquals("done", op("select", "value", "D | 4 | "));
        assertEquals("the row the caller named", "W", selectedId());
    }

    @Test
    public void selectingSeveralRowsEndsTheEditAndFollowsThem() {
        assertEquals("done", op("selectRows", "indices", "0,1"));
        assertEquals("[B, Z]", selectedIds());
        openEdit("Y");
        assertEquals("done", op("tableSelect", "rows", "1,2"));
        assertEquals("[C, D]", selectedIds());
        openEdit("ZZ");
        edt(new Runnable() {
            @Override
            public void run() {
                table.setSelectionMode(javax.swing.ListSelectionModel.SINGLE_INTERVAL_SELECTION);
            }
        });
        assertEquals("the rows are no block any more", "INVALID_VALUE", op("selectRows", "indices", "0,1"));
        assertEquals("[]", selectedIds());
    }

    @Test
    public void selectAllAndClearSelectionKeepTheEnteredText() {
        assertEquals("done", op("selectAll"));
        assertEquals("[[Z, 1, ], [B, 2, ], [C, 3, ], [D, 4, ]]", data());
        assertEquals("[B, C, D, Z]", selectedIds());
        openEdit("Y");
        assertEquals("done", op("clearSelection"));
        assertEquals("[[Z, 1, ], [Y, 2, ], [C, 3, ], [D, 4, ]]", data());
        assertFalse(isEditing());
    }

    @Test
    public void selectingIsRefusedWhileTheEditorDoesNotAcceptItsValue() {
        refuseEveryValue();
        openEdit("bad");
        String[][] calls = {{"tableSelect", "row", "Id=B"}, {"tableSelect", "row", "1"}, {"tableSelect", "rows", "1,2"},
            {"select", "index", "1"}, {"select", "value", "B | 2 | "}, {"selectRows", "indices", "1"}, {"selectAll"},
            {"clearSelection"}};
        for (String[] call : calls) {
            assertEquals(call[0], "ACTION_FAILED", op(call[0], java.util.Arrays.copyOfRange(call, 1, call.length)));
            assertTrue(call[0], isEditing());
            assertEquals(call[0], "[]", selectedIds());
        }
        assertEquals("bad", Edt.query(new Callable<String>() {
            @Override
            public String call() {
                return ((JTextField) table.getEditorComponent()).getText();
            }
        }));
    }

    /** DELETE opens an editor in a table; the next step of a recording selects another row. */
    @Test
    public void selectingEndsAnEditStartedByAKey() {
        op("tableClick", "row", "Id=C", "column", "Id");
        op("pressKey", "key", "DELETE");
        assertTrue(isEditing());
        assertEquals("done", op("tableSelect", "row", "Id=B"));
        assertFalse(isEditing());
        assertEquals("B", selectedId());
    }

    @Test
    public void scrollingKeepsTheEditOpen() {
        assertEquals("done", op("tableScroll", "row", "Id=B"));
        assertEquals("done", op("scrollTo", "index", "Id=B"));
        assertEquals("[[A, 1, ], [B, 2, ], [C, 3, ], [D, 4, ]]", data());
        assertTrue(isEditing());
    }

    @Test
    public void aRowThatNoLongerMatchesIsRefused() {
        openEdit("Y");
        assertEquals("ROW_NOT_FOUND", op("tableEdit", "row", "Id=A", "column", "Qty", "value", "77"));
        openEdit("C");
        assertEquals("NODE_AMBIGUOUS", op("tableEdit", "row", "Id=C", "column", "Qty", "value", "77"));
        assertFalse(data(), data().contains("77"));
    }

    @Test
    public void anIndexWhoseRowIsFilteredOutIsRefused() {
        edt(new Runnable() {
            @Override
            public void run() {
                table.getCellEditor().cancelCellEditing();
                sorter.setRowFilter(RowFilter.<DefaultTableModel, Integer>regexFilter("[A-D]", 0));
            }
        });
        openEdit("Z");
        assertEquals("ACTION_FAILED", op("tableEdit", "row", "0", "column", "Qty", "value", "77"));
        assertFalse(data(), data().contains("77"));
    }

    @Test
    public void anIndexIsRefusedWhenTheApplicationReplacesTheRows() {
        edt(new Runnable() {
            @Override
            public void run() {
                model.addTableModelListener(new TableModelListener() {
                    private boolean done;

                    @Override
                    public void tableChanged(TableModelEvent e) {
                        if (!done) {
                            done = true;
                            model.removeRow(1);
                        }
                    }
                });
            }
        });
        assertEquals("ACTION_FAILED", op("tableEdit", "row", "1", "column", "Qty", "value", "77"));
        assertEquals("[[Z, 1, ], [C, 3, ], [D, 4, ]]", data());
    }

    /** Many applications announce every change as a change of all rows. */
    @Test
    public void anIndexStaysValidWhenAReloadLeavesTheRowInPlace() {
        edt(new Runnable() {
            @Override
            public void run() {
                model.addTableModelListener(new TableModelListener() {
                    private boolean busy;

                    @Override
                    public void tableChanged(TableModelEvent e) {
                        if (!busy) {
                            busy = true;
                            model.fireTableDataChanged();
                            busy = false;
                        }
                    }
                });
            }
        });
        openEdit("A1");
        assertEquals("done", op("tableEdit", "row", "1", "column", "Qty", "value", "77"));
        assertEquals("done", op("tableEdit", "row", "0", "column", "Qty", "value", "66"));
        assertEquals("[[A1, 66, ], [B, 77, ], [C, 3, ], [D, 4, ]]", data());
    }

    @Test
    public void aPointIsRefusedWhenAnotherRowMovesUnderIt() {
        String[] at = point(1);
        assertEquals("ACTION_FAILED", op("click", "x", at[0], "y", at[1]));
        assertEquals("none", selectedId());
        assertEquals("done", op("click", "x", at[0], "y", at[1]));
        assertEquals("C", selectedId());
        openEdit("Y");
        assertEquals("ACTION_FAILED", op("drag", "x", at[0], "y", at[1], "dx", "0", "dy", "2"));
        assertEquals("none", selectedId());
        openEdit("CC");
        assertEquals("the row stays in place", "done", op("drag", "x", at[0], "y", at[1], "dx", "0", "dy", "2"));
        assertEquals("D", selectedId());
    }

    @Test
    public void aDeniedTableKeepsItsOpenEdit() {
        final int[] at = Edt.query(new Callable<int[]>() {
            @Override
            public int[] call() {
                Rectangle r = table.getCellRect(1, 1, false);
                java.awt.Point p = javax.swing.SwingUtilities.convertPoint(table, r.x + 5, r.y + 5, frame);
                return new int[]{p.x, p.y};
            }
        });
        DenyList.setDenyPatterns(Collections.singletonList("name=table"));
        try {
            assertEquals("NODE_DENIED", op("click", "selector", "JFrame", "x", "" + at[0], "y", "" + at[1]));
            assertEquals("NODE_DENIED", op("drag", "selector", "JFrame", "x", "" + at[0], "y", "" + at[1], "dx", "0", "dy", "2"));
        } finally {
            DenyList.setDenyPatterns(Collections.<String>emptyList());
        }
        assertEquals("[[A, 1, ], [B, 2, ], [C, 3, ], [D, 4, ]]", data());
    }

    @Test
    public void anEditorThatRefusesItsValueStaysOpenAfterAClick() {
        refuseEveryValue();
        openEdit("bad");
        assertEquals("done", op("tableClick", "row", "Id=B", "column", "Qty"));
        assertTrue(isEditing());
        assertEquals("done", op("tableEdit", "row", "Id=B", "column", "Qty", "value", "77"));
        assertEquals("[[A, 1, ], [B, 77, ], [C, 3, ], [D, 4, ]]", data());
    }
}
