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

import java.awt.AWTException;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.GraphicsEnvironment;
import java.awt.KeyboardFocusManager;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Robot;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.event.AWTEventListener;
import java.awt.event.FocusEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.event.WindowEvent;
import java.awt.Dialog;
import java.io.File;
import java.lang.ref.WeakReference;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.swing.AbstractButton;
import javax.swing.DropMode;
import javax.swing.InputVerifier;
import javax.swing.JComponent;
import javax.swing.JList;
import javax.swing.JScrollBar;
import javax.swing.JSlider;
import javax.swing.JSplitPane;
import javax.swing.JTable;
import javax.swing.JTree;
import javax.swing.JViewport;
import javax.swing.KeyStroke;
import javax.swing.RootPaneContainer;
import javax.swing.SwingUtilities;
import javax.swing.plaf.basic.BasicSplitPaneDivider;
import javax.swing.table.JTableHeader;
import javax.swing.tree.TreePath;

/**
 * Mouse, keyboard and robot input. Events are dispatched directly to the target component, so they work while
 * the application window is in the background; the robot operations move the real mouse instead.
 */
final class InputOps {

    private static final Map<String, String> KEY_ALIASES = new HashMap<>();

    /** Last position of a {@code mode=user} mouse event, in window coordinates. */
    private static WeakReference<Window> lastUserWindow;
    private static Point lastUserPosition;

    /** Defaults when a request gives no mode; set by the endpoint from the clickMode/hoverMode settings. */
    private static volatile String defaultClickMode = "user";
    private static volatile String defaultHoverMode = "user";

    static {
        KEY_ALIASES.put("ESC", "ESCAPE");
        KEY_ALIASES.put("RETURN", "ENTER");
        KEY_ALIASES.put("DEL", "DELETE");
        KEY_ALIASES.put("INS", "INSERT");
        KEY_ALIASES.put("BACKSPACE", "BACK_SPACE");
        KEY_ALIASES.put("PGUP", "PAGE_UP");
        KEY_ALIASES.put("PAGEUP", "PAGE_UP");
        KEY_ALIASES.put("PGDN", "PAGE_DOWN");
        KEY_ALIASES.put("PAGEDOWN", "PAGE_DOWN");
        KEY_ALIASES.put("ARROW_UP", "UP");
        KEY_ALIASES.put("ARROW_DOWN", "DOWN");
        KEY_ALIASES.put("ARROW_LEFT", "LEFT");
        KEY_ALIASES.put("ARROW_RIGHT", "RIGHT");
    }

    private InputOps() {
    }

    static void setDefaultModes(String clickMode, String hoverMode) {
        defaultClickMode = clickMode;
        defaultHoverMode = hoverMode;
    }

    static void resetDefaultModes() {
        defaultClickMode = "user";
        defaultHoverMode = "user";
    }

    static String defaultClickMode() {
        return defaultClickMode;
    }

    static String defaultHoverMode() {
        return defaultHoverMode;
    }

    // ---------------------------------------------------------------- mouse

    /**
     * When the request gives no mode, the configured default applies ({@code mode=user} unless
     * {@code clickMode=fire} or {@code clickMode=mouse} restores the old default). {@code mode=fire} clicks
     * buttons and menu items through {@link AbstractButton#doClick}; other components, other buttons, double
     * clicks and modifiers use synthetic mouse events ({@code mode=mouse}). {@code mode=user} moves the focus to
     * the clicked component, then dispatches the events to the window at the component's point, so AWT picks the
     * receiver like a real mouse, and works while the window is in the background.
     */
    static Map<String, Object> click(final Map<String, String> p) {
        final int clicks = Math.max(1, Math.min(3, Params.intVal(p, "clicks", 1)));
        final int button = button(p.get("button"));
        final int modifiers = modifiers(p.get("modifiers"));
        String rawMode = p.get("mode");
        final String mode = rawMode == null || rawMode.trim().isEmpty()
                ? defaultClickMode : rawMode.trim().toLowerCase(Locale.ROOT);
        if (!mode.equals("fire") && !mode.equals("mouse") && !mode.equals("user")) {
            throw new SwingPilotException(400, Codes.INVALID_VALUE, "mode must be fire, mouse or user");
        }
        final boolean hasPoint = Params.has(p, "x") || Params.has(p, "y");
        final int x = Params.intVal(p, "x", -1);
        final int y = Params.intVal(p, "y", -1);
        return Params.action(p, new Edt.Action() {
            @Override
            public void run(Component c) {
                if (!c.isEnabled()) {
                    throw new SwingPilotException(409, Codes.NODE_DISABLED, "Component is disabled");
                }
                boolean plain = clicks == 1 && button == MouseEvent.BUTTON1 && modifiers == 0 && !hasPoint;
                int px = hasPoint ? x : c.getWidth() / 2;
                int py = hasPoint ? y : c.getHeight() / 2;
                if (mode.equals("fire") && plain && c instanceof AbstractButton) {
                    ((AbstractButton) c).doClick(0);
                } else if (mode.equals("user")) {
                    userClick(c, button, clicks, modifiers, px, py);
                } else {
                    mouseClick(c, button, clicks, modifiers, px, py);
                }
            }
        });
    }

    static void mouseClick(Component c, int button, int clicks, int modifiers, int x, int y) {
        int mask = modifiers | buttonMask(button);
        boolean secondary = button == MouseEvent.BUTTON3;
        // Windows reports the popup trigger on release, the other platforms on press
        boolean triggerOnRelease = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("windows");
        long now = System.currentTimeMillis();
        dispatch(c, new MouseEvent(c, MouseEvent.MOUSE_ENTERED, now, modifiers, x, y, 0, false, MouseEvent.NOBUTTON));
        for (int n = 1; n <= clicks; n++) {
            dispatch(c, new MouseEvent(c, MouseEvent.MOUSE_PRESSED, now, mask, x, y, n, secondary && !triggerOnRelease, button));
            dispatch(c, new MouseEvent(c, MouseEvent.MOUSE_RELEASED, now, modifiers, x, y, n, secondary && triggerOnRelease, button));
            dispatch(c, new MouseEvent(c, MouseEvent.MOUSE_CLICKED, now, modifiers, x, y, n, false, button));
        }
    }

    static void hover(Component c) {
        long now = System.currentTimeMillis();
        int x = c.getWidth() / 2;
        int y = c.getHeight() / 2;
        dispatch(c, new MouseEvent(c, MouseEvent.MOUSE_ENTERED, now, 0, x, y, 0, false, MouseEvent.NOBUTTON));
        dispatch(c, new MouseEvent(c, MouseEvent.MOUSE_MOVED, now, 0, x, y, 0, false, MouseEvent.NOBUTTON));
    }

    static void hover(Component c, String rawMode) {
        String mode = rawMode == null || rawMode.trim().isEmpty()
                ? defaultHoverMode : rawMode.trim().toLowerCase(Locale.ROOT);
        if (!mode.equals("mouse") && !mode.equals("user")) {
            throw new SwingPilotException(400, Codes.INVALID_VALUE, "hover mode must be mouse or user");
        }
        if (mode.equals("user")) {
            userHover(c, c.getWidth() / 2, c.getHeight() / 2);
        } else {
            hover(c);
        }
    }

