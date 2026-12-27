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

import io.github.dbuedenbender.swingpilot.RecorderChoices.Unsupported;
import io.github.dbuedenbender.swingpilot.RecorderLog.Step;
import io.github.dbuedenbender.swingpilot.RecorderSelector.Target;

import java.awt.Component;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.InputEvent;
import java.awt.event.KeyListener;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.TimeUnit;
import javax.accessibility.Accessible;
import javax.swing.AbstractButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JList;
import javax.swing.JTable;
import javax.swing.KeyStroke;
import javax.swing.RowSorter;
import javax.swing.SortOrder;
import javax.swing.SwingUtilities;
import javax.swing.plaf.basic.ComboPopup;
import javax.swing.text.JTextComponent;

/** Clicks, selections, cell edits, lookup buttons and sorting of tables. */
final class RecorderTables {

    private static final int MAX_ROWS = 500;
    private static final long MAX_MS = 50;
    private static final long MAX_ENTRIES_MS = 5;
    private static final int MAX_CONDITIONS = 4;
    private static final int MAX_VALUE = 200;
    private static final int TIMEOUT = -1;

    private final UserRecorder recorder;
    private Press press;
    private Session session;
    private final RecorderPausedCells pausedCells;
    /** Editors that were in use when the recording resumed. */
    private final Set<Component> openAtResume = Collections.newSetFromMap(new WeakHashMap<Component, Boolean>());

    /** Row as replay finds it: {@code Column=Value} conditions on rendered text, or the view index. */
    static final class RowArgument {
        final Object value;
        final String warning;

        RowArgument(Object value, String warning) {
            this.value = value;
            this.warning = warning;
        }
    }

    /** What was under the mouse before the table reacted. */
    private static final class Press {
        JTable table;
        Target target;
        int row;
        int column;
        RowArgument rowArgument;
        String columnArgument;
        String selected;
    }

    /** A cell editor in use. {@code value} is a digest for sensitive cells. */
    private static final class Session {
        JTable table;
        Component editor;
        Target target;
        int row;
        int column;
        RowArgument rowArgument;
        String columnArgument;
        boolean sensitive;
        String initial;
        String value;
        String problem;
        Boolean toggled;
        boolean lookup;
        boolean cancelled;
        /** Entry of a combo box, and what it was at the last look: the application may replace the entries. */
        int index = -1;
        Object item;
        int initialIndex = -1;
        String typed;
        String initialTyped;
        boolean paused;
        /** The step of the latest gesture, written while the editor was still open. Its action may be what closed the editor. */
        Step during;
        /** The key that opened the editor. It becomes a step only if something else happens while the editor is open. */
        UserRecorder.KeyStep key;
        /** The click or key step in the log that also opens the editor on replay. */
        Step opener;
        /** The first click opened the editor, not the second one. */
        boolean openedByOneClick;
        String warning;

        boolean isActive() {
            return table.isEditing() && table.getEditorComponent() == editor && table.getEditingRow() == row
                    && table.getEditingColumn() == column;
        }
    }

    RecorderTables(UserRecorder recorder) {
        this.recorder = recorder;
        this.pausedCells = new RecorderPausedCells(recorder);
    }

    void paused(List<Component> all) {
        pausedCells.paused(all);
    }

    void forgetPauses() {
        pausedCells.forget();
    }

    void resumed(List<Component> all) {
        pausedCells.resumed(all);
        openAtResume.clear();
        for (Component c : all) {
            if (c instanceof JTable && ((JTable) c).isEditing()) {
                openAtResume.add(((JTable) c).getEditorComponent());
            }
        }
    }

    void drop() {
        press = null;
        session = null;
    }

    // ---------------------------------------------------------------- mouse and keys

