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
import java.awt.Container;
import java.awt.Dialog;
import java.awt.Window;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import javax.swing.AbstractButton;
import javax.swing.Icon;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.JPasswordField;
import javax.swing.JPopupMenu;
import javax.swing.JProgressBar;
import javax.swing.JRadioButtonMenuItem;
import javax.swing.JRootPane;
import javax.swing.JScrollBar;
import javax.swing.JSlider;
import javax.swing.JSpinner;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.JToggleButton;
import javax.swing.JTree;
import javax.swing.JViewport;
import javax.swing.table.JTableHeader;
import javax.swing.text.JTextComponent;
import javax.swing.tree.TreePath;

/**
 * Compact indented text description of a window and its controls for {@code /view?format=text}. Node lines
 * carry a short role, name, label, value, non-default state and uid. Layout-only containers are left out;
 * tables, tabs, combo boxes and closed menus include their data, cut to fixed limits with a hint where to read
 * the rest. Must be called on the event dispatch thread.
 */
final class TextView {

    static final int MAX_TABLE_ROWS = 5;
    static final int MAX_TABLE_COLUMNS = 8;
    static final int MAX_CELL = 40;
    static final int MAX_TEXT = 120;
    static final int MAX_ITEMS = 10;
    static final int MAX_TABS = 20;
    static final int MAX_MENU_ITEMS = 20;

    private TextView() {
    }

    /** Text outline of the window, with open modal dialogs first and marked as blocking the other windows. */
    static String format(Window window, int maxDepth, int limit) {
        StringBuilder out = new StringBuilder();
        int[] nodes = new int[]{0};
        boolean[] limitHit = new boolean[]{false};
        boolean[] depthHit = new boolean[]{false};
        List<Window> showing = WindowInfo.showingWindows();
        List<Window> modals = new ArrayList<Window>();
        for (Window w : showing) {
            if (w instanceof Dialog && ((Dialog) w).isModal()) {
                modals.add(w);
            }
        }
        boolean selectedIsModal = modals.contains(window);
        for (Window w : modals) {
            if (limitHit[0]) {
                break;
            }
            outlineInto(out, w, windowHeader(w, true, showing), maxDepth, limit, nodes, limitHit, depthHit);
        }
        if (window != null && !selectedIsModal) {
            outlineInto(out, window, windowHeader(window, false, showing), maxDepth, limit, nodes, limitHit, depthHit);
        }
        appendViewTruncation(out, maxDepth, limit, limitHit[0], depthHit[0]);
        return out.toString();
    }

    /**
     * Compact text of every showing window, modal dialogs first, each marked with its window header, focus
     * state and uid. Used to compare the screen before and after an action.
     */
    static String formatAll(int maxDepth, int limit) {
        List<Window> showing = WindowInfo.showingWindows();
        if (showing.isEmpty()) {
            return "";
        }
        StringBuilder out = new StringBuilder();
        int[] nodes = new int[]{0};
        boolean[] limitHit = new boolean[]{false};
        boolean[] depthHit = new boolean[]{false};
        List<Window> ordered = new ArrayList<Window>();
        for (Window w : showing) {
            if (w instanceof Dialog && ((Dialog) w).isModal()) {
                ordered.add(w);
            }
        }
        for (Window w : showing) {
            if (!(w instanceof Dialog && ((Dialog) w).isModal())) {
                ordered.add(w);
            }
        }
        for (Window w : ordered) {
            if (limitHit[0]) {
                break;
            }
            boolean modal = w instanceof Dialog && ((Dialog) w).isModal();
            outlineInto(out, w, windowHeader(w, modal, showing), maxDepth, limit, nodes, limitHit, depthHit);
        }
        appendViewTruncation(out, maxDepth, limit, limitHit[0], depthHit[0]);
        return out.toString();
    }