    /**
     * Mouse click through the window at the point in the component, so AWT finds the receiver (including a parent
     * panel when the point is over a child that does not listen to mouse events).
     */
    static void userClick(Component c, int button, int clicks, int modifiers, int x, int y) {
        Window w = userWindow(c);
        Point p = userPoint(c, x, y, w);
        moveFocus(c, SwingUtilities.getDeepestComponentAt(w, p.x, p.y), w);
        leavePreviousWindow(w);
        int mask = modifiers | buttonMask(button);
        boolean secondary = button == MouseEvent.BUTTON3;
        // Windows reports the popup trigger on release, the other platforms on press
        boolean triggerOnRelease = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("windows");
        long now = System.currentTimeMillis();
        final AtomicBoolean modalOpened = new AtomicBoolean();
        AWTEventListener modalWatcher = new AWTEventListener() {
            @Override
            public void eventDispatched(java.awt.AWTEvent event) {
                if (event.getID() == WindowEvent.WINDOW_OPENED && event.getSource() instanceof Dialog
                        && ((Dialog) event.getSource()).isModal()) {
                    modalOpened.set(true);
                }
            }
        };
        Toolkit.getDefaultToolkit().addAWTEventListener(modalWatcher, java.awt.AWTEvent.WINDOW_EVENT_MASK);
        try {
            dispatchUser(w, new MouseEvent(w, MouseEvent.MOUSE_ENTERED, now, modifiers, p.x, p.y, 0, false,
                    MouseEvent.NOBUTTON));
            dispatchUser(w, new MouseEvent(w, MouseEvent.MOUSE_MOVED, now, modifiers, p.x, p.y, 0, false,
                    MouseEvent.NOBUTTON));
            for (int n = 1; n <= clicks; n++) {
                dispatchUser(w, new MouseEvent(w, MouseEvent.MOUSE_PRESSED, now, mask, p.x, p.y, n,
                        secondary && !triggerOnRelease, button));
                if (modalOpened.get()) {
                    break; // the release belongs to the dialog, not to the original window
                }
                dispatchUser(w, new MouseEvent(w, MouseEvent.MOUSE_RELEASED, now, modifiers, p.x, p.y, n,
                        secondary && triggerOnRelease, button));
                if (modalOpened.get()) {
                    break;
                }
                dispatchUser(w, new MouseEvent(w, MouseEvent.MOUSE_CLICKED, now, modifiers, p.x, p.y, n, false,
                        button));
                if (modalOpened.get()) {
                    break;
                }
            }
        } finally {
            Toolkit.getDefaultToolkit().removeAWTEventListener(modalWatcher);
        }
        rememberUserMouse(w, p);
    }

    /**
     * Moves the focus to the clicked component before the mouse events (and with them the button's action) run,
     * like a real mouse press does: the previous field's InputVerifier and the focus listeners run first. Also
     * works while the window is in the background. When the window has the focus, the focus events are dispatched
     * through the KeyboardFocusManager, which updates the focus owner and runs the verifier synchronously (a
     * requestFocusInWindow would only queue them). In the background the request updates the window's most recent
     * focus owner and validates the old field, and the focus events are dispatched to the components. If the
     * verifier refuses the change, the click is not executed and the error names the field that kept the focus.
     */
    private static void moveFocus(Component c, Component at, Window w) {
        Component target = clickFocusTarget(c, at);
        if (target == null) {
            return;
        }
        Component owner = currentFocusOwner(w);
        if (owner == target) {
            return;
        }
        if (realFocusOwner(w) != null) {
            if (!yieldsFocus(owner, target)) {
                throw focusRejected(target, owner);
            }
            KeyboardFocusManager kfm = KeyboardFocusManager.getCurrentKeyboardFocusManager();
            if (owner != null) {
                kfm.dispatchEvent(new FocusEvent(owner, FocusEvent.FOCUS_LOST, false, target));
            }
            kfm.dispatchEvent(new FocusEvent(target, FocusEvent.FOCUS_GAINED, false, owner));
            return;
        }
        // In a background window requestFocusInWindow returns false even when it accepts the request; it only
        // updates the window's most recent focus owner and does not dispatch the focus events.
        target.requestFocusInWindow();
        if (owner != null && w.getMostRecentFocusOwner() != target) {
            throw focusRejected(target, owner);
        }
        if (owner != null) {
            owner.dispatchEvent(new FocusEvent(owner, FocusEvent.FOCUS_LOST, false, target));
        }
        target.dispatchEvent(new FocusEvent(target, FocusEvent.FOCUS_GAINED, false, owner));
    }

    /** The source component's InputVerifier decides whether the focus may move to the target. */
    private static boolean yieldsFocus(Component owner, Component target) {
        if (!(owner instanceof JComponent) || !(target instanceof JComponent)) {
            return true;
        }
        JComponent source = (JComponent) owner;
        JComponent destination = (JComponent) target;
        if (!destination.getVerifyInputWhenFocusTarget()) {
            return true;
        }
        InputVerifier verifier = source.getInputVerifier();
        if (verifier == null) {
            return true;
        }
        try {
            // Java 9 added shouldYieldFocus(source, target); Java 7 only has the one-argument form.
            Method two = InputVerifier.class.getMethod("shouldYieldFocus", JComponent.class, JComponent.class);
            return ((Boolean) two.invoke(verifier, source, destination)).booleanValue();
        } catch (NoSuchMethodException e) {
            return verifier.shouldYieldFocus(source);
        } catch (IllegalAccessException e) {
            return verifier.shouldYieldFocus(source);
        } catch (InvocationTargetException e) {
            Throwable cause = e.getCause();
            if (cause instanceof RuntimeException) {
                throw (RuntimeException) cause;
            }
            if (cause instanceof Error) {
                throw (Error) cause;
            }
            throw new RuntimeException(cause);
        }
    }

    /** The component a real mouse press would focus: the component at the point, else its focusable ancestor up to the target. */
    private static Component clickFocusTarget(Component c, Component at) {
        if (at != null && related(c, at) && focusable(at)) {
            return at;
        }
        if (focusable(c)) {
            return c;
        }
        if (at != null && related(c, at)) {
            for (Component n = at.getParent(); n != null; n = n.getParent()) {
                if (focusable(n)) {
                    return n;
                }
                if (n == c) {
                    break;
                }
            }
        }
        return null;
    }

    private static boolean focusable(Component c) {
        return c != null && c.isShowing() && c.isEnabled() && c.isFocusable();
    }

    private static Component realFocusOwner(Window w) {
        Component owner = KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
        if (owner != null && (owner == w || SwingUtilities.getWindowAncestor(owner) == w)) {
            return owner;
        }
        return null;
    }

    private static Component currentFocusOwner(Window w) {
        Component owner = realFocusOwner(w);
        return owner != null ? owner : w.getMostRecentFocusOwner();
    }

    private static SwingPilotException focusRejected(Component target, Component kept) {
        List<Component> targets = Collections.singletonList(target);
        List<Component> keptList = kept == null ? Collections.<Component>emptyList() : Collections.singletonList(kept);
        Map<String, Object> details = new LinkedHashMap<>();
        if (kept != null) {
            details.put("focusOwner", Selectors.candidates(keptList, 1).get(0));
        }
        details.put("hint", "The click was not executed. Fix the value of the field that kept the focus or undo the "
                + "edit before clicking again.");
        String why = kept instanceof JComponent && ((JComponent) kept).getInputVerifier() != null
                ? "its InputVerifier refused the focus change"
                : "the focus could not move";
        String message = kept == null
                ? "The click was not executed: " + Selectors.describe(targets, 1) + " did not get the focus"
                        + " (the focus could not move)."
                : "The click was not executed: " + Selectors.describe(targets, 1) + " did not get the focus; "
                        + Selectors.describe(keptList, 1) + " kept the focus because " + why + ".";
        return new SwingPilotException(409, Codes.FOCUS_REJECTED, message, details);
    }

    static void userHover(Component c, int x, int y) {
        Window w = userWindow(c);
        Point p = userPoint(c, x, y, w);
        leavePreviousWindow(w);
        long now = System.currentTimeMillis();
        dispatchUser(w, new MouseEvent(w, MouseEvent.MOUSE_ENTERED, now, 0, p.x, p.y, 0, false,
                MouseEvent.NOBUTTON));
        dispatchUser(w, new MouseEvent(w, MouseEvent.MOUSE_MOVED, now, 0, p.x, p.y, 0, false,
                MouseEvent.NOBUTTON));
        rememberUserMouse(w, p);
    }

    private static Window userWindow(Component c) {
        Window w = c instanceof Window ? (Window) c : SwingUtilities.getWindowAncestor(c);
        if (w == null || !w.isShowing() || !c.isShowing()) {
            throw new SwingPilotException(409, Codes.NODE_HIDDEN,
                    "Component is not on screen; mode=user needs a showing window");
        }
        return w;
    }

    private static Point toWindow(Component c, int x, int y, Window w) {
        return c == w ? new Point(x, y) : SwingUtilities.convertPoint(c, x, y, w);
    }

