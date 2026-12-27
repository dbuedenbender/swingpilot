/*
 * Copyright 2026 SwingPilot contributors
 * Derived from FxPilot 1.1.1 (https://github.com/dbuedenbender/fxpilot), Copyright 2026 FxPilot contributors.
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
import java.util.List;
import java.util.Locale;
import javax.swing.AbstractButton;
import javax.swing.Icon;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPasswordField;
import javax.swing.JTable;
import javax.swing.JTree;
import javax.swing.ListCellRenderer;
import javax.swing.table.TableCellRenderer;
import javax.swing.text.JTextComponent;
import javax.swing.tree.TreeCellRenderer;
import javax.swing.tree.TreePath;

/**
 * Texts as the user sees them: table cells, list and combo items, tree rows and headers. An application renderer
 * that throws (typically for a row that is not loaded) must not break the read or the answer of an action that
 * already ran, so the value's own text is used then.
 */
final class CellText {

    /** Not a compile-time constant, so that {@link #isMasked} tells it from an application's own "***". */
    static final String MASK = String.valueOf(new char[]{'*', '*', '*'});

    private CellText() {
    }

    /**
     * What a renderer component shows: a label's text, a check box's state, a text component's text. When the
     * renderer shows no text (e.g. only an icon), the value's own text is used instead.
     */
    static String rendered(Component renderer, Object value) {
        String text = null;
        if (containsPassword(renderer, 0)) {
            return MASK;
        }
        if (renderer instanceof javax.swing.JCheckBox) {
            return String.valueOf(((AbstractButton) renderer).isSelected());
        }
        if (renderer instanceof JComboBox) {
            // a combo box as cell renderer shows the item it selected for the value (e.g. a name for an id)
            JComboBox<?> combo = (JComboBox<?>) renderer;
            Object selected = combo.getSelectedItem();
            if (selected != null) {
                String shown = comboText(combo, selected, combo.getSelectedIndex());
                if (shown != null && !shown.isEmpty()) {
                    return shown;
                }
            }
        }
        if (renderer instanceof JLabel) {
            text = ((JLabel) renderer).getText();
        } else if (renderer instanceof AbstractButton) {
            text = ((AbstractButton) renderer).getText();
        } else if (renderer instanceof JTextComponent) {
            text = ((JTextComponent) renderer).getText();
        } else if (renderer instanceof java.awt.Container) {
            // composite renderers (a panel with a label and an arrow button, a combo box inside a panel ...)
            text = containedText((java.awt.Container) renderer, 0);
        }
        if ((text == null || text.isEmpty()) && value != null && !(value instanceof Icon)) {
            return String.valueOf(value);
        }
        return text == null ? "" : text;
    }

    static String comboText(JComboBox<?> combo, Object value, int index) {
        return comboText(combo, value, index, new JList<Object>());
    }

