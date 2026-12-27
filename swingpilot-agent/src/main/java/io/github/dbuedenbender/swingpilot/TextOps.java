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
import java.awt.event.KeyEvent;
import java.util.Map;
import javax.swing.JComboBox;
import javax.swing.text.BadLocationException;
import javax.swing.text.JTextComponent;

/** Edits, selects or copies a part of a text. */
final class TextOps {

    private TextOps() {
    }

    /**
     * {@code action} is required, because a forgotten one must not change the text. Offsets are 0-based, {@code end}
     * is exclusive and defaults to the text length; offsets behind the text mean its end.
     */
    static void textAction(Component c, Map<String, String> p) throws BadLocationException {
        String action = Params.req(p, "action");
        JTextComponent t = textComponent(c);
        Actions.requireEnabled(c);
        switch (action) {
            case "clear":
                requireEditable(t);
                t.requestFocusInWindow();
                t.setText("");
                break;
            case "append": {
                String value = Params.req(p, "value");
                requireEditable(t);
                t.requestFocusInWindow();
                t.getDocument().insertString(t.getDocument().getLength(), value, null);
                break;
            }
            case "selectAll":
                t.requestFocusInWindow();
                t.selectAll();
                break;
            case "selectRange": {
                int[] range = range(t, p);
                t.requestFocusInWindow();
                t.select(range[0], range[1]);
                break;
            }
            case "caret": {
                Params.req(p, "start");
                int at = range(t, p)[0];
                t.requestFocusInWindow();
                t.setCaretPosition(at);
                break;
            }
            case "replace": {
                String value = Params.req(p, "value");
                requireEditable(t);
                int[] range = range(t, p);
                t.requestFocusInWindow();
                t.select(range[0], range[1]);
                t.replaceSelection(value);
                break;
            }
            case "copy":
                requireCopyable(t);
                t.copy();
                break;
            case "cut":
                requireCopyable(t);
                requireEditable(t);
                t.requestFocusInWindow();
                t.cut();
                break;
            case "paste":
                requireEditable(t);
                t.requestFocusInWindow();
                t.paste();
                break;
            default:
                throw new SwingPilotException(400, Codes.INVALID_VALUE, "text action must be clear, append, selectAll, "
                        + "selectRange, caret, replace, copy, cut or paste, not '" + action + "'");
        }
        InputOps.dispatchKey(t, new KeyEvent(t, KeyEvent.KEY_RELEASED, System.currentTimeMillis(), 0,
                KeyEvent.VK_UNDEFINED, KeyEvent.CHAR_UNDEFINED));
    }

    private static JTextComponent textComponent(Component c) {
        Component text = c instanceof JComboBox && ((JComboBox<?>) c).isEditable()
                ? ((JComboBox<?>) c).getEditor().getEditorComponent() : c;
        if (!(text instanceof JTextComponent)) {
            throw new SwingPilotException(400, Codes.UNSUPPORTED_NODE, Selectors.typeName(c) + " is no text component");
        }
        return (JTextComponent) text;
    }

    private static void requireEditable(JTextComponent t) {
        if (!t.isEditable()) {
            throw new SwingPilotException(409, Codes.UNSUPPORTED_ACTION, "the text component is not editable");
        }
    }

    /** Not left to JPasswordField, which allows both with the client property JPasswordField.cutCopyAllowed. */
    private static void requireCopyable(JTextComponent t) {
        if (CellText.isSecretField(t)) {
            throw new SwingPilotException(403, Codes.NODE_DENIED, "copy and cut are disabled for password fields");
        }
        if (t.getSelectionStart() == t.getSelectionEnd()) {
            throw new SwingPilotException(409, Codes.ACTION_FAILED, "no text is selected; use selectAll or selectRange first");
        }
    }

    private static int[] range(JTextComponent t, Map<String, String> p) {
        int length = t.getDocument().getLength();
        int start = Params.bounded(p, "start", 0, 0, Integer.MAX_VALUE);
        int end = Params.bounded(p, "end", Integer.MAX_VALUE, 0, Integer.MAX_VALUE);
        if (end < start) {
            throw new SwingPilotException(400, Codes.INVALID_VALUE, "'end' must not be less than 'start'");
        }
        return new int[]{Math.min(start, length), Math.min(end, length)};
    }
}
