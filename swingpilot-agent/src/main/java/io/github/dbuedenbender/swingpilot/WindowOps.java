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
import java.awt.Container;
import java.awt.Dialog;
import java.awt.Frame;
import java.awt.Window;
import java.awt.event.KeyEvent;
import java.awt.event.WindowEvent;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import javax.swing.JButton;
import javax.swing.KeyStroke;
import javax.swing.RootPaneContainer;
import javax.swing.UIManager;

/**
 * Window actions: focus, close, iconify, restore, maximize, unmaximize, move, resize, accept (default button)
 * and dismiss (ESCAPE). Closing sends WINDOW_CLOSING, so the application decides as on the close button;
 * {@code force=true} disposes the window without asking it. Dialogs without a default button or an ESCAPE
 * binding are answered through the one button with a usual text.
 */
final class WindowOps {

    private WindowOps() {
    }

    static Map<String, Object> windowAction(final Map<String, String> p) {
        final String action = Params.req(p, "action");
        final boolean force = Params.bool(p, "force", false);
        return Edt.interact(new Callable<Map<String, Object>>() {
            @Override
            public Map<String, Object> call() {
                Window w = target(p.get("window"), action);
                DenyList.checkDenied("window", w);
                Map<String, Object> result = new LinkedHashMap<>();
                result.put("status", "done");
                result.put("window", WindowInfo.title(w));
                Dialog blocker = Modality.blocker(w);
                switch (action) {
                    case "focus":
                        w.toFront();
                        w.requestFocus();
                        break;
                    case "close":
                        Policy.requireDangerous("closing windows");
                        if (force) {
                            w.dispose();
                        } else {
                            w.dispatchEvent(new WindowEvent(w, WindowEvent.WINDOW_CLOSING));
                        }
                        break;
                    case "iconify":
                        frame(w).setExtendedState(Frame.ICONIFIED);
                        break;
                    case "restore":
                    case "unmaximize":
                        frame(w).setExtendedState(Frame.NORMAL);
                        break;
                    case "maximize":
                        frame(w).setExtendedState(Frame.MAXIMIZED_BOTH);
                        break;
                    case "move":
                        w.setLocation(Params.intVal(p, "x", w.getX()), Params.intVal(p, "y", w.getY()));
                        break;
                    case "resize":
                        w.setSize(Params.intVal(p, "width", w.getWidth()), Params.intVal(p, "height", w.getHeight()));
                        w.validate();
                        break;
                    case "accept":
                        JButton button = w instanceof RootPaneContainer ? ((RootPaneContainer) w).getRootPane().getDefaultButton() : null;
                        if (button == null) {
                            button = acceptButton(w);
                        }
                        DenyList.checkDenied("default button", button);
                        Actions.requireEnabled(button);
                        result.put("node", NodeInfo.info(button));
                        button.doClick(0);
                        break;
                    case "dismiss":
                        KeyStroke escape = KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0);
                        Component target = InputOps.focusTarget(w);
                        if (!InputOps.sendKey(target, escape) && w instanceof Dialog && w.isShowing()) {
                            List<JButton> cancel = buttons(w, texts(w, CANCEL_KEYS, CANCEL_TEXTS));
                            if (cancel.size() == 1) {
                                DenyList.checkDenied("dismissing button", cancel.get(0));
                                result.put("node", NodeInfo.info(cancel.get(0)));
                                cancel.get(0).doClick(0);
                            }
                        }
                        break;
                    default:
                        throw new SwingPilotException(400, Codes.UNSUPPORTED_ACTION, "window action must be focus, close, "
                                + "iconify, restore, maximize, unmaximize, move, resize, accept or dismiss");
                }
                result.put("windowInfo", WindowInfo.windowInfo(w, WindowInfo.showingWindows()));
                if (action.equals("close") || action.equals("accept") || action.equals("dismiss")) {
                    result.put("stillOpen", w.isShowing());
                    if (w.isShowing()) {
                        result.put("hint", "The window is still open; the application may have refused (e.g. validation or "
                                + "unsaved data) or does not react to this action. Read it with swing_get_view before the "
                                + "next step.");
                    }
                }
                Modality.report(result, blocker);
                return result;
            }
        });
    }

    /**
     * accept and dismiss answer the open modal dialog when no window is given, even if a frame the dialog does not
     * block has the focus: its default button would be the wrong answer.
     */
    private static Window target(String window, String action) {
        Window w = Selectors.window(window);
        if (Config.isBlank(window) && (action.equals("accept") || action.equals("dismiss")) && !(w instanceof Dialog)) {
            Dialog modal = Modality.active();
            return modal == null ? w : modal;
        }
        return w;
    }

    private static final String[] ACCEPT_KEYS = {"OptionPane.okButtonText", "OptionPane.yesButtonText"};
    private static final String[] ACCEPT_TEXTS = {"OK", "Yes", "Apply", "Save"};
    private static final String[] CANCEL_KEYS = {"OptionPane.cancelButtonText", "OptionPane.noButtonText"};
    private static final String[] CANCEL_TEXTS = {"Cancel", "No", "Close"};

    /** The only button of a dialog with an accepting text. Frames are left out: their "Save" is no answer. */
    private static JButton acceptButton(Window w) {
        List<JButton> matches = w instanceof Dialog ? buttons(w, texts(w, ACCEPT_KEYS, ACCEPT_TEXTS))
                : Collections.<JButton>emptyList();
        if (matches.size() == 1) {
            return matches.get(0);
        }
        List<JButton> all = buttons(w, null);
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("buttons", Selectors.candidates(new ArrayList<Component>(all), 20));
        details.put("hint", "Click one of the buttons, e.g. with its uid.");
        throw new SwingPilotException(409, Codes.WINDOW_ACTION_FAILED, "the window has no default button and "
                + (matches.isEmpty() ? "no dialog button that clearly accepts" : "several buttons that could accept") + ". Buttons: "
                + Selectors.describe(new ArrayList<Component>(all), 10), details);
    }

    /** Lower-case button texts: those of JOptionPane in the language of the look and feel, and English ones. */
    private static Set<String> texts(Window w, String[] uiKeys, String[] english) {
        Set<String> out = new HashSet<>();
        for (String key : uiKeys) {
            String text = UIManager.getString(key, w.getLocale());
            if (!Config.isBlank(text)) {
                out.add(text.trim().toLowerCase(Locale.ROOT));
            }
        }
        for (String text : english) {
            out.add(text.toLowerCase(Locale.ROOT));
        }
        return out;
    }

    /** Showing, enabled buttons with one of the texts; every showing button with a text when {@code texts} is null. */
    private static List<JButton> buttons(Container c, Set<String> texts) {
        List<JButton> out = new ArrayList<>();
        for (Component child : c.getComponents()) {
            if (child instanceof JButton && child.isShowing()) {
                String text = ((JButton) child).getText();
                if (!Config.isBlank(text) && (texts == null
                        || child.isEnabled() && texts.contains(text.trim().toLowerCase(Locale.ROOT)))) {
                    out.add((JButton) child);
                }
            } else if (child instanceof Container) {
                out.addAll(buttons((Container) child, texts));
            }
        }
        return out;
    }

    private static Frame frame(Window w) {
        if (!(w instanceof Frame)) {
            throw new SwingPilotException(409, Codes.WINDOW_ACTION_FAILED, "only frames can be iconified or maximized");
        }
        return (Frame) w;
    }
}
