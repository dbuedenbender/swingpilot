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
import java.awt.Dialog;
import java.awt.Frame;
import java.awt.Rectangle;
import java.awt.Window;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.swing.AbstractButton;
import javax.swing.JLabel;
import javax.swing.JPasswordField;
import javax.swing.text.JTextComponent;

/** Window lists, titles and modal dialogs for {@code /windows} and action answers. */
final class WindowInfo {

    static final int MAX_MESSAGE = 2000;

    private WindowInfo() {
    }

    /** Showing windows in the order of {@link Window#getWindows()}; the index is what window selectors use. */
    static List<Window> showingWindows() {
        List<Window> showing = new ArrayList<>();
        for (Window w : Window.getWindows()) {
            if (w.isShowing()) {
                showing.add(w);
            }
        }
        return showing;
    }

    static String title(Window w) {
        if (w instanceof Frame) {
            return ((Frame) w).getTitle();
        }
        if (w instanceof Dialog) {
            return ((Dialog) w).getTitle();
        }
        return null;
    }

    static List<Map<String, Object>> listWindows() {
        List<Map<String, Object>> out = new ArrayList<>();
        List<Window> windows = showingWindows();
        for (int i = 0; i < windows.size(); i++) {
            out.add(describe(windows.get(i), windows, i));
        }
        return out;
    }

    /** One window with its type, uid, title and bounds, like an entry of {@link #listWindows()}. */
    static Map<String, Object> describe(Window w) {
        List<Window> windows = showingWindows();
        return describe(w, windows, windows.indexOf(w));
    }

    private static Map<String, Object> describe(Window w, List<Window> windows, int index) {
        Map<String, Object> m = new LinkedHashMap<>();
        if (index >= 0) {
            m.put("index", index);
        }
        m.put("type", Selectors.typeName(w));
        m.put("uid", ComponentRegistry.uid(w));
        m.put("title", title(w));
        if (w.getName() != null) {
            m.put("name", w.getName());
        }
        m.put("focused", w.isFocused());
        if (w instanceof Dialog) {
            m.put("modal", ((Dialog) w).isModal());
        }
        Window owner = w.getOwner();
        if (owner != null && windows.contains(owner)) {
            m.put("owner", windows.indexOf(owner));
        }
        m.put("bounds", bounds(w.getBounds()));
        return m;
    }

    /** Showing modal dialogs with title, message text and button labels, in the order of {@link #listWindows()}. */
    static List<Map<String, Object>> modalDialogs() {
        return modalDialogs(java.util.Collections.<Window>emptySet());
    }

    /** Showing modal dialogs. */
    static java.util.Set<Window> modalWindows() {
        java.util.Set<Window> out = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<Window, Boolean>());
        for (Window w : showingWindows()) {
            if (w instanceof Dialog && ((Dialog) w).isModal()) {
                out.add(w);
            }
        }
        return out;
    }

    /**
     * Like {@link #modalDialogs()}, without the dialogs in {@code exclude}. {@code defaultButton} is the button
     * that ENTER and {@code swing_window action=accept} press; it is not always the positive answer.
     */
    static List<Map<String, Object>> modalDialogs(java.util.Set<Window> exclude) {
        List<Map<String, Object>> out = new ArrayList<>();
        List<Window> windows = showingWindows();
        for (int i = 0; i < windows.size(); i++) {
            Window w = windows.get(i);
            if (!(w instanceof Dialog) || !((Dialog) w).isModal() || exclude.contains(w)) {
                continue;
            }
            out.add(dialogInfo(w, i));
        }
        return out;
    }

    /** Title, message, buttons and default button of one dialog, like an entry of {@link #modalDialogs()}. */
    static Map<String, Object> dialogInfo(Window w) {
        List<Window> windows = showingWindows();
        return dialogInfo(w, windows.indexOf(w));
    }

    private static Map<String, Object> dialogInfo(Window w, int index) {
        List<String> texts = new ArrayList<>();
        List<String> buttons = new ArrayList<>();
        dialogTexts(w, texts, buttons, 0);
        StringBuilder message = new StringBuilder();
        for (String t : texts) {
            if (message.length() > 0) {
                message.append('\n');
            }
            message.append(t);
        }
        Map<String, Object> m = new LinkedHashMap<>();
        if (index >= 0) {
            m.put("window", index);
        }
        m.put("title", title(w));
        m.put("message", message.length() > MAX_MESSAGE ? message.substring(0, MAX_MESSAGE) + " ..." : message.toString());
        m.put("buttons", buttons);
        String defaultButton = defaultButtonText(w);
        if (defaultButton != null) {
            m.put("defaultButton", defaultButton);
        }
        return m;
    }

    private static void dialogTexts(Component c, List<String> texts, List<String> buttons, int depth) {
        if (depth > 30 || !c.isVisible() || c instanceof JPasswordField) {
            return;
        }
        if (c instanceof AbstractButton) {
            String text = ((AbstractButton) c).getText();
            if (text != null && !text.trim().isEmpty()) {
                buttons.add(text.trim());
            }
            return;
        }
        String text = null;
        if (c instanceof JLabel) {
            text = ((JLabel) c).getText();
        } else if (c instanceof JTextComponent) {
            text = ((JTextComponent) c).getText();
        }
        if (text != null && !text.trim().isEmpty()) {
            texts.add(text.trim());
        }
        if (c instanceof java.awt.Container && !(c instanceof JTextComponent)) {
            for (Component child : ((java.awt.Container) c).getComponents()) {
                dialogTexts(child, texts, buttons, depth + 1);
            }
        }
    }

    /** Text (or tooltip for icon-only buttons) of the window's default button; null without one. */
    static String defaultButtonText(Window w) {
        if (!(w instanceof javax.swing.RootPaneContainer)) {
            return null;
        }
        javax.swing.JButton b = ((javax.swing.RootPaneContainer) w).getRootPane().getDefaultButton();
        if (b == null) {
            return null;
        }
        String text = b.getText();
        if (text == null || text.trim().isEmpty()) {
            text = b.getToolTipText();
        }
        return text == null ? "" : text.trim();
    }

    static Map<String, Object> bounds(Rectangle r) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("x", r.x);
        m.put("y", r.y);
        m.put("width", r.width);
        m.put("height", r.height);
        return m;
    }
}
