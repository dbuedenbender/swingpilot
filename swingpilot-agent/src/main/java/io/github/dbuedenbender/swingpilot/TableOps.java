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

import java.awt.Component;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Callable;
import javax.swing.AbstractButton;
import javax.swing.JComboBox;
import javax.swing.JTable;
import javax.swing.RowSorter;
import javax.swing.SortOrder;
import javax.swing.text.JTextComponent;

/**
 * JTable operations. Rows and columns are view indices (after sorting and column moves); a column can also be
 * given by its header text or model name, a row by its content ({@code Column=Value}, several joined by
 * {@code ;}). Cells are edited through the table's own cell editor, so its validation applies.
 */
final class TableOps {

    private TableOps() {
    }

    static Map<String, Object> tableCell(final Map<String, String> p) {
        return Edt.query(new Callable<Map<String, Object>>() {
            @Override
            public Map<String, Object> call() {
                JTable table = table(Selectors.find(p.get("selector"), p.get("within"), p.get("nth")));
                int row = row(table, Params.req(p, "row"));
                int column = column(table, Params.req(p, "column"));
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("row", row);
                m.put("column", CellText.headerText(table, column));
                m.put("text", CellText.cellText(table, row, column));
                Object value = table.getValueAt(row, column);
                m.put("value", value == null ? null : String.valueOf(value));
                m.put("editable", table.isCellEditable(row, column));
                javax.swing.table.TableCellRenderer renderer = table.getCellRenderer(row, column);
                if (renderer != null) {
                    // which renderer draws the cell, for diagnosing cells whose text is not found
                    m.put("renderer", table.prepareRenderer(renderer, row, column).getClass().getName());
                }
                return m;
            }
        });
    }

    static final int MAX_ROWS = 5000;

