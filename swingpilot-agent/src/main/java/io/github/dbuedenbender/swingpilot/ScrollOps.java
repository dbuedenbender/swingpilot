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

import java.awt.Adjustable;
import java.awt.Component;
import java.awt.Container;
import java.awt.Rectangle;
import java.awt.event.MouseWheelEvent;
import java.util.LinkedHashMap;
import java.util.Map;
import javax.swing.JComponent;
import javax.swing.JList;
import javax.swing.JScrollBar;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTree;
import javax.swing.JViewport;
import javax.swing.SwingUtilities;

/** Scrolling by wheel notches, to a row, component or position, and real mouse wheel events. */
final class ScrollOps {

    /** Units a wheel notch scrolls with the default settings of the desktops. */
    private static final int UNITS_PER_NOTCH = 3;
    private static final int MAX_NOTCHES = 1000;
    private static final int MAX_WHEEL_EVENTS = 100;

    private ScrollOps() {
    }

    /**
     * Moves the scroll bar of the component, or of the nearest scroll pane around it, by {@code amount} notches
     * (negative: up or left). The answer has the new position as {@code scroll}.
     */
    static Map<String, Object> scroll(Map<String, String> p) {
        final int amount = Params.bounded(p, "amount", 1, -MAX_NOTCHES, MAX_NOTCHES);
        final int orientation = orientation(p.get("orientation"));
        final Map<String, Object> position = new LinkedHashMap<>();
        Map<String, Object> result = Params.action(p, new Edt.Action() {
            @Override
            public void run(Component c) {
                JScrollBar bar = scrollBar(c, orientation);
                DenyList.checkDenied("scroll bar", bar);
                scroll(bar, amount);
                position.put("orientation", bar.getOrientation() == Adjustable.HORIZONTAL ? "horizontal" : "vertical");
                position.put("value", bar.getValue());
                position.put("min", bar.getMinimum());
                position.put("max", bar.getMaximum() - bar.getVisibleAmount());
            }
        });
        if ("done".equals(result.get("status"))) {
            result.put("scroll", position);
        }
        return result;
    }

    private static int orientation(String raw) {
        if (Config.isBlank(raw) || "vertical".equalsIgnoreCase(raw.trim())) {
            return Adjustable.VERTICAL;
        }
        if ("horizontal".equalsIgnoreCase(raw.trim())) {
            return Adjustable.HORIZONTAL;
        }
        throw new SwingPilotException(400, Codes.INVALID_VALUE, "orientation must be vertical or horizontal, not '" + raw + "'");
    }

    static JScrollBar scrollBar(Component c, int orientation) {
        if (c instanceof JScrollBar) {
            return (JScrollBar) c;
        }
        JScrollPane pane = c instanceof JScrollPane ? (JScrollPane) c
                : (JScrollPane) SwingUtilities.getAncestorOfClass(JScrollPane.class, c);
        JScrollBar bar = pane == null ? null
                : orientation == Adjustable.HORIZONTAL ? pane.getHorizontalScrollBar() : pane.getVerticalScrollBar();
        if (bar == null) {
            throw new SwingPilotException(409, Codes.NOT_SCROLLABLE, Selectors.typeName(c) + (pane == null
                    ? " is no scroll bar and in no JScrollPane" : " has no scroll bar in this direction"));
        }
        return bar;
    }

    static void scroll(JScrollBar bar, int amount) {
        Actions.requireEnabled(bar);
        if (bar.getMaximum() - bar.getVisibleAmount() <= bar.getMinimum()) {
            throw new SwingPilotException(409, Codes.NOT_SCROLLABLE, "nothing to scroll: the whole content is visible in this direction");
        }
        long unit = Math.max(1, bar.getUnitIncrement(amount < 0 ? -1 : 1));
        long value = bar.getValue() + amount * UNITS_PER_NOTCH * unit;
        bar.setValue((int) Math.max(bar.getMinimum(), Math.min(bar.getMaximum() - bar.getVisibleAmount(), value)));
    }

    /**
     * {@code index}/{@code row} (JList, JTable, JTree), {@code value} (item text, tree path or scroll bar value),
     * {@code target} (a component inside a JScrollPane) or {@code vvalue}/{@code hvalue} (0..1 of a JScrollPane).
     * Without any of them the component itself is brought into view.
     */
    static void scrollTo(Component c, Map<String, String> p) {
        String row = Params.has(p, "index") ? p.get("index") : p.get("row");
        if (!Config.isBlank(row)) {
            scrollToRow(c, row.trim());
        } else if (Params.has(p, "value")) {
            scrollToValue(c, p.get("value"));
        } else if (Params.has(p, "target")) {
            Component target = Selectors.find(p.get("target"), p.get("targetWithin"), p.get("targetNth"));
            DenyList.checkDenied(p.get("target"), target);
            scrollToTarget(c, target);
        } else if (Params.has(p, "vvalue") || Params.has(p, "hvalue")) {
            JScrollPane pane = pane(c, "vvalue and hvalue need");
            double v = fraction(p, "vvalue");
            double h = fraction(p, "hvalue");
            DenyList.checkDenied("vertical scroll bar", v < 0 ? null : pane.getVerticalScrollBar());
            DenyList.checkDenied("horizontal scroll bar", h < 0 ? null : pane.getHorizontalScrollBar());
            position(pane.getVerticalScrollBar(), v);
            position(pane.getHorizontalScrollBar(), h);
        } else {
            reveal(c);
        }
    }

