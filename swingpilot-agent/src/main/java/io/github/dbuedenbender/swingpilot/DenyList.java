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
import java.awt.Container;
import java.awt.FocusTraversalPolicy;
import java.awt.KeyboardFocusManager;
import java.awt.Point;
import java.awt.Window;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import javax.swing.AbstractButton;
import javax.swing.InputMap;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JInternalFrame;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JPasswordField;
import javax.swing.JPopupMenu;
import javax.swing.JRootPane;
import javax.swing.JTabbedPane;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.MenuElement;
import javax.swing.MenuSelectionManager;
import javax.swing.RootPaneContainer;
import javax.swing.SwingUtilities;
import javax.swing.text.JTextComponent;
import javax.swing.text.TextAction;

/**
 * Selector patterns from {@code swingpilot.deny} (comma separated; name, type, {@code text=}, {@code label=},
 * {@code field=}, {@code accessible=}, plus {@code bean=} and {@code class=} for screens opened by the agent). A component that
 * matches a pattern, or whose ancestor does, cannot be driven, which turns the advisory notes into a real lock.
 * Besides direct actions this covers the indirect ways to trigger a component: menu items through their menu,
 * context-menu items through the component that opened them, tabs, keys and typed text that reach a denied focus
 * owner, ENTER on a denied default button, accelerators of denied menu items, mnemonics (ALT+letter) and other
 * window-wide key bindings of denied components, and mouse events that reach a denied component through the
 * window, a parent panel, a sibling, a popup, a glass pane or a layered pane. {@code bean=} and {@code class=}
 * patterns are checked before a screen is created or its class is initialised. Must be called on the EDT.
 */
final class DenyList {

    private static volatile List<String> denyPatterns = Collections.emptyList();
    private static volatile List<String> beanPatterns = Collections.emptyList();
    private static volatile List<String> classPatterns = Collections.emptyList();

    private DenyList() {
    }

    /** Invalid patterns fail here, so the endpoint does not start with a lock that does not work. */
    static void setDenyPatterns(List<String> patterns) {
        List<String> component = new ArrayList<>();
        List<String> beans = new ArrayList<>();
        List<String> classes = new ArrayList<>();
        if (patterns != null) {
            for (String p : patterns) {
                String raw = p == null ? "" : p.trim();
                if (raw.startsWith("bean=") || raw.startsWith("class=")) {
                    int equals = raw.indexOf('=');
                    String value = raw.substring(equals + 1).trim();
                    if (value.isEmpty()) {
                        throw new IllegalArgumentException("deny pattern '" + p + "' has no value");
                    }
                    String canonical = raw.substring(0, equals + 1) + value;
                    if (raw.startsWith("bean=")) {
                        beans.add(canonical);
                    } else {
                        classes.add(canonical);
                    }
                    continue;
                }
                String sel;
                try {
                    sel = Selectors.normalize(p);
                } catch (SwingPilotException e) {
                    throw new IllegalArgumentException("deny pattern '" + p + "': " + e.getMessage());
                }
                if (sel.startsWith("ref=") || sel.startsWith("uid=")) {
                    throw new IllegalArgumentException("deny pattern '" + p + "': " + sel.substring(0, 4) + " is not allowed");
                }
                if (sel.substring(sel.indexOf('=') + 1).trim().isEmpty()) {
                    throw new IllegalArgumentException("deny pattern '" + p + "' has no value");
                }
                component.add(p.trim());
            }
        }
        denyPatterns = Collections.unmodifiableList(component);
        beanPatterns = Collections.unmodifiableList(beans);
        classPatterns = Collections.unmodifiableList(classes);
    }

    static boolean isEmpty() {
        return denyPatterns.isEmpty() && beanPatterns.isEmpty() && classPatterns.isEmpty();
    }

    /** Rejects opening a Spring bean whose name matches a {@code bean=} pattern. */
    static void checkBean(String bean) {
        List<String> patterns = beanPatterns;
        if (patterns.isEmpty() || bean == null) {
            return;
        }
        for (String pattern : patterns) {
            if (bean.equals(pattern.substring("bean=".length()))) {
                throw denied("Spring bean '" + bean + "'", pattern);
            }
        }
    }