    /**
     * Scrolls a target outside the visible area into view, then converts the point to window coordinates and
     * checks that a real mouse would reach the target there (the topmost component at the point is the target or
     * related to it, e.g. a child label of a clickable panel or the arrow button of a spinner). Before the
     * coverage check, the deny list is checked for the topmost component and for the actual mouse receiver at the
     * point (including glass panes, popups and layered panes), in the same event-thread step as the click or
     * hover.
     */
    private static Point userPoint(Component c, int x, int y, Window w) {
        scrollIntoView(c, x, y);
        Point p = toWindow(c, x, y, w);
        if (p.x < 0 || p.y < 0 || p.x >= w.getWidth() || p.y >= w.getHeight()) {
            throw new SwingPilotException(409, Codes.NODE_OFFSCREEN,
                    "Component is outside the visible area of its window at the click point");
        }
        Component top = SwingUtilities.getDeepestComponentAt(w, p.x, p.y);
        DenyList.checkDenied("component at " + p.x + "," + p.y, top);
        DenyList.checkDenied("component at " + p.x + "," + p.y, DenyList.mouseReceiver(w, p.x, p.y));
        if (c instanceof JComponent && !((JComponent) c).getVisibleRect().contains(x, y)) {
            throw new SwingPilotException(409, Codes.NODE_OFFSCREEN,
                    "Component is still outside the visible area after scrolling");
        }
        if (top == null) {
            throw new SwingPilotException(409, Codes.NODE_OFFSCREEN,
                    "Component is outside the visible area of its window at the click point");
        }
        if (!related(c, top)) {
            List<Component> covering = Collections.singletonList(top);
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("covering", Selectors.candidates(covering, 1).get(0));
            details.put("hint", "A real mouse would reach the covering component at this point, so a user could "
                    + "not do this. Close or move it, choose another target, or use swing_click mode=fire to "
                    + "trigger the component directly.");
            throw new SwingPilotException(409, Codes.NODE_COVERED,
                    Selectors.describe(Collections.singletonList(c), 1) + " is covered at the click point by "
                    + Selectors.describe(covering, 1) + "; a user could not click it there. Use swing_click "
                    + "mode=fire to trigger the component directly.", details);
        }
        return p;
    }

    /** Same component, or one contains the other (e.g. the target panel and a label inside it). */
    private static boolean related(Component target, Component top) {
        for (Component n = target; n != null; n = n.getParent()) {
            if (n == top) {
                return true;
            }
        }
        for (Component n = top; n != null; n = n.getParent()) {
            if (n == target) {
                return true;
            }
        }
        return false;
    }

    /**
     * Scrolls a target that is not visible at the point into view in every scroll pane around it. The target's
     * bounds are shown when they fit into the viewport; otherwise (e.g. a table that is itself the view) the point
     * is shown. Must be called on the EDT.
     */
    private static void scrollIntoView(Component c, int x, int y) {
        if (!(c instanceof JComponent)) {
            return;
        }
        Rectangle visible = ((JComponent) c).getVisibleRect();
        if (visible.contains(x, y)) {
            return;
        }
        for (Component node = c; node != null; node = node.getParent()) {
            Container parent = node.getParent();
            if (!(parent instanceof JViewport)) {
                continue;
            }
            JViewport viewport = (JViewport) parent;
            Component view = viewport.getView();
            if (view == null) {
                continue;
            }
            Rectangle rect;
            if (c == view) {
                rect = new Rectangle(x, y, 1, 1);
            } else {
                Rectangle bounds = c.getBounds();
                Dimension extent = viewport.getExtentSize();
                if (bounds.width <= extent.width && bounds.height <= extent.height) {
                    rect = SwingUtilities.convertRectangle(c.getParent(), bounds, view);
                } else {
                    Point point = SwingUtilities.convertPoint(c, x, y, view);
                    rect = new Rectangle(point.x, point.y, 1, 1);
                }
            }
            viewport.scrollRectToVisible(rect);
        }
    }

    /**
     * AWT remembers the component under the mouse per window. When the next event goes to another window, the
     * previous window still gets its exit event at the last remembered position.
     */
    private static void leavePreviousWindow(Window next) {
        Window previous = lastUserWindow == null ? null : lastUserWindow.get();
        if (previous == null || previous == next || lastUserPosition == null) {
            return;
        }
        if (!previous.isShowing()) {
            lastUserWindow = null;
            lastUserPosition = null;
            return;
        }
        Point old = new Point(lastUserPosition);
        dispatchUser(previous, new MouseEvent(previous, MouseEvent.MOUSE_EXITED, System.currentTimeMillis(), 0,
                old.x, old.y, 0, false, MouseEvent.NOBUTTON));
        lastUserWindow = null;
        lastUserPosition = null;
    }

    private static void rememberUserMouse(Window w, Point p) {
        lastUserWindow = new WeakReference<>(w);
        lastUserPosition = new Point(p);
    }

    private static void dispatchUser(Window w, MouseEvent e) {
        w.dispatchEvent(e);
    }

    private static void dispatch(Component c, java.awt.AWTEvent e) {
        c.dispatchEvent(e);
    }

    static int button(String raw) {
        String b = raw == null ? "PRIMARY" : raw.trim().toUpperCase(Locale.ROOT);
        switch (b) {
            case "PRIMARY": case "LEFT": return MouseEvent.BUTTON1;
            case "MIDDLE": return MouseEvent.BUTTON2;
            case "SECONDARY": case "RIGHT": return MouseEvent.BUTTON3;
            default: throw new SwingPilotException(400, Codes.INVALID_VALUE, "button must be PRIMARY, SECONDARY or MIDDLE");
        }
    }

    private static int buttonMask(int button) {
        return button == MouseEvent.BUTTON1 ? InputEvent.BUTTON1_DOWN_MASK
                : button == MouseEvent.BUTTON2 ? InputEvent.BUTTON2_DOWN_MASK : InputEvent.BUTTON3_DOWN_MASK;
    }

    /** "CTRL,SHIFT" or "CTRL+SHIFT" as extended modifier mask. */
    static int modifiers(String raw) {
        int mask = 0;
        if (Config.isBlank(raw)) {
            return mask;
        }
        for (String part : raw.split("[,+\\s]+")) {
            switch (part.trim().toUpperCase(Locale.ROOT)) {
                case "": break;
                case "SHIFT": mask |= InputEvent.SHIFT_DOWN_MASK; break;
                case "CTRL": case "CONTROL": mask |= InputEvent.CTRL_DOWN_MASK; break;
                case "ALT": mask |= InputEvent.ALT_DOWN_MASK; break;
                case "META": case "CMD": case "COMMAND": case "WIN": mask |= InputEvent.META_DOWN_MASK; break;
                case "ALTGR": case "ALT_GRAPH": mask |= InputEvent.ALT_GRAPH_DOWN_MASK; break;
                default: throw new SwingPilotException(400, Codes.INVALID_KEY, "unknown modifier '" + part + "'");
            }
        }
        return mask;
    }

    // ---------------------------------------------------------------- keyboard

    /** Key name as in KeyEvent without VK_ (ENTER, TAB, F2, A, 7), plus a few aliases (ESC, DEL, PGUP ...). */
    static KeyStroke keyStroke(String key, int modifiers) {
        if (Config.isBlank(key)) {
            throw new SwingPilotException(400, Codes.INVALID_KEY, "key is required");
        }
        String name = key.trim().toUpperCase(Locale.ROOT);
        if (name.startsWith("VK_")) {
            name = name.substring(3);
        }
        if (KEY_ALIASES.containsKey(name)) {
            name = KEY_ALIASES.get(name);
        }
        KeyStroke ks = name.matches("[A-Z0-9_]+") ? KeyStroke.getKeyStroke("pressed " + name) : null;
        if (ks == null) {
            throw new SwingPilotException(400, Codes.INVALID_KEY, "unknown key '" + key + "'. Use names like ENTER, "
                    + "TAB, ESCAPE, F2, DELETE, UP, A or 7");
        }
        return KeyStroke.getKeyStroke(ks.getKeyCode(), modifiers);
    }

