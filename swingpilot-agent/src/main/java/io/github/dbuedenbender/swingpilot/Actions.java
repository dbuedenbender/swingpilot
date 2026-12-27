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

import java.awt.Color;
import java.awt.Component;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.KeyEvent;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import javax.swing.AbstractButton;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JColorChooser;
import javax.swing.JComboBox;
import javax.swing.JFormattedTextField;
import javax.swing.JList;
import javax.swing.JRadioButtonMenuItem;
import javax.swing.JScrollBar;
import javax.swing.JSlider;
import javax.swing.JSpinner;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JToggleButton;
import javax.swing.JTree;
import javax.swing.ListSelectionModel;
import javax.swing.KeyStroke;
import javax.swing.SpinnerDateModel;
import javax.swing.SpinnerListModel;
import javax.swing.SpinnerModel;
import javax.swing.SpinnerNumberModel;
import javax.swing.text.JTextComponent;
import javax.swing.tree.TreeModel;
import javax.swing.tree.TreePath;
import javax.swing.tree.TreeSelectionModel;

/**
 * Actions on single components: text, selection, values, check state and trees. Each runs on the EDT through
 * {@link Edt#action} and goes through the component's own API, so its listeners fire as for a user.
 */
final class Actions {

    /** Typing runs on the EDT, so a very long text would block the application. */
    static final int MAX_TYPED = 10000;

    private Actions() {
    }

    // ---------------------------------------------------------------- text

    /**
     * Replaces the text of a text component (or the editor of an editable combo box), then sends KEY_RELEASED,
     * because many older apps validate in key listeners. Formatted fields commit their value.
     */
    static void setText(Component c, String text) {
        setText(c, text, false);
    }

    static void setText(Component c, String text, boolean commit) {
        setText(c, text, commit ? Commit.ENTER : Commit.NONE, false);
    }

    /**
     * How a text action hands the value to the application: bindings write on Enter, on focus loss, or only
     * when the focus really moves on (TAB).
     */
    enum Commit {
        NONE, ENTER, TAB, FOCUS;

        /** false/true for compatibility, or enter, tab, focus. */
        static Commit parse(String raw) {
            String v = raw == null ? "" : raw.trim().toLowerCase(java.util.Locale.ROOT);
            switch (v) {
                case "": case "false": case "none": return NONE;
                case "true": case "enter": return ENTER;
                case "tab": return TAB;
                case "focus": return FOCUS;
                default: throw new SwingPilotException(400, Codes.INVALID_VALUE,
                        "commit must be true, false, enter, tab or focus, not '" + raw + "'");
            }
        }
    }

    /**
     * Replaces the text and optionally commits it. {@code typed} clears the field and types the text key by key,
     * for fields that react only to typed input (e.g. filters that listen for key events). An editable combo box
     * gets the text as its value; with {@code typed} or a commit it goes through the box's editor like user input.
     */
    static void setText(Component c, String text, Commit commit, boolean typed) {
        if (c instanceof JComboBox && ((JComboBox<?>) c).isEditable() && !typed && commit == Commit.NONE) {
            requireEnabled(c);
            ((JComboBox<?>) c).setSelectedItem(text);
            return;
        }
        JTextComponent t = textComponent(c);
        checkKeys(t, typed ? text : "", commit);
        if (typed) {
            requireTypable(text);
            t.setText("");
            type(c, text, commit);
            return;
        }
        if (commit == Commit.TAB) {
            t.requestFocusInWindow();
        }
        t.setText(text);
        if (t instanceof JFormattedTextField) {
            try {
                ((JFormattedTextField) t).commitEdit();
            } catch (ParseException e) {
                boolean secret = CellText.isSecretField(t);
                throw new SwingPilotException(400, Codes.INVALID_VALUE, "'" + (secret ? CellText.MASK : text)
                        + "' is not valid for this field" + (secret ? "" : ": " + e.getMessage()));
            }
        }
        InputOps.dispatchKey(t, new KeyEvent(t, KeyEvent.KEY_RELEASED, System.currentTimeMillis(), 0,
                KeyEvent.VK_UNDEFINED, KeyEvent.CHAR_UNDEFINED));
        commit(c, t, commit);
    }

