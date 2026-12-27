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
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import javax.swing.Action;
import javax.swing.JComponent;
import javax.swing.KeyStroke;
import javax.swing.text.JTextComponent;

/** Which keys become a step of their own, and under which name. */
final class RecorderKeys {

    /** Where the key arrives; text and selections are recorded by their result, not by their keys. */
    enum Place { TEXT, SENSITIVE_TEXT, CHOICE, OTHER }

    private static final int COMMAND = InputEvent.CTRL_DOWN_MASK | InputEvent.ALT_DOWN_MASK | InputEvent.META_DOWN_MASK;
    private static final int ANY = COMMAND | InputEvent.SHIFT_DOWN_MASK | InputEvent.ALT_GRAPH_DOWN_MASK;

    private RecorderKeys() {
    }

    /** Name that {@link InputOps#keyStroke} resolves to the same key, or null. */
    static String name(int code) {
        String text = String.valueOf(KeyStroke.getKeyStroke(code, 0));
        String name = text.substring(text.lastIndexOf(' ') + 1);
        try {
            return InputOps.keyStroke(name, 0).getKeyCode() == code ? name : null;
        } catch (SwingPilotException e) {
            return null;
        }
    }

    /** "CTRL,SHIFT", or null without modifiers. */
    static String modifiers(int mask) {
        StringBuilder sb = new StringBuilder();
        append(sb, mask, InputEvent.CTRL_DOWN_MASK, "CTRL");
        append(sb, mask, InputEvent.SHIFT_DOWN_MASK, "SHIFT");
        append(sb, mask, InputEvent.ALT_DOWN_MASK, "ALT");
        append(sb, mask, InputEvent.META_DOWN_MASK, "META");
        return sb.length() == 0 ? null : sb.toString();
    }

    private static void append(StringBuilder sb, int mask, int bit, String name) {
        if ((mask & bit) != 0) {
            sb.append(sb.length() == 0 ? "" : ",").append(name);
        }
    }

    static boolean isPlain(KeyEvent e, int code) {
        return e.getKeyCode() == code && (e.getModifiersEx() & ANY) == 0;
    }

    /** SHIFT, CTRL and the like, and keys without a code (dead keys, input methods). */
    static boolean isModifier(int code) {
        switch (code) {
            case KeyEvent.VK_UNDEFINED: case KeyEvent.VK_SHIFT: case KeyEvent.VK_CONTROL: case KeyEvent.VK_ALT:
            case KeyEvent.VK_ALT_GRAPH: case KeyEvent.VK_META: case KeyEvent.VK_WINDOWS: case KeyEvent.VK_CAPS_LOCK:
            case KeyEvent.VK_NUM_LOCK: case KeyEvent.VK_SCROLL_LOCK:
                return true;
            default:
                return false;
        }
    }

    /** Whether a key without a character of its own can still change the text of a field. */
    static boolean canEdit(KeyEvent e) {
        int code = e.getKeyCode();
        boolean command = (e.getModifiersEx() & (InputEvent.CTRL_DOWN_MASK | InputEvent.META_DOWN_MASK)) != 0;
        return !(isNavigation(code) || isFunctionKey(code) || code == KeyEvent.VK_ENTER || code == KeyEvent.VK_ESCAPE
                || code == KeyEvent.VK_TAB || command && (code == KeyEvent.VK_A || code == KeyEvent.VK_C));
    }

    /** Whether the component's own key bindings take the key, so that nothing else in the window reacts to it. */
    static boolean isBound(Component c, int condition, KeyStroke key) {
        return c instanceof JComponent && ((JComponent) c).getInputMap(condition).get(key) != null;
    }

    /** Whether the key opened or closed the list of a combo box or the editor of a tree item, and nothing else. */
    static boolean onlyOpens(Component c, KeyStroke key, boolean before, boolean after) {
        return before != after && (isBound(c, JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT, key)
                || isBound(c, JComponent.WHEN_FOCUSED, key));
    }

