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
import java.awt.event.KeyEvent;
import java.text.ParseException;
import java.text.ParsePosition;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import javax.swing.AbstractButton;
import javax.swing.JCheckBoxMenuItem;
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
import javax.swing.SwingUtilities;
import javax.swing.text.JTextComponent;
import javax.swing.tree.TreeModel;
import javax.swing.tree.TreePath;

/**
 * Actions on single components: text, selection, values, check state and trees. Each runs on the EDT through
 * {@link Edt#action} and goes through the component's own API, so its listeners fire as for a user.
 */
final class Actions {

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
     * for fields that react only to typed input (e.g. filters that listen for key events). The deny list is
     * checked for every key before the text changes.
     */
    static void setText(Component c, String text, Commit commit, boolean typed) {
        if (c instanceof JComboBox && ((JComboBox<?>) c).isEditable()) {
            setComboText((JComboBox<?>) c, text, commit, typed);
            return;
        }
        JTextComponent t = textComponent(c);
        rememberIfPassword(t, text);
        DenyList.checkText(t, typed ? text : "", commitKey(commit));
        if (typed) {
            t.setText("");
            typeKeys(t, text, commit);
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
                throw new SwingPilotException(400, Codes.INVALID_VALUE, "'" + (t instanceof javax.swing.JPasswordField ? "***" : text)
                        + "' is not valid for this field: " + e.getMessage());
            }
        }
        // no key code and no character, so no key binding (and nothing on the deny list) can react to it
        InputOps.dispatchKey(t, new KeyEvent(t, KeyEvent.KEY_RELEASED, System.currentTimeMillis(), 0,
                KeyEvent.VK_UNDEFINED, KeyEvent.CHAR_UNDEFINED));
        commit(t, commit);
    }

    /**
     * ENTER and TAB go through the keyboard focus manager like real keys; TAB moves the focus on, which needs
     * a focused window. FOCUS tells the field's focus listeners that it lost the focus, which also works when
     * the window is in the background.
     */
    private static void commit(JTextComponent t, Commit commit) {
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
                        throw new SwingPilotException(400, Codes.INVALID_VALUE, "the text is not valid for this field: "
                                + e.getMessage());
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

    /**
     * Plain text is selected as the combo box's value. A commit then goes to the editor, whose listeners react to
     * ENTER and focus loss. {@code typed} works in the editor only: without a commit the value stays unselected,
     * as it does for a user who has typed and not left the field yet.
     */
    private static void setComboText(JComboBox<?> combo, String text, Commit commit, boolean typed) {
        requireEnabled(combo);
        if (commit == Commit.NONE && !typed) {
            combo.setSelectedItem(text);
            return;
        }
        Component editor = combo.getEditor().getEditorComponent();
        if (!(editor instanceof JTextComponent)) {
            throw new SwingPilotException(400, Codes.UNSUPPORTED_NODE, "commit and typed need a text field as combo box "
                    + "editor, not " + (editor == null ? "null" : Selectors.typeName(editor)) + "; use setText without them");
        }
        JTextComponent t = textComponent(editor);
        rememberIfPassword(t, text);
        DenyList.checkText(t, typed ? text : "", commitKey(commit));
        java.awt.Window window = SwingUtilities.getWindowAncestor(t);
        boolean focusable = commit != Commit.FOCUS && window != null && window.isFocused();
        if (focusable) {
            t.requestFocusInWindow();
        }
        if (!typed) {
            combo.setSelectedItem(text);
        } else {
            t.setText("");
            sendText(t, text);
            // Swing takes the text over on ENTER and on focus loss only for an editor that really has the focus
            Object item = combo.getEditor().getItem();
            if (!focusable && commit != Commit.NONE && item != null && !item.equals(combo.getSelectedItem())) {
                combo.setSelectedItem(item);
            }
        }
        commit(t, commit);
    }

    /** The key a commit sends, or null. */
    private static KeyStroke commitKey(Commit commit) {
        switch (commit) {
            case ENTER: return KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0);
            case TAB: return KeyStroke.getKeyStroke(KeyEvent.VK_TAB, 0);
            default: return null;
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
        rememberIfPassword(t, text);
        DenyList.checkText(t, text, commitKey(commit));
        typeKeys(t, text, commit);
    }

    private static void rememberIfPassword(JTextComponent t, String text) {
        if (t instanceof javax.swing.JPasswordField) {
            UncaughtExceptions.rememberSensitive(text);
        }
    }

    private static void typeKeys(JTextComponent t, String text, Commit commit) {
        t.requestFocusInWindow();
        sendText(t, text);
        commit(t, commit);
    }

    private static void sendText(JTextComponent t, String text) {
        t.setCaretPosition(t.getDocument().getLength());
        for (int i = 0; i < text.length(); i++) {
            InputOps.sendChar(t, text.charAt(i));
        }
    }

    private static JTextComponent textComponent(Component c) {
        if (!(c instanceof JTextComponent)) {
            throw new SwingPilotException(400, Codes.UNSUPPORTED_NODE, Selectors.typeName(c) + " is no text component");
        }
        JTextComponent t = (JTextComponent) c;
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
            JComboBox<?> combo = (JComboBox<?>) c;
            List<String> items = new ArrayList<>();
            for (int i = 0; i < combo.getItemCount(); i++) {
                items.add(CellText.comboText(combo, combo.getItemAt(i), i));
            }
            combo.setSelectedIndex(pick(items, value, index, "item"));
        } else if (c instanceof JList) {
            JList<?> list = (JList<?>) c;
            List<String> items = new ArrayList<>();
            for (int i = 0; i < list.getModel().getSize(); i++) {
                items.add(CellText.listText(list, i));
            }
            int i = pick(items, value, index, "item");
            list.setSelectedIndex(i);
            list.ensureIndexIsVisible(i);
        } else if (c instanceof JTable) {
            JTable table = (JTable) c;
            List<String> rows = new ArrayList<>();
            for (int r = 0; r < table.getRowCount(); r++) {
                rows.add(CellText.rowText(table, r));
            }
            int row = pick(rows, value, index, "row");
            table.setRowSelectionInterval(row, row);
            table.scrollRectToVisible(table.getCellRect(row, 0, true));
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
            int visible = VisibleText.indexOf(titles, value);
            int i = pick(titles, visible < 0 ? value : titles.get(visible), index, "tab");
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

    /** Index of {@code value} (exact text) or of {@code index}; the error lists what exists. */
    static int pick(List<String> items, String value, String index, String what) {
        if (!Config.isBlank(index)) {
            int i = Integer.parseInt(index.trim());
            if (i < 0 || i >= items.size()) {
                throw new SwingPilotException(404, notFound(what), what + " index " + i + " out of range (0.."
                        + (items.size() - 1) + ")");
            }
            return i;
        }
        int i = items.indexOf(value);
        if (i < 0) {
            List<String> shown = items.size() > 20 ? items.subList(0, 20) : items;
            throw new SwingPilotException(404, notFound(what), "no " + what + " '" + value + "'. Available: " + shown
                    + (items.size() > 20 ? " ... (" + items.size() + ")" : ""));
        }
        return i;
    }

    private static String notFound(String what) {
        switch (what) {
            case "row": return Codes.ROW_NOT_FOUND;
            case "tab": return Codes.TAB_NOT_FOUND;
            case "tree item": return Codes.TREE_ITEM_NOT_FOUND;
            default: return Codes.ITEM_NOT_FOUND;
        }
    }

    /** Several rows or items: {@code indices=0,2,5} in a JList or JTable. */
    static void selectRows(Component c, String indices) {
        requireEnabled(c);
        if (Config.isBlank(indices)) {
            throw new SwingPilotException(400, Codes.BAD_REQUEST, "parameter 'indices' is required");
        }
        List<Integer> list = new ArrayList<>();
        for (String part : indices.trim().split("[,;\\s]+")) {
            if (!part.isEmpty()) {
                list.add(Integer.parseInt(part));
            }
        }
        if (c instanceof JList) {
            JList<?> l = (JList<?>) c;
            if (l.getSelectionMode() == ListSelectionModel.SINGLE_SELECTION && list.size() > 1) {
                throw new SwingPilotException(400, Codes.INVALID_VALUE,
                        "the list uses SINGLE_SELECTION; select one index or use a multiple-selection list");
            }
            int[] arr = new int[list.size()];
            for (int i = 0; i < arr.length; i++) {
                arr[i] = checkIndex(list.get(i), l.getModel().getSize());
            }
            l.setSelectedIndices(arr);
        } else if (c instanceof JTable) {
            JTable t = (JTable) c;
            if (t.getSelectionModel().getSelectionMode() == ListSelectionModel.SINGLE_SELECTION && list.size() > 1) {
                throw new SwingPilotException(400, Codes.INVALID_VALUE,
                        "the table uses SINGLE_SELECTION; select one row or use a multiple-selection table");
            }
            t.clearSelection();
            for (int row : list) {
                checkIndex(row, t.getRowCount());
                t.addRowSelectionInterval(row, row);
            }
        } else {
            throw new SwingPilotException(400, Codes.UNSUPPORTED_NODE, "selectRows supports JList and JTable");
        }
    }

    static void clearSelection(Component c) {
        if (c instanceof JList) {
            ((JList<?>) c).clearSelection();
        } else if (c instanceof JTable) {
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

    /** Slider and scroll bar (integer), spinner (number, list entry or ISO date), combo box (item text). */
    static void setValue(Component c, String value) {
        requireEnabled(c);
        if (c instanceof JSlider) {
            ((JSlider) c).setValue(Integer.parseInt(value.trim()));
        } else if (c instanceof JScrollBar) {
            ((JScrollBar) c).setValue(Integer.parseInt(value.trim()));
        } else if (c instanceof JSpinner) {
            ((JSpinner) c).setValue(spinnerValue(((JSpinner) c).getModel(), value));
        } else if (c instanceof JComboBox) {
            select(c, value, null);
        } else if (c instanceof JTextComponent) {
            setText(c, value);
        } else {
            throw new SwingPilotException(400, Codes.UNSUPPORTED_NODE, "set value does not support " + Selectors.typeName(c));
        }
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
            // ROOT: some locales use another calendar, where the same digits are another year
            SimpleDateFormat format = new SimpleDateFormat(v.indexOf('T') < 0 ? "yyyy-MM-dd" : "yyyy-MM-dd'T'HH:mm:ss",
                    Locale.ROOT);
            format.setLenient(false);
            ParsePosition end = new ParsePosition(0);
            Date date = format.parse(v, end);
            if (date == null || end.getIndex() != v.length() || !v.matches("\\d{4}-.*")) {
                throw new SwingPilotException(400, Codes.INVALID_VALUE, "'" + value + "' is no valid date; use an ISO date "
                        + "like 2026-11-27 or 2026-11-27T14:30:00");
            }
            return date;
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

    static void setExpanded(Component c, String value, String index, boolean expanded) {
        JTree tree = tree(c);
        TreePath path = treePath(tree, value, index);
        if (expanded) {
            tree.expandPath(path);
        } else {
            tree.collapsePath(path);
        }
    }

    /** expand, collapse, expandAll, collapseAll, select. */
    static void treeAction(Component c, Map<String, String> p) {
        JTree tree = tree(c);
        String action = Params.req(p, "action");
        switch (action) {
            case "expand":
                setExpanded(c, p.get("value"), p.get("index"), true);
                break;
            case "collapse":
                setExpanded(c, p.get("value"), p.get("index"), false);
                break;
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
            found = search(tree, new TreePath(root), value, 0);
        }
        if (found == null) {
            throw new SwingPilotException(404, Codes.TREE_ITEM_NOT_FOUND, "no tree item '" + value + "'");
        }
        tree.makeVisible(found);
        return found;
    }

    /** The path may start at the root or below it (useful when the root is hidden). */
    private static TreePath byPath(JTree tree, Object root, String[] parts) {
        TreePath at = new TreePath(root);
        int i = text(tree, root).equals(parts[0]) ? 1 : 0;
        for (; i < parts.length; i++) {
            Object node = at.getLastPathComponent();
            Object hit = null;
            for (int k = 0; k < tree.getModel().getChildCount(node) && hit == null; k++) {
                Object child = tree.getModel().getChild(node, k);
                if (text(tree, child).equals(parts[i])) {
                    hit = child;
                }
            }
            if (hit == null) {
                return null;
            }
            at = at.pathByAddingChild(hit);
        }
        return at;
    }

    private static TreePath search(JTree tree, TreePath at, String value, int depth) {
        Object node = at.getLastPathComponent();
        if (text(tree, node).equals(value)) {
            return at;
        }
        if (depth > 50) {
            return null;
        }
        for (int k = 0; k < tree.getModel().getChildCount(node); k++) {
            TreePath hit = search(tree, at.pathByAddingChild(tree.getModel().getChild(node, k)), value, depth + 1);
            if (hit != null) {
                return hit;
            }
        }
        return null;
    }

    private static String text(JTree tree, Object node) {
        return tree.convertValueToText(node, false, false, tree.getModel().isLeaf(node), -1, false);
    }
}
