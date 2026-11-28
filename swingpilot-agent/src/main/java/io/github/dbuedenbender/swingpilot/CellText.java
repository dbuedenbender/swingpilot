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

/** Texts as the user sees them: table cells, list and combo items, tree rows and headers. */
final class CellText {

    static final String MASK = "***";

    private CellText() {
    }

    /**
     * What a renderer component shows: a label's text, a check box's state, a text component's text. When the
     * renderer shows no text (e.g. only an icon), the value's own text is used instead.
     */
    static String rendered(Component renderer, Object value) {
        String text = null;
        if (renderer instanceof JPasswordField) {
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
        ListCellRenderer renderer = combo.getRenderer();
        if (renderer == null) {
            return str(value);
        }
        Component r = renderer.getListCellRendererComponent((JList) list, value, index, false, false);
        return rendered(r, value);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    static String listText(JList<?> list, int index) {
        Object value = list.getModel().getElementAt(index);
        ListCellRenderer renderer = list.getCellRenderer();
        if (renderer == null) {
            return str(value);
        }
        Component r = renderer.getListCellRendererComponent((JList) list, value, index, list.isSelectedIndex(index), false);
        return rendered(r, value);
    }

    /** Cell as rendered, in view coordinates (after sorting and column moves). */
    static String cellText(JTable table, int row, int column) {
        Object value = table.getValueAt(row, column);
        TableCellRenderer renderer = table.getCellRenderer(row, column);
        if (renderer == null) {
            return str(value);
        }
        return rendered(table.prepareRenderer(renderer, row, column), value);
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
            text = rendered(renderer.getTableCellRendererComponent(table, value, false, false, -1, column), value);
        } else if (value != null) {
            text = String.valueOf(value);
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
        StringBuilder sb = new StringBuilder();
        for (int col = 0; col < table.getColumnCount(); col++) {
            if (col > 0) {
                sb.append(" | ");
            }
            sb.append(cellText(table, row, col));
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
        TreeCellRenderer renderer = tree.getCellRenderer();
        if (renderer == null) {
            return tree.convertValueToText(node, selected, expanded, leaf, row, false);
        }
        Component r = renderer.getTreeCellRendererComponent(tree, node, selected, expanded, leaf, row, false);
        String text = rendered(r, null);
        return text.isEmpty() ? tree.convertValueToText(node, selected, expanded, leaf, row, false) : text;
    }

    static String str(Object o) {
        return o == null ? null : o.toString();
    }
}