    /** The character a key produces without ctrl/alt/meta, or CHAR_UNDEFINED. */
    static char typedChar(KeyStroke ks) {
        int m = ks.getModifiers();
        if ((m & (InputEvent.CTRL_DOWN_MASK | InputEvent.ALT_DOWN_MASK | InputEvent.META_DOWN_MASK)) != 0) {
            return KeyEvent.CHAR_UNDEFINED;
        }
        int code = ks.getKeyCode();
        boolean shift = (m & InputEvent.SHIFT_DOWN_MASK) != 0;
        if (code >= KeyEvent.VK_A && code <= KeyEvent.VK_Z) {
            char c = (char) ('a' + code - KeyEvent.VK_A);
            return shift ? Character.toUpperCase(c) : c;
        }
        if (code >= KeyEvent.VK_0 && code <= KeyEvent.VK_9 && !shift) {
            return (char) ('0' + code - KeyEvent.VK_0);
        }
        switch (code) {
            case KeyEvent.VK_SPACE: return ' ';
            case KeyEvent.VK_ENTER: return '\n';
            case KeyEvent.VK_TAB: return '\t';
            case KeyEvent.VK_BACK_SPACE: return '\b';
            case KeyEvent.VK_ESCAPE: return (char) 27;
            case KeyEvent.VK_DELETE: return (char) 127;
            default: return KeyEvent.CHAR_UNDEFINED;
        }
    }

    /**
     * KEY_PRESSED, KEY_TYPED (when the key produces a character) and KEY_RELEASED to the target. Callers check
     * {@link DenyList#checkKey} or {@link DenyList#checkText} first.
     */
    static void sendKey(Component target, KeyStroke ks) {
        for (KeyEvent e : keyEvents(target, ks)) {
            dispatchKey(target, e);
        }
    }

    static List<KeyEvent> keyEvents(Component target, KeyStroke ks) {
        long now = System.currentTimeMillis();
        int m = ks.getModifiers();
        char ch = typedChar(ks);
        List<KeyEvent> events = new ArrayList<>();
        events.add(new KeyEvent(target, KeyEvent.KEY_PRESSED, now, m, ks.getKeyCode(), ch));
        if (ch != KeyEvent.CHAR_UNDEFINED) {
            events.add(new KeyEvent(target, KeyEvent.KEY_TYPED, now, m, KeyEvent.VK_UNDEFINED, ch));
        }
        events.add(new KeyEvent(target, KeyEvent.KEY_RELEASED, now, m, ks.getKeyCode(), ch));
        return events;
    }

    /** One character as the keyboard would deliver it. Callers check {@link DenyList#checkText} first. */
    static void sendChar(Component target, char ch) {
        for (KeyEvent e : charEvents(target, ch)) {
            dispatchKey(target, e);
        }
    }

    static List<KeyEvent> charEvents(Component target, char ch) {
        long now = System.currentTimeMillis();
        int code = KeyEvent.getExtendedKeyCodeForChar(ch);
        int m = Character.isUpperCase(ch) ? InputEvent.SHIFT_DOWN_MASK : 0;
        List<KeyEvent> events = new ArrayList<>();
        events.add(new KeyEvent(target, KeyEvent.KEY_PRESSED, now, m, code, ch));
        events.add(new KeyEvent(target, KeyEvent.KEY_TYPED, now, m, KeyEvent.VK_UNDEFINED, ch));
        events.add(new KeyEvent(target, KeyEvent.KEY_RELEASED, now, m, code, ch));
        return events;
    }

    /**
     * Through the KeyboardFocusManager when the target can own the focus, so focus traversal (TAB) works as on
     * the keyboard. The manager drops key events for components that are not on screen (a hidden tab, or no
     * window at all); those get the event directly, without traversal.
     */
    static void dispatchKey(Component target, KeyEvent e) {
        if (target.isShowing() && target.isFocusable()) {
            target.dispatchEvent(e);
        } else {
            KeyboardFocusManager.getCurrentKeyboardFocusManager().redispatchEvent(target, e);
        }
    }

    static Map<String, Object> pressKey(Map<String, String> p) {
        return key(p, keyStroke(Params.req(p, "key"), modifiers(p.get("modifiers"))));
    }

    /** {@code keys=CTRL+S}: the last part is the key, the others are modifiers. */
    static Map<String, Object> hotkey(Map<String, String> p) {
        String keys = Params.req(p, "keys").trim();
        int plus = keys.lastIndexOf('+');
        String key = plus < 0 ? keys : keys.substring(plus + 1);
        return key(p, keyStroke(key, plus < 0 ? 0 : modifiers(keys.substring(0, plus))));
    }

    /**
     * Without a selector the key goes to the focus owner of the window ({@code window} parameter, default: the
     * focused window), so ENTER, ESCAPE, accelerators and mnemonics behave as on the keyboard.
     */
    private static Map<String, Object> key(final Map<String, String> p, final KeyStroke ks) {
        final long waitMs = Params.waitMs(p);
        return Edt.waitForTarget(waitMs, new Callable<Map<String, Object>>() {
            @Override
            public Map<String, Object> call() {
                Edt.Resolved resolved;
                if (Params.has(p, "selector")) {
                    try {
                        resolved = Edt.resolve(p.get("selector"), p.get("within"), p.get("nth"));
                    } catch (SwingPilotException e) {
                        if (Codes.NODE_NOT_FOUND.equals(e.code)) {
                            return Edt.waiting(Edt.Problem.of(e, "not-found"));
                        }
                        throw e;
                    }
                } else {
                    resolved = new Edt.Resolved(focusTarget(Selectors.window(p.get("window"))), 0);
                }
                Component target = resolved.component;
                DenyList.checkKey(target, ks);
                Edt.Problem problem = Edt.readiness(target,
                        Params.has(p, "selector") ? p.get("selector") : "focus owner");
                if (problem != null) {
                    return Edt.waiting(problem);
                }
                if (Params.has(p, "selector")) {
                    target.requestFocusInWindow();
                }
                sendKey(target, ks);
                Map<String, Object> result = new LinkedHashMap<>();
                result.put("status", "done");
                result.put("key", ks.toString());
                result.put("target", Selectors.path(target));
                resolved.warn(result);
                return result;
            }
        });
    }

    static Component focusTarget(Window w) {
        Component owner = KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
        if (owner != null && (owner == w || SwingUtilities.getWindowAncestor(owner) == w)) {
            return owner;
        }
        if (w.getMostRecentFocusOwner() != null) {
            return w.getMostRecentFocusOwner();
        }
        return w instanceof RootPaneContainer ? ((RootPaneContainer) w).getRootPane() : w;
    }

    // ---------------------------------------------------------------- drag

    /** A point on a component, used as the start or end of an in-JVM drag. */
    static final class DragPoint {
        final Component root;
        final Component anchor;
        final int x;
        final int y;
        final Map<String, Object> location;

        DragPoint(Component root, Component anchor, int x, int y) {
            this(root, anchor, x, y, null);
        }

        DragPoint(Component root, Component anchor, int x, int y, Map<String, Object> location) {
            this.root = root;
            this.anchor = anchor;
            this.x = x;
            this.y = y;
            this.location = location;
        }
    }