    /** Combo renderers expect the popup's list; a plain JList gives them the colors and fonts they read. */
    /** First text a composite renderer shows: a combo box's selected item, else a label or text component. */
    private static String containedText(java.awt.Container container, int depth) {
        if (depth > 4) {
            return null;
        }
        String fallback = null;
        for (Component child : container.getComponents()) {
            String text = null;
            if (child instanceof JPasswordField) {
                return MASK;
            } else if (child instanceof JComboBox && ((JComboBox<?>) child).getSelectedItem() != null) {
                JComboBox<?> combo = (JComboBox<?>) child;
                return comboText(combo, combo.getSelectedItem(), combo.getSelectedIndex());
            } else if (child instanceof JLabel) {
                text = ((JLabel) child).getText();
            } else if (child instanceof JTextComponent) {
                text = ((JTextComponent) child).getText();
            } else if (child instanceof java.awt.Container && !(child instanceof AbstractButton)) {
                text = containedText((java.awt.Container) child, depth + 1);
            }
            if (fallback == null && text != null && !text.trim().isEmpty()) {
                fallback = text;
            }
        }
        return fallback;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    static String comboText(JComboBox<?> combo, Object value, int index, JList<Object> list) {
        if (hasPasswordEditor(combo)) {
            return MASK;
        }
        ListCellRenderer renderer = combo.getRenderer();
        if (renderer == null) {
            return str(value);
        }
        try {
            return rendered(renderer.getListCellRendererComponent((JList) list, value, index, false, false), value);
        } catch (RuntimeException | LinkageError e) {
            return showsPasswords(renderer, list) ? MASK : own(value);
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    static String listText(JList<?> list, int index) {
        Object value = list.getModel().getElementAt(index);
        ListCellRenderer renderer = list.getCellRenderer();
        if (renderer == null) {
            return str(value);
        }
        try {
            return rendered(renderer.getListCellRendererComponent((JList) list, value, index,
                    list.isSelectedIndex(index), false), value);
        } catch (RuntimeException | LinkageError e) {
            return showsPasswords(renderer, list) ? MASK : own(value);
        }
    }

    /** Cell as rendered, in view coordinates (after sorting and column moves). */
    static String cellText(JTable table, int row, int column) {
        if (hasPasswordEditor(table, row, column)) {
            return MASK;
        }
        Object value = table.getValueAt(row, column);
        TableCellRenderer renderer = table.getCellRenderer(row, column);
        if (renderer == null) {
            return str(value);
        }
        try {
            return rendered(table.prepareRenderer(renderer, row, column), value);
        } catch (RuntimeException | LinkageError e) {
            return showsPasswords(table, renderer, column) ? MASK : own(value);
        }
    }

    /** The model's value of a cell as text, in view coordinates; "" for null, masked for a password cell. */
    static String modelText(JTable table, int row, int column) {
        return isSecret(table, row, column) ? MASK : own(table.getValueAt(row, column));
    }

    /** True for a text of this class that stands for a password. */
    static boolean isMasked(String text) {
        return text == MASK;
    }

    static boolean isEmpty(JTable table, int row, int column) {
        return own(table.getValueAt(row, column)).isEmpty();
    }

    private static String own(Object value) {
        return value == null ? "" : str(value);
    }

    // ---------------------------------------------------------------- passwords

    /**
     * True for a cell that is drawn or edited with a password field. An editor built by the application is only
     * known while it is open: asking it for its component would start it.
     */
    static boolean isSecret(JTable table, int row, int column) {
        if (hasPasswordEditor(table, row, column)) {
            return true;
        }
        TableCellRenderer renderer = table.getCellRenderer(row, column);
        try {
            return renderer != null && containsPassword(table.prepareRenderer(renderer, row, column), 0);
        } catch (RuntimeException | LinkageError e) {
            return showsPasswords(table, renderer, column);
        }
    }

    /** A column whose cells are password cells, as far as an empty cell and the first row tell. */
    static boolean isSecretColumn(JTable table, int column) {
        if (table.getRowCount() > 0) {
            return isSecret(table, 0, column);
        }
        try {
            return hasPasswordEditor(table, 0, column) || showsPasswords(table, table.getCellRenderer(0, column), column);
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** True for a component whose content is a password: {@link #isSecretField} or a combo box that shows passwords. */
    static boolean isSecretTarget(Component c) {
        return isSecretField(c) || c instanceof JComboBox && isSecret((JComboBox<?>) c);
    }

    /**
     * True for a password field, for a field that currently edits a password cell or tree node in clear text, and for
     * the editor of a combo box that shows passwords.
     */
    static boolean isSecretField(Component c) {
        if (c instanceof JPasswordField) {
            return true;
        }
        if (c instanceof AbstractButton) {
            return false;
        }
        Component child = c;
        for (java.awt.Container p = c == null ? null : c.getParent(); p != null; p = p.getParent()) {
            if (p instanceof JTable && ((JTable) p).getEditorComponent() == child) {
                JTable table = (JTable) p;
                return table.getEditingRow() >= 0 && table.getEditingRow() < table.getRowCount()
                        && table.getEditingColumn() >= 0 && table.getEditingColumn() < table.getColumnCount()
                        && isSecret(table, table.getEditingRow(), table.getEditingColumn());
            }
            if (p instanceof JComboBox && ((JComboBox<?>) p).getEditor() != null
                    && ((JComboBox<?>) p).getEditor().getEditorComponent() == child && isSecret((JComboBox<?>) p)) {
                return true;
            }
            if (p instanceof JTree && ((JTree) p).getEditingPath() != null) {
                return isSecret((JTree) p, ((JTree) p).getEditingPath().getLastPathComponent());
            }
            child = p;
        }
        return false;
    }

    /**
     * True for a component that shows a password where input arrives: {@link #isSecretTarget}, or a table, list or tree
     * whose edited or focused cell is one. An exception of its listeners can quote it.
     */
    static boolean receivesSecret(Component c) {
        if (isSecretTarget(c)) {
            return true;
        }
        if (c instanceof JTable) {
            JTable table = (JTable) c;
            return table.isEditing() && isSecretCell(table, table.getEditingRow(), table.getEditingColumn())
                    || isSecretCell(table, table.getSelectionModel().getLeadSelectionIndex(),
                            table.getColumnModel().getSelectionModel().getLeadSelectionIndex());
        }
        if (c instanceof JTree) {
            JTree tree = (JTree) c;
            TreePath path = tree.isEditing() ? tree.getEditingPath() : tree.getLeadSelectionPath();
            return path != null && isSecret(tree, path.getLastPathComponent());
        }
        return c instanceof JList && isSecret((JList<?>) c);
    }

    /** {@link #receivesSecret} for mouse input at a point of {@code c}; a window passes it on to what lies there. */
    static boolean receivesSecret(Component c, int x, int y) {
        Component receiver = DragOps.receiver(c, x, y);
        if (receivesSecret(c) || receivesSecret(receiver)) {
            return true;
        }
        java.awt.Point p = javax.swing.SwingUtilities.convertPoint(c, x, y, receiver);
        if (receiver instanceof JTable) {
            return isSecretCell((JTable) receiver, ((JTable) receiver).rowAtPoint(p), ((JTable) receiver).columnAtPoint(p));
        }
        TreePath path = receiver instanceof JTree ? ((JTree) receiver).getPathForLocation(p.x, p.y) : null;
        return path != null && isSecret((JTree) receiver, path.getLastPathComponent());
    }

    private static boolean isSecretCell(JTable table, int row, int column) {
        return row >= 0 && row < table.getRowCount() && column >= 0 && column < table.getColumnCount()
                && isSecret(table, row, column);
    }

    /** True when a copy of the selection of a table, list or tree would hold a password. */
    static boolean isSelectionSecret(Component c) {
        long deadline = System.nanoTime() + MAX_SELECTION_CHECK_NANOS;
        if (c instanceof JTable) {
            JTable table = (JTable) c;
            // the same cells as the copy of the look and feel
            boolean byRow = table.getRowSelectionAllowed();
            boolean byColumn = table.getColumnSelectionAllowed();
            if (!byRow && !byColumn) {
                return false;
            }
            int[] rows = byRow ? table.getSelectedRows() : null;
            int[] columns = byColumn ? table.getSelectedColumns() : null;
            int rowCount = rows == null ? table.getRowCount() : rows.length;
            int columnCount = columns == null ? table.getColumnCount() : columns.length;
            for (int i = 0; i < rowCount; i++) {
                checkSelectionDeadline(deadline);
                for (int k = 0; k < columnCount; k++) {
                    if (isSecret(table, rows == null ? i : rows[i], columns == null ? k : columns[k])) {
                        return true;
                    }
                }
            }
        } else if (c instanceof JList) {
            return !((JList<?>) c).isSelectionEmpty() && isSecret((JList<?>) c);
        } else if (c instanceof JTree && ((JTree) c).getSelectionPaths() != null) {
            for (javax.swing.tree.TreePath path : ((JTree) c).getSelectionPaths()) {
                checkSelectionDeadline(deadline);
                if (isSecret((JTree) c, path.getLastPathComponent())) {
                    return true;
                }
            }
        }
        return false;
    }

    private static final long MAX_SELECTION_CHECK_NANOS = 1500 * 1000000L;

    private static void checkSelectionDeadline(long deadline) {
        if (deadline - System.nanoTime() <= 0) {
            throw new SwingPilotException(422, Codes.TABLE_TOO_SLOW, "the selection is too large to check it for "
                    + "password cells before the copy; nothing was copied. Select fewer rows");
        }
    }

    static boolean isSecret(JTree tree, Object node) {
        if (hasPasswordEditor(tree)) {
            return true;
        }
        TreeCellRenderer renderer = tree.getCellRenderer();
        try {
            return renderer != null && containsPassword(renderer.getTreeCellRendererComponent(tree, node, false, false,
                    tree.getModel().isLeaf(node), -1, false), 0);
        } catch (RuntimeException | LinkageError e) {
            return showsPasswords(tree, renderer);
        }
    }

    static boolean isSecret(JComboBox<?> combo) {
        return hasPasswordEditor(combo) || showsPasswords(combo.getRenderer(), new JList<Object>());
    }

    static boolean isSecret(JList<?> list) {
        return showsPasswords(list.getCellRenderer(), list);
    }

    private static boolean hasPasswordEditor(JTable table, int row, int column) {
        if (table.isEditing() && table.getEditingRow() == row && table.getEditingColumn() == column
                && containsPassword(table.getEditorComponent(), 0)) {
            return true;
        }
        try {
            return isPasswordEditor(table.getCellEditor(row, column));
        } catch (RuntimeException | LinkageError e) {
            return false;
        }
    }

    private static boolean hasPasswordEditor(JTree tree) {
        return isPasswordEditor(tree.getCellEditor());
    }

    private static boolean hasPasswordEditor(JComboBox<?> combo) {
        return combo.getEditor() != null && containsPassword(combo.getEditor().getEditorComponent(), 0);
    }

    private static boolean isPasswordEditor(Object editor) {
        return editor instanceof JPasswordField || editor instanceof javax.swing.DefaultCellEditor
                && containsPassword(((javax.swing.DefaultCellEditor) editor).getComponent(), 0);
    }

    /** For a renderer that failed on a value: what it returns for an empty one, or for one of the first rows. */
    private static boolean showsPasswords(JTable table, TableCellRenderer renderer, int column) {
        if (renderer == null || renderer instanceof JPasswordField) {
            return renderer != null;
        }
        for (int row = -1; row < Math.min(5, table.getRowCount()); row++) {
            try {
                return containsPassword(renderer.getTableCellRendererComponent(table,
                        row < 0 ? null : table.getValueAt(row, column), false, false, row, column), 0);
            } catch (RuntimeException | LinkageError e) {
                // try the next row
            }
        }
        return false;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static boolean showsPasswords(ListCellRenderer renderer, JList<?> list) {
        if (renderer == null || renderer instanceof JPasswordField) {
            return renderer != null;
        }
        for (int i = -1; i < Math.min(5, list.getModel().getSize()); i++) {
            try {
                return containsPassword(renderer.getListCellRendererComponent((JList) list,
                        i < 0 ? null : list.getModel().getElementAt(i), i, false, false), 0);
            } catch (RuntimeException | LinkageError e) {
                // try the next item
            }
        }
        return false;
    }

    private static boolean showsPasswords(JTree tree, TreeCellRenderer renderer) {
        try {
            return renderer instanceof JPasswordField || containsPassword(renderer.getTreeCellRendererComponent(tree,
                    new javax.swing.tree.DefaultMutableTreeNode(""), false, false, true, -1, false), 0);
        } catch (RuntimeException | LinkageError e) {
            return false;
        }
    }

    private static boolean containsPassword(Component c, int depth) {
        if (c instanceof JPasswordField) {
            return true;
        }
        if (depth > 10 || !(c instanceof java.awt.Container)) {
            return false;
        }
        if (c instanceof JComboBox && ((JComboBox<?>) c).getRenderer() instanceof JPasswordField) {
            return true;
        }
        for (Component child : ((java.awt.Container) c).getComponents()) {
            if (containsPassword(child, depth + 1)) {
                return true;
            }
        }
        return false;
    }

    /**
     * The column title the user sees: the column's header value (set by many apps instead of the model's column
     * name), drawn through the header renderer; falls back to the model's column name.
     */
    static String headerText(JTable table, int column) {
        javax.swing.table.TableColumn tc = table.getColumnModel().getColumn(column);
        Object value = tc.getHeaderValue();
        TableCellRenderer renderer = tc.getHeaderRenderer();
        if (renderer == null && table.getTableHeader() != null) {
            renderer = table.getTableHeader().getDefaultRenderer();
        }
        String text = null;
        if (renderer != null) {
            try {
                text = rendered(renderer.getTableCellRendererComponent(table, value, false, false, -1, column), value);
            } catch (RuntimeException | LinkageError e) {
                text = str(value);
            }
        } else if (value != null) {
            text = str(value);
        }
        // header renderers may wrap the title in HTML for line breaks; the agent needs the words
        if (text != null && text.trim().toLowerCase(Locale.ROOT).startsWith("<html>")) {
            text = text.replaceAll("<br\\s*/?>", " ").replaceAll("<[^>]*>", "");
        }
        // multi-line headers ("Packing\nID") read as one line
        if (text != null) {
            text = text.replaceAll("\\s+", " ").trim();
        }
        return text == null || text.trim().isEmpty() ? table.getColumnName(column) : text;
    }

    /** Row as "cell | cell | cell", in view order. */
    static String rowText(JTable table, int row) {
        List<String> cells = new ArrayList<>();
        for (int col = 0; col < table.getColumnCount(); col++) {
            cells.add(cellText(table, row, col));
        }
        return joinCells(cells);
    }

    static String joinCells(List<String> cells) {
        StringBuilder sb = new StringBuilder();
        for (int col = 0; col < cells.size(); col++) {
            if (col > 0) {
                sb.append(" | ");
            }
            sb.append(cells.get(col));
        }
        return sb.toString();
    }

    static String treeText(JTree tree, int row) {
        TreePath path = tree.getPathForRow(row);
        if (path == null) {
            return "";
        }
        Object node = path.getLastPathComponent();
        boolean leaf = tree.getModel().isLeaf(node);
        boolean expanded = tree.isExpanded(row);
        boolean selected = tree.isRowSelected(row);
        return treeText(tree, node, selected, expanded, leaf, row);
    }

    /** A node as its renderer shows it, also one that has no visible row. */
    static String treeText(JTree tree, Object node) {
        return treeText(tree, node, false, false, tree.getModel().isLeaf(node), -1);
    }

    private static String treeText(JTree tree, Object node, boolean selected, boolean expanded, boolean leaf, int row) {
        if (hasPasswordEditor(tree)) {
            return MASK;
        }
        TreeCellRenderer renderer = tree.getCellRenderer();
        String text = "";
        if (renderer != null) {
            try {
                text = rendered(renderer.getTreeCellRendererComponent(tree, node, selected, expanded, leaf, row, false), null);
            } catch (RuntimeException | LinkageError e) {
                if (showsPasswords(tree, renderer)) {
                    return MASK;
                }
                // the node's own text below
            }
        }
        if (!text.isEmpty()) {
            return text;
        }
        try {
            return tree.convertValueToText(node, selected, expanded, leaf, row, false);
        } catch (RuntimeException | LinkageError e) {
            return str(node);
        }
    }

    /** toString(), or the class name when the application's toString() throws. */
    static String str(Object o) {
        try {
            return o == null ? null : o.toString();
        } catch (RuntimeException | LinkageError e) {
            return o.getClass().getName();
        }
    }
}
