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
import java.awt.Frame;
import java.awt.Window;
import java.awt.event.KeyEvent;
import java.awt.event.WindowEvent;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.Callable;
import javax.swing.JButton;
import javax.swing.KeyStroke;
import javax.swing.RootPaneContainer;

/**
 * Window actions: focus, close, iconify, restore, maximize, unmaximize, move, resize, accept (default button)
 * and dismiss (ESCAPE). Closing sends WINDOW_CLOSING, so the application decides as on the close button.
 */
final class WindowOps {

    private WindowOps() {
    }

    static Map<String, Object> windowAction(final Map<String, String> p) {
        final String action = Params.req(p, "action");
        return Edt.interact(new Callable<Map<String, Object>>() {
            @Override
            public Map<String, Object> call() {
                Window w = Selectors.window(p.get("window"));
                DenyList.checkDenied("window", w);
                Map<String, Object> result = new LinkedHashMap<>();
                result.put("status", "done");
                result.put("window", WindowInfo.title(w));
                switch (action) {
                    case "focus":
                        w.toFront();
                        w.requestFocus();
                        break;
                    case "close":
                        Policy.requireDangerous("closing windows");
                        w.dispatchEvent(new WindowEvent(w, WindowEvent.WINDOW_CLOSING));
                        result.put("stillOpen", w.isShowing());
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
                            throw new SwingPilotException(409, Codes.WINDOW_ACTION_FAILED, "the window has no default button");
                        }
                        DenyList.checkDenied("default button", button);
                        Actions.requireEnabled(button);
                        result.put("node", NodeInfo.info(button));
                        button.doClick(0);
                        result.put("stillOpen", w.isShowing());
                        break;
                    case "dismiss":
                        KeyStroke escape = KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0);
                        Component target = InputOps.focusTarget(w);
                        DenyList.checkKey(target, escape);
                        InputOps.sendKey(target, escape);
                        result.put("stillOpen", w.isShowing());
                        break;
                    default:
                        throw new SwingPilotException(400, Codes.UNSUPPORTED_ACTION, "window action must be focus, close, "
                                + "iconify, restore, maximize, unmaximize, move, resize, accept or dismiss");
                }
                return result;
            }
        });
    }

    private static Frame frame(Window w) {
        if (!(w instanceof Frame)) {
            throw new SwingPilotException(409, Codes.WINDOW_ACTION_FAILED, "only frames can be iconified or maximized");
        }
        return (Frame) w;
    }
}
