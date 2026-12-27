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
import java.awt.Dialog;
import java.awt.GraphicsEnvironment;
import java.awt.KeyboardFocusManager;
import java.awt.Point;
import java.awt.Robot;
import java.awt.Window;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.text.DecimalFormatSymbols;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.AbstractButton;
import javax.swing.Action;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JList;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.JTree;
import javax.swing.KeyStroke;
import javax.swing.RootPaneContainer;
import javax.swing.SwingUtilities;
import javax.swing.text.DefaultEditorKit;
import javax.swing.text.JTextComponent;
import javax.swing.text.TextAction;

/**
 * Mouse, keyboard and robot input. Events are dispatched directly to the target component, so they work while
 * the application window is in the background; the robot operations move the real mouse instead.
 */
final class InputOps {

    private static final Map<String, String> KEY_ALIASES = new HashMap<>();
    /** Names in the action maps of text components: from the editor kit, and from TransferHandler. */
    private static final List<Object> COPY_ACTIONS = Arrays.<Object>asList(DefaultEditorKit.copyAction,
            DefaultEditorKit.cutAction, "copy", "cut");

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

    // ---------------------------------------------------------------- mouse

    /**
     * {@code mode=fire} (default) clicks buttons and menu items through {@link AbstractButton#doClick}; other
     * components, other buttons, double clicks and modifiers use synthetic mouse events ({@code mode=mouse}).
     */
    static Map<String, Object> click(final Map<String, String> p) {
        final int clicks = Params.bounded(p, "clicks", 1, 1, 3);
        final int button = button(p.get("button"));
        final int modifiers = modifiers(p.get("modifiers"));
        final String mode = p.get("mode") == null ? "fire" : p.get("mode").trim().toLowerCase(Locale.ROOT);
        if (!mode.equals("fire") && !mode.equals("mouse")) {
            throw new SwingPilotException(400, Codes.INVALID_VALUE, "mode must be fire or mouse");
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
                if (mode.equals("fire") && plain && c instanceof AbstractButton) {
                    ((AbstractButton) c).doClick(0);
                } else {
                    if (hasPoint && button == MouseEvent.BUTTON1) {
                        TableOps.endEditAt(c, press(c, button, clicks, modifiers, x, y));
                    }
                    mouseClick(c, button, clicks, modifiers, hasPoint ? x : c.getWidth() / 2, hasPoint ? y : c.getHeight() / 2);
                }
            }
        });
    }

    static MouseEvent press(Component c, int button, int clicks, int modifiers, int x, int y) {
        return new MouseEvent(c, MouseEvent.MOUSE_PRESSED, System.currentTimeMillis(), modifiers | buttonMask(button), x, y,
                clicks, false, button);
    }

    static void mouseClick(Component c, int button, int clicks, int modifiers, int x, int y) {
        int mask = modifiers | buttonMask(button);
        boolean secondary = button == MouseEvent.BUTTON3;
        // Windows reports the popup trigger on release, the other platforms on press
        boolean triggerOnRelease = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("windows");
        long now = System.currentTimeMillis();
        // the last click first, because a double click can start an editor that the first click does not start
        EventGuard.checkMouse(c, press(c, button, clicks, modifiers, x, y));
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

    /** Every synthetic mouse event goes through here, so the deny list also covers what lies under the point. */
    static void dispatch(Component c, MouseEvent e) {
        int id = e.getID();
        // these belong to the press before them and go where it went
        if (id != MouseEvent.MOUSE_RELEASED && id != MouseEvent.MOUSE_CLICKED && id != MouseEvent.MOUSE_DRAGGED) {
            EventGuard.checkMouse(c, e);
        }
        InputOrigin.mark(e);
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
        if (code >= KeyEvent.VK_NUMPAD0 && code <= KeyEvent.VK_NUMPAD9) {
            return (char) ('0' + code - KeyEvent.VK_NUMPAD0);
        }
        switch (code) {
            case KeyEvent.VK_ADD: return '+';
            case KeyEvent.VK_SUBTRACT: return '-';
            case KeyEvent.VK_MULTIPLY: return '*';
            case KeyEvent.VK_DIVIDE: return '/';
            // a comma on German keyboards; the locale decides as well how the application parses it
            case KeyEvent.VK_DECIMAL: return DecimalFormatSymbols.getInstance().getDecimalSeparator();
            case KeyEvent.VK_SPACE: return ' ';
            case KeyEvent.VK_ENTER: return '\n';
            case KeyEvent.VK_TAB: return '\t';
            case KeyEvent.VK_BACK_SPACE: return '\b';
            case KeyEvent.VK_ESCAPE: return (char) 27;
            case KeyEvent.VK_DELETE: return (char) 127;
            default: return KeyEvent.CHAR_UNDEFINED;
        }
    }

    /** KEY_PRESSED, KEY_TYPED (when the key produces a character) and KEY_RELEASED to the target. True when the press
     * or the release was consumed; text components consume every typed event, so that one says nothing. */
    static boolean sendKey(Component c, KeyStroke ks) {
        Component target = ks.getKeyCode() == KeyEvent.VK_ENTER ? enterTarget(c) : c;
        char ch = typedChar(ks);
        DenyList.checkKey(target, ks);
        refuseSecretCopy(target, DenyList.strokes(ks, ch));
        long now = System.currentTimeMillis();
        int m = ks.getModifiers();
        KeyEvent pressed = new KeyEvent(target, KeyEvent.KEY_PRESSED, now, m, ks.getKeyCode(), ch);
        dispatchKey(target, pressed);
        if (ch != KeyEvent.CHAR_UNDEFINED) {
            dispatchKey(target, new KeyEvent(target, KeyEvent.KEY_TYPED, now, m, KeyEvent.VK_UNDEFINED, ch));
        }
        KeyEvent released = new KeyEvent(target, KeyEvent.KEY_RELEASED, now, m, ks.getKeyCode(), ch);
        dispatchKey(target, released);
        return pressed.isConsumed() || released.isConsumed();
    }

    /**
     * The editor of an editable combo box, where the keyboard focus is. Sent to the box itself, ENTER would press the
     * default button without selecting the typed text.
     */
    private static Component enterTarget(Component c) {
        Component editor = c instanceof JComboBox && ((JComboBox<?>) c).isEditable()
                ? ((JComboBox<?>) c).getEditor().getEditorComponent() : null;
        return editor instanceof JTextComponent ? editor : c;
    }

    /** Not left to JPasswordField, which allows both with the client property JPasswordField.cutCopyAllowed. */
    private static void refuseSecretCopy(Component target, List<KeyStroke> strokes) {
        refuseSecretSelectionCopy(target, strokes);
        if (!(target instanceof JTextComponent) || !CellText.isSecretField(target)) {
            return;
        }
        JTextComponent field = (JTextComponent) target;
        for (KeyStroke key : strokes) {
            Object binding = field.getInputMap().get(key);
            Action action = binding == null ? null : field.getActionMap().get(binding);
            if (COPY_ACTIONS.contains(binding) || action != null && COPY_ACTIONS.contains(action.getValue(Action.NAME))) {
                throw new SwingPilotException(403, Codes.NODE_DENIED, "copy and cut are disabled for password fields");
            }
        }
    }

    /** Tables, lists and trees copy the values of their model, also of cells that show {@code ***}. */
    private static void refuseSecretSelectionCopy(Component target, List<KeyStroke> strokes) {
        for (KeyStroke key : strokes) {
            // like Swing: the first component from the target upwards that has an enabled action for the key gets it
            for (Component c = target; c instanceof JComponent; c = c.getParent()) {
                JComponent owner = (JComponent) c;
                Object binding = c == target ? owner.getInputMap(JComponent.WHEN_FOCUSED).get(key) : null;
                Action action = binding == null ? null : owner.getActionMap().get(binding);
                if (action == null || !action.isEnabled()) {
                    binding = owner.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).get(key);
                    action = binding == null ? null : owner.getActionMap().get(binding);
                }
                if (action == null || !action.isEnabled()) {
                    continue;
                }
                if ((c instanceof JTable || c instanceof JList || c instanceof JTree)
                        && (COPY_ACTIONS.contains(binding) || COPY_ACTIONS.contains(action.getValue(Action.NAME)))
                        && CellText.isSelectionSecret(c)) {
                    throw new SwingPilotException(403, Codes.NODE_DENIED, "copy and cut are disabled while the selection "
                            + "contains a password cell; nothing was copied");
                }
                break;
            }
        }
    }

    /** The key that {@link #sendChar} presses for a character. */
    static KeyStroke charKey(char ch) {
        return KeyStroke.getKeyStroke(KeyEvent.getExtendedKeyCodeForChar(ch),
                Character.isUpperCase(ch) ? InputEvent.SHIFT_DOWN_MASK : 0);
    }

    /** One character as the keyboard would deliver it. */
    static void sendChar(Component target, char ch) {
        long now = System.currentTimeMillis();
        int code = charKey(ch).getKeyCode();
        int m = Character.isUpperCase(ch) ? InputEvent.SHIFT_DOWN_MASK : 0;
        dispatchKey(target, new KeyEvent(target, KeyEvent.KEY_PRESSED, now, m, code, ch));
        dispatchKey(target, new KeyEvent(target, KeyEvent.KEY_TYPED, now, m, KeyEvent.VK_UNDEFINED, ch));
        dispatchKey(target, new KeyEvent(target, KeyEvent.KEY_RELEASED, now, m, code, ch));
    }

    /**
     * Through the KeyboardFocusManager when the target can own the focus, so focus traversal (TAB) works as on
     * the keyboard. The manager drops key events for components that are not on screen (a hidden tab, or no
     * window at all); those get the event directly, without traversal.
     */
    static void dispatchKey(Component target, KeyEvent e) {
        InputOrigin.mark(e);
        JTextComponent before = FOCUSED_TEXT.get();
        if (e.getID() != KeyEvent.KEY_PRESSED || e.getKeyCode() != KeyEvent.VK_ENTER || target == before
                || !(target instanceof JTextField)) {
            dispatch(target, e);
            return;
        }
        JTextComponent receiver = (JTextField) target;
        markFocused(receiver);
        if (FOCUSED_TEXT.get() != receiver) {
            DenyList.checkDenied("text field that had the focus last", FOCUSED_TEXT.get());
        }
        try {
            dispatch(target, e);
        } finally {
            if (before != null && FOCUSED_TEXT.get() == receiver && !receiver.isFocusOwner()) {
                markFocused(before);
            }
        }
    }

    /**
     * ENTER in a JTextField fires the text component that had the focus last, not the one that got the key, so the
     * action of another field would run. Swing keeps it where only its own focus listener writes it.
     */
    private static final class FocusedText extends TextAction {
        private static final long serialVersionUID = 1L;

        FocusedText() {
            super("swingpilot-focused-text");
        }

        JTextComponent get() {
            return getFocusedComponent();
        }

        @Override
        public void actionPerformed(java.awt.event.ActionEvent e) {
            // only read
        }
    }

    private static final FocusedText FOCUSED_TEXT = new FocusedText();

    private static void markFocused(JTextComponent t) {
        for (java.awt.event.FocusListener l : t.getFocusListeners()) {
            if (l.getClass().getName().startsWith("javax.swing.text.JTextComponent$")) {
                l.focusGained(new java.awt.event.FocusEvent(t, java.awt.event.FocusEvent.FOCUS_GAINED));
            }
        }
    }

    private static void dispatch(Component target, KeyEvent e) {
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
     * focused window, or the open modal dialog), so ENTER, ESCAPE, accelerators and mnemonics behave as on the keyboard.
     * A key for a password field is marked {@code redacted}, so a recorder can keep it out of a plan. A pending
     * answer says {@code redacted=false} only for a checked target; a key that still waits may be part of a password.
     */
    private static Map<String, Object> key(final Map<String, String> p, final KeyStroke ks) {
        // set before the key is sent, so that a pending answer has it too
        final AtomicReference<Map<String, Object>> secret = new AtomicReference<>();
        final AtomicBoolean checked = new AtomicBoolean();
        Map<String, Object> answer = Edt.interact(new Callable<Map<String, Object>>() {
            @Override
            public Map<String, Object> call() {
                Component target;
                if (Params.has(p, "selector")) {
                    target = Selectors.find(p.get("selector"), p.get("within"), p.get("nth"));
                } else {
                    target = focusTarget(Selectors.window(p.get("window")));
                }
                DenyList.checkKey(target, ks);
                if (Params.has(p, "selector")) {
                    target.requestFocusInWindow();
                }
                secret.set(secretMark(target, ks));
                checked.set(true);
                Dialog blocker = Modality.blocker(Modality.windowOf(target));
                boolean hide = CellText.receivesSecret(target);
                try {
                    sendKey(target, ks);
                } catch (SwingPilotException e) {
                    throw e;
                } catch (RuntimeException | Error e) {
                    // the key can have moved the focus to a password cell
                    if (hide || CellText.receivesSecret(target)) {
                        throw Params.secretFailure(e);
                    }
                    throw e;
                }
                Map<String, Object> result = new LinkedHashMap<>();
                result.put("status", "done");
                result.put("key", ks.toString());
                result.put("target", Selectors.path(target));
                Modality.report(result, blocker);
                return result;
            }
        });
        if ("pending".equals(answer.get("status"))) {
            answer.put("redacted", !checked.get());
            answer.put("key", ks.toString());
        }
        if (secret.get() != null) {
            answer.putAll(secret.get());
        }
        return answer;
    }

    /**
     * Tells a recorder that the key is part of a password: {@code redacted} and, when the target is the field itself,
     * its {@code node}. A table passes the key on to the editor of its lead cell. Null for other targets.
     */
    private static Map<String, Object> secretMark(Component target, KeyStroke ks) {
        Map<String, Object> mark = new LinkedHashMap<>();
        if (CellText.isSecretField(target)) {
            Map<String, Object> node = Edt.pendingNode(target);
            node.put("redacted", true);
            mark.put("node", node);
        } else if (!(target instanceof JTable) || !typesIntoSecretCell((JTable) target)) {
            return null;
        }
        mark.put("redacted", true);
        mark.put("key", ks.toString());
        mark.put("target", Selectors.path(target));
        return mark;
    }

    private static boolean typesIntoSecretCell(JTable table) {
        int row = table.isEditing() ? table.getEditingRow() : table.getSelectionModel().getLeadSelectionIndex();
        int column = table.isEditing() ? table.getEditingColumn()
                : table.getColumnModel().getSelectionModel().getLeadSelectionIndex();
        return row >= 0 && row < table.getRowCount() && column >= 0 && column < table.getColumnCount()
                && (table.isEditing() || table.isCellEditable(row, column)) && CellText.isSecret(table, row, column);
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

    // ---------------------------------------------------------------- robot

    static Map<String, Object> robotClick(Map<String, String> p) {
        Params.req(p, "x");
        Params.req(p, "y");
        final double x = Params.doubleParam(p, "x", Double.NaN);
        final double y = Params.doubleParam(p, "y", Double.NaN);
        final String window = p.get("window");
        Point screen = screenPoint(window, x, y, true);
        Robot robot = robot();
        InputOrigin.robotStarts();
        try {
            robot.mouseMove(screen.x, screen.y);
            robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
            robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
        } finally {
            InputOrigin.robotEnds();
        }
        return done();
    }

    static Map<String, Object> robotDrag(Map<String, String> p) {
        for (String k : new String[]{"x1", "y1", "x2", "y2"}) {
            Params.req(p, k);
        }
        String window = p.get("window");
        Point from = screenPoint(window, Params.doubleParam(p, "x1", Double.NaN),
                Params.doubleParam(p, "y1", Double.NaN), true);
        Point to = screenPoint(window, Params.doubleParam(p, "x2", Double.NaN),
                Params.doubleParam(p, "y2", Double.NaN), false);
        Robot robot = robot();
        InputOrigin.robotStarts();
        try {
            robot.mouseMove(from.x, from.y);
            robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
            int steps = 10;
            for (int i = 1; i <= steps; i++) {
                robot.mouseMove(from.x + (to.x - from.x) * i / steps, from.y + (to.y - from.y) * i / steps);
                robot.delay(15);
            }
            robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
        } finally {
            InputOrigin.robotEnds();
        }
        return done();
    }

    /** Checked on the EDT; the robot itself runs on the HTTP thread, because it waits for the screen. */
    private static Point screenPoint(final String window, final double x, final double y, final boolean press) {
        return Edt.query(new Callable<Point>() {
            @Override
            public Point call() {
                return DenyList.checkPoint(Selectors.window(window), x, y, press);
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
