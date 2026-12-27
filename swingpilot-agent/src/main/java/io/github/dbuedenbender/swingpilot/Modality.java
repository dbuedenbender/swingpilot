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
import java.awt.Window;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * Which windows a user can reach while modal dialogs are open. {@code doClick} and dispatched events ignore
 * modality, so the endpoint has to work it out itself. AWT has no public "is blocked" query; the rules here are
 * those of {@code Dialog.shouldBlock} and {@code Dialog.modalShow}. Must be called on the EDT.
 *
 * <p>Two unrelated dialogs of the same modality type block each other, and the one shown last wins. AWT does not
 * tell the show order, so the dialog with the focus counts as the last one, otherwise the one created last.
 */
final class Modality {

    private Modality() {
    }

    /** The window of a component; items of a closed menu belong to the window of their menu. Null without one. */
    static Window windowOf(Component c) {
        for (Component n = c; n != null; n = Selectors.parent(n)) {
            if (n instanceof Window) {
                return (Window) n;
            }
        }
        return null;
    }

    /** The modal dialog that keeps a user from reaching {@code w}, or null. */
    static Dialog blocker(Window w) {
        return blocker(w, modals(), focused());
    }

    static Dialog blocker(Window w, List<Dialog> modals, Window focused) {
        Dialog found = null;
        for (Dialog d : modals) {
            if (blocks(d, w, modals, focused) && (found == null || outranks(d, found, modals, focused))) {
                found = d;
            }
        }
        return found;
    }

    /** The modal dialog a user has to answer now, or null when none is open. */
    static Dialog active() {
        return active(modals(), focused());
    }

    static Dialog active(List<Dialog> modals, Window focused) {
        Dialog blocker = blocker(focused, modals, focused);
        if (blocker != null) {
            return blocker;
        }
        for (Window w = focused; w != null; w = w.getOwner()) {
            if (w instanceof Dialog && modals.contains(w)) {
                return (Dialog) w;
            }
        }
        for (int i = modals.size() - 1; i >= 0; i--) {
            if (blocker(modals.get(i), modals, focused) == null) {
                return modals.get(i);
            }
        }
        return null;
    }

    /**
     * The window for calls that name none: the focused one if a user can reach it, else the open modal dialog,
     * else the first one. An application in the background has no focused window.
     */
    static Window defaultWindow(List<Window> showing, List<Dialog> modals, Window focused) {
        if (focused != null && blocker(focused, modals, focused) == null) {
            return focused;
        }
        Dialog active = active(modals, focused);
        return active != null ? active : showing.get(0);
    }

    /** Stable reordering: components in windows a user can reach come first. Unchanged without a modal dialog. */
    static List<Component> reachableFirst(List<Component> nodes) {
        if (nodes.size() < 2) {
            return nodes;
        }
        List<Dialog> modals = modals();
        if (modals.isEmpty()) {
            return nodes;
        }
        Window focused = focused();
        Map<Window, Boolean> known = new IdentityHashMap<>();
        List<Component> reachable = new ArrayList<>(nodes.size());
        List<Component> blocked = new ArrayList<>();
        for (Component c : nodes) {
            Window w = windowOf(c);
            Boolean isBlocked = known.get(w);
            if (isBlocked == null) {
                isBlocked = blocker(w, modals, focused) != null;
                known.put(w, isBlocked);
            }
            (isBlocked ? blocked : reachable).add(c);
        }
        reachable.addAll(blocked);
        return reachable;
    }

    /** Adds {@code blockedBy} and a warning to an action answer; {@code blocker} was determined before the action. */
    static void report(Map<String, Object> result, Dialog blocker) {
        if (blocker == null) {
            return;
        }
        String title = blocker.getTitle() == null ? "" : blocker.getTitle();
        result.put("blockedBy", title);
        warn(result, "The target is in a window behind the open modal dialog" + (title.trim().isEmpty() ? "" : " '" + title + "'")
                + "; a user cannot reach it. Answer or close the dialog first, or target a component of the dialog.");
    }

    /** Appends to {@code warning}, so one warning does not hide another. */
    static void warn(Map<String, Object> result, String warning) {
        Object before = result.get("warning");
        result.put("warning", before == null ? warning : before + " " + warning);
    }

    static List<Dialog> modals() {
        List<Dialog> out = new ArrayList<>();
        for (Window w : WindowInfo.showingWindows()) {
            if (w instanceof Dialog && ((Dialog) w).isModal()) {
                out.add((Dialog) w);
            }
        }
        return out;
    }

    static Window focused() {
        for (Window w : WindowInfo.showingWindows()) {
            if (w.isFocused()) {
                return w;
            }
        }
        return null;
    }

    private static boolean blocks(Dialog d, Window w, List<Dialog> modals, Window focused) {
        if (!inScope(d, w)) {
            return false;
        }
        // a dialog that blocks d keeps itself and the windows it owns reachable
        for (Dialog other : modals) {
            if (other != d && within(w, other) && outranks(other, d, modals, focused)) {
                return false;
            }
        }
        return true;
    }

    /** True when {@code a} blocks {@code b} and not the other way round. */
    private static boolean outranks(Dialog a, Dialog b, List<Dialog> modals, Window focused) {
        if (!inScope(a, b)) {
            return false;
        }
        if (!inScope(b, a)) {
            return true;
        }
        int type = a.getModalityType().compareTo(b.getModalityType());
        if (type != 0) {
            return type > 0;
        }
        boolean focusInA = within(focused, a);
        if (focusInA != within(focused, b)) {
            return focusInA;
        }
        return modals.indexOf(a) > modals.indexOf(b);
    }

    /** Whether the modality type of {@code d} covers {@code w}, without regard to other dialogs. */
    private static boolean inScope(Dialog d, Window w) {
        if (w == null || within(w, d)) {
            return false;
        }
        switch (d.getModalityType()) {
            case DOCUMENT_MODAL:
                return excluded(w, Dialog.ModalExclusionType.APPLICATION_EXCLUDE) ? within(d, w) : root(d) == root(w);
            case APPLICATION_MODAL:
                return !excluded(w, Dialog.ModalExclusionType.APPLICATION_EXCLUDE);
            case TOOLKIT_MODAL:
                return !excluded(w, Dialog.ModalExclusionType.TOOLKIT_EXCLUDE);
            default:
                return false;
        }
    }

    /** The exclusion is inherited from the owners; TOOLKIT_EXCLUDE includes APPLICATION_EXCLUDE. */
    private static boolean excluded(Window window, Dialog.ModalExclusionType type) {
        for (Window w = window; w != null; w = w.getOwner()) {
            if (w.getModalExclusionType().compareTo(type) >= 0) {
                return true;
            }
        }
        return false;
    }

    /** True when {@code window} is {@code owner} or owned by it, directly or through other windows. */
    private static boolean within(Window window, Window owner) {
        for (Window w = window; w != null; w = w.getOwner()) {
            if (w == owner) {
                return true;
            }
        }
        return false;
    }

    private static Window root(Window window) {
        Window w = window;
        while (w.getOwner() != null) {
            w = w.getOwner();
        }
        return w;
    }
}
