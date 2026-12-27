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
import java.awt.Point;
import java.awt.Window;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.accessibility.AccessibleContext;
import javax.swing.AbstractButton;
import javax.swing.Icon;
import javax.swing.ImageIcon;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JColorChooser;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JFormattedTextField;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.JPasswordField;
import javax.swing.JProgressBar;
import javax.swing.JRadioButtonMenuItem;
import javax.swing.JScrollBar;
import javax.swing.JSlider;
import javax.swing.JSpinner;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JToggleButton;
import javax.swing.JTree;
import javax.swing.KeyStroke;
import javax.swing.ListModel;
import javax.swing.RowSorter;
import javax.swing.text.JTextComponent;
import javax.swing.tree.TreePath;

/**
 * JSON view of one component for {@code /node}. Must be called on the EDT. Texts of tables, lists, combo boxes
 * and trees come from their cell renderers, so they show what the user sees. The content of a
 * {@link JPasswordField} is never returned; such fields are marked {@code redacted}.
 */
final class NodeInfo {

    static final int MAX_ITEMS = 100;

    private NodeInfo() {
    }

    static Map<String, Object> info(Component c) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("type", Selectors.typeName(c));
        m.put("class", c.getClass().getName());
        m.put("ref", Selectors.path(c));
        m.put("uid", ComponentRegistry.uid(c));
        if (c.getName() != null) {
            m.put("name", c.getName());
        }
        String label = labeledBy(c);
        if (label != null) {
            m.put("label", label);
        }
        if (TreeInfo.borderTitle(c) != null) {
            m.put("title", TreeInfo.borderTitle(c));
        }
        putText(c, m);
        putIcon(c, m);
        Object value = value(c);
        if (value != null) {
            m.put("value", value);
        }
        if (c instanceof JTextComponent) {
            m.put("editable", ((JTextComponent) c).isEditable());
        }
        if (c instanceof AbstractButton) {
            buttonInfo((AbstractButton) c, m);
        }
        if (c instanceof JLabel && ((JLabel) c).getLabelFor() != null) {
            m.put("labelFor", Selectors.path(((JLabel) c).getLabelFor()));
        }
        if (c instanceof JComboBox) {
            comboInfo((JComboBox<?>) c, m);
        }
        if (c instanceof JList) {
            listInfo((JList<?>) c, m);
        }
        if (c instanceof JTable) {
            tableInfo((JTable) c, m);
        }
        if (c instanceof JTree) {
            treeInfo((JTree) c, m);
        }
        if (c instanceof JTabbedPane) {
            tabsInfo((JTabbedPane) c, m);
        }
        if (c instanceof JMenuBar) {
            List<Map<String, Object>> menus = new ArrayList<>();
            JMenuBar bar = (JMenuBar) c;
            for (int i = 0; i < bar.getMenuCount(); i++) {
                JMenu menu = bar.getMenu(i);
                if (menu != null) {
                    Map<String, Object> mm = new LinkedHashMap<>();
                    mm.put("text", menu.getText());
                    mm.put("items", menuItems(menu));
                    menus.add(mm);
                }
            }
            m.put("menus", menus);
        }
        if (c instanceof JMenu) {
            m.put("items", menuItems((JMenu) c));
        }
        if (c instanceof JSlider) {
            m.put("min", ((JSlider) c).getMinimum());
            m.put("max", ((JSlider) c).getMaximum());
        }
        if (c instanceof JScrollBar) {
            m.put("min", ((JScrollBar) c).getMinimum());
            m.put("max", ((JScrollBar) c).getMaximum());
        }
        if (c instanceof JProgressBar) {
            JProgressBar p = (JProgressBar) c;
            m.put("min", p.getMinimum());
            m.put("max", p.getMaximum());
            m.put("progress", p.isIndeterminate() ? -1.0 : p.getPercentComplete());
            m.put("indeterminate", p.isIndeterminate());
        }
        if (c instanceof JComponent && ((JComponent) c).getToolTipText() != null) {
            m.put("tooltip", ((JComponent) c).getToolTipText());
        }
        AccessibleContext ac = c.getAccessibleContext();
        if (ac != null) {
            if (ac.getAccessibleName() != null && !ac.getAccessibleName().isEmpty() && !CellText.isSecretField(c)) {
                m.put("accessibleName", ac.getAccessibleName());
            }
            if (ac.getAccessibleDescription() != null && !ac.getAccessibleDescription().isEmpty()) {
                m.put("accessibleDescription", ac.getAccessibleDescription());
            }
            if (Selectors.role(ac) != null) {
                m.put("accessibleRole", Selectors.role(ac));
            }
        }
        // "visible" means really on screen (the whole parent chain shows); visibleFlag is the component's own flag
        m.put("visible", c.isShowing());
        m.put("visibleFlag", c.isVisible());
        m.put("disabled", !c.isEnabled());
        m.put("focused", c.isFocusOwner());
        Window window = c instanceof Window ? (Window) c : javax.swing.SwingUtilities.getWindowAncestor(c);
        if (window != null && WindowInfo.title(window) != null) {
            m.put("windowTitle", WindowInfo.title(window));
        }
        if (c.isShowing()) {
            Point p = c.getLocationOnScreen();
            Map<String, Object> b = new LinkedHashMap<>();
            b.put("screenX", p.x);
            b.put("screenY", p.y);
            b.put("width", c.getWidth());
            b.put("height", c.getHeight());
            m.put("bounds", b);
        }
        return m;
    }

    /** Text of buttons, labels and text components; a password field gets {@code ***} and {@code redacted}. */
    static void putText(Component c, Map<String, Object> m) {
        if (CellText.isSecretField(c)) {
            if (c instanceof JLabel || c instanceof JTextComponent) {
                m.put("text", CellText.MASK);
            }
            m.put("redacted", true);
        } else if (c instanceof AbstractButton || c instanceof JLabel || c instanceof JTextComponent) {
            m.put("text", Selectors.textOf(c));
        }
    }

    /** Icon metadata for icon-only buttons and labels, whose meaning would otherwise only be visible in a screenshot. */
    static void putIcon(Component c, Map<String, Object> m) {
        Icon icon = c instanceof AbstractButton ? ((AbstractButton) c).getIcon()
                : c instanceof JLabel ? ((JLabel) c).getIcon() : null;
        if (icon == null) {
            return;
        }
        Map<String, Object> info = new LinkedHashMap<>();
        info.put("class", icon.getClass().getName());
        if (icon instanceof ImageIcon) {
            String description = ((ImageIcon) icon).getDescription();
            if (description != null && !description.trim().isEmpty()) {
                info.put("description", description.trim());
            }
        }
        m.put("icon", info);
    }

    /**
     * The accessible name when it says more than the other texts of the component. Swing falls back to the text,
     * the label, the border title or the selected tab, which would only repeat them. Null for password fields and
     * the editors of password cells.
     */
    static String ownAccessibleName(Component c) {
        AccessibleContext ac = CellText.isSecretField(c) ? null : c.getAccessibleContext();
        String name = ac == null || ac.getAccessibleName() == null ? "" : ac.getAccessibleName().trim();
        if (name.isEmpty()) {
            return null;
        }
        String tab = c instanceof JTabbedPane && ((JTabbedPane) c).getSelectedIndex() >= 0
                ? ((JTabbedPane) c).getTitleAt(((JTabbedPane) c).getSelectedIndex()) : null;
        for (String other : new String[]{Selectors.textOf(c), labeledBy(c), TreeInfo.borderTitle(c), Selectors.tooltipOf(c), tab}) {
            if (other != null && other.trim().equals(name)) {
                return null;
            }
        }
        return name;
    }

    /** Text of the JLabel whose labelFor is this component (JLabel.setLabelFor sets "labeledBy"). */
    static String labeledBy(Component c) {
        if (c instanceof JComponent) {
            Object label = ((JComponent) c).getClientProperty("labeledBy");
            if (label instanceof JLabel) {
                return ((JLabel) label).getText();
            }
        }
        return null;
    }

    /** Current value of value-holding components, as text where the user sees text. */
    static Object value(Component c) {
        if (CellText.isSecretField(c)) {
            return null;
        }
        if (c instanceof JComboBox) {
            JComboBox<?> combo = (JComboBox<?>) c;
            Object selected = combo.getSelectedItem();
            return selected == null ? null : CellText.comboText(combo, selected, combo.getSelectedIndex());
        }
        if (c instanceof JSpinner) {
            return CellText.str(((JSpinner) c).getValue());
        }
        if (c instanceof JSlider) {
            return ((JSlider) c).getValue();
        }
        if (c instanceof JScrollBar) {
            return ((JScrollBar) c).getValue();
        }
        if (c instanceof JProgressBar) {
            return ((JProgressBar) c).getValue();
        }
        if (c instanceof JColorChooser) {
            return String.format("#%06x", ((JColorChooser) c).getColor().getRGB() & 0xFFFFFF);
        }
        if (c instanceof JFormattedTextField) {
            return CellText.str(((JFormattedTextField) c).getValue());
        }
        return null;
    }

    private static void buttonInfo(AbstractButton b, Map<String, Object> m) {
        if (b instanceof JToggleButton || b instanceof JCheckBoxMenuItem || b instanceof JRadioButtonMenuItem) {
            m.put("selected", b.isSelected());
        }
        if (b.getMnemonic() != 0) {
            m.put("mnemonic", java.awt.event.KeyEvent.getKeyText(b.getMnemonic()));
        }
        if (b instanceof JMenuItem && !(b instanceof JMenu)) {
            KeyStroke accelerator = ((JMenuItem) b).getAccelerator();
            if (accelerator != null) {
                m.put("accelerator", accelerator.toString());
            }
        }
    }

    private static List<String> menuItems(JMenu menu) {
        List<String> items = new ArrayList<>();
        for (Component item : menu.getMenuComponents()) {
            if (item instanceof JMenu) {
                items.add(((JMenu) item).getText() + " >");
            } else if (item instanceof JMenuItem) {
                items.add(((JMenuItem) item).getText());
            } else if (item instanceof javax.swing.JSeparator) {
                items.add("---");
            }
        }
        return items;
    }

    private static void comboInfo(JComboBox<?> combo, Map<String, Object> m) {
        List<String> items = new ArrayList<>();
        JList<Object> list = new JList<>();
        boolean secret = CellText.isSecretField(combo);
        for (int i = 0; i < combo.getItemCount() && i < MAX_ITEMS; i++) {
            items.add(secret ? CellText.MASK : CellText.comboText(combo, combo.getItemAt(i), i, list));
        }
        if (secret || CellText.isSecret(combo)) {
            m.put("redacted", true);
        }
        more(items, combo.getItemCount());
        m.put("items", items);
        m.put("selectedIndex", combo.getSelectedIndex());
        m.put("editable", combo.isEditable());
        m.put("showing", combo.isPopupVisible());
    }

    private static void listInfo(JList<?> list, Map<String, Object> m) {
        ListModel<?> model = list.getModel();
        List<String> items = new ArrayList<>();
        for (int i = 0; i < model.getSize() && i < MAX_ITEMS; i++) {
            items.add(CellText.listText(list, i));
        }
        more(items, model.getSize());
        if (CellText.isSecret(list)) {
            m.put("redacted", true);
        }
        m.put("items", items);
        m.put("rowCount", model.getSize());
        m.put("selectedIndex", list.getSelectedIndex());
        m.put("selectedIndices", ints(list.getSelectedIndices()));
        List<String> selected = new ArrayList<>();
        for (int i : list.getSelectedIndices()) {
            if (selected.size() < MAX_ITEMS && i < model.getSize()) {
                selected.add(CellText.listText(list, i));
            }
        }
        m.put("selectedItems", selected);
    }

    private static void tableInfo(JTable table, Map<String, Object> m) {
        List<Map<String, Object>> columns = new ArrayList<>();
        for (int col = 0; col < table.getColumnCount(); col++) {
            Map<String, Object> cm = new LinkedHashMap<>();
            cm.put("text", CellText.headerText(table, col));
            if (!table.getColumnName(col).equals(CellText.headerText(table, col))) {
                cm.put("modelName", table.getColumnName(col));
            }
            cm.put("width", table.getColumnModel().getColumn(col).getWidth());
            if (CellText.isSecretColumn(table, col)) {
                cm.put("redacted", true);
            }
            columns.add(cm);
        }
        m.put("columns", columns);
        List<Map<String, Object>> sortOrder = new ArrayList<>();
        RowSorter<?> sorter = table.getRowSorter();
        if (sorter != null) {
            for (RowSorter.SortKey key : sorter.getSortKeys()) {
                int viewColumn = table.convertColumnIndexToView(key.getColumn());
                Map<String, Object> sm = new LinkedHashMap<>();
                sm.put("column", viewColumn >= 0 ? table.getColumnName(viewColumn) : String.valueOf(key.getColumn()));
                sm.put("order", key.getSortOrder().name());
                sortOrder.add(sm);
            }
        }
        m.put("sortOrder", sortOrder);
        int rows = table.getRowCount();
        m.put("rowCount", rows);
        List<String> items = new ArrayList<>();
        for (int row = 0; row < rows && row < MAX_ITEMS; row++) {
            items.add(CellText.rowText(table, row));
        }
        more(items, rows);
        m.put("items", items);
        int selected = table.getSelectedRow();
        m.put("selectedIndex", selected);
        m.put("selectedIndices", ints(table.getSelectedRows()));
        if (selected >= 0 && selected < rows) {
            m.put("selectedRow", CellText.rowText(table, selected));
        }
        m.put("editing", table.isEditing());
    }

    private static void treeInfo(JTree tree, Map<String, Object> m) {
        List<String> rows = new ArrayList<>();
        int count = tree.getRowCount();
        int base = tree.isRootVisible() ? 1 : 2;
        for (int row = 0; row < count && row < MAX_ITEMS; row++) {
            TreePath path = tree.getPathForRow(row);
            StringBuilder sb = new StringBuilder();
            for (int d = 0; path != null && d < path.getPathCount() - base && d < 8; d++) {
                sb.append("  ");
            }
            sb.append(CellText.treeText(tree, row));
            if (tree.isExpanded(row) && path != null && !tree.getModel().isLeaf(path.getLastPathComponent())) {
                sb.append(" [expanded]");
            }
            rows.add(sb.toString());
        }
        more(rows, count);
        Object root = tree.getModel() == null ? null : tree.getModel().getRoot();
        if (root != null && CellText.isSecret(tree, root)) {
            m.put("redacted", true);
        }
        m.put("items", rows);
        m.put("rowCount", count);
        int[] selection = tree.getSelectionRows();
        int[] sorted = selection == null ? new int[0] : selection.clone();
        Arrays.sort(sorted);
        m.put("selectedIndex", sorted.length == 0 ? -1 : sorted[0]);
        m.put("selectedIndices", ints(sorted));
        int lead = tree.getLeadSelectionRow();
        if (lead >= 0) {
            m.put("selectedItem", CellText.treeText(tree, lead));
        }
    }

    private static void tabsInfo(JTabbedPane tabs, Map<String, Object> m) {
        List<Map<String, Object>> list = new ArrayList<>();
        for (int i = 0; i < tabs.getTabCount(); i++) {
            Map<String, Object> tm = new LinkedHashMap<>();
            tm.put("text", tabs.getTitleAt(i));
            tm.put("selected", tabs.getSelectedIndex() == i);
            tm.put("enabled", tabs.isEnabledAt(i));
            if (tabs.getToolTipTextAt(i) != null) {
                tm.put("tooltip", tabs.getToolTipTextAt(i));
            }
            list.add(tm);
        }
        m.put("tabs", list);
        m.put("selectedIndex", tabs.getSelectedIndex());
    }

    private static void more(List<String> items, int total) {
        if (total > MAX_ITEMS) {
            items.add("... (" + (total - MAX_ITEMS) + " more)");
        }
    }

    private static List<Integer> ints(int[] values) {
        List<Integer> list = new ArrayList<>();
        for (int v : values) {
            list.add(v);
        }
        return list;
    }
}