    void pressed(MouseEvent e, Component source, final JTable table) {
        if (table.isEditing() && SwingUtilities.isDescendingFrom(source, table.getEditorComponent())) {
            settleLater(table);
            return;
        }
        final Press p = at(table, SwingUtilities.convertPoint(source, e.getPoint(), table));
        press = p;
        final boolean plain = (e.getModifiersEx() & (InputEvent.CTRL_DOWN_MASK | InputEvent.SHIFT_DOWN_MASK
                | InputEvent.META_DOWN_MASK)) == 0;
        final int clicks = e.getClickCount();
        recorder.schedule(new UserRecorder.Check() {
            @Override
            void run() throws Unsupported {
                end();
                if (plain && p.rowArgument != null) {
                    click(p, clicks);
                } else {
                    selection(table, p.target, p.selected);
                }
                p.selected = selected(table);
                begin(table);
            }
        });
    }

    private Press at(JTable table, Point point) {
        Press p = new Press();
        p.table = table;
        p.target = recorder.target(table);
        p.row = table.rowAtPoint(point);
        p.column = table.columnAtPoint(point);
        p.selected = selected(table);
        if (p.row >= 0 && p.column >= 0) {
            p.rowArgument = rowArgument(table, p.row, pausedCells);
            p.columnArgument = columnArgument(table, p.column);
        }
        return p;
    }

    private void click(Press p, int clicks) {
        Step last = recorder.last();
        if (clicks > 2 || !recorder.permitted("table", p.target, p.table)) {
            return;
        }
        if (clicks == 2 && isClickOn(last, p.table, p.row, p.column)) {
            last.with("clicks", 2);
            return;
        }
        Step s = cellStep(p.table, p.target, "click", p.rowArgument, p.columnArgument, p.row, p.column);
        recorder.add(clicks == 2 ? s.with("clicks", 2) : s);
    }

    /** The secondary click that opens a context menu on a cell, or null outside the cells. */
    Step secondaryClick(JTable table, Point point) {
        Press p = at(table, point);
        return p.rowArgument == null || p.target == null ? null : cellStep(table, p.target, "click", p.rowArgument,
                p.columnArgument, p.row, p.column).with("button", "SECONDARY");
    }

    /** Also for the release of SPACE, which fires a button in the editor like the mouse does. */
    void released(final JTable table) {
        firedButton(table);
        final Press p = press != null && press.table == table && !recorder.isKeyboard() ? press : null;
        recorder.schedule(new UserRecorder.Check() {
            @Override
            void run() throws Unsupported {
                end();
                if (p != null) {
                    selection(table, p.target, p.selected);
                    p.selected = selected(table);
                }
                begin(table);
            }
        });
    }

    private void firedButton(JTable table) {
        Component editor = table.getEditorComponent();
        if (!table.isEditing() || editor == null) {
            return;
        }
        if (session == null || !session.isActive()) {
            begin(table);
        }
        Session s = session;
        if (s == null) {
            return;
        }
        if (editor instanceof AbstractButton) {
            if (UserRecorder.willFire((AbstractButton) editor)) {
                s.toggled = !((AbstractButton) editor).isSelected();
            }
            return;
        }
        List<AbstractButton> buttons = TableOps.lookupButtons(editor);
        for (int i = 0; i < buttons.size(); i++) {
            if (UserRecorder.willFire(buttons.get(i))) {
                s.lookup = true;
                if (recorder.permitted("table", s.target, table) && recorder.allowed("table", s.target, buttons.get(i))) {
                    replaceClicks(s);
                    recorder.add(cellStep(table, s.target, "lookup", s.rowArgument, s.columnArgument, s.row, s.column)
                            .with("buttonIndex", i));
                }
                return;
            }
        }
    }