    /** Outline below {@code root}; package-private so tests can render a component tree without a window. */
    static String outline(Component root, String header, int maxDepth, int limit) {
        StringBuilder out = new StringBuilder();
        int[] nodes = new int[]{0};
        boolean[] limitHit = new boolean[]{false};
        boolean[] depthHit = new boolean[]{false};
        outlineInto(out, root, header, maxDepth, limit, nodes, limitHit, depthHit);
        appendViewTruncation(out, maxDepth, limit, limitHit[0], depthHit[0]);
        return out.toString();
    }

    private static void appendViewTruncation(StringBuilder out, int maxDepth, int limit,
            boolean limitHit, boolean depthHit) {
        if (limitHit) {
            out.append("... view limit ").append(limit).append(" reached; raise limit (max 500) or use format=json\n");
        }
        if (depthHit) {
            out.append("... maxDepth ").append(maxDepth).append(" reached; raise maxDepth\n");
        }
    }

    private static void outlineInto(StringBuilder out, Component root, String header, int maxDepth, int limit,
            int[] nodes, boolean[] limitHit, boolean[] depthHit) {
        if (header != null) {
            out.append(header).append('\n');
        }
        if (!root.isShowing()) {
            return;
        }
        renderChildren(out, root, 1, 1, maxDepth, limit, nodes, limitHit, depthHit);
    }

    private static void renderChildren(StringBuilder out, Component parent, int depth, int indent, int maxDepth,
            int limit, int[] nodes, boolean[] limitHit, boolean[] depthHit) {
        for (Component child : TreeInfo.children(parent, false)) {
            if (limitHit[0]) {
                return;
            }
            if (!child.isShowing()) {
                continue;
            }
            renderNode(out, child, depth, indent, maxDepth, limit, nodes, limitHit, depthHit);
        }
    }

    private static void renderNode(StringBuilder out, Component c, int depth, int indent, int maxDepth, int limit,
            int[] nodes, boolean[] limitHit, boolean[] depthHit) {
        if (!renderable(c)) {
            if (descendable(c)) {
                if (depth >= maxDepth) {
                    if (hasRenderableBelow(c)) {
                        depthHit[0] = true;
                    }
                } else {
                    renderChildren(out, c, depth + 1, indent, maxDepth, limit, nodes, limitHit, depthHit);
                }
            }
            return;
        }
        if (nodes[0] >= limit) {
            limitHit[0] = true;
            return;
        }
        if (depth > maxDepth) {
            depthHit[0] = true;
            return;
        }
        nodes[0]++;
        appendNode(out, c, indent);
        if (descendable(c)) {
            if (depth >= maxDepth) {
                if (hasRenderableBelow(c)) {
                    depthHit[0] = true;
                }
            } else {
                renderChildren(out, c, depth + 1, indent + 1, maxDepth, limit, nodes, limitHit, depthHit);
            }
        }
    }

    /** True when the subtree below {@code c} has another component that the outline would show. */
    private static boolean hasRenderableBelow(Component c) {
        for (Component child : TreeInfo.children(c, false)) {
            if (!child.isShowing()) {
                continue;
            }
            if (renderable(child)) {
                return true;
            }
            if (descendable(child) && hasRenderableBelow(child)) {
                return true;
            }
        }
        return false;
    }

    private static boolean renderable(Component c) {
        if (c instanceof Window || c instanceof JRootPane || c instanceof JViewport) {
            return false;
        }
        if (c.getName() != null && !TreeInfo.rootPanePartName(c.getName())) {
            return true;
        }
        if (TreeInfo.borderTitle(c) != null) {
            return true;
        }
        if (c instanceof JMenu || c instanceof JPopupMenu) {
            return true;
        }
        if (c instanceof JLabel) {
            String text = ((JLabel) c).getText();
            if (text != null && !text.trim().isEmpty()) {
                return true;
            }
            Icon icon = ((JLabel) c).getIcon();
            return icon != null;
        }
        return c instanceof AbstractButton || c instanceof JTextComponent || c instanceof JComboBox
                || c instanceof JList || c instanceof JTable || c instanceof JTree || c instanceof JTabbedPane
                || c instanceof JSlider || c instanceof JSpinner || c instanceof JProgressBar;
    }

