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
import javax.swing.DefaultRowSorter;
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
        return new RowSearch().query(new Callable<Map<String, Object>>() {
            @Override
            public Map<String, Object> call() {
                return cellInfo(table(Selectors.find(p.get("selector"), p.get("within"), p.get("nth"))), p);
            }
        });
    }

    static Map<String, Object> cellInfo(JTable table, Map<String, String> p) {
        boolean[] byValue = new boolean[1];
        int row = row(table, Params.req(p, "row"), Params.bool(p, "raw", false), byValue,
                RowSearch.current());
        int column = column(table, Params.req(p, "column"));
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("row", row);
        m.put("column", CellText.headerText(table, column));
        m.put("text", CellText.cellText(table, row, column));
        Object value = table.getValueAt(row, column);
        if (CellText.isSecret(table, row, column)) {
            m.put("value", CellText.MASK);
            m.put("redacted", true);
        } else {
            m.put("value", CellText.str(value));
        }
        if (byValue[0]) {
            m.put("matchedBy", "value");
        }
        m.put("editable", table.isCellEditable(row, column));
        javax.swing.table.TableCellRenderer renderer = table.getCellRenderer(row, column);
        if (renderer != null) {
            // which renderer draws the cell, for diagnosing cells whose text is not found
            try {
                Component shown = table.prepareRenderer(renderer, row, column);
                m.put("renderer", shown.getClass().getName());
                CellText.rendered(shown, value);
            } catch (RuntimeException | LinkageError e) {
                // text is the value's own then
                m.put("rendererError", e.getClass().getName());
            }
        }
        return m;
    }

    static final int MAX_ROWS = 5000;
    /** Total time after which a {@code where} search stops scrolling, below the 30 s many HTTP clients wait. */
    static final long SEARCH_BUDGET_MS = 20000;
    /** Longest rendering pass on the EDT before other events get a turn. */
    static final long EDT_PASS_MS = 200;

    /**
     * All rows of a table, or {@code from}..{@code to}, as rendered. Tables that load rows only around the visible
     * area (e.g. BC4J range paging) return empty cells for rows that were never shown, so this scrolls through the
     * table chunk by chunk, lets the event thread and the application load each chunk ({@code settleMs}, default
     * 300), reads the rows that are visible then, and finally restores the scroll position. It changes no data,
     * so it counts as a read. {@code where} searches the whole table, also outside the returned rows; when the
     * time runs out first, {@code matchesComplete} is false and {@code searchedRows} says what was covered.
     */
    static Map<String, Object> tableRows(final Map<String, String> p) throws InterruptedException {
        JTable table = Edt.query(new Callable<JTable>() {
            @Override
            public JTable call() {
                return table(Selectors.find(p.get("selector"), p.get("within"), p.get("nth")));
            }
        });
        return tableRows(table, p, SEARCH_BUDGET_MS, EDT_PASS_MS);
    }

    static Map<String, Object> tableRows(final JTable table, final Map<String, String> p, final long searchBudgetMs,
            final long passMs) throws InterruptedException {
        final long deadline = deadline(searchBudgetMs);
        final int settleMs = Math.max(0, Math.min(5000, Params.intVal(p, "settleMs", 300)));
        final int limit = Math.max(1, Math.min(MAX_ROWS, Params.intVal(p, "limit", 1000)));
        final boolean withCells = Params.bool(p, "cells", false);
        final boolean raw = Params.bool(p, "raw", false);
        final int[] range = new int[3];
        final RowReader reader = Edt.query(new Callable<RowReader>() {
            @Override
            public RowReader call() {
                Condition[] where = Params.has(p, "where") ? conditions(table, p.get("where")) : null;
                int count = table.getRowCount();
                int from = Math.max(0, Params.intVal(p, "from", 0));
                int to = Math.min(count - 1, Params.intVal(p, "to", count - 1));
                range[0] = from;
                range[1] = (int) Math.min(to, (long) from + limit - 1);
                range[2] = count;
                return new RowReader(table, where, raw, settleMs, passMs);
            }
        });
        final int from = range[0];
        final int to = range[1];
        try {
            reader.read(from, to, true, 0);
            if (reader.where != null) {
                reader.read(Math.max(from, to + 1), Integer.MAX_VALUE, false, deadline);
                reader.read(0, from - 1, false, deadline);
            }
        } finally {
            reader.restorePosition();
        }
        return Edt.query(new Callable<Map<String, Object>>() {
            @Override
            public Map<String, Object> call() {
                int count = table.getRowCount();
                Map<String, Object> m = new LinkedHashMap<>();
                List<String> columns = new ArrayList<>();
                List<String> redacted = new ArrayList<>();
                for (int col = 0; col < table.getColumnCount(); col++) {
                    columns.add(CellText.headerText(table, col));
                    if (CellText.isSecretColumn(table, col)) {
                        redacted.add(CellText.headerText(table, col));
                    }
                }
                m.put("columns", columns);
                if (!redacted.isEmpty()) {
                    m.put("redactedColumns", redacted);
                }
                m.put("rowCount", count);
                m.put("from", from);
                m.put("to", to);
                m.put("complete", reader.cells.size() == Math.max(0, to - from + 1));
                m.put("wholeTable", from == 0 && to >= count - 1 && reader.cells.size() >= count);
                List<String> rows = new ArrayList<>();
                for (List<String> texts : reader.cells.values()) {
                    rows.add(CellText.joinCells(texts));
                }
                m.put("rows", rows);
                if (withCells) {
                    m.put("cells", new ArrayList<>(reader.cells.values()));
                }
                if (reader.where != null) {
                    reader.putMatches(m, count, count < range[2], searchBudgetMs);
                }
                List<String> warnings = new ArrayList<>();
                if (count != range[2]) {
                    warnings.add("the table had " + range[2] + " rows when the read started and has " + count
                            + " now; rows may be missing or have another index");
                }
                if (reader.emptyRows > 0) {
                    m.put("emptyRows", reader.emptyRows);
                    warnings.add(reader.emptyRows + " rows had no value in any column; if the application loads rows "
                            + "on scrolling, they may not have been loaded in time, so repeat with a larger settleMs");
                }
                if (!warnings.isEmpty()) {
                    String text = warnings.toString();
                    m.put("warning", text.substring(1, text.length() - 1));
                }
                return m;
            }
        });
    }

    /** Reads rows screen by screen for {@link #tableRows}; its collections are only touched on the EDT. */
    private static final class RowReader {
        final JTable table;
        final Condition[] where;
        final boolean raw;
        final int settleMs;
        final long passMs;
        final javax.swing.JViewport viewport;
        final java.awt.Point position;
        /** Cell texts of the requested rows. */
        final Map<Integer, List<String>> cells = new java.util.TreeMap<>();
        final java.util.Set<Integer> matches = new java.util.TreeSet<>();
        /** Rows that match only by model value, not by what they show. */
        final java.util.Set<Integer> valueMatches = new java.util.TreeSet<>();
        final java.util.BitSet searched = new java.util.BitSet();
        /** Rows without any value: blank, or not loaded yet when they were read. */
        int emptyRows;

        RowReader(JTable table, Condition[] where, boolean raw, int settleMs, long passMs) {
            this.table = table;
            this.where = where;
            this.raw = raw;
            this.settleMs = settleMs;
            this.passMs = passMs;
            this.viewport = table.getParent() instanceof javax.swing.JViewport
                    ? (javax.swing.JViewport) table.getParent() : null;
            this.position = viewport == null ? null : viewport.getViewPosition();
        }

        /**
         * Rows {@code from}..{@code to}, at most to the last row the table has when it gets there. {@code page} rows
         * are kept; the others are only searched, and only until {@code deadline}.
         */
        void read(int from, final int to, final boolean page, long deadline) throws InterruptedException {
            int next = from;
            boolean scroll = true;
            while (next <= to) {
                long settle = scroll && viewport != null ? settleMs : 0;
                if (!page && deadline - System.nanoTime() <= settle * 1000000L) {
                    return;
                }
                final int start = next;
                if (scroll) {
                    if (!scrollTo(start)) {
                        return;
                    }
                    Edt.idle();
                    if (settle > 0) {
                        Thread.sleep(settle);
                    }
                    Edt.idle();
                }
                Pass pass = Edt.query(new Callable<Pass>() {
                    @Override
                    public Pass call() {
                        return readVisible(start, to, page);
                    }
                });
                if (pass.rows == 0 && !scroll) {
                    // the view moved between two passes over the same screen
                    scroll = true;
                    continue;
                }
                next = Math.max(pass.last + 1, start + 1);
                scroll = !pass.cut;
            }
        }

        /** Puts the row at the top, so each round reads a new screenful; false when the table has no such row. */
        private boolean scrollTo(final int row) {
            return Edt.query(new Callable<Boolean>() {
                @Override
                public Boolean call() {
                    if (row >= table.getRowCount()) {
                        return false;
                    }
                    if (viewport != null) {
                        java.awt.Rectangle cell = table.getCellRect(row, 0, true);
                        viewport.setViewPosition(new java.awt.Point(viewport.getViewPosition().x,
                                Math.max(0, Math.min(cell.y, table.getHeight() - viewport.getExtentSize().height))));
                    }
                    return true;
                }
            });
        }

        private Pass readVisible(int start, int to, boolean page) {
            int first = start;
            // rows can disappear while the application loads
            int end = Math.min(to, table.getRowCount() - 1);
            if (viewport != null) {
                java.awt.Rectangle visible = viewport.getViewRect();
                int top = table.rowAtPoint(new java.awt.Point(0, visible.y));
                int bottom = table.rowAtPoint(new java.awt.Point(0, visible.y + visible.height - 1));
                first = Math.max(start, top < 0 ? start : top);
                end = bottom < 0 ? end : Math.min(end, bottom);
            }
            long passEnd = deadline(passMs);
            for (int row = first; row <= end; row++) {
                if (row > first && passEnd - System.nanoTime() <= 0) {
                    return new Pass(row - 1, row - first, true);
                }
                readRow(row, page);
            }
            return new Pass(end, Math.max(0, end - first + 1), false);
        }

        private void readRow(int row, boolean page) {
            boolean empty = true;
            for (int col = 0; col < table.getColumnCount() && empty; col++) {
                empty = CellText.isEmpty(table, row, col);
            }
            emptyRows += empty ? 1 : 0;
            if (page) {
                List<String> texts = new ArrayList<>();
                for (int col = 0; col < table.getColumnCount(); col++) {
                    texts.add(raw ? CellText.modelText(table, row, col) : CellText.cellText(table, row, col));
                }
                cells.put(row, texts);
            }
            if (where != null) {
                if (matches(table, row, where, raw)) {
                    matches.add(row);
                } else if (!raw && matches(table, row, where, true)) {
                    valueMatches.add(row);
                }
                searched.set(row);
            }
        }

        void putMatches(Map<String, Object> m, int count, boolean shrunk, long budgetMs) {
            boolean byValue = matches.isEmpty() && !valueMatches.isEmpty();
            List<Integer> found = new ArrayList<>();
            for (int row : byValue ? valueMatches : matches) {
                if (row < count) {
                    found.add(row);
                }
            }
            m.put("matches", found);
            if (byValue) {
                m.put("matchedBy", "value");
            }
            int missing = searched.nextClearBit(0);
            boolean complete = !shrunk && missing >= count;
            m.put("matchesComplete", complete);
            if (complete) {
                return;
            }
            List<Map<String, Object>> ranges = new ArrayList<>();
            for (int from = searched.nextSetBit(0); from >= 0; from = searched.nextSetBit(searched.nextClearBit(from))) {
                Map<String, Object> range = new LinkedHashMap<>();
                range.put("from", from);
                range.put("to", searched.nextClearBit(from) - 1);
                ranges.add(range);
            }
            m.put("searchedRows", ranges);
            m.put("hint", "Not every row was searched (time budget " + budgetMs + " ms, or the table changed), so "
                    + "other rows can match too. " + (missing < count ? "Go on with from=" + missing + ", use" : "Use")
                    + " a smaller settleMs, or filter the table in the application.");
        }

        void restorePosition() {
            if (viewport == null) {
                return;
            }
            Edt.query(new Callable<Object>() {
                @Override
                public Object call() {
                    // the table can be shorter now
                    int bottom = Math.max(0, table.getHeight() - viewport.getExtentSize().height);
                    viewport.setViewPosition(new java.awt.Point(position.x, Math.min(position.y, bottom)));
                    return null;
                }
            });
        }
    }

    /** One rendering pass: the last row read, how many rows, and whether time ended it before the screen did. */
    private static final class Pass {
        final int last;
        final int rows;
        final boolean cut;

        Pass(int last, int rows, boolean cut) {
            this.last = last;
            this.rows = rows;
            this.cut = cut;
        }
    }

    private static long deadline(long ms) {
        return System.nanoTime() + ms * 1000000L;
    }

    /** {@code row} (and optional {@code column}) or {@code rows=0,2} select and scroll to the cells. */
    static void select(Component c, Map<String, String> p) {
        JTable table = table(c);
        if (Params.has(p, "rows")) {
            Actions.selectRows(table, p.get("rows"));
            return;
        }
        RowSearch search = RowSearch.current();
        int row = actionRow(table, p, search);
        int column = Params.has(p, "column") ? column(table, p.get("column")) : 0;
        if (table.isEditing()) {
            row = endEdit(table, p, row, search, Rejected.REFUSE);
            column = Params.has(p, "column") ? column(table, p.get("column")) : 0;
        }
        table.setRowSelectionInterval(row, row);
        if (Params.has(p, "column")) {
            table.setColumnSelectionInterval(column, column);
        }
        table.scrollRectToVisible(table.getCellRect(row, column, true));
    }

    static void scroll(Component c, Map<String, String> p) {
        JTable table = table(c);
        int row = actionRow(table, p);
        table.scrollRectToVisible(table.getCellRect(row, 0, true));
    }

    /**
     * Starts the table's cell editor like a user does, puts {@code value} into it (text field: text; combo box:
     * item text as shown; check box: true/false) and stops editing. An editor that rejects the value keeps it out
     * of the model.
     */
    static Map<String, Object> edit(final Map<String, String> p) {
        final java.util.concurrent.atomic.AtomicBoolean secret = new java.util.concurrent.atomic.AtomicBoolean();
        final java.util.concurrent.atomic.AtomicBoolean checked = new java.util.concurrent.atomic.AtomicBoolean();
        Map<String, Object> result = new LinkedHashMap<>(Params.cellAction(p, new Edt.Action() {
            @Override
            public void run(Component c) {
                edit(c, p, secret, checked);
            }
        }));
        if (secret.get()) {
            result.put("redacted", true);
            if (result.get("node") instanceof Map) {
                // a recorder replaces the value of an action whose node is redacted
                Map<String, Object> node = new LinkedHashMap<>();
                for (Map.Entry<?, ?> e : ((Map<?, ?>) result.get("node")).entrySet()) {
                    node.put(String.valueOf(e.getKey()), e.getValue());
                }
                node.put("redacted", true);
                result.put("node", node);
            }
        } else if (checked.get() && "pending".equals(result.get("status"))) {
            // without this a recorder has to assume a password
            result.put("redacted", false);
        }
        return result;
    }

    static void edit(Component c, Map<String, String> p) {
        edit(c, p, new java.util.concurrent.atomic.AtomicBoolean(), new java.util.concurrent.atomic.AtomicBoolean());
    }

    private static void edit(Component c, Map<String, String> p, java.util.concurrent.atomic.AtomicBoolean secret,
            java.util.concurrent.atomic.AtomicBoolean checked) {
        JTable table = table(c);
        Actions.requireEnabled(table);
        String value = Params.req(p, "value");
        int[] cell = cellToEdit(table, p);
        int row = cell[0];
        int column = cell[1];
        secret.set(CellText.isSecret(table, row, column));
        try {
            startEditing(table, row, column);
            // the open editor can be the first to show a password field
            secret.set(secret.get() || table.isEditing() && CellText.isSecret(table, row, column));
            checked.set(true);
            putValue(table.getEditorComponent(), value);
            if (table.isEditing() && !table.getCellEditor().stopCellEditing()) {
                throw new SwingPilotException(400, Codes.INVALID_VALUE, "the cell editor rejected '" + value + "'");
            }
        } catch (RuntimeException | Error e) {
            cancelEditing(table);
            if (secret.get() && e instanceof SwingPilotException) {
                // its message can name the value or the choices
                throw new SwingPilotException(((SwingPilotException) e).status, ((SwingPilotException) e).code,
                        "the editor of the password cell did not take the value");
            }
            if (secret.get()) {
                throw Params.secretFailure(e);
            }
            throw e;
        }
    }

    /** Row and column to edit, after an edit that was open elsewhere has ended. */
    private static int[] cellToEdit(JTable table, Map<String, String> p) {
        RowSearch search = RowSearch.current();
        int row = actionRow(table, p, search);
        int column = editableColumn(table, p, row);
        if (table.isEditing()) {
            row = endEdit(table, p, row, search, Rejected.CANCEL);
            column = editableColumn(table, p, row);
        }
        return new int[]{row, column};
    }

    private static int editableColumn(JTable table, Map<String, String> p, int row) {
        int column = column(table, Params.req(p, "column"));
        if (!table.isCellEditable(row, column)) {
            throw new SwingPilotException(409, Codes.UNSUPPORTED_ACTION, "cell " + row + "/" + table.getColumnName(column)
                    + " is not editable");
        }
        return column;
    }

    /**
     * Ends the open edit, which can sort, filter or change the table, and returns where the row of the request is
     * then. A row given by text is looked up again; an index means the row that was there before.
     */
    private static int endEdit(JTable table, Map<String, String> p, int row, RowSearch search, Rejected rejected) {
        boolean byText = Params.req(p, "row").indexOf('=') >= 0;
        if (!byText) {
            return endEdit(table, row, rejected);
        }
        search.watch();
        try {
            stopEditing(table, rejected);
            return actionRow(table, p, search);
        } finally {
            search.unwatchIfDone();
        }
    }

    private static int endEdit(JTable table, int row, Rejected rejected) {
        return endEdit(table, Collections.singletonList(row), rejected).get(0);
    }

    private static List<Integer> endEdit(JTable table, java.util.Collection<Integer> rows, Rejected rejected) {
        List<RowMark> marks = new ArrayList<>();
        try {
            for (int row : rows) {
                marks.add(new RowMark(table, row));
            }
            stopEditing(table, rejected);
        } finally {
            for (RowMark mark : marks) {
                mark.remove();
            }
        }
        List<Integer> now = new ArrayList<>();
        for (RowMark mark : marks) {
            now.add(mark.row());
        }
        return now;
    }

    /** Ends an open edit before the selection changes, as a click does, and returns where {@code row} is then. */
    static int endEditToSelect(JTable table, int row) {
        return table.isEditing() ? endEdit(table, row, Rejected.REFUSE) : row;
    }

    static java.util.TreeSet<Integer> endEditToSelect(JTable table, java.util.TreeSet<Integer> rows) {
        return new java.util.TreeSet<>(endEdit(table, rows, Rejected.REFUSE));
    }

    static void endEditToSelect(JTable table) {
        if (table.isEditing()) {
            stopEditing(table, Rejected.REFUSE);
        }
    }

    /** What happens to an open edit whose editor does not accept its value. */
    private enum Rejected {
        /** The value is dropped. */
        CANCEL,
        /** The edit stays open, as after a click. */
        KEEP,
        /** The edit stays open and the action fails. */
        REFUSE
    }

    private static void stopEditing(JTable table, Rejected rejected) {
        if (table.getCellEditor().stopCellEditing()) {
            return;
        }
        if (rejected == Rejected.CANCEL) {
            cancelEditing(table);
        } else if (rejected == Rejected.REFUSE) {
            throw new SwingPilotException(409, Codes.ACTION_FAILED, "the open cell editor does not accept its value, so the "
                    + "edit is still open and the selection was not changed. Correct the value, or press ESCAPE in the editor");
        }
    }

    /**
     * Call it before a left {@code press} is sent to {@code c}: the press ends an open edit, and if that moves the rows,
     * another row than the caller saw would be under the point. A press that the deny list refuses leaves the edit open.
     */
    static void endEditAt(Component c, java.awt.event.MouseEvent press) {
        Component receiver = DragOps.receiver(c, press.getX(), press.getY());
        if (!(receiver instanceof JTable) || !receiver.isEnabled() || !((JTable) receiver).isEditing()) {
            return;
        }
        JTable table = (JTable) receiver;
        EventGuard.checkMouse(c, press, false);
        int row = table.rowAtPoint(javax.swing.SwingUtilities.convertPoint(c, press.getPoint(), table));
        if (row >= 0 && endEdit(table, row, Rejected.KEEP) != row) {
            throw rowMoved(row);
        }
    }

    private static SwingPilotException rowMoved(int row) {
        // not ROW_NOT_FOUND: a repeated call would take the row that is there now
        return new SwingPilotException(409, Codes.ACTION_FAILED, "row " + row + " moved or changed when the open cell "
                + "edit ended or the row was selected; no value was written to it. Read the table again, or use row=Column=Value");
    }

    /** Remembers a row by its index in the model while an edit ends. */
    private static final class RowMark implements javax.swing.event.TableModelListener {
        private final JTable table;
        private final javax.swing.table.TableModel model;
        private final int row;
        private final int modelRow;
        /** Column of the ended edit in the model if it was in this row, else -1; its value may change. */
        private final int editedColumn;
        private final javax.swing.table.TableCellEditor editor;
        private final int count;
        private final List<String> before;
        /** The other rows before the edit ended, if this one is edited; null if reading them takes too long. */
        private final List<List<String>> others;
        private boolean updated;
        /** Rows were added, removed or replaced, so the index in the model says nothing. */
        private boolean replaced;
        private boolean addedOrRemoved;

        RowMark(JTable table, int row) {
            this.table = table;
            this.model = table.getModel();
            this.row = row;
            this.modelRow = table.convertRowIndexToModel(row);
            this.editedColumn = table.getEditingRow() == row && table.getEditingColumn() >= 0
                    ? table.convertColumnIndexToModel(table.getEditingColumn()) : -1;
            this.editor = table.getCellEditor();
            this.count = model.getRowCount();
            this.before = values(modelRow);
            this.others = editedColumn < 0 ? null : others();
            model.addTableModelListener(this);
        }

        private List<String> values(int modelRow) {
            List<String> texts = new ArrayList<>();
            for (int col = 0; col < table.getModel().getColumnCount(); col++) {
                texts.add(CellText.str(table.getModel().getValueAt(modelRow, col)));
            }
            return texts;
        }

        private List<List<String>> others() {
            List<List<String>> rows = new ArrayList<>();
            long end = deadline(RowSearch.PASS_MS);
            try {
                for (int i = 0; i < count; i++) {
                    if (end - System.nanoTime() <= 0) {
                        return null;
                    }
                    if (i != modelRow) {
                        rows.add(values(i));
                    }
                }
            } catch (RuntimeException e) {
                // rows that are not loaded
                return null;
            }
            return rows;
        }

        void remove() {
            model.removeTableModelListener(this);
        }

        @Override
        public void tableChanged(javax.swing.event.TableModelEvent e) {
            updated = true;
            replaced |= e.getType() != javax.swing.event.TableModelEvent.UPDATE || e.getFirstRow() < 0
                    || e.getFirstRow() == 0 && e.getLastRow() > 0 && e.getLastRow() >= model.getRowCount() - 1;
            addedOrRemoved |= e.getType() != javax.swing.event.TableModelEvent.UPDATE || e.getFirstRow() < 0;
        }

        int row() {
            replaced |= table.getModel() != model || modelRow >= model.getRowCount();
            int now = replaced ? row : table.convertRowIndexToView(modelRow);
            boolean same = now >= 0 && now < table.getRowCount()
                    && (updated && !replaced || isSameRow(values(table.convertRowIndexToModel(now))));
            if (!same) {
                throw rowMoved(row);
            }
            return now;
        }

        /**
         * The edited row has a new value and can have new computed ones. It is still at its index if it holds the
         * value just entered and no other row could look like this: none had that value together with everything
         * that is unchanged here.
         */
        private boolean isSameRow(List<String> now) {
            if (now.size() != before.size()) {
                return false;
            }
            if (editedColumn < 0) {
                return now.equals(before);
            }
            boolean entered = replaced && now.get(editedColumn).equals(enteredValue());
            boolean computed = false;
            for (int col = 0; col < now.size(); col++) {
                computed |= col != editedColumn && !now.get(col).equals(before.get(col));
            }
            if (!computed) {
                return entered || !replaced || others == null || !others.contains(now);
            }
            if (!entered || others == null || addedOrRemoved || model.getRowCount() != count) {
                return false;
            }
            for (List<String> other : others) {
                boolean possible = true;
                for (int col = 0; col < now.size() && possible; col++) {
                    possible = col != editedColumn && !now.get(col).equals(before.get(col))
                            || other.get(col).equals(now.get(col));
                }
                if (possible) {
                    return false;
                }
            }
            return true;
        }

        private String enteredValue() {
            try {
                return CellText.str(editor.getCellEditorValue());
            } catch (RuntimeException e) {
                return null;
            }
        }
    }

    private static void putValue(Component editor, String value) {
        DenyList.checkDenied("cell editor", editor);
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
                if (!combo.isEditable() || !Codes.ITEM_NOT_FOUND.equals(e.code)) {
                    throw e;
                }
                // an editable combo box takes text that is not in its list, as when typed
                combo.setSelectedItem(value);
            } finally {
                combo.setPopupVisible(false);
            }
        } else if (editor instanceof JTextComponent) {
            ((JTextComponent) editor).setText(value);
        } else {
            boolean lookup = editor != null && !lookupButtons(editor).isEmpty();
            throw new SwingPilotException(400, Codes.UNSUPPORTED_NODE, "cell editor " + (editor == null ? "null"
                    : editor.getClass().getName()) + " is not supported" + (lookup
                    ? "; it has a button, so open its lookup dialog with action=lookup" : ""));
        }
    }

    /** Closes an open editor without writing its content: left open, the next edit would commit it. */
    private static void cancelEditing(JTable table) {
        if (!table.isEditing()) {
            return;
        }
        try {
            table.getCellEditor().cancelCellEditing();
        } catch (RuntimeException e) {
            // the error that led here matters more
        }
        if (table.isEditing()) {
            table.removeEditor();
        }
    }

    /**
     * Clicks into the cell, so the table selects the row before the editor starts. Data-bound editors (e.g. BC4J
     * list bindings) write into the row the table's selection made current; {@code editCellAt} alone leaves that
     * row unchanged, and the value lands nowhere or in another row. Editors that need more than one click start
     * through {@code editCellAt} after the click.
     */
    private static void startEditing(JTable table, int row, int column) {
        int modelRow = table.convertRowIndexToModel(row);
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
        // a selection listener of the application can sort or filter the table
        if (row >= table.getRowCount() || table.convertRowIndexToModel(row) != modelRow) {
            throw rowMoved(row);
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
     * Clicks into a cell with synthetic mouse events ({@code clicks} 1..3, {@code button},
     * {@code modifiers}), so the table and its
     * mouse listeners react as to a user: a click selects the row and may start an editor, a double click opens
     * what the application opens on a double click. When an editor is active afterwards, the answer names it
     * ({@code editor} with its uid), so its parts can be addressed with {@code within=uid=...}.
     */
    static Map<String, Object> click(final Map<String, String> p) {
        final int clicks = Params.bounded(p, "clicks", 1, 1, 3);
        final int button = InputOps.button(p.get("button"));
        final int modifiers = InputOps.modifiers(p.get("modifiers"));
        final JTable[] clicked = new JTable[1];
        Map<String, Object> result = Params.cellAction(p, new Edt.Action() {
            @Override
            public void run(Component c) {
                JTable table = table(c);
                Actions.requireEnabled(table);
                RowSearch search = RowSearch.current();
                int row = actionRow(table, p, search);
                int column = column(table, Params.req(p, "column"));
                if (table.isEditing() && button == java.awt.event.MouseEvent.BUTTON1) {
                    java.awt.Rectangle r = table.getCellRect(row, column, false);
                    EventGuard.checkMouse(table, InputOps.press(table, button, clicks, modifiers, r.x + r.width / 2,
                            r.y + r.height / 2), false);
                    // the press would end the edit when the point is already fixed
                    row = endEdit(table, p, row, search, Rejected.KEEP);
                    column = column(table, Params.req(p, "column"));
                }
                java.awt.Rectangle cell = table.getCellRect(row, column, false);
                table.scrollRectToVisible(cell);
                clicked[0] = table;
                int x = cell.x + cell.width / 2;
                int y = cell.y + cell.height / 2;
                boolean secret = CellText.receivesSecret(table, x, y);
                try {
                    InputOps.mouseClick(table, button, clicks, modifiers, x, y);
                } catch (SwingPilotException e) {
                    throw e;
                } catch (RuntimeException | Error e) {
                    if (secret) {
                        throw Params.secretFailure(e);
                    }
                    throw e;
                }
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
        int index = Params.intVal(p, "buttonIndex", 0);
        int[] cell = cellToEdit(table, p);
        int row = cell[0];
        int column = cell[1];
        AbstractButton b;
        try {
            startEditing(table, row, column);
            b = lookupButton(table.getEditorComponent(), index);
        } catch (RuntimeException | Error e) {
            cancelEditing(table);
            throw e;
        }
        // outside the try: an exception of the application's listener must not close an editor it is using
        b.doClick(0);
    }

    private static AbstractButton lookupButton(Component editor, int index) {
        List<AbstractButton> buttons = editor == null ? Collections.<AbstractButton>emptyList() : lookupButtons(editor);
        if (buttons.isEmpty()) {
            throw new SwingPilotException(400, Codes.UNSUPPORTED_NODE, "cell editor " + (editor == null ? "null"
                    : editor.getClass().getName()) + " has no button; use action=edit");
        }
        if (index < 0 || index >= buttons.size()) {
            throw new SwingPilotException(404, Codes.ITEM_NOT_FOUND, "buttonIndex " + index + " out of range ("
                    + buttons.size() + " buttons in the editor)");
        }
        AbstractButton b = buttons.get(index);
        DenyList.checkDenied("lookup button", b);
        Actions.requireEnabled(b);
        return b;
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
        sorter.setSortKeys(order == SortOrder.UNSORTED ? Collections.<RowSorter.SortKey>emptyList()
                : sortKeys(sorter, sorter.getSortKeys(), new RowSorter.SortKey(column, order)));
    }

    /** The columns sorted before stay behind the new one, as after clicks on the headers. */
    static List<RowSorter.SortKey> sortKeys(RowSorter<?> sorter, List<? extends RowSorter.SortKey> before,
            RowSorter.SortKey first) {
        List<RowSorter.SortKey> keys = new ArrayList<>();
        keys.add(first);
        for (RowSorter.SortKey key : before) {
            if (key.getColumn() != first.getColumn()) {
                keys.add(key);
            }
        }
        int max = sorter instanceof DefaultRowSorter ? Math.max(1, ((DefaultRowSorter<?, ?>) sorter).getMaxSortKeys()) : keys.size();
        return keys.size() <= max ? keys : keys.subList(0, max);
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
    static int row(JTable table, String row) {
        return row(table, row, false, null, RowSearch.current());
    }

    /** For actions: the shown text decides, or with {@code raw=true} the model values, never one after the other. */
    private static int actionRow(JTable table, Map<String, String> p) {
        return actionRow(table, p, RowSearch.current());
    }

    private static int actionRow(JTable table, Map<String, String> p, RowSearch search) {
        return row(table, Params.req(p, "row"), Params.bool(p, "raw", false), null, search);
    }

    /**
     * {@code values} compares model values instead of the shown text. With {@code byValue} (reads only) model values
     * count when no row shows the text, and {@code byValue[0]} reports that: a loaded row can match by value while
     * the row that shows the text is not loaded yet, which is no basis for a change.
     */
    static int row(JTable table, final String raw, final boolean values, final boolean[] byValue, RowSearch search) {
        if (raw.indexOf('=') >= 0) {
            search.find(table, new RowSearch.Query() {
                private Condition[] conditions;

                @Override
                void prepare(JTable table) {
                    conditions = conditions(table, raw);
                }

                @Override
                int match(JTable table, int row) {
                    if (matches(table, row, conditions, values)) {
                        return RowSearch.SHOWN;
                    }
                    return byValue != null && !values && matches(table, row, conditions, true)
                            ? RowSearch.VALUE : RowSearch.NO;
                }
            });
            List<Integer> found = new ArrayList<>(search.shown());
            if (found.isEmpty() && !search.byValue().isEmpty()) {
                found.addAll(search.byValue());
                byValue[0] = true;
            }
            if (found.isEmpty()) {
                throw new SwingPilotException(404, Codes.ROW_NOT_FOUND, "no loaded row where " + raw.trim() + " ("
                        + table.getRowCount() + " rows). A table that loads rows on scrolling is searched completely by "
                        + "action=rows with where" + (values || byValue != null ? "" : "; raw=true compares model values"));
            }
            if (found.size() > 1) {
                List<Integer> shown = found.size() > 20 ? new ArrayList<>(found.subList(0, 20)) : found;
                String hint = "Add a condition (Column=Value;Column=Value) or use the index";
                Map<String, Object> details = new LinkedHashMap<>();
                details.put("matches", shown);
                details.put("matchCount", found.size());
                details.put("hint", hint);
                throw new SwingPilotException(409, Codes.NODE_AMBIGUOUS, "rows " + shown + (found.size() > 20
                        ? " ... (" + found.size() + ")" : "") + " match " + raw.trim() + ". " + hint, details);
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
            int column = column(table, part.substring(0, eq).trim());
            if (CellText.isSecretColumn(table, column)) {
                throw passwordCondition(table, column);
            }
            out.add(new Condition(column, part.substring(eq + 1).trim()));
        }
        if (out.isEmpty()) {
            throw new SwingPilotException(400, Codes.INVALID_VALUE, "row condition is empty");
        }
        return out.toArray(new Condition[out.size()]);
    }

    /** An answer to such a condition would confirm a guessed password. */
    private static SwingPilotException passwordCondition(JTable table, int column) {
        return new SwingPilotException(400, Codes.INVALID_VALUE, "column '" + CellText.headerText(table, column)
                + "' holds passwords and cannot be used in a row condition; use another column or the row index");
    }

    static boolean matches(JTable table, int row, Condition[] conditions, boolean values) {
        for (Condition c : conditions) {
            String text = values ? CellText.modelText(table, row, c.column) : CellText.cellText(table, row, c.column);
            // a column can mix renderers, so the check of the column is not enough
            if (CellText.isMasked(text)) {
                throw passwordCondition(table, c.column);
            }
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
