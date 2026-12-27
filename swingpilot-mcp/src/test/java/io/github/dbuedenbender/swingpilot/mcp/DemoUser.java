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
package io.github.dbuedenbender.swingpilot.mcp;

import io.github.dbuedenbender.swingpilot.SwingPilotAgent;

import java.awt.AWTEvent;
import java.awt.Component;
import java.awt.Container;
import java.awt.EventQueue;
import java.awt.KeyboardFocusManager;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.function.Predicate;
import javax.swing.AbstractButton;
import javax.swing.JLabel;
import javax.swing.JPasswordField;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.SwingUtilities;
import javax.swing.text.JTextComponent;

/**
 * Main class of a second JVM: the demo with the agent, and a person whose mouse and keyboard events come from commands
 * on stdin. The events carry no SwingPilot mark, so the recorder takes them for real input.
 */
public final class DemoUser {

    private static final long WAIT_NANOS = 10_000_000_000L;

    private DemoUser() {
    }

    /** {@code args}: port, main class of the demo. */
    public static void main(String[] args) throws Exception {
        PrintStream out = new PrintStream(System.out, true, StandardCharsets.UTF_8);
        SwingPilotAgent.premain("port=" + args[0] + ",token=none", null);
        Class.forName(args[1]).getMethod("main", String[].class).invoke(null, (Object) new String[0]);
        find("saveButton");
        out.println("ready");
        BufferedReader in = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
        for (String line = in.readLine(); line != null; line = in.readLine()) {
            String[] command = line.split("\t", -1);
            String answer;
            try {
                answer = run(command);
            } catch (Exception | AssertionError e) {
                answer = "failed: " + e;
            }
            out.println(answer);
        }
        System.exit(0); // the test has gone
    }

    private static String run(String[] c) throws Exception {
        switch (c[0]) {
            case "click": {
                Component target = find(c[1]);
                click(target, new Point(5, target.getHeight() / 2), 1);
                break;
            }
            case "tab": {
                JTabbedPane tabs = (JTabbedPane) find("tabs");
                Rectangle r = onEdt(() -> tabs.getBoundsAt(Integer.parseInt(c[1])));
                click(tabs, new Point(r.x + r.width / 2, r.y + r.height / 2), 1);
                break;
            }
            case "cell": {
                JTable table = (JTable) find(c[1]);
                Rectangle r = onEdt(() -> table.getCellRect(Integer.parseInt(c[2]), Integer.parseInt(c[3]), false));
                click(table, new Point(r.x + r.width / 2, r.y + r.height / 2), Integer.parseInt(c[4]));
                break;
            }
            case "type":
                type(find(c[1]), c[2], c.length > 3);
                break;
            case "typeInCell": {
                JTable table = (JTable) find(c[1]);
                type(table.getEditorComponent(), c[2], true);
                break;
            }
            case "state":
                return onEdt(DemoUser::state);
            default:
                throw new IllegalArgumentException(c[0]);
        }
        return "done";
    }

    private static String state() {
        JTable table = (JTable) search(c -> "nestedTable".equals(c.getName()));
        StringBuilder sb = new StringBuilder();
        for (String name : new String[] {"nameField", "newsletterCheck", "status"}) {
            Component c = search(n -> name.equals(n.getName()));
            sb.append(c instanceof JTextComponent ? ((JTextComponent) c).getText() : c instanceof JLabel
                    ? ((JLabel) c).getText() : String.valueOf(((AbstractButton) c).isSelected())).append('|');
        }
        sb.append(new String(((JPasswordField) search(c -> c instanceof JPasswordField)).getPassword()));
        for (int row = 0; row < table.getRowCount(); row++) {
            sb.append('|').append(table.getValueAt(row, 0)).append('=').append(table.getValueAt(row, 1));
        }
        return sb.toString();
    }

    // ---------------------------------------------------------------- input

    private static void click(Component c, Point at, int clicks) throws Exception {
        for (int n = 1; n <= clicks; n++) {
            for (int id : new int[] {MouseEvent.MOUSE_PRESSED, MouseEvent.MOUSE_RELEASED, MouseEvent.MOUSE_CLICKED}) {
                // posted, because the listener may open a modal dialog and return only when that is closed
                Toolkit.getDefaultToolkit().getSystemEventQueue().postEvent(new MouseEvent(c, id, System.currentTimeMillis(),
                        id == MouseEvent.MOUSE_PRESSED ? InputEvent.BUTTON1_DOWN_MASK : 0, at.x, at.y, n, false,
                        MouseEvent.BUTTON1));
            }
        }
        settle();
    }

    private static void type(Component c, String text, boolean enter) throws Exception {
        for (char ch : text.toCharArray()) {
            key(c, KeyEvent.getExtendedKeyCodeForChar(ch), ch);
        }
        if (enter) {
            key(c, KeyEvent.VK_ENTER, '\n');
        }
        settle();
    }

    /** To the component itself, because another window of the desktop may have the focus. */
    private static void key(Component c, int code, char ch) throws Exception {
        long now = System.currentTimeMillis();
        for (AWTEvent e : new AWTEvent[] {new KeyEvent(c, KeyEvent.KEY_PRESSED, now, 0, code, ch),
            new KeyEvent(c, KeyEvent.KEY_TYPED, now, 0, KeyEvent.VK_UNDEFINED, ch),
            new KeyEvent(c, KeyEvent.KEY_RELEASED, now, 0, code, ch)}) {
            onEdt(() -> {
                KeyboardFocusManager.getCurrentKeyboardFocusManager().redispatchEvent(c, e);
                return null;
            });
        }
    }

    private static void settle() throws Exception {
        for (int i = 0; i < 5; i++) {
            onEdt(() -> null);
        }
    }

    // ---------------------------------------------------------------- components

    /** By name, {@code password} for the field without a name, or the text of a button. */
    private static Component find(String what) throws Exception {
        long deadline = System.nanoTime() + WAIT_NANOS;
        while (System.nanoTime() < deadline) {
            Component found = onEdt(() -> search(c -> c.isShowing() && ("password".equals(what) ? c instanceof JPasswordField
                    : what.equals(c.getName()) || c instanceof AbstractButton && what.equals(((AbstractButton) c).getText()))));
            if (found != null) {
                return found;
            }
            Thread.sleep(50);
        }
        throw new IllegalStateException("not on screen: " + what);
    }

    private static Component search(Predicate<Component> wanted) {
        for (Window w : Window.getWindows()) {
            Component found = w.isShowing() ? search(w, wanted) : null;
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    private static Component search(Component c, Predicate<Component> wanted) {
        if (wanted.test(c)) {
            return c;
        }
        if (c instanceof Container) {
            for (Component child : ((Container) c).getComponents()) {
                Component found = search(child, wanted);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static <T> T onEdt(Callable<T> work) throws Exception {
        FutureTask<T> task = new FutureTask<>(work);
        if (EventQueue.isDispatchThread()) {
            task.run();
        } else {
            SwingUtilities.invokeLater(task);
        }
        return task.get();
    }
}