    private static void scrollToRow(Component c, String row) {
        if (c instanceof JTable) {
            JTable table = (JTable) c;
            table.scrollRectToVisible(table.getCellRect(TableOps.row(table, row), 0, true));
            return;
        }
        if (!(c instanceof JList || c instanceof JTree)) {
            throw new SwingPilotException(400, Codes.UNSUPPORTED_NODE, "index needs a JList, JTable or JTree, not "
                    + Selectors.typeName(c));
        }
        int i = Integer.parseInt(row);
        int size = c instanceof JList ? ((JList<?>) c).getModel().getSize() : ((JTree) c).getRowCount();
        if (i < 0 || i >= size) {
            throw new SwingPilotException(404, Codes.ROW_NOT_FOUND, "index " + i + " out of range (" + size + " rows)");
        }
        if (c instanceof JList) {
            ((JList<?>) c).ensureIndexIsVisible(i);
        } else {
            ((JTree) c).scrollRowToVisible(i);
        }
    }

    private static void scrollToValue(Component c, String value) {
        if (c instanceof JTree) {
            ((JTree) c).scrollPathToVisible(Actions.treePath((JTree) c, value, null));
        } else if (c instanceof JList) {
            JList<?> list = (JList<?>) c;
            list.ensureIndexIsVisible(Actions.listIndex(list, value, null));
        } else if (c instanceof JScrollBar) {
            Actions.setValue(c, value);
        } else {
            throw new SwingPilotException(400, Codes.UNSUPPORTED_NODE, "value needs a JTree, JList or JScrollBar, not "
                    + Selectors.typeName(c) + "; use index or row for a JTable");
        }
    }

    static void scrollToTarget(Component c, Component target) {
        Component view = pane(c, "target needs").getViewport().getView();
        if (view == null || !SwingUtilities.isDescendingFrom(target, view)) {
            throw new SwingPilotException(400, Codes.INVALID_VALUE, "the target " + Selectors.typeName(target)
                    + " is not inside this scroll pane");
        }
        reveal(target);
    }

    private static JScrollPane pane(Component c, String what) {
        if (!(c instanceof JScrollPane)) {
            throw new SwingPilotException(400, Codes.UNSUPPORTED_NODE, what + " a JScrollPane, not " + Selectors.typeName(c));
        }
        return (JScrollPane) c;
    }

    private static double fraction(Map<String, String> p, String name) {
        double f = Params.doubleParam(p, name, -1);
        if (Params.has(p, name) && (f < 0 || f > 1)) {
            throw new SwingPilotException(400, Codes.INVALID_VALUE, "'" + name + "' must be between 0 and 1");
        }
        return f;
    }

    private static void position(JScrollBar bar, double fraction) {
        if (bar != null && fraction >= 0) {
            bar.setValue(bar.getMinimum()
                    + (int) Math.round(fraction * (bar.getMaximum() - bar.getVisibleAmount() - bar.getMinimum())));
        }
    }

    /** Asks the parent, because JTextField scrolls its own text and does not pass the request on. */
    private static void reveal(Component c) {
        if (SwingUtilities.getAncestorOfClass(JViewport.class, c) == null) {
            throw new SwingPilotException(409, Codes.NOT_SCROLLABLE, Selectors.typeName(c) + " is in no scroll pane; "
                    + "to scroll its content give index, value, target, vvalue or hvalue");
        }
        Rectangle area = c.getBounds();
        Container parent = c.getParent();
        while (!(parent instanceof JComponent)) {
            area.translate(parent.getX(), parent.getY());
            parent = parent.getParent();
        }
        ((JComponent) parent).scrollRectToVisible(area);
    }

    /**
     * One wheel event per notch, negative {@code amount} up. AWT passes it on to the nearest ancestor that listens
     * to the wheel, usually the scroll pane.
     */
    static Map<String, Object> wheel(Map<String, String> p) {
        Params.req(p, "amount");
        final int amount = Params.bounded(p, "amount", 1, -MAX_WHEEL_EVENTS, MAX_WHEEL_EVENTS);
        final int modifiers = InputOps.modifiers(p.get("modifiers"));
        return Params.action(p, new Edt.Action() {
            @Override
            public void run(Component c) {
                Actions.requireEnabled(c);
                int x = c.getWidth() / 2;
                int y = c.getHeight() / 2;
                for (int i = 0; i < Math.abs(amount); i++) {
                    InputOps.dispatch(c, new MouseWheelEvent(c, java.awt.event.MouseEvent.MOUSE_WHEEL, System.currentTimeMillis(),
                            modifiers, x, y, 0, false, MouseWheelEvent.WHEEL_UNIT_SCROLL, UNITS_PER_NOTCH,
                            amount < 0 ? -1 : 1));
                }
            }
        });
    }
}