    /** Whether the key edits text by one of Swing's own actions, e.g. CTRL+H; the text is recorded then. */
    static boolean isTextAction(JTextComponent field, KeyStroke key) {
        Object name = field.getInputMap(JComponent.WHEN_FOCUSED).get(key);
        Action action = name == null ? null : field.getActionMap().get(name);
        return action != null && action.getClass().getName().startsWith("javax.swing.");
    }

    static boolean isFunctionKey(int code) {
        return code >= KeyEvent.VK_F1 && code <= KeyEvent.VK_F12 || code >= KeyEvent.VK_F13 && code <= KeyEvent.VK_F24;
    }

    static boolean opensContextMenu(KeyEvent e) {
        return e.getKeyCode() == KeyEvent.VK_CONTEXT_MENU || e.getKeyCode() == KeyEvent.VK_F10 && e.isShiftDown();
    }

    static boolean isNavigation(int code) {
        switch (code) {
            case KeyEvent.VK_UP: case KeyEvent.VK_DOWN: case KeyEvent.VK_LEFT: case KeyEvent.VK_RIGHT:
            case KeyEvent.VK_KP_UP: case KeyEvent.VK_KP_DOWN: case KeyEvent.VK_KP_LEFT: case KeyEvent.VK_KP_RIGHT:
            case KeyEvent.VK_HOME: case KeyEvent.VK_END: case KeyEvent.VK_PAGE_UP: case KeyEvent.VK_PAGE_DOWN:
                return true;
            default:
                return false;
        }
    }

    /**
     * {@code mac}: there ALT alone produces characters. Windows reports AltGr as CTRL+ALT, so a key with both
     * can be a typed character such as @ and must never become a step where text is entered.
     */
    static boolean isStep(KeyEvent e, Place place, boolean mac) {
        int code = e.getKeyCode();
        int m = e.getModifiersEx();
        boolean ctrlAlt = (m & InputEvent.CTRL_DOWN_MASK) != 0 && (m & InputEvent.ALT_DOWN_MASK) != 0;
        if (isModifier(code) || (m & InputEvent.ALT_GRAPH_DOWN_MASK) != 0 || code == KeyEvent.VK_TAB
                || opensContextMenu(e)) {
            return false;
        }
        boolean printable = e.getKeyChar() != KeyEvent.CHAR_UNDEFINED && !Character.isISOControl(e.getKeyChar());
        boolean text = place == Place.TEXT || place == Place.SENSITIVE_TEXT;
        if (ctrlAlt && (text || printable) || mac && printable && (m & (InputEvent.CTRL_DOWN_MASK | InputEvent.META_DOWN_MASK)) == 0) {
            return false;
        }
        if (code == KeyEvent.VK_ENTER || code == KeyEvent.VK_ESCAPE || isFunctionKey(code)) {
            return true;
        }
        if (place == Place.SENSITIVE_TEXT) {
            return false;
        }
        boolean command = (m & COMMAND) != 0;
        if (code == KeyEvent.VK_DELETE || code == KeyEvent.VK_INSERT) {
            return !text;
        }
        if (text && (code == KeyEvent.VK_BACK_SPACE || isNumpadCode(code, m)) || place != Place.OTHER
                && (isNavigation(code) || code == KeyEvent.VK_SPACE || isEditingShortcut(code, m))) {
            return false;
        }
        return command;
    }

    private static boolean isNumpadCode(int code, int modifiers) {
        return (modifiers & InputEvent.ALT_DOWN_MASK) != 0 && code >= KeyEvent.VK_NUMPAD0 && code <= KeyEvent.VK_NUMPAD9;
    }

    private static boolean isEditingShortcut(int code, int modifiers) {
        return (modifiers & (InputEvent.CTRL_DOWN_MASK | InputEvent.META_DOWN_MASK)) != 0
                && (code == KeyEvent.VK_A || code == KeyEvent.VK_C || code == KeyEvent.VK_V || code == KeyEvent.VK_X
                || code == KeyEvent.VK_Z || code == KeyEvent.VK_Y);
    }
}