    private static boolean descendable(Component c) {
        if (!(c instanceof Container)) {
            return false;
        }
        if (c instanceof JComboBox || c instanceof JSpinner || c instanceof JTable || c instanceof JList
                || c instanceof JTree || c instanceof JTextComponent || c instanceof AbstractButton
                || c instanceof JSlider || c instanceof JScrollBar || c instanceof JProgressBar
                || c instanceof JTableHeader || c instanceof JMenu || c instanceof JPopupMenu
                || c instanceof JLabel) {
            return false;
        }
        return true;
    }

    private static void appendNode(StringBuilder out, Component c, int indent) {
        String uid = ComponentRegistry.uid(c);
        StringBuilder line = new StringBuilder();
        appendIndent(line, indent);
        line.append(role(c));
        String name = c.getName();
        if (name == null && c instanceof JMenu) {
            name = Selectors.textOf(c);
        }
        appendName(line, name);
        FieldInfo.Info field = FieldInfo.find(c);
        if (field != null && field.found()) {
            line.append(" field=").append(field.selectorValue());
        } else if (field != null && field.error != null) {
            line.append(" fieldError=").append(quote(truncate(field.error, MAX_TEXT)));
        }
        String title = TreeInfo.borderTitle(c);
        if (title != null) {
            line.append(" title=").append(quote(truncate(title, MAX_TEXT)));
        }
        if (!(c instanceof JLabel) && !(c instanceof JMenu)) {
            String label = labelOf(c);
            if (label != null) {
                line.append(" label=").append(quote(truncate(label, MAX_TEXT)));
            }
        }
        boolean valueCut = false;
        if (c instanceof JMenu) {
            // the menu caption is its name on the line
        } else if (c instanceof AbstractButton || c instanceof JLabel) {
            String text = Selectors.textOf(c);
            if (text != null && !text.isEmpty()) {
                String cut = truncate(text, MAX_TEXT);
                valueCut = cut.length() < text.length();
                line.append(" text=").append(quote(cut));
                if (valueCut) {
                    line.append("...");
                }
            }
        } else if (c instanceof JTextComponent) {
            String text = c instanceof JPasswordField ? CellText.MASK : ((JTextComponent) c).getText();
            if (text != null) {
                String cut = truncate(text, MAX_TEXT);
                valueCut = cut.length() < text.length();
                line.append(" value=").append(quote(cut));
                if (valueCut) {
                    line.append("...");
                }
            }
        } else {
            Object value = NodeInfo.value(c);
            if (value != null) {
                line.append(" value=").append(valueToken(value));
            }
        }
        appendIcon(line, c);
        if (c instanceof JComponent) {
            String tooltip = ((JComponent) c).getToolTipText();
            if (tooltip != null && !tooltip.trim().isEmpty()) {
                line.append(" tooltip=").append(quote(truncate(tooltip.trim(), MAX_TEXT)));
            }
        }
        appendStates(line, c);
        appendDetails(out, line, c, uid, valueCut, indent);
    }

    private static void appendUid(StringBuilder line, String uid, boolean valueCut) {
        line.append(" uid=").append(uid);
        if (valueCut) {
            line.append(" ... (cut; swing_get_node selector=uid=").append(uid).append(')');
        }
    }