    /**
     * All rows of a table, or {@code from}..{@code to}, as rendered. Tables that load rows only around the visible
     * area (e.g. BC4J range paging) return empty cells for rows that were never shown, so this scrolls through the
     * table chunk by chunk, lets the event thread and the application load each chunk ({@code settleMs}, default
     * 300), reads the rows that are visible then, and finally restores the scroll position. It changes no data,
     * so it counts as a read.
     */
    static Map<String, Object> tableRows(final Map<String, String> p) throws InterruptedException {
        final int settleMs = Math.max(0, Math.min(5000, Params.intVal(p, "settleMs", 300)));
        final int limit = Math.max(1, Math.min(MAX_ROWS, Params.intVal(p, "limit", 1000)));
        final boolean withCells = Params.bool(p, "cells", false);
        final Condition[][] where = new Condition[1][];
        final Object[] state = Edt.query(new Callable<Object[]>() {
            @Override
            public Object[] call() {
                JTable table = table(Selectors.find(p.get("selector"), p.get("within"), p.get("nth")));
                if (Params.has(p, "where")) {
                    where[0] = conditions(table, p.get("where"));
                }
                int count = table.getRowCount();
                int from = Math.max(0, Params.intVal(p, "from", 0));
                int to = Math.min(count - 1, Params.intVal(p, "to", count - 1));
                to = Math.min(to, from + limit - 1);
                javax.swing.JViewport viewport = table.getParent() instanceof javax.swing.JViewport
                        ? (javax.swing.JViewport) table.getParent() : null;
                java.awt.Point position = viewport == null ? null : viewport.getViewPosition();
                return new Object[]{table, from, to, viewport, position};
            }
        });
        final JTable table = (JTable) state[0];
        final int from = (Integer) state[1];
        final int to = (Integer) state[2];
        final javax.swing.JViewport viewport = (javax.swing.JViewport) state[3];
        final java.awt.Point position = (java.awt.Point) state[4];
        final Map<Integer, String> rows = new java.util.TreeMap<>();
        final Map<Integer, List<String>> cells = new java.util.TreeMap<>();
        final java.util.Set<Integer> matches = new java.util.TreeSet<>();
        try {
            int next = from;
            int rounds = 0;
            while (next <= to && rounds++ <= MAX_ROWS) {
                final int start = next;
                Edt.query(new Callable<Object>() {
                    @Override
                    public Object call() {
                        if (viewport != null) {
                            // put the chunk's first row at the top, so each round reads a new screenful
                            java.awt.Rectangle cell = table.getCellRect(start, 0, true);
                            viewport.setViewPosition(new java.awt.Point(viewport.getViewPosition().x,
                                    Math.max(0, Math.min(cell.y, table.getHeight() - viewport.getExtentSize().height))));
                        }
                        return null;
                    }
                });
                Edt.idle();
                if (settleMs > 0 && viewport != null) {
                    Thread.sleep(settleMs);
                }
                Edt.idle();
                int last = Edt.query(new Callable<Integer>() {
                    @Override
                    public Integer call() {
                        int first = start;
                        int end = to;
                        if (viewport != null) {
                            java.awt.Rectangle visible = viewport.getViewRect();
                            int top = table.rowAtPoint(new java.awt.Point(0, visible.y));
                            int bottom = table.rowAtPoint(new java.awt.Point(0, visible.y + visible.height - 1));
                            first = Math.max(start, top < 0 ? start : top);
                            end = Math.min(to, bottom < 0 ? table.getRowCount() - 1 : bottom);
                        }
                        for (int row = first; row <= end; row++) {
                            rows.put(row, CellText.rowText(table, row));
                            if (withCells) {
                                List<String> texts = new ArrayList<>();
                                for (int col = 0; col < table.getColumnCount(); col++) {
                                    texts.add(CellText.cellText(table, row, col));
                                }
                                cells.put(row, texts);
                            }
                            if (where[0] != null && matches(table, row, where[0])) {
                                matches.add(row);
                            }
                        }
                        return end;
                    }
                });
                next = Math.max(last + 1, start + 1);
            }
        } finally {
            if (viewport != null && position != null) {
                Edt.query(new Callable<Object>() {
                    @Override
                    public Object call() {
                        viewport.setViewPosition(position);
                        return null;
                    }
                });
            }
        }
        return Edt.query(new Callable<Map<String, Object>>() {
            @Override
            public Map<String, Object> call() {
                Map<String, Object> m = new LinkedHashMap<>();
                List<String> columns = new ArrayList<>();
                for (int col = 0; col < table.getColumnCount(); col++) {
                    columns.add(CellText.headerText(table, col));
                }
                m.put("columns", columns);
                m.put("rowCount", table.getRowCount());
                m.put("from", from);
                m.put("to", to);
                m.put("complete", rows.size() == Math.max(0, to - from + 1));
                m.put("rows", new ArrayList<>(rows.values()));
                if (withCells) {
                    m.put("cells", new ArrayList<>(cells.values()));
                }
                if (where[0] != null) {
                    m.put("matches", new ArrayList<>(matches));
                }
                return m;
            }
        });
    }

    /** {@code row} (and optional {@code column}) or {@code rows=0,2} select and scroll to the cells. */
    static void select(Component c, Map<String, String> p) {
        JTable table = table(c);
        if (Params.has(p, "rows")) {
            Actions.selectRows(table, p.get("rows"));
            return;
        }
        int row = row(table, Params.req(p, "row"));
        table.setRowSelectionInterval(row, row);
        int column = 0;
        if (Params.has(p, "column")) {
            column = column(table, p.get("column"));
            table.setColumnSelectionInterval(column, column);
        }
        table.scrollRectToVisible(table.getCellRect(row, column, true));
    }

    static void scroll(Component c, Map<String, String> p) {
        JTable table = table(c);
        int row = row(table, Params.req(p, "row"));
        table.scrollRectToVisible(table.getCellRect(row, 0, true));
    }