    /**
     * Drags inside the JVM: press, several drag steps and release are dispatched to the window, so AWT picks the
     * receivers like a real mouse and the drag works while the window is in the background. Source and target can
     * be selectors, with optional row, tree node, column header or pixel offsets. The answer reports the state
     * before and after (slider value, divider location, table column widths and order). Drag-enabled sources with
     * a {@code TransferHandler} use their transfer code automatically: the source creates the data, the target's
     * drop target receives enter, over and drop events at the real position, and {@code exportDone} runs with
     * the performed action or {@code NONE} after a rejected drop.
     */
    static Map<String, Object> drag(final Map<String, String> p) {
        final String filesRaw = FileDrag.raw(p);
        final boolean fileDrag = !Config.isBlank(filesRaw);
        final String sourceSel = firstParam(p, "source", "selector");
        if (fileDrag) {
            if (!Config.isBlank(sourceSel)) {
                throw new SwingPilotException(400, Codes.INVALID_VALUE,
                        "give either source or files, not both");
            }
            if (Config.isBlank(p.get("target"))) {
                throw new SwingPilotException(400, Codes.BAD_REQUEST, "file drops need a target selector");
            }
        } else if (Config.isBlank(sourceSel)) {
            throw new SwingPilotException(400, Codes.BAD_REQUEST, "parameter 'source' is required");
        }
        final String targetSel = p.get("target");
        if (!fileDrag && Config.isBlank(targetSel) && !hasTargetOffset(p)) {
            throw new SwingPilotException(400, Codes.BAD_REQUEST,
                    "give a target selector or a pixel offset (dx/dy or toX/toY)");
        }
        final String mode = p.get("mode") == null ? "user" : p.get("mode").trim().toLowerCase(Locale.ROOT);
        if (!mode.equals("user") && !mode.equals("window")) {
            throw new SwingPilotException(400, Codes.INVALID_VALUE, "drag mode must be user or window");
        }
        final String actionRaw = firstParam(p, "action", "dropAction");
        if (!Config.isBlank(actionRaw)) {
            TransferDrag.parseAction(actionRaw);
        }
        final int button = button(p.get("button"));
        final int modifiers = modifiers(p.get("modifiers"));
        final int steps = Math.max(1, Math.min(100, Params.intVal(p, "steps", 10)));
        final String sourceWithin = firstParam(p, "sourceWithin", "within");
        final String sourceNth = firstParam(p, "sourceNth", "nth");
        final long waitMs = Params.waitMs(p);
        final List<File> files = fileDrag ? FileDrag.resolve(filesRaw) : null;
        if (fileDrag) {
            return dragFiles(p, targetSel, waitMs, files);
        }
        return Edt.waitForTarget(waitMs, new Callable<Map<String, Object>>() {
            @Override
            public Map<String, Object> call() {
                Edt.Resolved source;
                try {
                    source = Edt.resolve(sourceSel, sourceWithin, sourceNth);
                } catch (SwingPilotException e) {
                    if (Codes.NODE_NOT_FOUND.equals(e.code)) {
                        return Edt.waiting(Edt.Problem.of(e, "not-found"));
                    }
                    throw e;
                }
                DenyList.checkDenied(sourceSel, source.component);
                Edt.Problem ready = Edt.readiness(source.component, sourceSel);
                if (ready != null) {
                    return Edt.waiting(ready);
                }
                Edt.Resolved target = null;
                if (!Config.isBlank(targetSel)) {
                    try {
                        target = Edt.resolve(targetSel, p.get("targetWithin"), p.get("targetNth"));
                    } catch (SwingPilotException e) {
                        if (Codes.NODE_NOT_FOUND.equals(e.code)) {
                            return Edt.waiting(Edt.Problem.of(e, "not-found"));
                        }
                        throw e;
                    }
                    DenyList.checkDenied(targetSel, target.component);
                    ready = Edt.readiness(target.component, targetSel);
                    if (ready != null) {
                        return Edt.waiting(ready);
                    }
                }
                Window w = userWindow(source.component);
                DragPoint from = dragPoint(source.component, p, true);
                Point start = userPoint(from.anchor, from.x, from.y, w);
                Component sourceTop = SwingUtilities.getDeepestComponentAt(w, start.x, start.y);

                Point end;
                DragPoint to = null;
                if (target != null) {
                    Window tw = userWindow(target.component);
                    if (tw != w) {
                        throw new SwingPilotException(400, Codes.INVALID_VALUE,
                                "source and target must be in the same window");
                    }
                    to = dragPoint(target.component, p, false);
                    scrollIntoView(to.anchor, to.x, to.y);
                    if (to.anchor instanceof JComponent
                            && !((JComponent) to.anchor).getVisibleRect().contains(to.x, to.y)) {
                        throw new SwingPilotException(409, Codes.NODE_OFFSCREEN,
                                "Target is still outside the visible area after scrolling");
                    }
                    Point base = toWindow(to.anchor, to.x, to.y, w);
                    end = new Point(base.x + offset(p, "dx", "offsetX", "deltaX"),
                            base.y + offset(p, "dy", "offsetY", "deltaY"));
                    checkWindowPoint(to.anchor, end, w, true, "target");
                } else {
                    String absX = firstParam(p, "toX", "x2", "targetX");
                    String absY = firstParam(p, "toY", "y2", "targetY");
                    if (!Config.isBlank(absX) || !Config.isBlank(absY)) {
                        int tx = Config.isBlank(absX) ? from.x : Integer.parseInt(absX.trim());
                        int ty = Config.isBlank(absY) ? from.y : Integer.parseInt(absY.trim());
                        Point abs = toWindow(from.root, tx, ty, w);
                        end = abs;
                    } else {
                        end = new Point(start.x + offset(p, "dx", "offsetX", "deltaX"),
                                start.y + offset(p, "dy", "offsetY", "deltaY"));
                    }
                    checkWindowPoint(from.root, end, w, false, "target");
                }
                // The deny check runs for every point of the path before the first event, so a rejected drag
                // leaves no trace in the application.
                for (int i = 1; i < steps; i++) {
                    int x = (int) Math.round(start.x + (end.x - start.x) * (double) i / steps);
                    int y = (int) Math.round(start.y + (end.y - start.y) * (double) i / steps);
                    DenyList.checkDenied("drag point " + x + "," + y, SwingUtilities.getDeepestComponentAt(w, x, y));
                    DenyList.checkDenied("drag point " + x + "," + y, DenyList.mouseReceiver(w, x, y));
                }
                Component transferSource = findTransferSource(sourceTop);
                Map<String, Object> before = dragState(source.component);
                Map<String, Object> transfer = null;
                if (transferSource != null) {
                    transfer = TransferDrag.drag(p, source.component,
                            target == null ? null : target.component, (JComponent) transferSource, w, start,
                            end, steps);
                } else {
                    moveFocus(from.anchor, sourceTop, w);
                    leavePreviousWindow(w);
                    int mask = modifiers | buttonMask(button);
                    long now = System.currentTimeMillis();
                    dispatchUser(w, new MouseEvent(w, MouseEvent.MOUSE_ENTERED, now, modifiers, start.x, start.y, 0,
                            false, MouseEvent.NOBUTTON));
                    dispatchUser(w, new MouseEvent(w, MouseEvent.MOUSE_MOVED, now, modifiers, start.x, start.y, 0,
                            false, MouseEvent.NOBUTTON));
                    dispatchUser(w, new MouseEvent(w, MouseEvent.MOUSE_PRESSED, now, mask, start.x, start.y, 1,
                            false, button));
                    for (int i = 1; i <= steps; i++) {
                        int x = (int) Math.round(start.x + (end.x - start.x) * (double) i / steps);
                        int y = (int) Math.round(start.y + (end.y - start.y) * (double) i / steps);
                        dispatchUser(w, new MouseEvent(w, MouseEvent.MOUSE_DRAGGED, now + i, mask, x, y, 0, false,
                                MouseEvent.NOBUTTON));
                    }
                    dispatchUser(w, new MouseEvent(w, MouseEvent.MOUSE_RELEASED, now + steps + 1, modifiers, end.x,
                            end.y, 1, false, button));
                    rememberUserMouse(w, end);
                }
                Map<String, Object> after = dragState(source.component);
                Map<String, Object> result = new LinkedHashMap<>();
                result.put("status", "done");
                result.put("node", NodeInfo.info(source.component));
                result.put("before", before);
                result.put("after", after);
                result.put("changed", !before.equals(after));
                Object beforeValue = primaryStateValue(before);
                Object afterValue = primaryStateValue(after);
                if (beforeValue != null) {
                    result.put("beforeValue", beforeValue);
                }
                if (afterValue != null) {
                    result.put("afterValue", afterValue);
                }
                result.put("steps", steps);
                result.put("from", pointInfo(start));
                result.put("to", pointInfo(end));
                if (from.location != null) {
                    result.put("sourceLocation", from.location);
                }
                if (to != null && to.location != null) {
                    result.put("targetLocation", to.location);
                }
                if (transfer != null) {
                    result.putAll(transfer);
                }
                source.warn(result);
                return result;
            }
        });
    }

