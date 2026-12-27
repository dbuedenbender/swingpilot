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
import java.awt.Point;
import java.awt.Window;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EventObject;
import java.util.List;
import javax.swing.AbstractButton;
import javax.swing.CellRendererPane;
import javax.swing.DefaultButtonModel;
import javax.swing.JComponent;
import javax.swing.JRadioButton;
import javax.swing.JRootPane;
import javax.swing.JScrollBar;
import javax.swing.JScrollPane;
import javax.swing.JSlider;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JTree;
import javax.swing.KeyStroke;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.plaf.basic.BasicSplitPaneDivider;
import javax.swing.table.JTableHeader;
import javax.swing.table.TableCellEditor;
import javax.swing.text.JTextComponent;
import javax.swing.tree.DefaultTreeCellEditor;
import javax.swing.tree.TreeCellEditor;
import javax.swing.tree.TreePath;

/**
 * Finds the denied components an input event would reach although it is sent to another one: AWT passes mouse events
 * of a window on to the component under the point, tables and trees pass a click to the cell editor it starts, and
 * tab headers are no components at all. Does nothing without a deny list. Must be called on the EDT.
 */
final class EventGuard {

    private EventGuard() {
    }

    // ---------------------------------------------------------------- mouse

    /** Call it before {@code e} is dispatched to {@code c}; the point of the event is relative to {@code c}. */
    static void checkMouse(Component c, MouseEvent e) {
        checkMouse(c, e, true);
    }

    /**
     * {@code sent} is false for an event of the robot, which another window can get. Then the check leaves an open edit
     * alone, as it does for a component that only may get the event, such as one below a glass pane.
     */
    static void checkMouse(Component c, MouseEvent e, boolean sent) {
        if (DenyList.isEmpty()) {
            return;
        }
        boolean receiver = sent;
        for (Component target : receivers(c, e.getX(), e.getY())) {
            DenyList.checkDenied("component at " + e.getX() + "," + e.getY(), target);
            Point p = SwingUtilities.convertPoint(c, e.getPoint(), target);
            checkTabHeader(target, p);
            if (e instanceof MouseWheelEvent) {
                checkWheel(target, (MouseWheelEvent) e);
            } else if (e.getID() == MouseEvent.MOUSE_PRESSED && SwingUtilities.isLeftMouseButton(e)) {
                if (target instanceof JTable) {
                    checkCellEditor((JTable) target, p, SwingUtilities.convertMouseEvent(c, e, target), receiver);
                } else if (target instanceof JTree) {
                    checkCellEditor((JTree) target, p, SwingUtilities.convertMouseEvent(c, e, target), receiver);
                }
            }
            receiver &= !listensToMouse(target);
        }
    }

    /**
     * The end of a drag that started on {@code receiver}. AWT sends the whole drag to {@code receiver}, but an
     * application can look up what lies under the drop position. Sliders, dividers and the like do not, and dragging
     * them often ends above a neighbour.
     */
    static void checkDrop(Component c, Point to, Component receiver) {
        Window window = c instanceof Window ? (Window) c : SwingUtilities.getWindowAncestor(c);
        if (DenyList.isEmpty() || window == null || receiver instanceof JSlider || receiver instanceof JScrollBar
                || receiver instanceof BasicSplitPaneDivider || receiver instanceof JTableHeader) {
            return;
        }
        Point p = SwingUtilities.convertPoint(c, to, window);
        for (Component target : receivers(window, p.x, p.y)) {
            DenyList.checkDenied("component at the end of the drag", target);
            checkTabHeader(target, SwingUtilities.convertPoint(window, p, target));
        }
    }

    /**
     * A lightweight component keeps its mouse events. A window passes them on to the topmost component under the
     * point that listens to the mouse, so an overlay without listeners does not protect what lies below it.
     */
    private static List<Component> receivers(Component c, int x, int y) {
        List<Component> found = new ArrayList<>();
        if (!c.isLightweight()) {
            collect(c, x, y, found);
        }
        return found.isEmpty() ? Collections.singletonList(c) : found;
    }