    private static void appendDetails(StringBuilder out, StringBuilder line, Component c, String uid,
            boolean valueCut, int indent) {
        if (c instanceof JMenu) {
            JMenu menu = (JMenu) c;
            List<String> items = NodeInfo.menuItems(menu);
            line.append(menu.isPopupMenuVisible() ? " open" : " closed");
            line.append(' ').append(items.size()).append(" items");
            appendUid(line, uid, valueCut);
            if (!items.isEmpty()) {
                line.append(": ");
                appendLimitedItems(line, items, MAX_MENU_ITEMS, uid);
            }
            finishLine(out, line);
            return;
        }
        if (c instanceof JTable) {
            JTable table = (JTable) c;
            int rows = table.getRowCount();
            int cols = table.getColumnCount();
            line.append(' ').append(rows).append('x').append(cols);
            appendIndices(line, table.getSelectedRows());
            appendUid(line, uid, valueCut);
            finishLine(out, line);
            appendTable(out, table, uid, indent + 1);
            return;
        }
        if (c instanceof JTabbedPane) {
            JTabbedPane tabs = (JTabbedPane) c;
            int selected = tabs.getSelectedIndex();
            if (selected >= 0 && selected < tabs.getTabCount()) {
                line.append(" selected=").append(quote(tabs.getTitleAt(selected)));
            }
            appendUid(line, uid, valueCut);
            line.append(" tabs [").append(tabs.getTabCount()).append("]: ");
            int shown = Math.min(tabs.getTabCount(), MAX_TABS);
            for (int i = 0; i < shown; i++) {
                if (i > 0) {
                    line.append(" | ");
                }
                line.append(quote(truncate(tabs.getTitleAt(i), MAX_CELL)));
                if (!tabs.isEnabledAt(i)) {
                    line.append("(disabled)");
                }
            }
            if (tabs.getTabCount() > shown) {
                line.append(" ... (+").append(tabs.getTabCount() - shown)
                        .append(" more; swing_get_node selector=uid=").append(uid).append(')');
            }
            finishLine(out, line);
            return;
        }
        if (c instanceof JComboBox) {
            JComboBox<?> combo = (JComboBox<?>) c;
            int total = combo.getItemCount();
            appendUid(line, uid, valueCut);
            line.append(" items [").append(total).append("]: ");
            int shown = Math.min(total, MAX_ITEMS);
            for (int i = 0; i < shown; i++) {
                if (i > 0) {
                    line.append(" | ");
                }
                String item = CellText.comboText(combo, combo.getItemAt(i), i);
                line.append(quote(truncate(item, MAX_CELL)));
            }
            if (total > shown) {
                line.append(" ... (+").append(total - shown)
                        .append(" more; swing_get_node selector=uid=").append(uid).append(')');
            }
            finishLine(out, line);
            return;
        }
        if (c instanceof JList) {
            JList<?> list = (JList<?>) c;
            int total = list.getModel().getSize();
            line.append(' ').append(total).append(" rows");
            appendIndices(line, list.getSelectedIndices());
            appendUid(line, uid, valueCut);
            line.append(" items [").append(total).append("]: ");
            int shown = Math.min(total, MAX_ITEMS);
            boolean cut = false;
            for (int i = 0; i < shown; i++) {
                if (i > 0) {
                    line.append(" | ");
                }
                String item = CellText.listText(list, i);
                String shortened = truncate(item, MAX_CELL);
                cut |= shortened.length() < item.length();
                line.append(quote(shortened));
                if (shortened.length() < item.length()) {
                    line.append("...");
                }
            }
            if (cut) {
                line.append(" (cells cut at ").append(MAX_CELL).append(" chars)");
            }
            if (total > shown) {
                line.append(" ... (+").append(total - shown)
                        .append(" more; swing_get_node selector=uid=").append(uid).append(')');
            }
            finishLine(out, line);
            return;
        }
        if (c instanceof JTree) {
            JTree tree = (JTree) c;
            int total = tree.getRowCount();
            line.append(' ').append(total).append(" rows");
            int[] selection = tree.getSelectionRows();
            int[] sorted = selection == null ? new int[0] : selection.clone();
            Arrays.sort(sorted);
            appendIndices(line, sorted);
            appendUid(line, uid, valueCut);
            finishLine(out, line);
            int[] rows = new int[Math.min(total, MAX_ITEMS)];
            boolean cut = false;
            for (int i = 0; i < rows.length; i++) {
                TreePath path = tree.getPathForRow(i);
                StringBuilder row = new StringBuilder();
                int base = tree.isRootVisible() ? 1 : 2;
                for (int d = 0; path != null && d < path.getPathCount() - base && d < 8; d++) {
                    row.append("  ");
                }
                row.append(CellText.treeText(tree, i));
                if (tree.isExpanded(i) && path != null && !tree.getModel().isLeaf(path.getLastPathComponent())) {
                    row.append(" [expanded]");
                }
                String shortened = truncate(row.toString(), MAX_TEXT);
                cut |= shortened.length() < row.length();
                appendIndent(out, indent + 1);
                out.append(shortened);
                if (shortened.length() < row.length()) {
                    out.append("...");
                }
                out.append('\n');
            }
            if (rows.length < total || cut) {
                appendIndent(out, indent + 1);
                out.append("... ");
                if (rows.length < total) {
                    out.append(total - rows.length).append(" more rows");
                    if (cut) {
                        out.append(", ");
                    }
                }
                if (cut) {
                    out.append("text cut at ").append(MAX_TEXT).append(" chars");
                }
                out.append("; read more: swing_get_node selector=uid=").append(uid).append('\n');
            }
            return;
        }
        appendUid(line, uid, valueCut);
        finishLine(out, line);
    }