    /** Drops validated local files on a target component through its TransferHandler. */
    private static Map<String, Object> dragFiles(final Map<String, String> p, final String targetSel,
            long waitMs, final List<File> files) {
        return Edt.waitForTarget(waitMs, new Callable<Map<String, Object>>() {
            @Override
            public Map<String, Object> call() {
                Edt.Resolved target;
                try {
                    target = Edt.resolve(targetSel, p.get("targetWithin"), p.get("targetNth"));
                } catch (SwingPilotException e) {
                    if (Codes.NODE_NOT_FOUND.equals(e.code)) {
                        return Edt.waiting(Edt.Problem.of(e, "not-found"));
                    }
                    throw e;
                }
                DenyList.checkDenied(targetSel, target.component);
                Edt.Problem ready = Edt.readiness(target.component, targetSel);
                if (ready != null) {
                    return Edt.waiting(ready);
                }
                Window w = userWindow(target.component);
                DragPoint to = dragPoint(target.component, p, false);
                scrollIntoView(to.anchor, to.x, to.y);
                if (to.anchor instanceof JComponent
                        && !((JComponent) to.anchor).getVisibleRect().contains(to.x, to.y)) {
                    throw new SwingPilotException(409, Codes.NODE_OFFSCREEN,
                            "Target is still outside the visible area after scrolling");
                }
                Point base = toWindow(to.anchor, to.x, to.y, w);
                Point end = new Point(base.x + offset(p, "dx", "offsetX", "deltaX"),
                        base.y + offset(p, "dy", "offsetY", "deltaY"));
                checkWindowPoint(to.anchor, end, w, true, "target");
                Map<String, Object> before = dragState(target.component);
                Map<String, Object> transfer = TransferDrag.dragFiles(files, p, target.component, w, end);
                Map<String, Object> after = dragState(target.component);
                Map<String, Object> result = new LinkedHashMap<>();
                result.put("status", "done");
                result.put("files", FileDrag.paths(files));
                result.put("node", NodeInfo.info(target.component));
                result.put("before", before);
                result.put("after", after);
                result.put("changed", !before.equals(after));
                Object beforeValue = primaryStateValue(before);
                Object afterValue = primaryStateValue(after);
                if (beforeValue != null) {
                    result.put("beforeValue", beforeValue);
                }
                if (afterValue != null) {
                    result.put("afterValue", afterValue);
                }
                result.put("to", pointInfo(end));
                if (to.location != null) {
                    result.put("targetLocation", to.location);
                }
                result.putAll(transfer);
                target.warn(result);
                return result;
            }
        });
    }