    private static boolean collect(Component c, int x, int y, List<Component> found) {
        if (!c.isVisible() || !c.contains(x, y)) {
            return false;
        }
        if (c instanceof Container) {
            for (Component child : ((Container) c).getComponents()) {
                // glass panes with listeners often pass the events on to the content below
                boolean glass = c instanceof JRootPane && child == ((JRootPane) c).getGlassPane();
                if (collect(child, x - child.getX(), y - child.getY(), found) && !glass) {
                    return true;
                }
            }
        }
        found.add(c);
        return listensToMouse(c);
    }

    private static boolean listensToMouse(Component c) {
        return c.getMouseListeners().length > 0 || c.getMouseMotionListeners().length > 0
                || c.getMouseWheelListeners().length > 0;
    }

    /** The point can lie on the tab itself or on a component inside its header, such as a close button. */
    private static void checkTabHeader(Component target, Point p) {
        for (Component n = target; n != null && !(n instanceof Window); n = n.getParent()) {
            if (n instanceof JTabbedPane) {
                Point at = SwingUtilities.convertPoint(target, p, n);
                int index = ((JTabbedPane) n).indexAtLocation(at.x, at.y);
                if (index >= 0) {
                    DenyList.checkTab((JTabbedPane) n, index);
                }
            }
        }
    }

    /** The wheel goes to the nearest ancestor that listens to it; a scroll pane moves one of its scroll bars. */
    private static void checkWheel(Component target, MouseWheelEvent e) {
        Component n = target;
        while (n != null && !(n instanceof Window) && n.getMouseWheelListeners().length == 0) {
            n = n.getParent();
        }
        if (n != null) {
            DenyList.checkDenied("component that gets the wheel", n);
        }
        if (!(n instanceof JScrollPane) || !((JScrollPane) n).isWheelScrollingEnabled()) {
            return;
        }
        JScrollBar vertical = ((JScrollPane) n).getVerticalScrollBar();
        boolean moves = vertical != null && vertical.isVisible();
        if (moves) {
            DenyList.checkDenied("scroll bar", vertical);
        }
        // SHIFT scrolls sideways only since Java 9
        if (!moves || e.isShiftDown()) {
            DenyList.checkDenied("scroll bar", ((JScrollPane) n).getHorizontalScrollBar());
        }
    }

    // ---------------------------------------------------------------- cell editors

    /**
     * The table starts the editor of the cell and passes the press on to the part of it under the point. The editor
     * component is put into the table for a moment, because only there it gets its size and layout. {@code endEdit}:
     * the table certainly gets the press, which ends an open edit first and can move the rows by that.
     */
    private static void checkCellEditor(JTable table, Point p, MouseEvent press, boolean endEdit) {
        if (!table.isEnabled()) {
            return;
        }
        checkCellEditor(table, p, press);
        if (endEdit && table.isEditing() && table.getCellEditor().stopCellEditing()) {
            checkCellEditor(table, p, press);
        }
    }

    private static void checkCellEditor(JTable table, Point p, MouseEvent press) {
        int row = table.rowAtPoint(p);
        int column = table.columnAtPoint(p);
        if (row < 0 || column < 0) {
            return;
        }
        if (table.isEditing() && table.getCellEditor() == table.getCellEditor(row, column)) {
            // asked for another cell, the shared editor would lose what is typed in it, so its open component counts
            Component open = table.getEditorComponent();
            if (open != null && table.isCellEditable(row, column) && table.getCellEditor().isCellEditable(press)) {
                java.awt.Rectangle cell = table.getCellRect(row, column, false);
                DenyList.checkDenied("cell editor", SwingUtilities.getDeepestComponentAt(open, p.x - cell.x, p.y - cell.y));
            }
            return;
        }
        Component editor = editorComponent(table, row, column, press);
        if (editor == null) {
            return;
        }
        if (!table.isDisplayable()) {
            checkAll("cell editor", editor);
            return;
        }
        table.add(editor);
        try {
            editor.setBounds(table.getCellRect(row, column, false));
            editor.validate();
            DenyList.checkDenied("cell editor", SwingUtilities.getDeepestComponentAt(editor,
                    p.x - editor.getX(), p.y - editor.getY()));
        } finally {
            table.remove(editor);
        }
    }