    private static void appendTable(StringBuilder out, JTable table, String uid, int indent) {
        int rows = table.getRowCount();
        int cols = table.getColumnCount();
        int shownCols = Math.min(cols, MAX_TABLE_COLUMNS);
        int shownRows = Math.min(rows, MAX_TABLE_ROWS);
        boolean cutCell = false;
        StringBuilder colsLine = new StringBuilder();
        appendIndent(colsLine, indent);
        colsLine.append("cols [").append(cols).append("]: ");
        for (int col = 0; col < shownCols; col++) {
            if (col > 0) {
                colsLine.append(" | ");
            }
            String header = CellText.headerText(table, col);
            String cut = truncate(header, MAX_CELL);
            cutCell |= cut.length() < header.length();
            colsLine.append(cut);
            if (cut.length() < header.length()) {
                colsLine.append("...");
            }
        }
        out.append(colsLine).append('\n');
        for (int row = 0; row < shownRows; row++) {
            StringBuilder rowLine = new StringBuilder();
            appendIndent(rowLine, indent);
            rowLine.append("row ").append(row).append(": ");
            for (int col = 0; col < shownCols; col++) {
                if (col > 0) {
                    rowLine.append(" | ");
                }
                String cell = CellText.cellText(table, row, col);
                String cut = truncate(cell, MAX_CELL);
                cutCell |= cut.length() < cell.length();
                rowLine.append(cut);
                if (cut.length() < cell.length()) {
                    rowLine.append("...");
                }
            }
            out.append(rowLine).append('\n');
        }
        if (rows > shownRows || cols > shownCols || cutCell) {
            appendIndent(out, indent);
            out.append("... ");
            boolean first = true;
            if (rows > shownRows) {
                out.append("showing ").append(shownRows).append(" of ").append(rows).append(" rows");
                first = false;
            }
            if (cols > shownCols) {
                if (!first) {
                    out.append(", ");
                }
                out.append("showing ").append(shownCols).append(" of ").append(cols).append(" columns");
                first = false;
            }
            if (cutCell) {
                if (!first) {
                    out.append(", ");
                }
                out.append("cells cut at ").append(MAX_CELL).append(" chars");
            }
            out.append("; read more: swing_get_node selector=uid=").append(uid);
            if (rows > shownRows) {
                out.append(" or swing_table action=rows selector=uid=").append(uid);
            }
            out.append('\n');
        }
    }