    private static Map<String, Object> pointInfo(Point p) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("x", p.x);
        m.put("y", p.y);
        return m;
    }

    /** The drag-enabled component under the press with a TransferHandler, or null for the mouse drag path. */
    private static Component findTransferSource(Component top) {
        for (Component n = top; n != null; n = n.getParent()) {
            if (!(n instanceof JComponent)) {
                continue;
            }
            JComponent jc = (JComponent) n;
            if (dragEnabled(jc) && jc.getTransferHandler() != null) {
                return jc;
            }
        }
        return null;
    }

    /** JVM's getDragEnabled is on JTable, JList, JTree and JTextComponent, not on JComponent; ask by reflection. */
    private static boolean dragEnabled(Component c) {
        try {
            Method method = c.getClass().getMethod("getDragEnabled");
            if (method.getReturnType() == Boolean.TYPE) {
                return ((Boolean) method.invoke(c)).booleanValue();
            }
        } catch (NoSuchMethodException e) {
            return false;
        } catch (IllegalAccessException e) {
            return false;
        } catch (InvocationTargetException e) {
            return false;
        }
        return false;
    }

    /** Checks window bounds, the deny list at the topmost component and the arrow receiver, and optionally coverage. */
    private static void checkWindowPoint(Component anchor, Point p, Window w, boolean requireRelated, String what) {
        if (p.x < 0 || p.y < 0 || p.x >= w.getWidth() || p.y >= w.getHeight()) {
            throw new SwingPilotException(409, Codes.NODE_OFFSCREEN,
                    "Component is outside the visible area of its window at the " + what + " point");
        }
        Component top = SwingUtilities.getDeepestComponentAt(w, p.x, p.y);
        DenyList.checkDenied("component at " + p.x + "," + p.y, top);
        DenyList.checkDenied("component at " + p.x + "," + p.y, DenyList.mouseReceiver(w, p.x, p.y));
        if (top == null) {
            throw new SwingPilotException(409, Codes.NODE_OFFSCREEN,
                    "Component is outside the visible area of its window at the " + what + " point");
        }
        if (requireRelated && !related(anchor, top)) {
            List<Component> covering = Collections.singletonList(top);
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("covering", Selectors.candidates(covering, 1).get(0));
            details.put("hint", "A real mouse would reach the covering component at this point. Close or move it, "
                    + "or choose another target.");
            throw new SwingPilotException(409, Codes.NODE_COVERED,
                    Selectors.describe(Collections.singletonList(anchor), 1) + " is covered at the " + what
                            + " point by " + Selectors.describe(covering, 1), details);
        }
    }

    static DragPoint dragPoint(Component root, Map<String, String> p, boolean source) {
        int centerX = root.getWidth() / 2;
        int centerY = root.getHeight() / 2;
        String position = source ? "on" : dropPosition(p);
        if (source) {
            String px = firstParam(p, "x1", "x", "sourceX", "fromX");
            String py = firstParam(p, "y1", "y", "sourceY", "fromY");
            if (px != null || py != null) {
                return new DragPoint(root, root,
                        px == null ? centerX : Integer.parseInt(px.trim()),
                        py == null ? centerY : Integer.parseInt(py.trim()));
            }
        } else {
            String tx = firstParam(p, "targetX", "toX", "x2");
            String ty = firstParam(p, "targetY", "toY", "y2");
            if (tx != null || ty != null) {
                return new DragPoint(root, root,
                        tx == null ? centerX : Integer.parseInt(tx.trim()),
                        ty == null ? centerY : Integer.parseInt(ty.trim()));
            }
        }
        if (root instanceof JTree) {
            JTree tree = (JTree) root;
            String value = source ? firstParam(p, "sourceNode", "treeNode", "node", "value")
                    : firstParam(p, "targetNode", "targetValue");
            String index = source ? firstParam(p, "sourceIndex", "treeIndex", "index")
                    : firstParam(p, "targetIndex");
            if (!Config.isBlank(value) || !Config.isBlank(index)) {
                if (!source) {
                    requireTargetPosition(root, position, DropMode.USE_SELECTION, DropMode.ON,
                            DropMode.ON_OR_INSERT, DropMode.INSERT);
                }
                TreePath path = Actions.treePath(tree, Config.isBlank(value) ? null : value,
                        Config.isBlank(index) ? null : index);
                tree.scrollPathToVisible(path);
                Rectangle bounds = tree.getPathBounds(path);
                if (bounds == null) {
                    throw new SwingPilotException(404, Codes.TREE_ITEM_NOT_FOUND,
                            "Tree node is not visible after scrolling to it");
                }
                int x = bounds.x + Math.max(1, bounds.width / 2);
                int y;
                if ("before".equals(position)) {
                    y = bounds.y;
                } else if ("after".equals(position)) {
                    y = bounds.y + Math.max(0, bounds.height - 1);
                } else {
                    y = bounds.y + bounds.height / 2;
                }
                Map<String, Object> location = location("treeNode");
                location.put("path", treePathLabel(tree, path));
                location.put("position", position);
                location.put("insert", Boolean.valueOf(!"on".equals(position)));
                TreePath parent = path.getParentPath();
                if (parent != null && !"on".equals(position)) {
                    int childIndex = tree.getModel().getIndexOfChild(parent.getLastPathComponent(),
                            path.getLastPathComponent());
                    if (childIndex >= 0) {
                        location.put("parent", treePathLabel(tree, parent));
                        location.put("insertIndex", Integer.valueOf("after".equals(position) ? childIndex + 1
                                : childIndex));
                    }
                }
                return new DragPoint(root, tree, x, y, location);
            }
        }
        if (root instanceof JList) {
            JList<?> list = (JList<?>) root;
            String value = source ? firstParam(p, "sourceValue", "sourceItem", "listValue", "value")
                    : firstParam(p, "targetValue", "targetItem");
            String index = source ? firstParam(p, "sourceIndex", "index")
                    : firstParam(p, "targetIndex");
            if (!Config.isBlank(value) || !Config.isBlank(index)) {
                if (!source) {
                    requireTargetPosition(root, position, DropMode.USE_SELECTION, DropMode.ON,
                            DropMode.ON_OR_INSERT, DropMode.INSERT);
                }
                List<String> items = new ArrayList<>();
                for (int i = 0; i < list.getModel().getSize(); i++) {
                    items.add(CellText.listText(list, i));
                }
                int row = Actions.pick(items, Config.isBlank(value) ? null : value,
                        Config.isBlank(index) ? null : index, "item");
                list.ensureIndexIsVisible(row);
                Rectangle bounds = list.getCellBounds(row, row);
                if (bounds == null) {
                    throw new SwingPilotException(404, Codes.ITEM_NOT_FOUND, "List row " + row + " has no bounds");
                }
                int x;
                int y;
                if ("on".equals(position)) {
                    x = bounds.x + bounds.width / 2;
                    y = bounds.y + bounds.height / 2;
                } else if (list.getLayoutOrientation() == JList.HORIZONTAL_WRAP) {
                    y = bounds.y + bounds.height / 2;
                    boolean ltr = list.getComponentOrientation().isLeftToRight();
                    if ("before".equals(position)) {
                        x = ltr ? bounds.x : bounds.x + Math.max(0, bounds.width - 1);
                    } else {
                        x = ltr ? bounds.x + Math.max(0, bounds.width - 1) : bounds.x;
                    }
                } else {
                    x = bounds.x + bounds.width / 2;
                    if ("before".equals(position)) {
                        y = bounds.y;
                    } else {
                        y = bounds.y + Math.max(0, bounds.height - 1);
                    }
                }
                Map<String, Object> location = location("listItem");
                location.put("index", Integer.valueOf(row));
                location.put("value", items.get(row));
                location.put("position", position);
                location.put("insert", Boolean.valueOf(!"on".equals(position)));
                location.put("insertIndex", Integer.valueOf("after".equals(position) ? row + 1 : row));
                return new DragPoint(root, list, x, y, location);
            }
        }
        if (root instanceof JTable) {
            JTable table = (JTable) root;
            String headerColumn = source ? firstParam(p, "sourceColumnHeader", "columnHeader", "headerColumn")
                    : firstParam(p, "targetColumnHeader");
            String rowRaw = source ? firstParam(p, "sourceRow", "row") : firstParam(p, "targetRow");
            String columnRaw = source ? firstParam(p, "sourceColumn", "column") : firstParam(p, "targetColumn");
            if (!Config.isBlank(headerColumn) || (!Config.isBlank(columnRaw) && Config.isBlank(rowRaw))) {
                String name = !Config.isBlank(headerColumn) ? headerColumn : columnRaw;
                JTableHeader header = table.getTableHeader();
                if (header == null) {
                    throw new SwingPilotException(409, Codes.UNSUPPORTED_ACTION, "The table has no column header");
                }
                if (!header.isShowing()) {
                    throw new SwingPilotException(409, Codes.NODE_HIDDEN, "The table column header is not showing");
                }
                Rectangle rect = header.getHeaderRect(TableOps.column(table, name));
                return new DragPoint(root, header, rect.x + Math.max(0, rect.width - 1),
                        rect.y + rect.height / 2);
            }
            if (!Config.isBlank(rowRaw)) {
                if (!source) {
                    requireTargetPosition(root, position, DropMode.USE_SELECTION, DropMode.ON,
                            DropMode.ON_OR_INSERT, DropMode.ON_OR_INSERT_ROWS, DropMode.INSERT, DropMode.INSERT_ROWS);
                }
                int row = TableOps.row(table, rowRaw);
                int column = !Config.isBlank(columnRaw) ? TableOps.column(table, columnRaw) : 0;
                Rectangle cell = table.getCellRect(row, column, false);
                table.scrollRectToVisible(cell);
                int x = cell.x + cell.width / 2;
                int y;
                if ("before".equals(position)) {
                    y = cell.y;
                } else if ("after".equals(position)) {
                    y = cell.y + Math.max(0, cell.height - 1);
                } else {
                    y = cell.y + cell.height / 2;
                }
                Map<String, Object> location = location("tableCell");
                location.put("row", Integer.valueOf(row));
                location.put("column", CellText.headerText(table, column));
                location.put("value", CellText.cellText(table, row, column));
                location.put("position", position);
                location.put("insert", Boolean.valueOf(!"on".equals(position)));
                location.put("insertIndex", Integer.valueOf("after".equals(position) ? row + 1 : row));
                return new DragPoint(root, table, x, y, location);
            }
        }
        if (root instanceof JTableHeader) {
            JTableHeader header = (JTableHeader) root;
            String columnRaw = source
                    ? firstParam(p, "sourceColumnHeader", "columnHeader", "headerColumn", "sourceColumn", "column")
                    : firstParam(p, "targetColumnHeader", "targetColumn", "column");
            if (!Config.isBlank(columnRaw) && header.getTable() != null) {
                Rectangle rect = header.getHeaderRect(TableOps.column(header.getTable(), columnRaw));
                return new DragPoint(root, header, rect.x + Math.max(0, rect.width - 1),
                        rect.y + rect.height / 2);
            }
        }
        if (!source && !"on".equals(position)) {
            throw new SwingPilotException(400, Codes.INVALID_VALUE,
                    "targetPosition " + position + " needs a JList, JTable or JTree target, not "
                            + Selectors.typeName(root));
        }
        if (root instanceof JSplitPane) {
            JSplitPane split = (JSplitPane) root;
            int location = split.getDividerLocation();
            int size = Math.max(1, split.getDividerSize());
            if (split.getOrientation() == JSplitPane.HORIZONTAL_SPLIT) {
                return new DragPoint(root, split,
                        clamp(location + size / 2, 0, Math.max(0, split.getWidth() - 1)),
                        clamp(split.getHeight() / 2, 0, Math.max(0, split.getHeight() - 1)));
            }
            return new DragPoint(root, split,
                    clamp(split.getWidth() / 2, 0, Math.max(0, split.getWidth() - 1)),
                    clamp(location + size / 2, 0, Math.max(0, split.getHeight() - 1)));
        }
        if (root instanceof BasicSplitPaneDivider) {
            return new DragPoint(root, root, clamp(centerX, 0, Math.max(0, root.getWidth() - 1)),
                    clamp(centerY, 0, Math.max(0, root.getHeight() - 1)));
        }
        if (root instanceof JSlider) {
            Point thumb = sliderPoint((JSlider) root);
            return new DragPoint(root, root, thumb.x, thumb.y);
        }
        return new DragPoint(root, root, centerX, centerY);
    }

    /** Target drop position: on an element (default), before/after it (between elements), or between (before). */
    private static String dropPosition(Map<String, String> p) {
        String raw = firstParam(p, "targetPosition", "position", "dropPosition");
        if (Config.isBlank(raw)) {
            return "on";
        }
        String value = raw.trim().toLowerCase(Locale.ROOT);
        if ("on".equals(value) || "item".equals(value) || "cell".equals(value) || "node".equals(value)) {
            return "on";
        }
        if ("before".equals(value) || "above".equals(value) || "between".equals(value)) {
            return "before";
        }
        if ("after".equals(value) || "below".equals(value)) {
            return "after";
        }
        throw new SwingPilotException(400, Codes.INVALID_VALUE,
                "targetPosition must be on, before, after or between, not '" + raw + "'");
    }

    /**
     * A list, table or tree drop location only exists in the component's DropMode. Check before the drag so an
     * impossible position fails with a clear reason rather than becoming a different location.
     */
    private static void requireTargetPosition(Component c, String position,
            DropMode... supportedModes) {
        DropMode mode = null;
        if (c instanceof JList) {
            mode = ((JList<?>) c).getDropMode();
        } else if (c instanceof JTable) {
            mode = ((JTable) c).getDropMode();
        } else if (c instanceof JTree) {
            mode = ((JTree) c).getDropMode();
        }
        DropMode actual = mode == null ? DropMode.USE_SELECTION : mode;
        if (!"on".equals(position)) {
            if (actual == DropMode.ON_OR_INSERT || actual == DropMode.INSERT
                    || actual == DropMode.INSERT_ROWS || actual == DropMode.ON_OR_INSERT_ROWS) {
                return;
            }
            throw new SwingPilotException(409, Codes.UNSUPPORTED_ACTION,
                    "A " + position + " drop on " + Selectors.typeName(c) + " needs DropMode INSERT or "
                            + "ON_OR_INSERT, but it is " + actual);
        }
        for (DropMode allowed : supportedModes) {
            if (actual == allowed && actual != DropMode.INSERT && actual != DropMode.INSERT_ROWS) {
                return;
            }
        }
        throw new SwingPilotException(409, Codes.UNSUPPORTED_ACTION,
                "A drop on an element needs a DropMode that allows it, but " + Selectors.typeName(c) + " has "
                        + actual);
    }

    private static Map<String, Object> location(String kind) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("kind", kind);
        return m;
    }

    private static String treePathLabel(JTree tree, TreePath path) {
        StringBuilder label = new StringBuilder();
        TreePath prefix = new TreePath(path.getPathComponent(0));
        for (int i = 0; i < path.getPathCount(); i++) {
            if (i > 0) {
                prefix = prefix.pathByAddingChild(path.getPathComponent(i));
                label.append(" > ");
            }
            int row = tree.getRowForPath(prefix);
            label.append(row >= 0 ? CellText.treeText(tree, row) : String.valueOf(path.getPathComponent(i)));
        }
        return label.toString();
    }

    private static Point sliderPoint(JSlider slider) {
        int width = slider.getWidth();
        int height = slider.getHeight();
        int min = slider.getMinimum();
        int max = slider.getMaximum();
        double ratio = max == min ? 0.5 : (double) (slider.getValue() - min) / (max - min);
        if (slider.getInverted()) {
            ratio = 1.0 - ratio;
        }
        if (slider.getOrientation() == JSlider.VERTICAL) {
            int inset = Math.min(12, Math.max(0, height / 4));
            int y = (int) Math.round(inset + ratio * Math.max(0, height - 2 * inset));
            return new Point(clamp(width / 2, 0, Math.max(0, width - 1)),
                    clamp(y, 0, Math.max(0, height - 1)));
        }
        int inset = Math.min(12, Math.max(0, width / 4));
        int x = (int) Math.round(inset + ratio * Math.max(0, width - 2 * inset));
        return new Point(clamp(x, 0, Math.max(0, width - 1)),
                clamp(height / 2, 0, Math.max(0, height - 1)));
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private static boolean hasTargetOffset(Map<String, String> p) {
        for (String name : new String[]{"dx", "dy", "offsetX", "offsetY", "deltaX", "deltaY", "toX", "toY",
                "x2", "y2", "targetX", "targetY"}) {
            if (Params.has(p, name)) {
                return true;
            }
        }
        return false;
    }

    private static int offset(Map<String, String> p, String... names) {
        String raw = firstParam(p, names);
        return Config.isBlank(raw) ? 0 : Integer.parseInt(raw.trim());
    }

    private static String firstParam(Map<String, String> p, String... names) {
        for (String name : names) {
            if (Params.has(p, name)) {
                return p.get(name);
            }
        }
        return null;
    }

    /** Value, divider position and table columns before and after a drag. Must run on the EDT. */
    private static Map<String, Object> dragState(Component c) {
        Component target = c;
        if (c instanceof JTableHeader && ((JTableHeader) c).getTable() != null) {
            target = ((JTableHeader) c).getTable();
        } else if (c instanceof BasicSplitPaneDivider && c.getParent() instanceof JSplitPane) {
            target = c.getParent();
        }
        Map<String, Object> m = new LinkedHashMap<>();
        if (target instanceof JTable) {
            JTable table = (JTable) target;
            List<Map<String, Object>> columns = new ArrayList<>();
            List<String> order = new ArrayList<>();
            Map<String, Object> widths = new LinkedHashMap<>();
            for (int col = 0; col < table.getColumnCount(); col++) {
                String header = CellText.headerText(table, col);
                int width = table.getColumnModel().getColumn(col).getWidth();
                Map<String, Object> column = new LinkedHashMap<>();
                column.put("text", header);
                column.put("width", width);
                columns.add(column);
                order.add(header);
                widths.put(header, width);
            }
            m.put("columns", columns);
            m.put("columnOrder", order);
            m.put("columnWidths", widths);
        } else if (target instanceof JSplitPane) {
            JSplitPane split = (JSplitPane) target;
            m.put("dividerLocation", split.getDividerLocation());
            m.put("orientation", split.getOrientation() == JSplitPane.HORIZONTAL_SPLIT ? "HORIZONTAL" : "VERTICAL");
        } else if (target instanceof JSlider) {
            JSlider slider = (JSlider) target;
            m.put("value", slider.getValue());
            m.put("min", slider.getMinimum());
            m.put("max", slider.getMaximum());
        } else if (target instanceof JScrollBar) {
            JScrollBar bar = (JScrollBar) target;
            m.put("value", bar.getValue());
            m.put("min", bar.getMinimum());
            m.put("max", bar.getMaximum());
        } else if (target instanceof JList) {
            JList<?> list = (JList<?>) target;
            List<String> items = new ArrayList<>();
            for (int i = 0; i < list.getModel().getSize(); i++) {
                items.add(CellText.listText(list, i));
            }
            m.put("items", items);
            m.put("rowCount", list.getModel().getSize());
            m.put("selectedIndex", list.getSelectedIndex());
        } else {
            Object value = NodeInfo.value(target);
            if (value != null) {
                m.put("value", value);
            }
            Map<String, Object> bounds = new LinkedHashMap<>();
            bounds.put("x", target.getX());
            bounds.put("y", target.getY());
            bounds.put("width", target.getWidth());
            bounds.put("height", target.getHeight());
            m.put("bounds", bounds);
        }
        return m;
    }

    private static Object primaryStateValue(Map<String, Object> state) {
        if (state.containsKey("value")) {
            return state.get("value");
        }
        return state.get("dividerLocation");
    }

    // ---------------------------------------------------------------- robot

    /**
     * The deny check and the robot action run in one event-thread step, so the receiver cannot change between
     * them. The robot moves the real mouse, so nothing else may be changing the UI meanwhile.
     */
    static Map<String, Object> robotClick(Map<String, String> p) {
        Params.req(p, "x");
        Params.req(p, "y");
        final double x = Params.doubleParam(p, "x", Double.NaN);
        final double y = Params.doubleParam(p, "y", Double.NaN);
        final String window = p.get("window");
        return Edt.query(new Callable<Map<String, Object>>() {
            @Override
            public Map<String, Object> call() {
                Point screen = DenyList.checkPoint(Selectors.window(window), x, y);
                Robot robot = robot();
                robot.mouseMove(screen.x, screen.y);
                robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
                robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
                return done();
            }
        });
    }

    static Map<String, Object> robotDrag(Map<String, String> p) {
        for (String k : new String[]{"x1", "y1", "x2", "y2"}) {
            Params.req(p, k);
        }
        final String window = p.get("window");
        final double x1 = Params.doubleParam(p, "x1", Double.NaN);
        final double y1 = Params.doubleParam(p, "y1", Double.NaN);
        final double x2 = Params.doubleParam(p, "x2", Double.NaN);
        final double y2 = Params.doubleParam(p, "y2", Double.NaN);
        return Edt.query(new Callable<Map<String, Object>>() {
            @Override
            public Map<String, Object> call() {
                final int steps = 10;
                Window w = Selectors.window(window);
                Point from = DenyList.checkPoint(w, x1, y1);
                Point to = DenyList.checkPoint(w, x2, y2);
                for (int i = 1; i < steps; i++) {
                    double t = (double) i / steps;
                    DenyList.checkPoint(w, x1 + (x2 - x1) * t, y1 + (y2 - y1) * t);
                }
                Robot robot = robot();
                robot.mouseMove(from.x, from.y);
                robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
                for (int i = 1; i <= steps; i++) {
                    robot.mouseMove(from.x + (to.x - from.x) * i / steps, from.y + (to.y - from.y) * i / steps);
                    robot.delay(15);
                }
                robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
                return done();
            }
        });
    }

    private static Robot robot() {
        if (GraphicsEnvironment.isHeadless()) {
            throw new SwingPilotException(409, Codes.ACTION_FAILED, "no screen for the robot (headless JVM)");
        }
        try {
            Robot robot = new Robot();
            robot.setAutoDelay(20);
            return robot;
        } catch (AWTException e) {
            throw new SwingPilotException(409, Codes.ACTION_FAILED, "robot not available: " + e.getMessage());
        }
    }

    private static Map<String, Object> done() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("status", "done");
        return result;
    }
}