    /**
     * Starts the table's cell editor like a user does, puts {@code value} into it (text field: text; combo box:
     * item text as shown; check box: true/false) and stops editing. An editor that rejects the value keeps it out
     * of the model.
     */
    static void edit(Component c, Map<String, String> p) {
        JTable table = table(c);
        Actions.requireEnabled(table);
        int row = row(table, Params.req(p, "row"));
        int column = column(table, Params.req(p, "column"));
        String value = Params.req(p, "value");
        if (!table.isCellEditable(row, column)) {
            throw new SwingPilotException(409, Codes.UNSUPPORTED_ACTION, "cell " + row + "/" + table.getColumnName(column)
                    + " is not editable");
        }
        if (table.isEditing() && !table.getCellEditor().stopCellEditing()) {
            table.getCellEditor().cancelCellEditing();
        }
        startEditing(table, row, column);
        Component editor = table.getEditorComponent();
        if (editor instanceof AbstractButton) {
            boolean want = Params.boolValue(value, "value");
            if (((AbstractButton) editor).isSelected() != want) {
                ((AbstractButton) editor).doClick(0);
            }
        } else if (editor instanceof JComboBox) {
            JComboBox<?> combo = (JComboBox<?>) editor;
            try {
                Actions.select(combo, value, null);
            } catch (SwingPilotException e) {
                combo.setPopupVisible(false);
                table.getCellEditor().cancelCellEditing();
                throw e;
            }
            combo.setPopupVisible(false);
        } else if (editor instanceof JTextComponent) {
            ((JTextComponent) editor).setText(value);
        } else {
            table.getCellEditor().cancelCellEditing();
            boolean lookup = editor != null && !lookupButtons(editor).isEmpty();
            throw new SwingPilotException(400, Codes.UNSUPPORTED_NODE, "cell editor " + (editor == null ? "null"
                    : editor.getClass().getName()) + " is not supported" + (lookup
                    ? "; it has a button, so open its lookup dialog with action=lookup" : ""));
        }
        if (table.isEditing() && !table.getCellEditor().stopCellEditing()) {
            table.getCellEditor().cancelCellEditing();
            throw new SwingPilotException(400, Codes.INVALID_VALUE, "the cell editor rejected '" + value + "'");
        }
    }

    /**
     * Clicks into the cell, so the table selects the row before the editor starts. Data-bound editors (e.g. BC4J
     * list bindings) write into the row the table's selection made current; {@code editCellAt} alone leaves that
     * row unchanged, and the value lands nowhere or in another row. Editors that need more than one click start
     * through {@code editCellAt} after the click.
     */
    private static void startEditing(JTable table, int row, int column) {
        java.awt.Rectangle cell = table.getCellRect(row, column, false);
        table.scrollRectToVisible(cell);
        javax.swing.table.TableCellEditor cellEditor = table.getCellEditor(row, column);
        // a click would already toggle a check box editor
        boolean toggles = cellEditor instanceof javax.swing.DefaultCellEditor
                && ((javax.swing.DefaultCellEditor) cellEditor).getComponent() instanceof AbstractButton;
        if (table.isShowing() && !toggles) {
            InputOps.mouseClick(table, java.awt.event.MouseEvent.BUTTON1, 1, 0,
                    cell.x + cell.width / 2, cell.y + cell.height / 2);
        }
        if (table.isEditing() && table.getEditingRow() == row && table.getEditingColumn() == column) {
            return;
        }
        if (table.isEditing()) {
            table.getCellEditor().cancelCellEditing();
        }
        table.changeSelection(row, column, false, false);
        if (!table.editCellAt(row, column)) {
            throw new SwingPilotException(409, Codes.ACTION_FAILED, "the table did not start editing the cell");
        }
    }

    /**
     * Clicks into a cell with synthetic mouse events ({@code clicks} 1..3, {@code button}), so the table and its
     * mouse listeners react as to a user: a click selects the row and may start an editor, a double click opens
     * what the application opens on a double click. When an editor is active afterwards, the answer names it
     * ({@code editor} with its uid), so its parts can be addressed with {@code within=uid=...}.
     */
    static Map<String, Object> click(final Map<String, String> p) {
        final int clicks = Math.max(1, Math.min(3, Params.intVal(p, "clicks", 1)));
        final int button = InputOps.button(p.get("button"));
        final JTable[] clicked = new JTable[1];
        Map<String, Object> result = Params.action(p, new Edt.Action() {
            @Override
            public void run(Component c) {
                JTable table = table(c);
                Actions.requireEnabled(table);
                int row = row(table, Params.req(p, "row"));
                int column = column(table, Params.req(p, "column"));
                java.awt.Rectangle cell = table.getCellRect(row, column, false);
                table.scrollRectToVisible(cell);
                clicked[0] = table;
                InputOps.mouseClick(table, button, clicks, 0, cell.x + cell.width / 2, cell.y + cell.height / 2);
            }
        });
        if ("done".equals(result.get("status")) && clicked[0] != null) {
            final JTable table = clicked[0];
            Map<String, Object> editor = Edt.query(new Callable<Map<String, Object>>() {
                @Override
                public Map<String, Object> call() {
                    if (!table.isEditing() || table.getEditorComponent() == null) {
                        return null;
                    }
                    Map<String, Object> m = new LinkedHashMap<>(NodeInfo.info(table.getEditorComponent()));
                    m.put("row", table.getEditingRow());
                    m.put("column", CellText.headerText(table, table.getEditingColumn()));
                    return m;
                }
            });
            if (editor != null) {
                result = new LinkedHashMap<>(result);
                result.put("editor", editor);
            }
        }
        return result;
    }

