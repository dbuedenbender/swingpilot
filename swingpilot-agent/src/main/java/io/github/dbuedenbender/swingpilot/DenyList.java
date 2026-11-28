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
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import javax.swing.AbstractButton;
import javax.swing.InputMap;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.JRootPane;
import javax.swing.JTabbedPane;
import javax.swing.KeyStroke;
import javax.swing.RootPaneContainer;
import javax.swing.SwingUtilities;

/**
 * Selector patterns from {@code swingpilot.deny} (comma separated; name, type, {@code text=}, {@code label=},
 * {@code accessible=}). A component that matches a pattern, or whose ancestor does, cannot be driven, which
 * turns the advisory notes into a real lock. Besides direct actions this covers the indirect ways to trigger a
 * component: menu items through their menu, context-menu items through the component that opened them, tabs,
 * keys that reach a denied focus owner, ENTER on a denied default button, accelerators of denied menu items,
 * mnemonics (ALT+letter) and other window-wide key bindings of denied components, and robot clicks at the
 * position of a denied component. Must be called on the EDT.
 */
final class DenyList {

    private static volatile List<String> denyPatterns = Collections.emptyList();

    private DenyList() {
    }

    /** Invalid patterns fail here, so the endpoint does not start with a lock that does not work. */
    static void setDenyPatterns(List<String> patterns) {
        List<String> copy = new ArrayList<>();
        if (patterns != null) {
            for (String p : patterns) {
                String sel;
                try {
                    sel = Selectors.normalize(p);
                } catch (SwingPilotException e) {
                    throw new IllegalArgumentException("deny pattern '" + p + "': " + e.getMessage());
                }
                if (sel.startsWith("ref=")) {
                    throw new IllegalArgumentException("deny pattern '" + p + "': ref= is not allowed");
                }
                copy.add(p.trim());
            }
        }
        denyPatterns = Collections.unmodifiableList(copy);
    }

    static boolean isEmpty() {
        return denyPatterns.isEmpty();
    }

    /** The component and every ancestor; menu items lead to their menu, popup menus to their invoker. */
    static void checkDenied(String what, Component c) {
        List<String> patterns = denyPatterns;
        if (patterns.isEmpty() || c == null) {
            return;
        }
        for (Component n = c; n != null; n = n instanceof JPopupMenu ? ((JPopupMenu) n).getInvoker() : Selectors.parent(n)) {
            for (String pattern : patterns) {
                if (Selectors.matchesSelf(n, pattern)) {
                    throw denied("Component '" + what + "'", pattern);
                }
            }
        }
    }

    /** Tabs are no components; {@code text=} patterns apply to their titles, everything else to the pane. */
    static void checkTab(JTabbedPane pane, int index) {
        List<String> patterns = denyPatterns;
        if (patterns.isEmpty()) {
            return;
        }
        String title = pane.getTitleAt(index);
        for (String pattern : patterns) {
            String p = pattern.trim();
            if (p.startsWith("text=") && p.substring(5).equals(title)
                    || p.startsWith("text*=") && title != null && title.contains(p.substring(6))) {
                throw denied("Tab '" + title + "'", pattern);
            }
        }
        checkDenied("tab pane of '" + title + "'", pane);
        if (pane.getComponentAt(index) != null) {
            checkDenied("content of tab '" + title + "'", pane.getComponentAt(index));
        }
    }

    /**
     * A key event can fire more than its target: ENTER reaches the root pane's default button, accelerators fire
     * menu items, and mnemonics and other WHEN_IN_FOCUSED_WINDOW bindings fire components anywhere in the window.
     */
    static void checkKey(Component target, KeyStroke key) {
        if (denyPatterns.isEmpty() || target == null) {
            return;
        }
        checkDenied(Selectors.typeName(target), target);
        Window window = target instanceof Window ? (Window) target : SwingUtilities.getWindowAncestor(target);
        if (window == null) {
            return;
        }
        JRootPane root = window instanceof RootPaneContainer ? ((RootPaneContainer) window).getRootPane() : null;
        if (root != null && key.getKeyCode() == KeyEvent.VK_ENTER && root.getDefaultButton() != null) {
            JButton button = root.getDefaultButton();
            if (button.isShowing() && button.isEnabled()) {
                checkDenied("default button", button);
            }
        }
        boolean alt = (key.getModifiers() & InputEvent.ALT_DOWN_MASK) != 0;
        for (Component c : all(window)) {
            if (c instanceof JMenuItem && key.equals(((JMenuItem) c).getAccelerator())) {
                checkDenied("menu item with accelerator " + key, c);
            }
            if (alt && c instanceof AbstractButton && ((AbstractButton) c).getMnemonic() == key.getKeyCode()
                    && ((AbstractButton) c).getMnemonic() != 0) {
                checkDenied("mnemonic of " + Selectors.typeName(c), c);
            }
            if (alt && c instanceof JLabel && ((JLabel) c).getDisplayedMnemonic() == key.getKeyCode()
                    && ((JLabel) c).getDisplayedMnemonic() != 0 && ((JLabel) c).getLabelFor() != null) {
                checkDenied("mnemonic of label '" + ((JLabel) c).getText() + "'", ((JLabel) c).getLabelFor());
            }
            if (c instanceof JComponent) {
                InputMap map = ((JComponent) c).getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW);
                if (map != null && map.get(key) != null) {
                    checkDenied("key binding " + key + " of " + Selectors.typeName(c), c);
                }
            }
        }
    }

    /**
     * Guards a robot click at {@code (x, y)} relative to the window's root pane (the area a window screenshot
     * shows). The robot clicks the real screen, so a point outside could hit another window or application and is
     * always rejected. Inside, every showing window at that screen position counts (popups and dialogs lie on top
     * of their owner), and the deepest component under the point must not be denied in any of them.
     */
    static Point checkPoint(Window window, double x, double y) {
        Component area = window instanceof RootPaneContainer ? ((RootPaneContainer) window).getRootPane() : window;
        if (Double.isNaN(x) || Double.isNaN(y) || x < 0 || y < 0 || x >= area.getWidth() || y >= area.getHeight()) {
            throw new SwingPilotException(400, Codes.INVALID_VALUE, "Point " + x + "," + y
                    + " is outside the window content (" + area.getWidth() + "x" + area.getHeight() + ")");
        }
        Point origin = area.getLocationOnScreen();
        Point screen = new Point(origin.x + (int) x, origin.y + (int) y);
        if (denyPatterns.isEmpty()) {
            return screen;
        }
        for (Window w : WindowInfo.showingWindows()) {
            Point p = new Point(screen);
            SwingUtilities.convertPointFromScreen(p, w);
            if (p.x >= 0 && p.y >= 0 && p.x < w.getWidth() && p.y < w.getHeight()) {
                checkDenied("component at " + (int) x + "," + (int) y, SwingUtilities.getDeepestComponentAt(w, p.x, p.y));
            }
        }
        return screen;
    }

    private static List<Component> all(Component root) {
        List<Component> out = new ArrayList<>();
        collect(root, out);
        return out;
    }

    private static void collect(Component c, List<Component> out) {
        out.add(c);
        for (Component child : Selectors.children(c)) {
            collect(child, out);
        }
    }

    private static SwingPilotException denied(String what, String pattern) {
        return new SwingPilotException(403, Codes.NODE_DENIED, what + " is denied by swingpilot.deny='" + pattern + "'");
    }
}
