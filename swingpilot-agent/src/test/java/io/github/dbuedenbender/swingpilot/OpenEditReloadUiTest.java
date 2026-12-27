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
import org.junit.Test;
import org.junit.experimental.categories.Category;

import java.awt.GraphicsEnvironment;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import javax.swing.JFrame;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.table.AbstractTableModel;

import static org.junit.Assert.assertEquals;
import static org.junit.Assume.assumeFalse;

/**
 * An order table with a computed total whose model announces every change as {@code fireTableDataChanged}, so the
 * listeners do not learn which rows changed or moved. An edit is open when an action names its row by index.
 */
@Category(UiTest.class)
public class OpenEditReloadUiTest {

    private static final int ID = 0;
    private static final int QTY = 1;
    private static final int PRICE = 2;
    private static final int TOTAL = 3;

    private JFrame frame;
    private JTable table;

    /** Only Qty and Price can be edited. {@code sortedBy} is the column the model itself sorts by, or -1. */
    private static final class Orders extends AbstractTableModel {
        private static final long serialVersionUID = 1L;
        final List<int[]> rows = new ArrayList<>();
        final int sortedBy;
        boolean replaceEdited;

        Orders(int sortedBy, int[]... rows) {
            this.sortedBy = sortedBy;
            this.rows.addAll(Arrays.asList(rows));
        }

        @Override
        public int getRowCount() {
            return rows.size();
        }

        @Override
        public int getColumnCount() {
            return 4;
        }

        @Override
        public String getColumnName(int column) {
            return new String[]{"Id", "Qty", "Price", "Total"}[column];
        }

        private int value(int[] row, int column) {
            return column == TOTAL ? row[QTY] * row[PRICE] : row[column];
        }

        @Override
        public Object getValueAt(int row, int column) {
            return value(rows.get(row), column);
        }

        @Override
        public boolean isCellEditable(int row, int column) {
            return column == QTY || column == PRICE;
        }

        @Override
        public void setValueAt(Object value, int row, int column) {
            rows.get(row)[column] = Integer.parseInt(String.valueOf(value));
            if (replaceEdited) {
                rows.remove(row);
                fireTableRowsDeleted(row, row);
                rows.add(row, new int[]{99, Integer.parseInt(String.valueOf(value)), 77});
                fireTableRowsInserted(row, row);
            } else if (sortedBy >= 0) {
                Collections.sort(rows, new Comparator<int[]>() {
                    @Override
                    public int compare(int[] a, int[] b) {
                        return Integer.compare(value(a, sortedBy), value(b, sortedBy));
                    }
                });
            }
            fireTableDataChanged();
        }

        @Override
        public String toString() {
            return Arrays.deepToString(rows.toArray());
        }
    }

    private Orders show(final Orders model) {
        assumeFalse("needs a display; run with -Dtest.headless=false", GraphicsEnvironment.isHeadless());
        return Edt.query(new Callable<Orders>() {
            @Override
            public Orders call() {
                table = new JTable(model);
                table.setName("table");
                frame = new JFrame("Open Edit Reload Test");
                frame.getContentPane().add(new JScrollPane(table));
                frame.setSize(500, 300);
                frame.setVisible(true);
                return model;
            }
        });
    }

    @After
    public void close() {
        if (frame != null) {
            Edt.query(new Callable<Object>() {
                @Override
                public Object call() {
                    frame.dispose();
                    return null;
                }
            });
        }
    }

    /** Leaves {@code text} in the Qty editor of row 0. */
    private void openEdit(final String text) {
        Edt.query(new Callable<Object>() {
            @Override
            public Object call() {
                table.editCellAt(0, QTY);
                ((JTextField) table.getEditorComponent()).setText(text);
                return null;
            }
        });
    }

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

    @Test
    public void theNextCellOfTheRowCanBeEditedAlthoughTheTotalChanged() {
        Orders m = show(new Orders(-1, new int[]{1, 1, 10}, new int[]{2, 2, 20}, new int[]{3, 3, 30}));
        openEdit("5");
        assertEquals("done", op("tableEdit", "row", "0", "column", "Price", "value", "11"));
        assertEquals("[[1, 5, 11], [2, 2, 20], [3, 3, 30]]", m.toString());
        openEdit("6");
        assertEquals("by text", "done", op("tableEdit", "row", "Id=1", "column", "Price", "value", "12"));
        assertEquals("[[1, 6, 12], [2, 2, 20], [3, 3, 30]]", m.toString());
    }

    @Test
    public void theNextCellOfTheRowCanBeClickedAlthoughTheTotalChanged() {
        show(new Orders(-1, new int[]{1, 1, 10}, new int[]{2, 2, 20}, new int[]{3, 3, 30}));
        openEdit("5");
        assertEquals("done", op("tableClick", "row", "0", "column", "Price"));
        openEdit("6");
        assertEquals("done", op("tableSelect", "row", "0"));
    }

    @Test
    public void aRowThatTheModelMovedAwayIsRefused() {
        // sorted by quantity: row 2 takes the place and has the same price
        Orders m = show(new Orders(QTY, new int[]{1, 1, 10}, new int[]{2, 5, 10}, new int[]{3, 7, 30}));
        openEdit("9");
        assertEquals("ACTION_FAILED", op("tableEdit", "row", "0", "column", "Price", "value", "11"));
        assertEquals("[[2, 5, 10], [3, 7, 30], [1, 9, 10]]", m.toString());
    }

    @Test
    public void aRowInItsPlaceWithTheEnteredValueIsRefused() {
        // sorted by total: row 2 has the entered quantity already and moves to the index of the edited row
        Orders m = show(new Orders(TOTAL, new int[]{1, 1, 10}, new int[]{2, 5, 4}, new int[]{3, 3, 30}));
        openEdit("5");
        assertEquals("ACTION_FAILED", op("tableEdit", "row", "0", "column", "Price", "value", "11"));
        assertEquals("[[2, 5, 4], [1, 5, 10], [3, 3, 30]]", m.toString());
    }

    @Test
    public void aNewRowInItsPlaceIsRefused() {
        Orders m = show(new Orders(-1, new int[]{1, 1, 10}, new int[]{2, 2, 20}));
        m.replaceEdited = true;
        openEdit("5");
        assertEquals("ACTION_FAILED", op("tableEdit", "row", "0", "column", "Price", "value", "11"));
        assertEquals("[[99, 5, 77], [2, 2, 20]]", m.toString());
    }
}