    /**
     * The look and feel makes the editor's text the selected item of a combo box, but not in every situation
     * (e.g. TAB while the window is in the background); then it is selected here, unless the box already fired.
     */
    private static void commit(Component c, JTextComponent t, Commit commit) {
        if (!(c instanceof JComboBox) || commit == Commit.NONE) {
            commit(t, commit);
            return;
        }
        JComboBox<?> combo = (JComboBox<?>) c;
        final boolean[] fired = new boolean[1];
        ActionListener probe = new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                fired[0] = true;
            }
        };
        combo.addActionListener(probe);
        try {
            if (commit == Commit.ENTER && !t.isFocusOwner()) {
                // before ENTER, which can press the default button: its listener reads the selected item
                Object typed = combo.getEditor().getItem();
                if (typed != null && !typed.equals(combo.getSelectedItem())) {
                    combo.setSelectedItem(typed);
                }
            }
            commit(t, commit);
        } finally {
            combo.removeActionListener(probe);
        }
        Object entered = combo.getEditor().getItem();
        if (!fired[0] && entered != null && !entered.equals(combo.getSelectedItem())) {
            combo.setSelectedItem(entered);
        }
    }

    /**
     * ENTER and TAB go through the keyboard focus manager like real keys; TAB moves the focus on, which needs
     * a focused window. FOCUS tells the field's focus listeners that it lost the focus, which also works when
     * the window is in the background.
     */
    static void commit(JTextComponent t, Commit commit) {
        switch (commit) {
            case ENTER:
            case TAB:
                InputOps.sendKey(t, commitKey(commit));
                break;
            case FOCUS:
                if (t instanceof JFormattedTextField) {
                    try {
                        ((JFormattedTextField) t).commitEdit();
                    } catch (ParseException e) {
                        throw new SwingPilotException(400, Codes.INVALID_VALUE, "the text is not valid for this field"
                                + (CellText.isSecretField(t) ? "" : ": " + e.getMessage()));
                    }
                }
                java.awt.event.FocusEvent lost = new java.awt.event.FocusEvent(t, java.awt.event.FocusEvent.FOCUS_LOST,
                        false, null);
                for (java.awt.event.FocusListener l : t.getFocusListeners()) {
                    l.focusLost(lost);
                }
                break;
            default:
                break;
        }
    }

    private static KeyStroke commitKey(Commit commit) {
        return KeyStroke.getKeyStroke(commit == Commit.ENTER ? KeyEvent.VK_ENTER : KeyEvent.VK_TAB, 0);
    }

    /** Deny check for every key a text action is going to send, before it changes anything. */
    private static void checkKeys(JTextComponent t, String typed, Commit commit) {
        if (DenyList.isEmpty()) {
            return;
        }
        Set<Character> seen = new HashSet<>();
        for (int i = 0; i < typed.length(); i++) {
            if (seen.add(typed.charAt(i))) {
                DenyList.checkKey(t, InputOps.charKey(typed.charAt(i)), typed.charAt(i));
            }
        }
        if (commit == Commit.ENTER || commit == Commit.TAB) {
            DenyList.checkKey(t, commitKey(commit));
        }
    }

    /** Types character by character at the end of the text, as key events. */
    static void type(Component c, String text) {
        type(c, text, Commit.NONE);
    }

    static void type(Component c, String text, boolean commit) {
        type(c, text, commit ? Commit.ENTER : Commit.NONE);
    }

    static void type(Component c, String text, Commit commit) {
        JTextComponent t = textComponent(c);
        requireTypable(text);
        checkKeys(t, text, commit);
        t.requestFocusInWindow();
        t.setCaretPosition(t.getDocument().getLength());
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) <= ' ') {
                // ENTER, TAB and SPACE again: the text before them may have enabled a button or opened a popup
                DenyList.checkKey(t, InputOps.charKey(text.charAt(i)), text.charAt(i));
            }
            InputOps.sendChar(t, text.charAt(i));
        }
        commit(c, t, commit);
    }

    private static void requireTypable(String text) {
        if (text.length() > MAX_TYPED) {
            throw new SwingPilotException(400, Codes.INVALID_VALUE, "at most " + MAX_TYPED + " characters can be typed ("
                    + text.length() + " given); use setText without typed for long texts");
        }
    }

    private static JTextComponent textComponent(Component c) {
        Component text = c instanceof JComboBox && ((JComboBox<?>) c).isEditable()
                ? ((JComboBox<?>) c).getEditor().getEditorComponent() : c;
        if (!(text instanceof JTextComponent)) {
            throw new SwingPilotException(400, Codes.UNSUPPORTED_NODE, Selectors.typeName(c) + " is no text component");
        }
        JTextComponent t = (JTextComponent) text;
        requireEnabled(c);
        if (!t.isEditable()) {
            throw new SwingPilotException(409, Codes.UNSUPPORTED_ACTION, "the text component is not editable");
        }
        return t;
    }

    static void requireEnabled(Component c) {
        if (!c.isEnabled()) {
            throw new SwingPilotException(409, Codes.NODE_DISABLED, Selectors.typeName(c) + " is disabled");
        }
    }

    // ---------------------------------------------------------------- selection

    /**
     * Selects by {@code value} (the text the user sees; for tables the row text "cell | cell") or {@code index}
     * in a combo box, list, table, tree or tabbed pane.
     */
    static void select(Component c, String value, String index) {
        requireEnabled(c);
        if (value == null && Config.isBlank(index)) {
            throw new SwingPilotException(400, Codes.BAD_REQUEST, "value or index is required");
        }
        if (c instanceof JComboBox) {
            final JComboBox<?> combo = (JComboBox<?>) c;
            combo.setSelectedIndex(pick(combo.getItemCount(), new Texts() {
                @Override
                public String get(int i) {
                    return CellText.comboText(combo, combo.getItemAt(i), i);
                }
            }, value, index, "item", combo.isEditable() ? "; the combo box is editable, so set the text "
                    + "(swing_set_text) for a value that is not in its list" : ""));
        } else if (c instanceof JList) {
            JList<?> list = (JList<?>) c;
            int i = listIndex(list, value, index);
            list.setSelectedIndex(i);
            list.ensureIndexIsVisible(i);
        } else if (c instanceof JTable) {
            selectRow((JTable) c, value, index, RowSearch.current());
        } else if (c instanceof JTree) {
            JTree tree = (JTree) c;
            TreePath path = treePath(tree, value, index);
            tree.setSelectionPath(path);
            tree.scrollPathToVisible(path);
        } else if (c instanceof JTabbedPane) {
            JTabbedPane tabs = (JTabbedPane) c;
            List<String> titles = new ArrayList<>();
            for (int i = 0; i < tabs.getTabCount(); i++) {
                titles.add(tabs.getTitleAt(i));
            }
            int i = pick(titles, value, index, "tab");
            if (!tabs.isEnabledAt(i)) {
                throw new SwingPilotException(409, Codes.NODE_DISABLED, "tab '" + titles.get(i) + "' is disabled");
            }
            DenyList.checkTab(tabs, i);
            tabs.setSelectedIndex(i);
        } else {
            throw new SwingPilotException(400, Codes.UNSUPPORTED_NODE, "select does not support " + Selectors.typeName(c)
                    + "; use it on JComboBox, JList, JTable, JTree or JTabbedPane");
        }
    }

    static int listIndex(final JList<?> list, String value, String index) {
        return pick(list.getModel().getSize(), new Texts() {
            @Override
            public String get(int i) {
                return CellText.listText(list, i);
            }
        }, value, index, "item", "");
    }

    static void selectRow(final JTable table, final String value, String index, RowSearch search) {
        Texts texts = new Texts() {
            @Override
            public String get(int i) {
                return CellText.rowText(table, i);
            }
        };
        int row;
        if (Config.isBlank(index)) {
            search.find(table, new RowSearch.Query() {
                @Override
                int match(JTable table, int row) {
                    return value.equals(CellText.rowText(table, row)) ? RowSearch.SHOWN : RowSearch.NO;
                }

                @Override
                boolean firstOnly() {
                    return true;
                }
            });
            row = search.shown().isEmpty() ? -1 : search.shown().first();
            if (row < 0) {
                throw noSuchEntry(table.getRowCount(), texts, value, "row", "");
            }
        } else {
            row = pick(table.getRowCount(), texts, value, index, "row", "");
        }
        row = TableOps.endEditToSelect(table, row);
        table.setRowSelectionInterval(row, row);
        table.scrollRectToVisible(table.getCellRect(row, 0, true));
    }

    /** Texts of a control's entries, read one at a time: rendering all of them is slow and can load data. */
    private interface Texts {
        String get(int i);
    }

    static int pick(final List<String> items, String value, String index, String what) {
        return pick(items.size(), new Texts() {
            @Override
            public String get(int i) {
                return items.get(i);
            }
        }, value, index, what, "");
    }

    /** Index of {@code value} (exact text) or of {@code index}; the error lists what exists. */
    private static int pick(int size, Texts texts, String value, String index, String what, String hint) {
        if (!Config.isBlank(index)) {
            int i = Integer.parseInt(index.trim());
            if (i < 0 || i >= size) {
                throw new SwingPilotException(404, notFound(what), what + " index " + i + " out of range (0.."
                        + (size - 1) + ")");
            }
            return i;
        }
        for (int i = 0; i < size; i++) {
            if (value.equals(texts.get(i))) {
                return i;
            }
        }
        throw noSuchEntry(size, texts, value, what, hint);
    }

    private static SwingPilotException noSuchEntry(int size, Texts texts, String value, String what, String hint) {
        List<String> shown = new ArrayList<>();
        for (int i = 0; i < Math.min(20, size); i++) {
            shown.add(texts.get(i));
        }
        return new SwingPilotException(404, notFound(what), "no " + what + " '" + value + "'. Available: " + shown
                + (size > 20 ? " ... (" + size + ")" : "") + hint);
    }

    private static String notFound(String what) {
        switch (what) {
            case "row": return Codes.ROW_NOT_FOUND;
            case "tab": return Codes.TAB_NOT_FOUND;
            case "tree item": return Codes.TREE_ITEM_NOT_FOUND;
            default: return Codes.ITEM_NOT_FOUND;
        }
    }

    /** Several rows or items: {@code indices=0,2,5} in a JList, JTable or JTree; a refused call changes nothing. */
    static void selectRows(Component c, String indices) {
        requireEnabled(c);
        if (Config.isBlank(indices)) {
            throw new SwingPilotException(400, Codes.BAD_REQUEST, "parameter 'indices' is required");
        }
        int size = selectableRows(c, "selectRows");
        TreeSet<Integer> list = new TreeSet<>();
        for (String part : indices.trim().split("[,;\\s]+")) {
            if (!part.isEmpty()) {
                list.add(checkIndex(Integer.parseInt(part), size));
            }
        }
        if (list.isEmpty()) {
            throw new SwingPilotException(400, Codes.BAD_REQUEST, "parameter 'indices' names no index");
        }
        checkMode(c, list);
        if (c instanceof JTable && ((JTable) c).isEditing()) {
            list = TableOps.endEditToSelect((JTable) c, list);
            checkMode(c, list);
        }
        if (isBlock(list)) {
            // one interval: adding row by row would leave only the last one in single-interval mode
            selectInterval(c, list.first(), list.last());
            return;
        }
        int[] rows = new int[list.size()];
        int n = 0;
        for (int row : list) {
            rows[n++] = row;
        }
        if (c instanceof JList) {
            ((JList<?>) c).setSelectedIndices(rows);
        } else if (c instanceof JTree) {
            ((JTree) c).setSelectionRows(rows);
        } else {
            JTable t = (JTable) c;
            t.clearSelection();
            for (int row : rows) {
                t.addRowSelectionInterval(row, row);
            }
        }
    }

    private static boolean isBlock(TreeSet<Integer> rows) {
        return rows.last() - rows.first() + 1 == rows.size();
    }

    private static void checkMode(Component c, TreeSet<Integer> rows) {
        int mode = selectionMode(c);
        if (mode == ListSelectionModel.SINGLE_SELECTION) {
            requireSeveral(c, rows.size());
        } else if (mode == ListSelectionModel.SINGLE_INTERVAL_SELECTION && !isBlock(rows)) {
            throw new SwingPilotException(400, Codes.INVALID_VALUE, Selectors.typeName(c)
                    + " allows only one contiguous block of rows, not " + rows);
        }
    }

    /** Every row of a JList, JTable or JTree (visible rows); an empty control stays as it is. */
    static void selectAll(Component c) {
        requireEnabled(c);
        int size = selectableRows(c, "selectAll");
        if (selectionMode(c) == ListSelectionModel.SINGLE_SELECTION) {
            requireSeveral(c, size);
        }
        if (size == 0) {
            return;
        }
        if (c instanceof JTable) {
            // selectAll would drop the text of an open editor
            TableOps.endEditToSelect((JTable) c);
            ((JTable) c).selectAll();
        } else {
            selectInterval(c, 0, size - 1);
        }
    }

    private static void selectInterval(Component c, int first, int last) {
        if (c instanceof JList) {
            ((JList<?>) c).setSelectionInterval(first, last);
        } else if (c instanceof JTree) {
            ((JTree) c).setSelectionInterval(first, last);
        } else {
            ((JTable) c).setRowSelectionInterval(first, last);
        }
    }

    private static int selectableRows(Component c, String operation) {
        if (c instanceof JList) {
            return ((JList<?>) c).getModel().getSize();
        }
        if (c instanceof JTable) {
            return ((JTable) c).getRowCount();
        }
        if (c instanceof JTree) {
            return ((JTree) c).getRowCount();
        }
        throw new SwingPilotException(400, Codes.UNSUPPORTED_NODE, operation + " supports JList, JTable and JTree");
    }

    /** As a {@link ListSelectionModel} constant; trees have their own. */
    private static int selectionMode(Component c) {
        if (c instanceof JList) {
            return ((JList<?>) c).getSelectionMode();
        }
        if (c instanceof JTable) {
            return ((JTable) c).getSelectionModel().getSelectionMode();
        }
        switch (((JTree) c).getSelectionModel().getSelectionMode()) {
            case TreeSelectionModel.SINGLE_TREE_SELECTION: return ListSelectionModel.SINGLE_SELECTION;
            case TreeSelectionModel.CONTIGUOUS_TREE_SELECTION: return ListSelectionModel.SINGLE_INTERVAL_SELECTION;
            default: return ListSelectionModel.MULTIPLE_INTERVAL_SELECTION;
        }
    }

    private static void requireSeveral(Component c, int rows) {
        if (rows > 1) {
            throw new SwingPilotException(400, Codes.INVALID_VALUE, Selectors.typeName(c)
                    + " uses SINGLE_SELECTION, so " + rows + " rows cannot be selected; select one");
        }
    }

    static void clearSelection(Component c) {
        if (c instanceof JList) {
            ((JList<?>) c).clearSelection();
        } else if (c instanceof JTable) {
            TableOps.endEditToSelect((JTable) c);
            ((JTable) c).clearSelection();
        } else if (c instanceof JTree) {
            ((JTree) c).clearSelection();
        } else {
            throw new SwingPilotException(400, Codes.UNSUPPORTED_NODE, "clearSelection supports JList, JTable and JTree");
        }
    }

    private static int checkIndex(int i, int size) {
        if (i < 0 || i >= size) {
            throw new SwingPilotException(404, Codes.ROW_NOT_FOUND, "index " + i + " out of range (0.." + (size - 1) + ")");
        }
        return i;
    }

    // ---------------------------------------------------------------- values

    /** Slider and scroll bar (integer), spinner (number, list entry or ISO date), combo box (item text), color (#rrggbb). */
    static void setValue(Component c, String value) {
        requireEnabled(c);
        if (c instanceof JSlider) {
            ((JSlider) c).setValue(Integer.parseInt(value.trim()));
        } else if (c instanceof JScrollBar) {
            ((JScrollBar) c).setValue(Integer.parseInt(value.trim()));
        } else if (c instanceof JSpinner) {
            SpinnerModel model = ((JSpinner) c).getModel();
            Object next = spinnerValue(model, value);
            checkRange(model, next);
            ((JSpinner) c).setValue(next);
        } else if (c instanceof JColorChooser) {
            try {
                ((JColorChooser) c).setColor(Color.decode(value.trim()));
            } catch (NumberFormatException e) {
                throw new SwingPilotException(400, Codes.INVALID_VALUE, "'" + value + "' is not a color; use #rrggbb");
            }
        } else if (c instanceof JComboBox) {
            select(c, value, null);
        } else if (c instanceof JTextComponent) {
            setText(c, value);
        } else {
            throw new SwingPilotException(400, Codes.UNSUPPORTED_NODE, "set value does not support " + Selectors.typeName(c));
        }
    }

    /** The models accept a value outside their range, a state no user can enter. */
    private static void checkRange(SpinnerModel model, Object value) {
        Object min = null;
        Object max = null;
        if (model instanceof SpinnerNumberModel) {
            min = ((SpinnerNumberModel) model).getMinimum();
            max = ((SpinnerNumberModel) model).getMaximum();
        } else if (model instanceof SpinnerDateModel) {
            min = ((SpinnerDateModel) model).getStart();
            max = ((SpinnerDateModel) model).getEnd();
        }
        if (value instanceof Number && Double.isNaN(((Number) value).doubleValue())
                || min != null && compare(value, min) < 0 || max != null && compare(value, max) > 0) {
            throw new SwingPilotException(400, Codes.INVALID_VALUE, "'" + value + "' is outside the range of the spinner ("
                    + (min == null ? "" : min) + ".." + (max == null ? "" : max) + ")");
        }
    }

    private static int compare(Object value, Object limit) {
        if (value instanceof Number && limit instanceof Number) {
            return Double.compare(((Number) value).doubleValue(), ((Number) limit).doubleValue());
        }
        return value instanceof Date && limit instanceof Date ? ((Date) value).compareTo((Date) limit) : 0;
    }

    static Object spinnerValue(SpinnerModel model, String value) {
        String v = value.trim();
        if (model instanceof SpinnerNumberModel) {
            Object current = model.getValue();
            try {
                if (current instanceof Integer) {
                    return Integer.valueOf(v);
                }
                if (current instanceof Long) {
                    return Long.valueOf(v);
                }
                if (current instanceof Short) {
                    return Short.valueOf(v);
                }
                if (current instanceof Byte) {
                    return Byte.valueOf(v);
                }
                if (current instanceof Float) {
                    return Float.valueOf(v);
                }
                return Double.valueOf(v);
            } catch (NumberFormatException e) {
                throw new SwingPilotException(400, Codes.INVALID_VALUE, "'" + value + "' is not a number for this spinner");
            }
        }
        if (model instanceof SpinnerListModel) {
            for (Object o : ((SpinnerListModel) model).getList()) {
                if (String.valueOf(o).equals(value)) {
                    return o;
                }
            }
            throw new SwingPilotException(404, Codes.ITEM_NOT_FOUND, "no entry '" + value + "' in "
                    + ((SpinnerListModel) model).getList());
        }
        if (model instanceof SpinnerDateModel) {
            try {
                return new SimpleDateFormat(v.length() > 10 ? "yyyy-MM-dd'T'HH:mm:ss" : "yyyy-MM-dd").parse(v);
            } catch (ParseException e) {
                throw new SwingPilotException(400, Codes.INVALID_VALUE, "use an ISO date like 2026-11-27 or 2026-11-27T14:30:00");
            }
        }
        throw new SwingPilotException(400, Codes.UNSUPPORTED_NODE, "spinner model " + model.getClass().getName() + " is not supported");
    }

    /** Clicks the button only when the state differs, so its listeners fire as for a user. */
    static void setChecked(Component c, boolean checked) {
        if (!(c instanceof JToggleButton || c instanceof JCheckBoxMenuItem || c instanceof JRadioButtonMenuItem)) {
            throw new SwingPilotException(400, Codes.UNSUPPORTED_NODE, Selectors.typeName(c) + " cannot be checked");
        }
        requireEnabled(c);
        AbstractButton b = (AbstractButton) c;
        if (b.isSelected() != checked) {
            b.doClick(0);
        }
        if (b.isSelected() != checked) {
            throw new SwingPilotException(409, Codes.ACTION_FAILED, "the state did not change; a radio button in a "
                    + "group is unchecked by checking another one");
        }
    }

    // ---------------------------------------------------------------- trees

    /** Returns what the answer adds: {@code item}, {@code expanded}, {@code visibleRows} and, for a leaf, a warning. */
    static Map<String, Object> setExpanded(Component c, String value, String index, boolean expanded) {
        JTree tree = tree(c);
        TreePath path = treePath(tree, value, index);
        if (expanded) {
            tree.expandPath(path);
        } else {
            tree.collapsePath(path);
        }
        Object node = path.getLastPathComponent();
        String item = CellText.treeText(tree, node);
        // asked after expanding: lazy trees load the children in treeWillExpand
        boolean leaf = tree.getModel().isLeaf(node);
        if (!leaf && tree.isExpanded(path) != expanded) {
            throw new SwingPilotException(409, Codes.ACTION_FAILED, "'" + item + "' did not "
                    + (expanded ? "expand" : "collapse") + "; the application refused it or does it later");
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("item", item);
        result.put("expanded", tree.isExpanded(path));
        result.put("visibleRows", tree.getRowCount());
        if (leaf) {
            result.put("warning", Codes.NO_CHILDREN + ": '" + item + "' has no children, nothing changed");
        }
        return result;
    }

    /** expand, collapse, expandAll, collapseAll, select. Returns what the answer adds. */
    static Map<String, Object> treeAction(Component c, Map<String, String> p) {
        JTree tree = tree(c);
        String action = Params.req(p, "action");
        switch (action) {
            case "expand":
                return setExpanded(c, p.get("value"), p.get("index"), true);
            case "collapse":
                return setExpanded(c, p.get("value"), p.get("index"), false);
            case "expandAll":
                for (int row = 0; row < tree.getRowCount() && row < 10000; row++) {
                    tree.expandRow(row);
                }
                break;
            case "collapseAll":
                // bottom up, so collapsing a parent does not shift the rows still to visit
                for (int row = tree.getRowCount() - 1; row >= 0; row--) {
                    tree.collapseRow(row);
                }
                break;
            case "select":
                select(c, p.get("value"), p.get("index"));
                break;
            default:
                throw new SwingPilotException(400, Codes.UNSUPPORTED_ACTION,
                        "tree action must be expand, collapse, expandAll, collapseAll or select");
        }
        return Collections.emptyMap();
    }

    private static JTree tree(Component c) {
        if (!(c instanceof JTree)) {
            throw new SwingPilotException(400, Codes.UNSUPPORTED_NODE, Selectors.typeName(c) + " is no JTree");
        }
        requireEnabled(c);
        return (JTree) c;
    }

    /**
     * By visible row index, by the text of a visible row, by a path "Root > Child > Leaf", or by the text of any
     * node in the model (collapsed parents are expanded then).
     */
    static TreePath treePath(JTree tree, String value, String index) {
        if (!Config.isBlank(index)) {
            int row = Integer.parseInt(index.trim());
            TreePath path = tree.getPathForRow(row);
            if (path == null) {
                throw new SwingPilotException(404, Codes.TREE_ITEM_NOT_FOUND, "no visible row " + row
                        + " (" + tree.getRowCount() + " rows)");
            }
            return path;
        }
        if (value == null) {
            throw new SwingPilotException(400, Codes.BAD_REQUEST, "value or index is required");
        }
        for (int row = 0; row < tree.getRowCount(); row++) {
            if (value.equals(CellText.treeText(tree, row))) {
                return tree.getPathForRow(row);
            }
        }
        TreeModel model = tree.getModel();
        Object root = model.getRoot();
        TreePath found = null;
        if (root != null && value.contains(" > ")) {
            found = byPath(tree, root, value.split("\\s+>\\s+"));
        } else if (root != null) {
            OwnText byValue = new OwnText();
            found = search(tree, new TreePath(root), value, 0, byValue);
            found = found == null ? byValue.path : found;
        }
        boolean hiddenRoot = !tree.isRootVisible();
        if (found == null || hiddenRoot && found.getPathCount() == 1) {
            throw new SwingPilotException(404, Codes.TREE_ITEM_NOT_FOUND, "no tree item '" + value + "'"
                    + (hiddenRoot ? "; the root of this tree is hidden and cannot be addressed" : ""));
        }
        tree.makeVisible(found);
        return found;
    }

    /** The path may start at the root or below it (useful when the root is hidden). */
    private static TreePath byPath(JTree tree, Object root, String[] parts) {
        TreePath at = new TreePath(root);
        int i = parts[0].equals(CellText.treeText(tree, root)) || hasText(tree, root, parts[0]) ? 1 : 0;
        for (; i < parts.length; i++) {
            Object node = at.getLastPathComponent();
            Object hit = null;
            Object byValue = null;
            for (int k = 0; k < tree.getModel().getChildCount(node) && hit == null; k++) {
                Object child = tree.getModel().getChild(node, k);
                if (parts[i].equals(CellText.treeText(tree, child))) {
                    hit = child;
                } else if (byValue == null && hasText(tree, child, parts[i])) {
                    byValue = child;
                }
            }
            hit = hit == null ? byValue : hit;
            if (hit == null) {
                return null;
            }
            at = at.pathByAddingChild(hit);
        }
        return at;
    }

    /**
     * The first node whose own text is the value, although it shows another one. A node that shows the value is better,
     * but the rest of the model is searched for it only for a short time: that can load data and blocks the application.
     */
    private static final class OwnText {
        private static final long REST_NANOS = 200 * 1000000L;
        private TreePath path;
        private long since;

        boolean timeIsUp() {
            return path != null && System.nanoTime() - since > REST_NANOS;
        }
    }

    /** Finds the node that shows {@code value}; {@code byValue} keeps the first one whose own text is the value. */
    private static TreePath search(JTree tree, TreePath at, String value, int depth, OwnText byValue) {
        Object node = at.getLastPathComponent();
        // a hidden root is not on screen, but a node below it can have the same text
        if (depth > 0 || tree.isRootVisible()) {
            if (value.equals(CellText.treeText(tree, node))) {
                return at;
            }
            if (byValue.path == null && hasText(tree, node, value)) {
                byValue.path = at;
                byValue.since = System.nanoTime();
            }
        }
        if (depth > 50 || byValue.timeIsUp()) {
            return null;
        }
        for (int k = 0; k < tree.getModel().getChildCount(node) && !byValue.timeIsUp(); k++) {
            TreePath hit = search(tree, at.pathByAddingChild(tree.getModel().getChild(node, k)), value, depth + 1, byValue);
            if (hit != null) {
                return hit;
            }
        }
        return null;
    }

    /** Compares the node's own text; a node shown as a password never matches, so nobody can guess it. */
    private static boolean hasText(JTree tree, Object node, String value) {
        String text;
        try {
            text = tree.convertValueToText(node, false, false, tree.getModel().isLeaf(node), -1, false);
        } catch (RuntimeException | LinkageError e) {
            text = CellText.str(node);
        }
        return value.equals(text) && !CellText.isSecret(tree, node);
    }
}