    /**
     * {@code key} is the step for the key. Without one a changed selection is recorded. A key that did nothing but
     * open a cell editor or the list in it is no step: the edit is, and a replay would leave the editor open.
     */
    UserRecorder.Check keyCheck(final JTable table, final KeyStroke stroke, final UserRecorder.KeyStep key) {
        final Target target = recorder.target(table);
        final String before = selected(table);
        final boolean editing = table.isEditing();
        final boolean popup = isPopupVisible(table);
        final Session open = session;
        return new UserRecorder.Check() {
            @Override
            void run() throws Unsupported {
                end();
                Step written = null;
                boolean opened = !editing && table.isEditing() && onlyOpensEditor(table, stroke);
                if (key.step == null) {
                    selection(table, target, before);
                } else if (!opened && !(editing && RecorderKeys.onlyOpens(table.getEditorComponent(), stroke, popup,
                        isPopupVisible(table))) && key.write()) {
                    written = key.step;
                    if (open != null && session != open) {
                        written.warn("a replay sends the key to the table, which can open the cell editor again");
                    }
                }
                begin(table);
                if (session != null && !editing) {
                    session.opener = written;
                    session.key = opened ? key : null;
                }
            }
        };
    }

    private static boolean isPopupVisible(JTable table) {
        Component editor = table.getEditorComponent();
        return editor instanceof JComboBox && ((JComboBox<?>) editor).isPopupVisible();
    }

    /** False if the application can have reacted to the key as well. */
    private static boolean onlyOpensEditor(JTable table, KeyStroke key) {
        for (KeyListener l : table.getKeyListeners()) {
            if (!UserRecorder.isPlatformClass(l)) {
                return false;
            }
        }
        return RecorderKeys.isBound(table, JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT, key)
                || RecorderKeys.isBound(table.getEditorComponent(), JComponent.WHEN_FOCUSED, key);
    }

    void settleLater(final JTable table) {
        recorder.schedule(new UserRecorder.Check() {
            @Override
            void run() {
                end();
                begin(table);
            }
        });
    }

    private void selection(JTable table, Target target, String before) throws Unsupported {
        if (before.equals(selected(table)) || !recorder.permitted("selection", target, table)) {
            return;
        }
        int[] rows = table.getSelectedRows();
        if (rows.length != 1) {
            recorder.add(RecorderChoices.rowsStep(table, target, rows));
            return;
        }
        RowArgument row = rowArgument(table, rows[0], pausedCells);
        Step s = target.step("table", "swing_table", table).with("action", "select").with("row", row.value).warn(row.warning);
        s.merge = "selection";
        recorder.add(s);
    }

    private static String selected(JTable table) {
        int[] rows = table.getSelectedRows();
        return rows.length <= 1000 ? Arrays.toString(rows) : rows.length + ":" + rows[0] + ":" + rows[rows.length - 1];
    }

    private static Step cellStep(JTable table, Target target, String action, RowArgument row, String column, int r, int c) {
        Step s = target.step("table", "swing_table", table).with("action", action).with("row", row.value)
                .with("column", column).warn(row.warning);
        s.cell = r + "," + c;
        return s;
    }

    static boolean isClickOnCellOf(Step s, Step edit) {
        return s != null && edit.cell.equals(s.cell) && s.component.get() == edit.component.get()
                && "click".equals(s.args.get("action"));
    }

    private static boolean isClickOn(Step s, JTable table, int row, int column) {
        return s != null && s.component.get() == table && (row + "," + column).equals(s.cell)
                && "click".equals(s.args.get("action"));
    }

    /** An edit or lookup clicks into the cell itself. */
    private void replaceClicks(Session s) {
        while (isClickOn(recorder.last(), s.table, s.row, s.column)) {
            recorder.removeLast();
        }
    }

    // ---------------------------------------------------------------- cell editors