    /**
     * Opens the lookup dialog of a cell whose editor is a panel with a button (a text field plus "..."): starts
     * the editor like {@link #edit} and clicks its button ({@code buttonIndex}, default 0). The dialog usually is
     * modal, so the answer is {@code pending} with the dialog; choose the entry there and confirm it.
     */
    static void lookup(Component c, Map<String, String> p) {
        JTable table = table(c);
        Actions.requireEnabled(table);
        int row = row(table, Params.req(p, "row"));
        int column = column(table, Params.req(p, "column"));
        if (!table.isCellEditable(row, column)) {
            throw new SwingPilotException(409, Codes.UNSUPPORTED_ACTION, "cell " + row + "/" + table.getColumnName(column)
                    + " is not editable");
        }
        if (table.isEditing() && !table.getCellEditor().stopCellEditing()) {
            table.getCellEditor().cancelCellEditing();
        }
        startEditing(table, row, column);
        Component editor = table.getEditorComponent();
        List<AbstractButton> buttons = editor == null ? Collections.<AbstractButton>emptyList() : lookupButtons(editor);
        if (buttons.isEmpty()) {
            if (table.isEditing()) {
                table.getCellEditor().cancelCellEditing();
            }
            throw new SwingPilotException(400, Codes.UNSUPPORTED_NODE, "cell editor " + (editor == null ? "null"
                    : editor.getClass().getName()) + " has no button; use action=edit");
        }
        int index = Params.intVal(p, "buttonIndex", 0);
        if (index < 0 || index >= buttons.size()) {
            throw new SwingPilotException(404, Codes.ITEM_NOT_FOUND, "buttonIndex " + index + " out of range ("
                    + buttons.size() + " buttons in the editor)");
        }
        AbstractButton b = buttons.get(index);
        DenyList.checkDenied("lookup button", b);
        Actions.requireEnabled(b);
        b.doClick(0);
    }

    /** Visible buttons inside a cell editor, in component order; a check box editor has none. */
    static List<AbstractButton> lookupButtons(Component editor) {
        List<AbstractButton> out = new ArrayList<>();
        if (editor instanceof AbstractButton) {
            return out;
        }
        collectButtons(editor, out, 0);
        return out;
    }

    private static void collectButtons(Component c, List<AbstractButton> out, int depth) {
        if (depth > 10 || !c.isVisible()) {
            return;
        }
        if (c instanceof AbstractButton) {
            out.add((AbstractButton) c);
            return;
        }
        // the arrow button of a combo box editor opens its popup, not a lookup
        if (c instanceof java.awt.Container && !(c instanceof JComboBox)) {
            for (Component child : ((java.awt.Container) c).getComponents()) {
                collectButtons(child, out, depth + 1);
            }
        }
    }

