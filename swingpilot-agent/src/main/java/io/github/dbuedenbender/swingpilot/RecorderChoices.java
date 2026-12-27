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

import io.github.dbuedenbender.swingpilot.RecorderLog.Step;
import io.github.dbuedenbender.swingpilot.RecorderSelector.Target;

import java.awt.Component;
import java.awt.Point;
import java.awt.Rectangle;
import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Date;
import java.util.Locale;
import javax.swing.JComboBox;
import javax.swing.JList;
import javax.swing.JSlider;
import javax.swing.JSpinner;
import javax.swing.JTabbedPane;
import javax.swing.JTree;
import javax.swing.SpinnerDateModel;
import javax.swing.tree.TreeModel;
import javax.swing.tree.TreePath;

/** State before and after a gesture for combo boxes, lists, tabs, sliders, spinners and trees. */
final class RecorderChoices {

    private static final int MAX_ITEMS = 500;
    private static final int MAX_VALUE = 1000;
    private static final int MAX_SELECTED = 1000;
    private static final int MAX_TREE_ROWS = 2000;
    static final String DATE = "yyyy-MM-dd'T'HH:mm:ss";

    private RecorderChoices() {
    }

    static boolean supports(Component c) {
        return c instanceof JComboBox || c instanceof JList || c instanceof JTabbedPane || c instanceof JSlider
                || c instanceof JSpinner;
    }

    /** What a person can change with the component, comparable with equals. */
    static Object state(Component c) {
        if (c instanceof JComboBox) {
            return ((JComboBox<?>) c).getSelectedIndex();
        }
        if (c instanceof JList) {
            int[] rows = ((JList<?>) c).getSelectedIndices();
            return rows.length <= MAX_SELECTED ? Arrays.toString(rows) : rows.length + ":" + Arrays.hashCode(rows);
        }
        if (c instanceof JTabbedPane) {
            return ((JTabbedPane) c).getSelectedIndex();
        }
        return c instanceof JSlider ? (Object) ((JSlider) c).getValue() : ((JSpinner) c).getValue();
    }

    /** The step that leads to the current state; throws {@link Unsupported} when no replay could. */
    static Step step(Component c, Target t) throws Unsupported {
        if (c instanceof JComboBox) {
            int index = ((JComboBox<?>) c).getSelectedIndex();
            if (index < 0) {
                throw new Unsupported("the selection was cleared");
            }
            return selectStep(c, t, index);
        }
        if (c instanceof JList) {
            int[] rows = ((JList<?>) c).getSelectedIndices();
            return rows.length == 1 ? selectStep(c, t, rows[0]) : rowsStep(c, t, rows);
        }
        if (c instanceof JTabbedPane) {
            return tabStep((JTabbedPane) c, t);
        }
        Step s = t.step("value", "swing_set_value", c).with("value", c instanceof JSlider
                ? String.valueOf(((JSlider) c).getValue()) : spinnerText((JSpinner) c));
        s.merge = "value";
        return s;
    }

    /** The action has no replayable form; the message is safe to show. */
    static final class Unsupported extends Exception {
        private static final long serialVersionUID = 1L;

        Unsupported(String reason) {
            super(reason);
        }
    }

    /** By the text shown when it leads to this entry, else by index. */
    static Step selectStep(Component c, Target t, int index) {
        Step s = t.step("select", "swing_select", c);
        s.merge = "selection";
        int count = c instanceof JComboBox ? ((JComboBox<?>) c).getItemCount() : ((JList<?>) c).getModel().getSize();
        boolean secret = c instanceof JComboBox
                ? CellText.isSecret((JComboBox<?>) c) || isMarked(((JComboBox<?>) c).getRenderer())
                : CellText.isSecret((JList<?>) c) || isMarked(((JList<?>) c).getCellRenderer());
        String value = secret || count > MAX_ITEMS ? null : itemText(c, index);
        if (!isUsable(value)) {
            return s.with("index", index).warn("entry recorded by index");
        }
        for (int i = 0; i < index; i++) {
            if (value.equals(itemText(c, i))) {
                return s.with("index", index).warn("entry recorded by index");
            }
        }
        return s.with("value", value);
    }

    private static boolean isMarked(Object renderer) {
        return renderer instanceof Component && Sensitive.isMarkedPart((Component) renderer);
    }

    private static boolean isSecret(JTree tree, Object node) {
        return CellText.isSecret(tree, node) || isMarked(tree.getCellRenderer());
    }

    static String itemText(Component c, int index) {
        if (c instanceof JComboBox) {
            JComboBox<?> combo = (JComboBox<?>) c;
            return CellText.comboText(combo, combo.getItemAt(index), index);
        }
        return CellText.listText((JList<?>) c, index);
    }

    private static boolean isUsable(String value) {
        return !Config.isBlank(value) && value.length() <= MAX_VALUE && !value.contains("${") && !CellText.MASK.equals(value);
    }