    private static void appendLimitedItems(StringBuilder line, List<?> items, int max, String uid) {
        int shown = Math.min(items.size(), max);
        for (int i = 0; i < shown; i++) {
            if (i > 0) {
                line.append(" | ");
            }
            String item = String.valueOf(items.get(i));
            String cut = truncate(item, MAX_CELL);
            line.append(quote(cut));
            if (cut.length() < item.length()) {
                line.append("...");
            }
        }
        if (items.size() > shown) {
            line.append(" ... (+").append(items.size() - shown)
                    .append(" more; swing_get_node selector=uid=").append(uid).append(')');
        }
    }

    private static void appendStates(StringBuilder line, Component c) {
        if (!c.isEnabled()) {
            line.append(" disabled");
        }
        if (c.isFocusOwner()) {
            line.append(" focused");
        }
        if (c instanceof JToggleButton || c instanceof JCheckBoxMenuItem || c instanceof JRadioButtonMenuItem) {
            line.append(((AbstractButton) c).isSelected() ? " checked" : " unchecked");
        }
        if (c instanceof JPasswordField) {
            line.append(" redacted");
        }
        if (c instanceof JTextComponent && !((JTextComponent) c).isEditable()) {
            line.append(" readonly");
        }
        if (c instanceof JComboBox) {
            if (((JComboBox<?>) c).isEditable()) {
                line.append(" editable");
            }
            if (((JComboBox<?>) c).isPopupVisible()) {
                line.append(" open");
            }
        }
        if (c instanceof JTable && ((JTable) c).isEditing()) {
            line.append(" editing");
        }
        if (c instanceof AbstractButton && !(c instanceof JMenuItem) && isDefaultButton(c)) {
            line.append(" default");
        }
    }

    private static boolean isDefaultButton(Component c) {
        Window w = c instanceof Window ? (Window) c : javax.swing.SwingUtilities.getWindowAncestor(c);
        if (w == null || !(w instanceof javax.swing.RootPaneContainer)) {
            return false;
        }
        JRootPane root = ((javax.swing.RootPaneContainer) w).getRootPane();
        return root != null && root.getDefaultButton() == c;
    }

    private static void appendName(StringBuilder line, String name) {
        if (name == null || name.isEmpty()) {
            return;
        }
        line.append(' ');
        if (safeToken(name)) {
            line.append(name);
        } else {
            line.append("name=").append(quote(name));
        }
    }

    private static void appendIcon(StringBuilder line, Component c) {
        Icon icon = c instanceof AbstractButton ? ((AbstractButton) c).getIcon()
                : c instanceof JLabel ? ((JLabel) c).getIcon() : null;
        if (icon == null) {
            return;
        }
        String description = icon instanceof ImageIcon ? ((ImageIcon) icon).getDescription() : null;
        if (description != null && !description.trim().isEmpty()) {
            line.append(" icon=").append(quote(truncate(description.trim(), MAX_TEXT)));
        } else if (!hasText(c)) {
            line.append(" icon");
        }
    }

    private static boolean hasText(Component c) {
        String text = Selectors.textOf(c);
        return text != null && !text.isEmpty();
    }

    private static void appendIndices(StringBuilder line, int[] indices) {
        if (indices == null || indices.length == 0) {
            return;
        }
        line.append(" selected=");
        for (int i = 0; i < indices.length && i < MAX_ITEMS; i++) {
            if (i > 0) {
                line.append(',');
            }
            line.append(indices[i]);
        }
        if (indices.length > MAX_ITEMS) {
            line.append(",...");
        }
    }

    private static String labelOf(Component c) {
        String label = NodeInfo.labeledBy(c);
        if (label != null) {
            return label;
        }
        JLabel inferred = InferredLabel.of(c);
        return inferred == null ? null : inferred.getText();
    }