    /** Opens a session when the table has started to edit a cell. */
    private void begin(JTable table) {
        if (!table.isEditing() || table.getEditorComponent() == null || session != null) {
            return;
        }
        Session s = new Session();
        s.table = table;
        s.editor = table.getEditorComponent();
        s.row = table.getEditingRow();
        s.column = table.getEditingColumn();
        s.target = recorder.target(table);
        s.sensitive = isSensitive(table, s.row, s.column) || Sensitive.isSensitive(s.editor)
                || s.editor instanceof JComboBox && CellText.isSecret((JComboBox<?>) s.editor);
        s.paused = openAtResume.remove(s.editor)
                || s.editor instanceof JTextComponent && pausedCells.contains(table, s.row, s.column);
        if (!recorder.isKeyboard() && isClickOn(recorder.last(), table, s.row, s.column)) {
            s.opener = recorder.last();
            s.openedByOneClick = !s.opener.args.containsKey("clicks");
        }
        if (s.sensitive) {
            // from now on also for the row conditions of other cells in this column
            Sensitive.remember(table.getColumnModel().getColumn(s.column));
            forgetConditions(table, s.row, s.column);
        }
        boolean known = press != null && press.table == table && press.row == s.row && press.column == s.column
                && press.rowArgument != null && !recorder.isKeyboard();
        s.rowArgument = known ? press.rowArgument : rowArgument(table, s.row, pausedCells);
        s.columnArgument = columnArgument(table, s.column);
        session = s;
        capture(null, false);
        s.initial = s.value;
        s.initialIndex = s.index;
        s.initialTyped = s.typed;
    }

    /**
     * An editor built by the application shows only now that the cell holds a password, so the click that opened it
     * may have used the cell's text to describe the row.
     */
    private void forgetConditions(JTable table, int row, int column) {
        if (press == null || press.table != table || press.row != row || press.column != column
                || press.rowArgument == null) {
            return;
        }
        String warning = press.rowArgument.warning;
        press.rowArgument = rowArgument(table, row, pausedCells);
        Step last = recorder.last();
        if (isClickOn(last, table, row, column)) {
            last.warnings.remove(warning);
            last.with("row", press.rowArgument.value).warn(press.rowArgument.warning);
        }
    }

    /** Reads the editor before it reacts; afterwards the table may have removed it. */
    void capture(JList<?> popupList, boolean key) {
        Session s = session;
        if (s == null || !s.isActive()) {
            return;
        }
        s.problem = null;
        if (s.editor instanceof JTextComponent) {
            JTextComponent field = (JTextComponent) s.editor;
            if (field.getDocument().getLength() > RecorderText.MAX_LENGTH) {
                s.problem = "text longer than " + RecorderText.MAX_LENGTH + " characters";
            } else {
                s.value = s.sensitive ? recorder.secrets().digest(field) : field.getText();
            }
        } else if (s.editor instanceof JComboBox) {
            JComboBox<?> combo = (JComboBox<?>) s.editor;
            boolean own = popupList != null && popupList == popupList(combo);
            int index = own ? popupList.getSelectedIndex() : combo.getSelectedIndex();
            if (!own && key && combo.isPopupVisible()) {
                index = popupIndex(combo, index);
            }
            JTextComponent field = RecorderText.field(combo);
            s.typed = field == null || field.getDocument().getLength() > RecorderText.MAX_LENGTH ? null
                    : recorder.secrets().digest(field.getText().toCharArray());
            Object item = index < 0 || index >= combo.getItemCount() ? null : combo.getItemAt(index);
            if (s.value != null && index == s.index && item == s.item) {
                return;
            }
            s.index = index;
            s.item = item;
            String text = item == null || CellText.isSecret(combo) ? null : RecorderChoices.itemText(combo, index);
            // a combo box entry is a choice, so it becomes text only when it may be shown
            s.value = text == null ? "" : s.sensitive ? recorder.secrets().digest(text.toCharArray()) : text;
        } else if (!(s.editor instanceof AbstractButton)) {
            s.problem = "cell editor " + Selectors.typeName(s.editor) + " cannot be replayed";
        }
    }

    private static JList<?> popupList(JComboBox<?> combo) {
        for (int i = 0; i < combo.getUI().getAccessibleChildrenCount(combo); i++) {
            Accessible child = combo.getUI().getAccessibleChild(combo, i);
            if (child instanceof ComboPopup) {
                return ((ComboPopup) child).getList();
            }
        }
        return null;
    }

    /** With an open popup the arrow keys may move only its highlight until ENTER. */
    private static int popupIndex(JComboBox<?> combo, int fallback) {
        JList<?> list = popupList(combo);
        return list == null || list.getSelectedIndex() < 0 ? fallback : list.getSelectedIndex();
    }