    /** What {@link JTable#editCellAt(int, int, EventObject)} would show for the event, or null. */
    private static Component editorComponent(JTable table, int row, int column, EventObject e) {
        if (!table.isCellEditable(row, column)) {
            return null;
        }
        TableCellEditor editor = table.getCellEditor(row, column);
        return editor == null || !editor.isCellEditable(e) ? null : table.prepareEditor(editor, row, column);
    }

    /**
     * Checks the whole editor of the node: only the look and feel knows where its parts will be. A
     * {@link DefaultTreeCellEditor} is not asked whether the click starts it, because that starts its timer.
     */
    private static void checkCellEditor(JTree tree, Point p, MouseEvent press, boolean endEdit) {
        TreePath path = tree.getPathForLocation(p.x, p.y);
        TreeCellEditor editor = tree.getCellEditor();
        if (!tree.isEnabled() || path == null || editor == null || !tree.isPathEditable(path)) {
            return;
        }
        if (tree.isEditing()) {
            // a tree has one editor for all nodes, so while it is open its component counts, as for tables
            for (Component open : tree.getComponents()) {
                if (!(open instanceof CellRendererPane)) {
                    checkAll("tree cell editor", open);
                }
            }
            if (!endEdit) {
                return;
            }
            if (!tree.getInvokesStopCellEditing()) {
                tree.cancelEditing();
            } else if (!tree.stopEditing()) {
                return;
            }
        }
        if (!(editor instanceof DefaultTreeCellEditor) && !editor.isCellEditable(press)) {
            return;
        }
        Object node = path.getLastPathComponent();
        checkAll("tree cell editor", editor.getTreeCellEditorComponent(tree, node, tree.isPathSelected(path),
                tree.isExpanded(path), tree.getModel().isLeaf(node), tree.getRowForPath(path)));
    }

    private static void checkAll(String what, Component c) {
        if (c == null) {
            return;
        }
        DenyList.checkDenied(what, c);
        for (Component child : Selectors.children(c)) {
            checkAll(what, child);
        }
    }

    // ---------------------------------------------------------------- keyboard

    /** Keys that select a denied tab or radio button, or reach a denied cell editor, from an allowed focus owner. */
    static void checkKey(Component target, List<KeyStroke> strokes) {
        for (Component n = target; n != null && !(n instanceof Window); n = n.getParent()) {
            if (n instanceof JTabbedPane) {
                for (KeyStroke key : strokes) {
                    Object action = n == target ? binding((JComponent) n, JComponent.WHEN_FOCUSED, key) : null;
                    if (action == null) {
                        action = binding((JComponent) n, JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT, key);
                    }
                    checkTabAction((JTabbedPane) n, String.valueOf(action));
                }
            }
        }
        if (target instanceof JTable) {
            checkCellEditor((JTable) target, strokes);
        } else if (target instanceof JRadioButton) {
            checkButtonGroup((JRadioButton) target, strokes.get(0).getKeyCode());
        }
    }

    private static Object binding(JComponent c, int condition, KeyStroke key) {
        return c.getInputMap(condition).get(key);
    }