    private static String role(Component c) {
        if (c instanceof JPasswordField) {
            return "password";
        }
        if (c instanceof JTextArea) {
            return "textarea";
        }
        if (c instanceof JTextComponent) {
            return "text";
        }
        if (c instanceof javax.swing.JCheckBox) {
            return "check";
        }
        if (c instanceof javax.swing.JRadioButton) {
            return "radio";
        }
        if (c instanceof JToggleButton) {
            return "toggle";
        }
        if (c instanceof JButton) {
            return "button";
        }
        if (c instanceof JMenu) {
            return "menu";
        }
        if (c instanceof JMenuItem) {
            return "item";
        }
        if (c instanceof JLabel) {
            return "label";
        }
        if (c instanceof JComboBox) {
            return "combo";
        }
        if (c instanceof JTable) {
            return "table";
        }
        if (c instanceof JTree) {
            return "tree";
        }
        if (c instanceof JList) {
            return "list";
        }
        if (c instanceof JTabbedPane) {
            return "tabs";
        }
        if (c instanceof JSlider) {
            return "slider";
        }
        if (c instanceof JSpinner) {
            return "spinner";
        }
        if (c instanceof JProgressBar) {
            return "progress";
        }
        if (c instanceof JMenu) {
            return "menu";
        }
        if (c instanceof JMenuBar) {
            return "menubar";
        }
        if (c instanceof JPopupMenu) {
            return "menu";
        }
        if (c instanceof Dialog) {
            return "dialog";
        }
        if (c instanceof Window) {
            return "window";
        }
        if (c instanceof Container) {
            return "panel";
        }
        return "component";
    }

    private static String windowHeader(Window w, boolean modal, List<Window> showing) {
        StringBuilder sb = new StringBuilder();
        if (modal) {
            sb.append("modal dialog");
        } else if (w instanceof Dialog) {
            sb.append("dialog");
        } else {
            sb.append("window");
        }
        String title = WindowInfo.title(w);
        String name = w.getName();
        if (!Config.isBlank(title)) {
            sb.append(' ').append(quote(truncate(title, MAX_TEXT)));
        } else if (!Config.isBlank(name)) {
            sb.append(' ').append(quote(name));
        }
        sb.append(' ').append(Selectors.typeName(w));
        if (!Config.isBlank(name) && !name.equals(title)) {
            appendName(sb, name);
        }
        int index = showing.indexOf(w);
        if (index >= 0) {
            sb.append(" window=").append(index);
        }
        sb.append(" uid=").append(ComponentRegistry.uid(w));
        if (w.isFocused()) {
            sb.append(" focused");
        }
        if (modal) {
            sb.append(" (blocks the other windows until closed)");
        }
        return sb.toString();
    }

    private static void finishLine(StringBuilder out, StringBuilder line) {
        out.append(line).append('\n');
    }

    private static void appendIndent(StringBuilder sb, int indent) {
        for (int i = 0; i < indent; i++) {
            sb.append("  ");
        }
    }

    private static String valueToken(Object value) {
        if (value instanceof Number || value instanceof Boolean) {
            return String.valueOf(value);
        }
        String s = String.valueOf(value);
        String cut = truncate(s, MAX_TEXT);
        return quote(cut) + (cut.length() < s.length() ? "..." : "");
    }

    private static boolean safeToken(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (!(Character.isLetterOrDigit(c) || c == '_' || c == '-' || c == '.' || c == '$' || c == ':')) {
                return false;
            }
        }
        return !s.isEmpty();
    }

    private static String truncate(String s, int max) {
        if (s == null) {
            return "";
        }
        return s.length() <= max ? s : s.substring(0, max);
    }

    private static String quote(String s) {
        if (s == null) {
            return "\"\"";
        }
        StringBuilder sb = new StringBuilder(s.length() + 2);
        sb.append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"':
                    sb.append("\\\"");
                    break;
                case '\\':
                    sb.append("\\\\");
                    break;
                case '\n':
                    sb.append("\\n");
                    break;
                case '\r':
                    sb.append("\\r");
                    break;
                case '\t':
                    sb.append("\\t");
                    break;
                default:
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", Integer.valueOf(c)));
                    } else {
                        sb.append(c);
                    }
            }
        }
        sb.append('"');
        return sb.toString();
    }
}