    /** Only once per edit: a long list with a slow renderer would block the application on every event. */
    private String checkEntry(Session s) {
        JComboBox<?> combo = (JComboBox<?>) s.editor;
        if (s.index == s.initialIndex) {
            s.problem = s.typed == null || s.typed.equals(s.initialTyped) ? null
                    : "text typed into the combo box of a cell cannot be replayed";
            return null;
        }
        if (s.item == null || CellText.isSecret(combo) || s.value.isEmpty()) {
            s.problem = "the entry of the cell's combo box has no text of its own";
            return null;
        }
        String unchecked = "the text of the entry was not compared with all entries of the cell's combo box";
        if (s.index >= combo.getItemCount() || combo.getItemAt(s.index) != s.item) {
            return unchecked;
        }
        String text = RecorderChoices.itemText(combo, s.index);
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(MAX_ENTRIES_MS);
        for (int i = 0; i < s.index; i++) {
            if (System.nanoTime() > deadline) {
                return unchecked;
            }
            if (text.equals(RecorderChoices.itemText(combo, i))) {
                s.problem = "the entry of the cell's combo box has no text of its own";
                return null;
            }
        }
        return null;
    }

    void escaped() {
        if (session != null) {
            session.cancelled = true;
        }
    }

    /** Before a step is written; an edit that has ended in the meantime comes first. */
    void beforeStep() {
        if (session != null && !session.isActive()) {
            end();
        }
        writeKey();
    }

    private void writeKey() {
        Session s = session;
        UserRecorder.KeyStep key = s == null ? null : s.key;
        if (key != null) {
            s.key = null;
            if (key.write()) {
                s.opener = key.step;
            }
        }
    }

    /** An editor that is still open at the next input was not closed by the step before it. */
    void nextGesture() {
        if (session != null && session.isActive()) {
            session.during = null;
        }
    }

    /**
     * Before an entry of the editor's own context menu fires. No replay can open that menu, so the entry gives no step;
     * what it does to the value belongs to the edit.
     */
    void menuFired(final JTable table) {
        if (session == null) {
            begin(table);
        }
        capture(null, false);
        final Session s = session;
        final String before = s == null ? null : s.value;
        recorder.schedule(new UserRecorder.Check() {
            @Override
            void run() {
                capture(null, false);
                if (s != null && s == session && s.isActive() && before != null && !before.equals(s.value)) {
                    s.warning = "changed by a menu entry, recorded as text; a replay does not call the entry";
                } else {
                    recorder.skip("menu", "an entry of a cell editor's menu cannot be replayed", table, recorder.target(table));
                }
                end();
                begin(table);
            }
        });
    }

    void stepAdded(Step s) {
        if (session != null) {
            session.during = s;
        }
    }

    /** Writes the edit once the table has removed the editor; an editor that rejected the value stays open. */
    private void end() {
        Session s = session;
        if (s == null) {
            return;
        }
        if (s.isActive()) {
            s.cancelled = false;
            return;
        }
        session = null;
        remember(s);
        boolean toggle = s.editor instanceof AbstractButton;
        String warning = s.editor instanceof JComboBox && !s.cancelled && !s.lookup ? checkEntry(s) : null;
        if (s.cancelled || s.lookup || toggle && s.toggled == null
                || !toggle && !s.paused && s.problem == null && String.valueOf(s.value).equals(s.initial)
                        && s.index == s.initialIndex
                || !recorder.permitted("table", s.target, s.table)) {
            if (!s.lookup && !toggle) {
                closed(s);
            }
            return;
        }
        if (s.paused) {
            closed(s);
            if (s.value != null) {
                pausedCells.add(s.table, s.table.convertColumnIndexToModel(s.column), s.value);
            }
            recorder.skip("table", "the cell can contain what was entered while the recording was paused", s.table, s.target);
            return;
        }
        if (s.problem != null) {
            closed(s);
            recorder.skip("table", s.problem, s.table, s.target);
            return;
        }
        Step step = cellStep(s.table, s.target, "edit", s.rowArgument, s.columnArgument, s.row, s.column).warn(warning)
                .warn(s.warning);
        if (toggle) {
            step.with("value", String.valueOf(s.toggled));
        } else {
            recorder.text().put(step, "value", s.table, s.columnArgument, s.sensitive ? null : s.value,
                    s.sensitive ? s.value : null);
        }
        if (recorder.insertBefore(s.during, step)) {
            return;
        }
        replaceClicks(s);
        recorder.add(step);
    }

