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
import java.awt.Point;
import java.awt.dnd.DragGestureRecognizer;
import java.awt.event.InputEvent;
import java.awt.event.MouseEvent;
import java.awt.event.MouseListener;
import java.util.Map;
import javax.swing.JList;
import javax.swing.JTable;
import javax.swing.JTree;
import javax.swing.SwingUtilities;
import javax.swing.text.JTextComponent;

/**
 * Dragging with synthetic mouse events. As in AWT the component under the press gets every event of the drag,
 * which moves split pane dividers, column headers, sliders and custom painted items.
 */
final class DragOps {

    private static final int MAX_STEPS = 200;

    private DragOps() {
    }

    /** From {@code x},{@code y} in the source (default: its center) to {@code target}, or by {@code dx},{@code dy}. */
    static Map<String, Object> drag(final Map<String, String> p) {
        final int modifiers = InputOps.modifiers(p.get("modifiers"));
        final int steps = Params.bounded(p, "steps", 10, 1, MAX_STEPS);
        final int dx = Params.intVal(p, "dx", 0);
        final int dy = Params.intVal(p, "dy", 0);
        final boolean toTarget = Params.has(p, "target");
        if (toTarget == (Params.has(p, "dx") || Params.has(p, "dy"))) {
            throw new SwingPilotException(400, Codes.BAD_REQUEST, "give either target or dx/dy");
        }
        final Object[] targetInfo = new Object[1];
        Map<String, Object> result = Params.action(p, new Edt.Action() {
            @Override
            public void run(Component c) {
                Actions.requireEnabled(c);
                requireShowing(c);
                Point from = new Point(Params.intVal(p, "x", c.getWidth() / 2), Params.intVal(p, "y", c.getHeight() / 2));
                if (!c.contains(from)) {
                    throw new SwingPilotException(400, Codes.INVALID_VALUE, "point " + from.x + "," + from.y
                            + " is outside the component (" + c.getWidth() + "x" + c.getHeight() + ")");
                }
                Component receiver = receiver(c, from.x, from.y);
                refuseNativeDrag(receiver);
                Component target = null;
                Point to = new Point(from.x + dx, from.y + dy);
                if (toTarget) {
                    target = Selectors.find(p.get("target"), p.get("targetWithin"), p.get("targetNth"));
                    DenyList.checkDenied(p.get("target"), target);
                    requireShowing(target);
                    to = SwingUtilities.convertPoint(target, target.getWidth() / 2, target.getHeight() / 2, c);
                }
                EventGuard.checkDrop(c, to, receiver);
                TableOps.endEditAt(c, InputOps.press(c, MouseEvent.BUTTON1, 1, modifiers, from.x, from.y));
                drag(c, from, to, steps, modifiers);
                if (target != null) {
                    targetInfo[0] = NodeInfo.info(target);
                }
            }
        });
        if (targetInfo[0] != null) {
            result.put("target", targetInfo[0]);
        }
        return result;
    }

    static void drag(Component c, Point from, Point to, int steps, int modifiers) {
        int down = modifiers | InputEvent.BUTTON1_DOWN_MASK;
        send(c, MouseEvent.MOUSE_ENTERED, modifiers, from, 0, MouseEvent.NOBUTTON);
        send(c, MouseEvent.MOUSE_MOVED, modifiers, from, 0, MouseEvent.NOBUTTON);
        send(c, MouseEvent.MOUSE_PRESSED, down, from, 1, MouseEvent.BUTTON1);
        for (int i = 1; i <= steps; i++) {
            Point at = new Point((int) (from.x + (long) (to.x - from.x) * i / steps),
                    (int) (from.y + (long) (to.y - from.y) * i / steps));
            send(c, MouseEvent.MOUSE_DRAGGED, down, at, 1, MouseEvent.NOBUTTON);
        }
        send(c, MouseEvent.MOUSE_RELEASED, modifiers, to, 1, MouseEvent.BUTTON1);
    }

    private static void send(Component c, int id, int modifiers, Point at, int clicks, int button) {
        InputOps.dispatch(c, new MouseEvent(c, id, System.currentTimeMillis(), modifiers, at.x, at.y, clicks, false, button));
    }

    /** Who really gets a mouse event sent to {@code c}: windows pass it on to the component under the point. */
    static Component receiver(Component c, int x, int y) {
        Component deepest = c.isLightweight() ? null : SwingUtilities.getDeepestComponentAt(c, x, y);
        return deepest == null ? c : deepest;
    }

    private static void requireShowing(Component c) {
        if (!c.isShowing()) {
            throw new SwingPilotException(409, Codes.NODE_HIDDEN, Selectors.typeName(c) + " is not on screen");
        }
    }

    /**
     * A native drag and drop started by a synthetic event follows the real mouse and could drop the data on
     * whatever lies under it, even in another application.
     */
    static void refuseNativeDrag(Component c) {
        boolean enabled = c instanceof JList && ((JList<?>) c).getDragEnabled()
                || c instanceof JTable && ((JTable) c).getDragEnabled()
                || c instanceof JTree && ((JTree) c).getDragEnabled()
                || c instanceof JTextComponent && ((JTextComponent) c).getDragEnabled();
        for (MouseListener l : c.getMouseListeners()) {
            enabled |= l instanceof DragGestureRecognizer;
        }
        if (enabled) {
            throw new SwingPilotException(409, Codes.UNSUPPORTED_ACTION, Selectors.typeName(c) + " starts a native drag "
                    + "and drop, which needs the real mouse; use robotDrag");
        }
    }
}
