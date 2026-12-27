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

import java.awt.AWTEvent;
import java.awt.Component;
import java.awt.EventQueue;
import java.awt.KeyboardFocusManager;
import java.awt.Point;
import java.awt.event.FocusEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import javax.swing.text.JTextComponent;

/** Input as a person's, i.e. events without SwingPilot's mark. Works for components without a window. */
final class UserInput {

    /** In the past: a time that SwingPilot's own events of an earlier test can have would make this input its own. */
    private static long when = System.currentTimeMillis() - 24 * 60 * 60 * 1000L;

    private UserInput() {
    }

    /** Runs outside of Edt, whose tasks count as SwingPilot's own. */
    static void onEdt(Runnable r) throws Exception {
        EventQueue.invokeAndWait(r);
    }

    static void settle() throws Exception {
        for (int i = 0; i < 3; i++) {
            onEdt(new Runnable() {
                @Override
                public void run() {
                }
            });
        }
    }

    private static void send(final Component c, final AWTEvent e) throws Exception {
        onEdt(new Runnable() {
            @Override
            public void run() {
                if (e instanceof MouseEvent) {
                    c.dispatchEvent(e);
                } else {
                    KeyboardFocusManager.getCurrentKeyboardFocusManager().redispatchEvent(c, e);
                }
            }
        });
    }

    static synchronized void mouse(Component c, int id, int x, int y, int button, int clicks, int modifiers) throws Exception {
        int mask = id == MouseEvent.MOUSE_PRESSED ? java.awt.event.InputEvent.getMaskForButton(button) : 0;
        send(c, new MouseEvent(c, id, ++when, modifiers | mask, x, y, clicks, false, button));
    }

    /** Time of the latest event. */
    static synchronized long when() {
        return when;
    }

    static void click(Component c, int x, int y, int clicks, int modifiers) throws Exception {
        for (int n = 1; n <= clicks; n++) {
            mouse(c, MouseEvent.MOUSE_PRESSED, x, y, 1, n, modifiers);
            mouse(c, MouseEvent.MOUSE_RELEASED, x, y, 1, n, modifiers);
            mouse(c, MouseEvent.MOUSE_CLICKED, x, y, 1, n, modifiers);
        }
        settle();
    }

    static void click(Component c) throws Exception {
        click(c, 2, 2, 1, 0);
    }

    static void click(Component c, Point p) throws Exception {
        click(c, p.x, p.y, 1, 0);
    }

    static synchronized void key(Component c, int code, int modifiers, char ch) throws Exception {
        send(c, new KeyEvent(c, KeyEvent.KEY_PRESSED, ++when, modifiers, code, ch));
        if (ch != KeyEvent.CHAR_UNDEFINED) {
            send(c, new KeyEvent(c, KeyEvent.KEY_TYPED, ++when, modifiers, KeyEvent.VK_UNDEFINED, ch));
        }
        send(c, new KeyEvent(c, KeyEvent.KEY_RELEASED, ++when, modifiers, code, ch));
        settle();
    }

    /** Through the event queue to the focus owner; accelerators need a key event as the queue's current event. */
    static synchronized void postKey(Component focused, int code, int modifiers, char ch) throws Exception {
        EventQueue queue = java.awt.Toolkit.getDefaultToolkit().getSystemEventQueue();
        queue.postEvent(new KeyEvent(focused, KeyEvent.KEY_PRESSED, ++when, modifiers, code, ch));
        queue.postEvent(new KeyEvent(focused, KeyEvent.KEY_TYPED, ++when, modifiers, KeyEvent.VK_UNDEFINED, ch));
        queue.postEvent(new KeyEvent(focused, KeyEvent.KEY_RELEASED, ++when, modifiers, code, ch));
        settle();
    }

    static void key(Component c, int code) throws Exception {
        key(c, code, 0, KeyEvent.CHAR_UNDEFINED);
    }

    static void enter(Component c) throws Exception {
        key(c, KeyEvent.VK_ENTER, 0, '\n');
    }

    /** At the end of the text, where a click behind it would put the caret. */
    static void type(final Component c, String text) throws Exception {
        onEdt(new Runnable() {
            @Override
            public void run() {
                JTextComponent t = (JTextComponent) c;
                t.setCaretPosition(t.getDocument().getLength());
            }
        });
        for (char ch : text.toCharArray()) {
            key(c, KeyEvent.getExtendedKeyCodeForChar(ch), 0, ch);
        }
    }

    static void focusLost(Component c, boolean temporary) throws Exception {
        send(c, new FocusEvent(c, FocusEvent.FOCUS_LOST, temporary));
        settle();
    }

    static Map<String, Object> call(final UserRecorder recorder, final String action) {
        return Edt.query(new Callable<Map<String, Object>>() {
            @Override
            public Map<String, Object> call() {
                String id = (String) recorder.status().get("recordingId");
                switch (action) {
                    case "start": return recorder.start("test");
                    case "pause": return recorder.pause(id);
                    case "resume": return recorder.resume(id);
                    case "stop": return recorder.stop(id);
                    case "discard": return recorder.discard(id);
                    default: return recorder.status();
                }
            }
        });
    }

    /** Steps as compact lines: {@code swing_click {selector=saveButton}}. */
    static String steps(Map<String, Object> result) {
        StringBuilder sb = new StringBuilder();
        for (Object o : (List<?>) result.get("steps")) {
            Map<?, ?> step = (Map<?, ?>) o;
            sb.append(sb.length() == 0 ? "" : "\n").append(step.get("tool")).append(' ').append(step.get("args"));
        }
        return sb.toString();
    }
}