    static Step rowsStep(Component c, Target t, int[] rows) throws Unsupported {
        if (rows.length > MAX_SELECTED) {
            throw new Unsupported("more than " + MAX_SELECTED + " rows selected");
        }
        Step s = t.step("selection", "swing_selection", c);
        s.merge = "selection";
        if (rows.length == 0) {
            return s.with("action", "clear");
        }
        StringBuilder sb = new StringBuilder();
        for (int row : rows) {
            sb.append(sb.length() == 0 ? "" : ",").append(row);
        }
        return s.with("action", "rows").with("indices", sb.toString()).warn("rows recorded by index");
    }

    private static Step tabStep(JTabbedPane tabs, Target t) throws Unsupported {
        int index = tabs.getSelectedIndex();
        if (index < 0) {
            throw new Unsupported("no tab is selected");
        }
        Step s = t.step("tab", "swing_tab", tabs).with("action", "select");
        s.merge = "selection";
        String title = tabs.getTitleAt(index);
        return isUsable(title) && tabs.indexOfTab(title) == index ? s.with("tab", title)
                : s.with("index", index).warn("tab recorded by index");
    }

    static String spinnerText(JSpinner spinner) throws Unsupported {
        Object value = spinner.getValue();
        String text = spinner.getModel() instanceof SpinnerDateModel
                ? new SimpleDateFormat(DATE, Locale.ROOT).format((Date) value) : String.valueOf(value);
        Object back;
        try {
            back = Actions.spinnerValue(spinner.getModel(), text);
        } catch (SwingPilotException e) {
            throw new Unsupported("the spinner value has no text form");
        }
        boolean same = value instanceof Date && back instanceof Date
                ? ((Date) value).getTime() / 1000 == ((Date) back).getTime() / 1000 : value.equals(back);
        if (!same || text.length() > MAX_VALUE) {
            throw new Unsupported("the spinner value has no text form");
        }
        return text;
    }

    /** Centre of the list or tree entry under {@code p}, or {@code p} itself. */
    static Point entryPoint(Component c, Point p) {
        Rectangle r = null;
        if (c instanceof JList) {
            int index = ((JList<?>) c).locationToIndex(p);
            r = index < 0 ? null : ((JList<?>) c).getCellBounds(index, index);
        } else if (c instanceof JTree) {
            r = ((JTree) c).getPathBounds(((JTree) c).getPathForLocation(p.x, p.y));
        }
        return r != null && r.contains(p) ? new Point(r.x + r.width / 2, r.y + r.height / 2) : p;
    }

    // ---------------------------------------------------------------- trees

    /** Adds {@code value} (path or text) or {@code index}. Reads visible rows only, so nothing is loaded or opened. */
    static Step treeItem(Step s, JTree tree, TreePath path) throws Unsupported {
        int row = tree.getRowForPath(path);
        if (row < 0) {
            throw new Unsupported("the tree item is not visible");
        }
        if (tree.getRowCount() <= MAX_TREE_ROWS) {
            String value = treePath(tree, path);
            if (value != null && firstRow(tree, value) < 0) {
                return s.with("value", value);
            }
            value = isSecret(tree, path.getLastPathComponent()) ? null : CellText.treeText(tree, row);
            if (isUsable(value) && firstRow(tree, value) == row) {
                return s.with("value", value);
            }
        }
        return s.with("index", row).warn("tree item recorded by index");
    }

    private static int firstRow(JTree tree, String text) {
        for (int row = 0; row < tree.getRowCount(); row++) {
            if (text.equals(CellText.treeText(tree, row))) {
                return row;
            }
        }
        return -1;
    }

    /** "Root > Child > Leaf" if {@link Actions#treePath} reads it back as the same item, else null. */
    private static String treePath(JTree tree, TreePath path) {
        if (path.getPathCount() < 2) {
            return null;
        }
        TreeModel model = tree.getModel();
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < path.getPathCount(); i++) {
            Object node = path.getPathComponent(i);
            String text = nodeText(tree, node);
            if (!isUsable(text) || !text.equals(text.trim()) || text.contains(">")) {
                return null;
            }
            if (i > 0) {
                Object parent = path.getPathComponent(i - 1);
                int index = model.getIndexOfChild(parent, node);
                for (int k = 0; k < index; k++) {
                    if (text.equals(nodeText(tree, model.getChild(parent, k)))) {
                        return null;
                    }
                }
                sb.append(" > ");
            }
            sb.append(text);
        }
        return sb.length() > MAX_VALUE ? null : sb.toString();
    }

    private static String nodeText(JTree tree, Object node) {
        return isSecret(tree, node) ? CellText.MASK : tree.convertValueToText(node, false, false, tree.getModel().isLeaf(node), -1, false);
    }
}