    /** The edit gives no step that would close the editor on replay, so the step before must not open it. */
    private void closed(Session s) {
        Step opener = s.opener;
        if (opener == null || s.during != null) {
            return; // the later step closes it on replay too
        }
        if ("swing_press_key".equals(opener.tool) || UserRecorder.hasApplicationMouseListener(s.table)) {
            opener.warn("the step also opened a cell editor, which a replay leaves open");
        } else if (s.openedByOneClick) {
            opener.with("action", "select").args.remove("column");
            opener.args.remove("clicks");
            opener.cell = null;
        } else {
            opener.args.remove("clicks");
        }
    }

    /** Also when the edit gives no step. */
    private void remember(Session s) {
        if (s.sensitive && s.value != null && !s.value.equals(s.initial)) {
            recorder.secrets().remember(s.value);
        }
    }

    /** Before a pause or stop. */
    void finish() {
        capture(null, false);
        end();
        writeKey();
        if (session != null && !(session.editor instanceof AbstractButton) && !session.lookup
                && (!String.valueOf(session.value).equals(session.initial) || session.index != session.initialIndex
                        || session.typed != null && !session.typed.equals(session.initialTyped))) {
            remember(session);
            recorder.skip("table", "a cell editor was still open", session.table, session.target);
        }
        drop();
    }

    // ---------------------------------------------------------------- header

    void headerClicked(final JTable table, Point point, final boolean custom) {
        final RowSorter.SortKey before = sortKey(table);
        final List<RowSorter.SortKey> keys = sortKeys(table);
        final Target target = recorder.target(table);
        final int clicked = table.getTableHeader().columnAtPoint(point);
        recorder.schedule(new UserRecorder.Check() {
            @Override
            void run() {
                RowSorter.SortKey after = sortKey(table);
                if (before == null ? after == null : before.equals(after)) {
                    if (custom) {
                        recorder.skip("table", "custom header action", table, target);
                    }
                    return;
                }
                int column = after == null ? clicked : table.convertColumnIndexToView(after.getColumn());
                if (column >= 0 && recorder.permitted("table", target, table)) {
                    boolean repeatable = after == null || after.getSortOrder() == SortOrder.UNSORTED
                            ? sortKeys(table).isEmpty() : sortKeys(table).equals(expected(keys, after, table.getRowSorter()));
                    recorder.add(target.step("table", "swing_table", table).with("action", "sort")
                            .warn(repeatable ? null : "the table is sorted by further columns that a replay does not restore")
                            .with("column", columnArgument(table, column))
                            .with("order", (after == null ? SortOrder.UNSORTED : after.getSortOrder()).name()));
                }
            }
        });
    }

    private static RowSorter.SortKey sortKey(JTable table) {
        List<RowSorter.SortKey> keys = sortKeys(table);
        return keys.isEmpty() ? null : keys.get(0);
    }

    private static List<RowSorter.SortKey> sortKeys(JTable table) {
        RowSorter<?> sorter = table.getRowSorter();
        List<? extends RowSorter.SortKey> keys = sorter == null ? null : sorter.getSortKeys();
        return keys == null ? new ArrayList<RowSorter.SortKey>() : new ArrayList<RowSorter.SortKey>(keys);
    }

    /** What the sort step of a replay leads to. */
    private static List<RowSorter.SortKey> expected(List<RowSorter.SortKey> before, RowSorter.SortKey first, RowSorter<?> sorter) {
        return new ArrayList<>(TableOps.sortKeys(sorter, before, first));
    }

