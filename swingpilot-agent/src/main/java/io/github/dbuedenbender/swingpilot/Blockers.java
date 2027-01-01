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
import java.awt.Dialog;
import java.awt.Point;
import java.awt.Window;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.swing.JRootPane;
import javax.swing.RootPaneContainer;
import javax.swing.SwingUtilities;

/**
 * Finds modal dialogs and visible glass panes that keep a component from taking input. Must be called on the EDT.
 */
final class Blockers {

    private Blockers() {
    }

    /** One component that currently blocks the target. */
    static final class Blocker {
        final String kind;
        final String name;
        final Component component;
        private final Map<String, Object> details;

        private Blocker(String kind, String name, Component component, Map<String, Object> details) {
            this.kind = kind;
            this.name = name;
            this.component = component;
            this.details = details;
        }

        Map<String, Object> details() {
            return new LinkedHashMap<>(details);
        }
    }

    /** A showing modal dialog that blocks the target's window, or null. A target inside the dialog is not blocked. */
    static Blocker modal(Component c) {
        Window target = windowOf(c);
        if (target == null) {
            return null;
        }
        List<Window> windows = WindowInfo.showingWindows();
        for (int i = windows.size() - 1; i >= 0; i--) {
            Window w = windows.get(i);
            if (!(w instanceof Dialog) || !((Dialog) w).isModal()) {
                continue;
            }
            if (ownedBy(target, w)) {
                // the target is the dialog itself or one of its child windows
                continue;
            }
            return windowBlocker(w, i);
        }
        return null;
    }

    /** A visible glass pane of a root pane around the target that covers it, or null. */
    static Blocker glassPane(Component c) {
        if (c == null) {
            return null;
        }
        IdentityHashMap<JRootPane, Boolean> seen = new IdentityHashMap<>();
        for (Component n = c; n != null; n = n.getParent()) {
            if (n instanceof JRootPane) {
                Blocker hit = glassBlocker((JRootPane) n, c, seen);
                if (hit != null) {
                    return hit;
                }
            }
        }
        Window w = windowOf(c);
        if (w instanceof RootPaneContainer) {
            JRootPane root = ((RootPaneContainer) w).getRootPane();
            if (root != null) {
                Blocker hit = glassBlocker(root, c, seen);
                if (hit != null) {
                    return hit;
                }
            }
        }
        return null;
    }

    private static Blocker glassBlocker(JRootPane root, Component target, IdentityHashMap<JRootPane, Boolean> seen) {
        if (seen.put(root, Boolean.TRUE) != null) {
            return null;
        }
        Component glass = root.getGlassPane();
        if (glass == null || glass == target || !glass.isVisible() || !glass.isShowing()
                || SwingUtilities.isDescendingFrom(target, glass)) {
            return null;
        }
        if (!covers(glass, target)) {
            return null;
        }
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("kind", "glass-pane");
        details.put("type", Selectors.typeName(glass));
        String name = glass.getName();
        if (!Config.isBlank(name)) {
            details.put("name", name.trim());
        }
        String text = Selectors.textOf(glass);
        if (!Config.isBlank(text)) {
            details.put("text", text.trim());
        }
        String tooltip = Selectors.tooltipOf(glass);
        if (!Config.isBlank(tooltip)) {
            details.put("tooltip", tooltip.trim());
        }
        String display = !Config.isBlank(name) ? name.trim()
                : !Config.isBlank(text) ? text.trim()
                : !Config.isBlank(tooltip) ? tooltip.trim() : Selectors.typeName(glass);
        details.put("displayName", display);
        return new Blocker("glass-pane", display, glass, details);
    }

    private static Blocker windowBlocker(Window w, int index) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("kind", "modal-dialog");
        details.put("type", Selectors.typeName(w));
        details.put("window", index);
        String title = WindowInfo.title(w);
        if (!Config.isBlank(title)) {
            details.put("title", title.trim());
        }
        String name = w.getName();
        if (!Config.isBlank(name)) {
            details.put("name", name.trim());
        }
        String display = !Config.isBlank(title) ? title.trim()
                : !Config.isBlank(name) ? name.trim() : Selectors.typeName(w);
        details.put("displayName", display);
        return new Blocker("modal-dialog", display, w, details);
    }

    private static boolean covers(Component glass, Component target) {
        if (glass.getWidth() <= 0 || glass.getHeight() <= 0) {
            return false;
        }
        try {
            Point p = target.getWidth() > 0 && target.getHeight() > 0
                    ? SwingUtilities.convertPoint(target, target.getWidth() / 2, target.getHeight() / 2, glass)
                    : SwingUtilities.convertPoint(target, 0, 0, glass);
            return p.x >= 0 && p.y >= 0 && p.x < glass.getWidth() && p.y < glass.getHeight();
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private static Window windowOf(Component c) {
        if (c == null) {
            return null;
        }
        return c instanceof Window ? (Window) c : SwingUtilities.getWindowAncestor(c);
    }

    /** True when {@code c} is {@code owner} or a window owned by it (a dialog and its child windows). */
    private static boolean ownedBy(Window c, Window owner) {
        for (Window w = c; w != null; w = w.getOwner()) {
            if (w == owner) {
                return true;
            }
        }
        return false;
    }
}