    /** {@code action} is a name from the action map of BasicTabbedPaneUI, which the other look and feels extend. */
    private static void checkTabAction(JTabbedPane pane, String action) {
        if (!action.startsWith("navigate") && !action.equals("selectTabWithFocus")) {
            return;
        }
        int current = pane.getSelectedIndex();
        boolean row = pane.getTabPlacement() == SwingConstants.TOP || pane.getTabPlacement() == SwingConstants.BOTTOM;
        int right = pane.getComponentOrientation().isLeftToRight() ? 1 : -1;
        boolean single = pane.getTabRunCount() <= 1;
        int step = action.equals("navigateNext") ? 1
                : action.equals("navigatePrevious") ? -1
                : single && row && action.equals("navigateRight") ? right
                : single && row && action.equals("navigateLeft") ? -right
                : single && !row && action.equals("navigateDown") ? 1
                : single && !row && action.equals("navigateUp") ? -1 : 0;
        int count = pane.getTabCount();
        if (step != 0) {
            for (int n = 1; n <= count; n++) {
                int i = ((current + n * step) % count + count) % count;
                if (pane.isEnabledAt(i)) {
                    if (i != current) {
                        DenyList.checkTab(pane, i);
                    }
                    return;
                }
            }
            return;
        }
        // several rows of tabs, paging, or a tab that has only the focus: the target is not known
        for (int i = 0; i < count; i++) {
            if (i != current) {
                DenyList.checkTab(pane, i);
            }
        }
    }

    /** Since Java 9 the arrow keys select another button of the group. */
    private static void checkButtonGroup(JRadioButton target, int code) {
        boolean arrow = code == KeyEvent.VK_UP || code == KeyEvent.VK_DOWN || code == KeyEvent.VK_LEFT
                || code == KeyEvent.VK_RIGHT;
        if (!arrow || !(target.getModel() instanceof DefaultButtonModel)
                || ((DefaultButtonModel) target.getModel()).getGroup() == null) {
            return;
        }
        for (AbstractButton b : Collections.list(((DefaultButtonModel) target.getModel()).getGroup().getElements())) {
            DenyList.checkDenied("radio button of the same group", b);
        }
    }

    /**
     * A table passes keys it does not use itself to the open editor, and starts the editor of the lead cell for
     * them. SPACE presses a button there.
     */
    private static void checkCellEditor(JTable table, List<KeyStroke> strokes) {
        Component editor = table.getEditorComponent();
        if (editor == null) {
            int row = table.getSelectionModel().getLeadSelectionIndex();
            int column = table.getColumnModel().getSelectionModel().getLeadSelectionIndex();
            KeyStroke pressed = strokes.get(0);
            if (row < 0 || row >= table.getRowCount() || column < 0 || column >= table.getColumnCount()
                    || Boolean.FALSE.equals(table.getClientProperty("JTable.autoStartsEdit")) || uses(table, pressed)) {
                return;
            }
            editor = editorComponent(table, row, column, new KeyEvent(table, KeyEvent.KEY_PRESSED,
                    System.currentTimeMillis(), pressed.getModifiers(), pressed.getKeyCode(), KeyEvent.CHAR_UNDEFINED));
        }
        if (!(editor instanceof JComponent)) {
            return;
        }
        for (KeyStroke key : strokes) {
            boolean text = editor instanceof JTextComponent && key.getKeyEventType() == KeyEvent.KEY_TYPED;
            if (!uses(table, key) && (text || binding((JComponent) editor, JComponent.WHEN_FOCUSED, key) != null)) {
                DenyList.checkDenied("cell editor", editor);
            }
        }
    }

    private static boolean uses(JTable table, KeyStroke key) {
        Object action = binding(table, JComponent.WHEN_FOCUSED, key);
        if (action == null) {
            action = binding(table, JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT, key);
        }
        // SPACE: BasicTableUI disables this action for a selected cell, so the key goes to the editor
        boolean disabled = "addToSelection".equals(action) && (table.isEditing() || table.isCellSelected(
                table.getSelectionModel().getLeadSelectionIndex(),
                table.getColumnModel().getSelectionModel().getLeadSelectionIndex()));
        return action != null && !disabled;
    }
}