    // ---------------------------------------------------------------- arguments

    static boolean isSensitive(JTable table, int row, int column) {
        return isSensitive(table, column) || CellText.isSecret(table, row, column) || Sensitive.isMarked(table, row, column);
    }

    private static boolean isSensitive(JTable table, int column) {
        return Sensitive.soundsSecret(CellText.headerText(table, column)) || Sensitive.soundsSecret(table.getColumnName(column));
    }

    /** Header text if replay resolves it to this column, else the view index. */
    static String columnArgument(JTable table, int column) {
        String header = CellText.headerText(table, column);
        return !Config.isBlank(header) && !header.contains("${") && TableOps.column(table, header) == column
                ? header : String.valueOf(column);
    }

    static RowArgument rowArgument(JTable table, int row) {
        return rowArgument(table, row, null);
    }

    /** Leaves out the cells in {@code hidden}, which can be null. */
    private static RowArgument rowArgument(JTable table, int row, RecorderPausedCells hidden) {
        int count = table.getRowCount();
        boolean all = count <= MAX_ROWS;
        int from = 0;
        int to = count - 1;
        if (!all) {
            // reading every row could make a lazy table load from its database
            Rectangle visible = table.getVisibleRect();
            from = Math.max(0, table.rowAtPoint(new Point(0, visible.y)));
            int bottom = table.rowAtPoint(new Point(0, visible.y + visible.height - 1));
            to = Math.min(bottom < 0 ? count - 1 : bottom, from + MAX_ROWS);
        }
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(MAX_MS);
        RowArgument byIndex = new RowArgument(row, "row recorded by index");
        List<TableOps.Condition> conditions = new ArrayList<>();
        StringBuilder joined = new StringBuilder();
        for (int column = 0; column < table.getColumnCount(); column++) {
            if (System.nanoTime() > deadline) {
                return byIndex;
            }
            String value = hidden != null && hidden.contains(table, row, column) ? null : conditionValue(table, row, column);
            if (value == null) {
                continue;
            }
            TableOps.Condition condition = new TableOps.Condition(column, value);
            String text = CellText.headerText(table, column) + "=" + value;
            if (all) {
                int others = others(table, row, from, to, deadline, condition);
                if (others == TIMEOUT) {
                    return byIndex;
                }
                if (others == 0) {
                    return new RowArgument(text, null);
                }
            }
            conditions.add(condition);
            joined.append(joined.length() == 0 ? "" : ";").append(text);
            if (!all && conditions.size() == MAX_CONDITIONS) {
                break;
            }
        }
        if (conditions.isEmpty() || others(table, row, from, to, deadline,
                conditions.toArray(new TableOps.Condition[conditions.size()])) != 0) {
            return byIndex;
        }
        return new RowArgument(joined.toString(), all ? null : "row condition checked against visible rows only");
    }

    private static String conditionValue(JTable table, int row, int column) {
        String header = CellText.headerText(table, column);
        if (Config.isBlank(header) || header.indexOf(';') >= 0 || header.indexOf('=') >= 0 || header.contains("${")
                || TableOps.column(table, header) != column) {
            return null;
        }
        String value = CellText.cellText(table, row, column);
        value = value == null ? "" : value.trim();
        return value.isEmpty() || value.length() > MAX_VALUE || value.indexOf(';') >= 0 || value.contains("${")
                || CellText.MASK.equals(value) || isSensitive(table, row, column) ? null : value;
    }

    /** 1 when another row matches too, 0 when none does, {@link #TIMEOUT} when the time is up. */
    private static int others(JTable table, int row, int from, int to, long deadline, TableOps.Condition... conditions) {
        for (int r = from; r <= to; r++) {
            try {
                if (r != row && TableOps.matches(table, r, conditions, false)) {
                    return 1;
                }
            } catch (SwingPilotException e) {
                return 1; // a password cell in this column: replay refuses such a condition too
            }
            if (System.nanoTime() > deadline) {
                return TIMEOUT;
            }
        }
        return 0;
    }
}