    /**
     * Rejects opening a screen whose class name matches a {@code class=} pattern. Runs on class name strings only,
     * before the class is loaded or initialised, so no code of a denied class runs.
     */
    static void checkClass(String className, String what) {
        List<String> patterns = classPatterns;
        if (patterns.isEmpty() || className == null) {
            return;
        }
        for (String pattern : patterns) {
            if (matchesClassName(className, pattern.substring("class=".length()))) {
                throw denied(what, pattern);
            }
        }
    }

    private static boolean matchesClassName(String className, String pattern) {
        if (className.equals(pattern)) {
            return true;
        }
        int dot = className.lastIndexOf('.');
        String simple = dot >= 0 ? className.substring(dot + 1) : className;
        if (simple.equals(pattern)) {
            return true;
        }
        int dollar = simple.lastIndexOf('$');
        return dollar >= 0 && simple.substring(dollar + 1).equals(pattern);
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

    /**
     * Checks a button that is not on screen yet (a dialog button before its dialog opened) against the deny
     * patterns. Only properties that can be predicted are checked: the type JButton and the expected texts.
     * The real component is checked again before it is pressed.
     */
    static void checkDeniedButton(String what, List<String> texts) {
        List<String> patterns = denyPatterns;
        if (patterns.isEmpty() || texts == null || texts.isEmpty()) {
            return;
        }
        for (String pattern : patterns) {
            String sel = Selectors.normalize(pattern);
            int eq = sel.indexOf('=');
            String kind = sel.substring(0, eq);
            String value = sel.substring(eq + 1);
            boolean hit = false;
            if ("type".equals(kind)) {
                hit = "JButton".equals(value) || "javax.swing.JButton".equals(value)
                        || "AbstractButton".equals(value) || "javax.swing.AbstractButton".equals(value)
                        || "JComponent".equals(value) || "javax.swing.JComponent".equals(value)
                        || "Component".equals(value) || "java.awt.Component".equals(value);
            } else if ("text".equals(kind) || "text*".equals(kind)) {
                for (String text : texts) {
                    if (VisibleText.matches(text, value, kind.equals("text*"))) {
                        hit = true;
                        break;
                    }
                }
            } else if ("accessible".equals(kind) || "accessible*".equals(kind)) {
                boolean contains = kind.endsWith("*");
                for (String text : texts) {
                    if (text != null && (contains ? text.contains(value) : text.equalsIgnoreCase(value))) {
                        hit = true;
                        break;
                    }
                }
            }
            if (hit) {
                throw denied(what, pattern);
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
            if (p.startsWith("text=") && VisibleText.matches(title, p.substring(5), false)
                    || p.startsWith("text*=") && VisibleText.matches(title, p.substring(6), true)) {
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
     * Bindings of the target and its ancestors need no search: a denied one makes the target itself denied.
     */
    static void checkKey(Component target, KeyStroke key) {
        if (denyPatterns.isEmpty() || target == null) {
            return;
        }
        checkKeys(target, strokes(InputOps.keyEvents(target, key)));
    }

    /**
     * {@link #checkKey} for typed text and the key that commits it ({@code last}, may be null). Runs before the
     * first key is sent, so a denied text is not typed in part, and searches the window once for the whole text.
     */
    static void checkText(Component target, String text, KeyStroke last) {
        if (denyPatterns.isEmpty()) {
            return;
        }
        Set<KeyStroke> strokes = new HashSet<>();
        Set<Character> seen = new HashSet<>();
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (seen.add(ch)) {
                strokes.addAll(strokes(InputOps.charEvents(target, ch)));
            }
        }
        if (seen.contains('\r')) {
            // sent as a character without the key code of ENTER, but it stands for ENTER
            strokes.addAll(strokes(InputOps.keyEvents(target, KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0))));
        }
        if (last != null) {
            strokes.addAll(strokes(InputOps.keyEvents(target, last)));
        }
        checkKeys(target, strokes);
        checkFocusMoves(target, text, last);
    }

    /** The key strokes Swing looks up in the input maps for these events. */
    private static Set<KeyStroke> strokes(List<KeyEvent> events) {
        Set<KeyStroke> out = new HashSet<>();
        for (KeyEvent e : events) {
            out.add(KeyStroke.getKeyStrokeForEvent(e));
            if (e.getID() == KeyEvent.KEY_TYPED) {
                // JComponent ignores the modifiers of typed characters
                out.add(KeyStroke.getKeyStroke(e.getKeyChar()));
            }
        }
        return out;
    }

    private static void checkKeys(Component target, Set<KeyStroke> keys) {
        checkDenied(Selectors.typeName(target), target);
        if (keys.isEmpty()) {
            return;
        }
        boolean enter = false;
        boolean space = false;
        Set<Integer> mnemonics = new HashSet<>();
        MenuElement[] menu = MenuSelectionManager.defaultManager().getSelectedPath();
        // an open menu reads plain letters as mnemonics, unless they go to a text component
        boolean menuKeys = menu.length > 0 && !(target instanceof JTextComponent);
        for (KeyStroke key : keys) {
            int code = key.getKeyCode();
            enter |= code == KeyEvent.VK_ENTER;
            space |= code == KeyEvent.VK_SPACE;
            if (code != KeyEvent.VK_UNDEFINED && (menuKeys || (key.getModifiers() & InputEvent.ALT_DOWN_MASK) != 0)) {
                mnemonics.add(code);
            }
        }
        if ((enter || space) && menu.length > 0 && menu[menu.length - 1] instanceof JMenuItem) {
            checkDenied("selected menu item", (JMenuItem) menu[menu.length - 1]);
        }
        if (enter && target instanceof JTextField) {
            // Swing's ENTER action of a text field fires the listeners of the text field with the focus instead
            checkDenied("focused text field", new FocusedText().component());
        }
        // the message must not repeat a character of a password
        boolean secret = target instanceof JPasswordField;
        for (Component top = top(target); top != null; top = popupOwner(top)) {
            for (Component c : all(top)) {
                if (enter && c instanceof JRootPane) {
                    checkDefaultButton((JRootPane) c, target);
                }
                if (c instanceof JMenuItem && keys.contains(((JMenuItem) c).getAccelerator())) {
                    checkDenied("menu item with accelerator" + shown(((JMenuItem) c).getAccelerator(), secret), c);
                }
                if (c instanceof AbstractButton && mnemonics.contains(((AbstractButton) c).getMnemonic())) {
                    checkDenied("mnemonic of " + Selectors.typeName(c), c);
                }
                if (c instanceof JLabel && mnemonics.contains(((JLabel) c).getDisplayedMnemonic())
                        && ((JLabel) c).getLabelFor() != null) {
                    checkDenied("mnemonic of label '" + ((JLabel) c).getText() + "'", ((JLabel) c).getLabelFor());
                }
                if (c instanceof JComponent) {
                    KeyStroke bound = boundKey((JComponent) c, keys);
                    if (bound != null) {
                        checkDenied("key binding" + shown(bound, secret) + " of " + Selectors.typeName(c), c);
                    }
                }
            }
        }
    }

    /** Gives access to the text component Swing's text actions work on. */
    private static final class FocusedText extends TextAction {
        private static final long serialVersionUID = 1L;

        FocusedText() {
            super("swingpilot-focused-text");
        }

        JTextComponent component() {
            return getFocusedComponent();
        }

        @Override
        public void actionPerformed(ActionEvent e) {
            // never installed as an action
        }
    }

    private static String shown(KeyStroke key, boolean secret) {
        return secret ? "" : " " + key;
    }

    /** One of {@code keys} that the component binds for the whole window, or null. */
    private static KeyStroke boundKey(JComponent c, Set<KeyStroke> keys) {
        InputMap map = c.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW);
        KeyStroke[] bound = map == null ? null : map.allKeys();
        if (bound == null) {
            return null;
        }
        for (KeyStroke key : bound) {
            // Buttons also bind the release of their mnemonic without ALT. It only ends a press, and counting it
            // would block typing that letter anywhere in the window.
            boolean endsPress = c instanceof AbstractButton && key.isOnKeyRelease() && "released".equals(map.get(key));
            if (keys.contains(key) && !endsPress) {
                return key;
            }
        }
        return null;
    }

    /**
     * ENTER reaches the default button of every root pane around the target and of showing nested ones; an
     * internal frame keeps the bindings of its content to itself. A default button fires even when it is hidden.
     */
    private static void checkDefaultButton(JRootPane root, Component target) {
        JButton button = root.getDefaultButton();
        if (button == null || !button.isEnabled()) {
            return;
        }
        Component frame = SwingUtilities.getAncestorOfClass(JInternalFrame.class, root);
        if (SwingUtilities.isDescendingFrom(target, root)
                || root.isShowing() && (frame == null || SwingUtilities.isDescendingFrom(target, frame))) {
            checkDenied("default button", button);
        }
    }

    /**
     * Focus on a denied component triggers nothing, so moving there with TAB is allowed. But AWT holds back the
     * keys after a traversal key and delivers them to the new focus owner, so those must not reach a denied one.
     */
    private static void checkFocusMoves(Component target, String text, KeyStroke last) {
        Component owner = target;
        for (int i = 0; i <= text.length(); i++) {
            KeyStroke key = i == text.length() ? last
                    : KeyStroke.getKeyStrokeForEvent(InputOps.charEvents(target, text.charAt(i)).get(0));
            if (key == null) {
                continue;
            }
            Component next = traversal(owner, key);
            if (next != null) {
                owner = next;
            } else if (owner != target) {
                checkDenied("next focus owner", owner);
            }
        }
    }

    /** Where the key moves the focus from {@code c}, or null when it is no traversal key there. */
    private static Component traversal(Component c, KeyStroke key) {
        Container root = c.getFocusCycleRootAncestor();
        FocusTraversalPolicy policy = root == null ? null : root.getFocusTraversalPolicy();
        if (policy == null || !c.getFocusTraversalKeysEnabled()) {
            return null;
        }
        Component next;
        if (c.getFocusTraversalKeys(KeyboardFocusManager.FORWARD_TRAVERSAL_KEYS).contains(key)) {
            next = policy.getComponentAfter(root, c);
        } else if (c.getFocusTraversalKeys(KeyboardFocusManager.BACKWARD_TRAVERSAL_KEYS).contains(key)) {
            next = policy.getComponentBefore(root, c);
        } else {
            return null;
        }
        return next == null ? policy.getDefaultComponent(root) : next;
    }

    private static Component top(Component c) {
        Component top = c;
        while (!(top instanceof Window) && top.getParent() != null) {
            top = top.getParent();
        }
        return top;
    }

    /** Swing passes keys a popup window does not handle on to the bindings of its owner. */
    private static Window popupOwner(Component top) {
        return top instanceof Window && ((Window) top).getType() == Window.Type.POPUP ? ((Window) top).getOwner() : null;
    }

    /**
     * The component AWT's lightweight dispatcher would deliver a mouse event at {@code (x, y)} in {@code root}
     * to: the deepest visible component that accepts mouse events, in child order (topmost first), falling
     * through components without mouse listeners to the component behind them or their parent. Walking the real
     * child order covers glass panes, popups and layered panes the same way AWT does.
     */
    static Component mouseReceiver(Component root, int x, int y) {
        if (root == null || !root.contains(x, y)) {
            return null;
        }
        if (root instanceof Container) {
            for (Component child : ((Container) root).getComponents()) {
                if (child == null || !child.isVisible()) {
                    continue;
                }
                int cx = x - child.getX();
                int cy = y - child.getY();
                if (!child.contains(cx, cy)) {
                    continue;
                }
                Component hit = child instanceof Container ? mouseReceiver(child, cx, cy)
                        : acceptsMouse(child) ? child : null;
                if (hit != null) {
                    return hit;
                }
            }
        }
        return acceptsMouse(root) ? root : null;
    }

    /** Whether AWT's mouse target filter accepts this component: a mouse listener or enabled mouse events. */
    private static boolean acceptsMouse(Component c) {
        return c.getMouseListeners().length > 0 || c.getMouseMotionListeners().length > 0
                || c.getMouseWheelListeners().length > 0 || c instanceof JPopupMenu;
    }

    /**
     * Guards a robot click or drag point at {@code (x, y)} relative to the window's root pane (the area a window
     * screenshot shows). The robot moves the real mouse, so a point outside could hit another window or
     * application and is always rejected. Inside, every showing window at that screen position counts (popups
     * and dialogs lie on top of their owner), and both the topmost component and the actual mouse receiver under
     * the point (including glass panes and layered panes) must not be denied in any of them.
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
        checkDenied("window", window);
        for (Window w : WindowInfo.showingWindows()) {
            Point p = new Point(screen);
            SwingUtilities.convertPointFromScreen(p, w);
            if (p.x >= 0 && p.y >= 0 && p.x < w.getWidth() && p.y < w.getHeight()) {
                checkDenied("component at " + (int) x + "," + (int) y,
                        SwingUtilities.getDeepestComponentAt(w, p.x, p.y));
                checkDenied("component at " + (int) x + "," + (int) y, mouseReceiver(w, p.x, p.y));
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