    /** {@code column} and {@code order} (ASCENDING, DESCENDING, UNSORTED) through the table's row sorter. */
    static void sort(Component c, Map<String, String> p) {
        JTable table = table(c);
        RowSorter<?> sorter = table.getRowSorter();
        if (sorter == null) {
            throw new SwingPilotException(409, Codes.UNSUPPORTED_ACTION, "the table has no row sorter");
        }
        int column = table.convertColumnIndexToModel(column(table, Params.req(p, "column")));
        String raw = p.get("order") == null ? "ASCENDING" : p.get("order").trim().toUpperCase(Locale.ROOT);
        SortOrder order;
        try {
            order = SortOrder.valueOf(raw);
        } catch (IllegalArgumentException e) {
            throw new SwingPilotException(400, Codes.INVALID_VALUE, "order must be ASCENDING, DESCENDING or UNSORTED");
        }
        List<RowSorter.SortKey> keys = order == SortOrder.UNSORTED ? Collections.<RowSorter.SortKey>emptyList()
                : Collections.singletonList(new RowSorter.SortKey(column, order));
        sorter.setSortKeys(keys);
    }

    static JTable table(Component c) {
        if (!(c instanceof JTable)) {
            throw new SwingPilotException(400, Codes.UNSUPPORTED_NODE, Selectors.typeName(c) + " is no JTable");
        }
        return (JTable) c;
    }

    /**
     * A view row index, or the one row whose cells match {@code Column=Value[;Column=Value]} (rendered text,
     * exact after trimming). Only rows the table has loaded can match; for tables that load rows on scrolling
     * call action=rows with {@code where} first, or narrow the table with the application's filter.
     */
    static int row(JTable table, String raw) {
        if (raw.indexOf('=') >= 0) {
            Condition[] conditions = conditions(table, raw);
            List<Integer> found = new ArrayList<>();
            for (int r = 0; r < table.getRowCount(); r++) {
                if (matches(table, r, conditions)) {
                    found.add(r);
                }
            }
            if (found.isEmpty()) {
                throw new SwingPilotException(404, Codes.ROW_NOT_FOUND, "no row where " + raw.trim() + " ("
                        + table.getRowCount() + " rows)");
            }
            if (found.size() > 1) {
                throw new SwingPilotException(409, Codes.NODE_AMBIGUOUS, "rows " + found + " match " + raw.trim()
                        + "; add a condition (Column=Value;Column=Value) or use the index");
            }
            return found.get(0);
        }
        int row = Integer.parseInt(raw.trim());
        if (row < 0 || row >= table.getRowCount()) {
            throw new SwingPilotException(404, Codes.ROW_NOT_FOUND, "row " + row + " out of range (" + table.getRowCount() + " rows)");
        }
        return row;
    }

    /** One {@code Column=Value} condition on the rendered text of a view column. */
    static final class Condition {
        final int column;
        final String value;

        Condition(int column, String value) {
            this.column = column;
            this.value = value;
        }
    }

    static Condition[] conditions(JTable table, String raw) {
        List<Condition> out = new ArrayList<>();
        for (String part : raw.split(";")) {
            if (part.trim().isEmpty()) {
                continue;
            }
            int eq = part.indexOf('=');
            if (eq <= 0) {
                throw new SwingPilotException(400, Codes.INVALID_VALUE, "row condition '" + part.trim()
                        + "' must be Column=Value");
            }
            out.add(new Condition(column(table, part.substring(0, eq).trim()), part.substring(eq + 1).trim()));
        }
        if (out.isEmpty()) {
            throw new SwingPilotException(400, Codes.INVALID_VALUE, "row condition is empty");
        }
        return out.toArray(new Condition[out.size()]);
    }

    static boolean matches(JTable table, int row, Condition[] conditions) {
        for (Condition c : conditions) {
            String text = CellText.cellText(table, row, c.column);
            if (!c.value.equals(text == null ? "" : text.trim())) {
                return false;
            }
        }
        return true;
    }

    /** Header text as shown, then the model's column name, then a view index. */
    static int column(JTable table, String raw) {
        List<String> names = new ArrayList<>();
        for (int i = 0; i < table.getColumnCount(); i++) {
            String header = CellText.headerText(table, i);
            names.add(header);
            if (header.equals(raw) || table.getColumnName(i).equals(raw)) {
                return i;
            }
        }
        try {
            int i = Integer.parseInt(raw.trim());
            if (i >= 0 && i < table.getColumnCount()) {
                return i;
            }
        } catch (NumberFormatException e) {
            // not an index either
        }
        throw new SwingPilotException(404, Codes.ITEM_NOT_FOUND, "no column '" + raw + "'. Columns: " + names);
    }
}
