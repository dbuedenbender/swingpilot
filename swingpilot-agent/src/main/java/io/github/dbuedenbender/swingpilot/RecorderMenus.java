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

import io.github.dbuedenbender.swingpilot.RecorderLog.Step;
import io.github.dbuedenbender.swingpilot.RecorderSelector.Target;

import java.awt.ActiveEvent;
import java.awt.Component;
import java.awt.Container;
import java.awt.EventQueue;
import java.awt.KeyboardFocusManager;
import java.awt.Point;
import java.awt.Window;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;
import javax.swing.JComboBox;
import javax.swing.JList;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.JSpinner;
import javax.swing.JTable;
import javax.swing.JTree;
import javax.swing.KeyStroke;
import javax.swing.MenuElement;
import javax.swing.MenuSelectionManager;
import javax.swing.SwingUtilities;
import javax.swing.event.ChangeEvent;
import javax.swing.event.ChangeListener;
import javax.swing.text.TextAction;

/**
 * Menu bar entries, accelerators and context menus. Menu items close their menu before they fire, so this
 * listens to the items that are shown instead of guessing from the input.
 */
final class RecorderMenus implements ChangeListener, ActionListener {

    private final UserRecorder recorder;
    private final Set<JMenuItem> items = Collections.newSetFromMap(new WeakHashMap<JMenuItem, Boolean>());
    private MenuSelectionManager manager;
    private JPopupMenu shown;
    private int shownGesture;
    private Origin origin;

    /** The right click or context key that may open a popup menu. */
    private static final class Origin {
        Component component;
        Target target;
        /** The click to replay first, because the row under the mouse matters; null otherwise. */
        Step click;
        int gesture;
    }

    RecorderMenus(UserRecorder recorder) {
        this.recorder = recorder;
    }

    void attach() {
        manager = MenuSelectionManager.defaultManager();
        manager.addChangeListener(this);
        attachOpen();
    }

    void detach() {
        if (manager != null) {
            manager.removeChangeListener(this);
            manager = null;
        }
        for (JMenuItem item : items) {
            item.removeActionListener(this);
        }
        items.clear();
        shown = null;
        origin = null;
    }

    /** Whether a menu is open; the popup of a combo box is none. */
    static boolean isOpen() {
        MenuElement[] path = MenuSelectionManager.defaultManager().getSelectedPath();
        // the selection can outlive its window when that is disposed with an open menu
        return path.length > 0 && path[0].getComponent().isShowing() && !(path[0] instanceof JPopupMenu && ((JPopupMenu) path[0]).getInvoker() instanceof JComboBox);
    }

    /** After ALT and the mnemonic, or F10. */
    static boolean isMenuBarOpen() {
        MenuElement[] path = MenuSelectionManager.defaultManager().getSelectedPath();
        return path.length > 0 && path[0] instanceof JMenuBar && path[0].getComponent().isShowing();
    }

    /** An entry that stands in the menu bar itself is in no popup menu. */
    void attach(Component source) {
        attachOpen();
        if (source instanceof JMenuItem && !(source instanceof JMenu)) {
            listen((JMenuItem) source);
        }
    }

    static boolean isPart(Component c) {
        return c instanceof JMenuItem || c instanceof JMenuBar
                || c instanceof JPopupMenu && !(((JPopupMenu) c).getInvoker() instanceof JComboBox);
    }

    /** Listens to every item of the open menus, also to items that were added while opening. */
    void attachOpen() {
        for (MenuElement element : MenuSelectionManager.defaultManager().getSelectedPath()) {
            if (element instanceof JPopupMenu && isPart((JPopupMenu) element)) {
                for (Component c : ((JPopupMenu) element).getComponents()) {
                    if (c instanceof JMenuItem && !(c instanceof JMenu)) {
                        listen((JMenuItem) c);
                    }
                }
            }
        }
    }

    private void listen(JMenuItem item) {
        if (items.add(item)) {
            item.addActionListener(this);
        }
    }

    @Override
    public void stateChanged(ChangeEvent e) {
        recorder.guarded(new Runnable() {
            @Override
            public void run() {
                MenuElement[] path = MenuSelectionManager.defaultManager().getSelectedPath();
                JPopupMenu root = path.length > 0 && path[0] instanceof JPopupMenu ? (JPopupMenu) path[0] : null;
                if (root != null && root != shown) {
                    shownGesture = recorder.gesture();
                }
                if (root != null || path.length > 0) {
                    shown = root;
                }
                attachOpen();
            }
        });
    }

    /** Swing calls the listener added last first, so the step comes before the application reacts. */
    @Override
    public void actionPerformed(final ActionEvent e) {
        if (InputOrigin.isAgentTask() || !recorder.isUserInput() || EventQueue.getCurrentEvent() instanceof ActiveEvent) {
            return;
        }
        recorder.guarded(new Runnable() {
            @Override
            public void run() {
                if (e.getSource() instanceof JMenuItem && recorder.isInputFor((JMenuItem) e.getSource())) {
                    fired((JMenuItem) e.getSource());
                }
            }
        });
    }

    /** Listens to an enabled menu item with this accelerator; false if the window has none. */
    boolean listenToAccelerator(Component source, KeyStroke key) {
        Window window = source instanceof Window ? (Window) source : SwingUtilities.getWindowAncestor(source);
        JMenuItem item = window == null ? null : accelerated(window, key, 0);
        if (item == null) {
            return false;
        }
        listen(item);
        return true;
    }

    private static JMenuItem accelerated(Component c, KeyStroke key, int depth) {
        if (c instanceof JMenuItem && !(c instanceof JMenu)) {
            return c.isEnabled() && key.equals(((JMenuItem) c).getAccelerator()) ? (JMenuItem) c : null;
        }
        if (depth > 100 || !(c instanceof Container)) {
            return null;
        }
        for (Component child : Selectors.children(c)) {
            JMenuItem hit = accelerated(child, key, depth + 1);
            if (hit != null) {
                return hit;
            }
        }
        return null;
    }

    // ---------------------------------------------------------------- steps

    void clearOrigin() {
        origin = null;
    }

    /** {@code point} is null for the context menu key. */
    void setOrigin(Component c, Point point) {
        Origin o = new Origin();
        o.component = c;
        o.target = recorder.target(c);
        o.gesture = recorder.gesture();
        if (shown != null && shown.isShowing() && shown.getInvoker() != null
                && SwingUtilities.isDescendingFrom(shown.getInvoker(), c)) {
            // Swing shows a component's own popup menu from an event listener that can run before the recorder's
            shownGesture = o.gesture;
        }
        if (o.target != null && point != null) {
            if (c instanceof JTable) {
                o.click = recorder.tables().secondaryClick((JTable) c, point);
            } else if (c instanceof JList || c instanceof JTree) {
                Point p = RecorderChoices.entryPoint(c, point);
                o.click = o.target.step("click", "swing_click", c).with("mode", "mouse").with("button", "SECONDARY")
                        .with("x", p.x).with("y", p.y).warn("position inside the component recorded");
            }
        }
        origin = o;
    }

    /** The table, tree or spinner whose editor has this context menu; the menu cannot be opened on replay. */
    private static Component editorOwner(Container root) {
        Component invoker = root instanceof JPopupMenu ? ((JPopupMenu) root).getInvoker() : null;
        Component owner = invoker == null ? null : UserRecorder.semantic(invoker);
        return (owner instanceof JTable || owner instanceof JTree || owner instanceof JSpinner) && owner != invoker
                && SwingUtilities.isDescendingFrom(invoker, owner) ? owner : null;
    }

    private void fired(JMenuItem item) {
        recorder.menuFired();
        String path = text(item);
        Component c = item;
        while (c.getParent() instanceof JPopupMenu && ((JPopupMenu) c.getParent()).getInvoker() instanceof JMenu) {
            c = ((JPopupMenu) c.getParent()).getInvoker();
            path = text((JMenuItem) c) + " > " + path;
        }
        Container root = c.getParent();
        Component owner = editorOwner(root);
        if (owner instanceof JTable) {
            recorder.tables().menuFired((JTable) owner);
            return;
        }
        if (owner != null) {
            recorder.skip("menu", "an entry of an editor's menu cannot be replayed", owner, recorder.target(owner));
            return;
        }
        Component field = field(root);
        Step last = recorder.last();
        write(item, path, root);
        if (field != null) {
            recorder.text().menuFired(field, recorder.last() == last ? null : recorder.last(),
                    root instanceof JPopupMenu || item.getAction() instanceof TextAction);
        }
    }

    /** The text field a menu entry can act on: the one with the context menu, or the focused one for the menu bar. */
    private static Component field(Container root) {
        Component c = root instanceof JPopupMenu ? ((JPopupMenu) root).getInvoker()
                : KeyboardFocusManager.getCurrentKeyboardFocusManager().getPermanentFocusOwner();
        Component field = c == null ? null : UserRecorder.semantic(c);
        return RecorderText.field(field) == null ? null : field;
    }

    private void write(JMenuItem item, String path, Container root) {
        if (Sensitive.isMarked(item)) {
            recorder.skip("menu", "sensitive component", item, null);
        } else if (!leadsTo(root, path, item)) {
            recorder.skip("menu", "the menu entry cannot be addressed by its text", item, null);
        } else if (root instanceof JMenuBar) {
            Target bar = recorder.target(root);
            if (recorder.permitted("menu", bar, root) && recorder.allowed("menu", bar, item)) {
                recorder.add(bar.step("menu", "swing_click_menu", root).with("path", path));
            }
        } else {
            popupStep((JPopupMenu) root, item, path);
        }
    }

    private void popupStep(JPopupMenu popup, JMenuItem item, String path) {
        Origin o = origin != null && popup == shown && origin.gesture == shownGesture ? origin : null;
        Step last = recorder.last();
        if (o == null && (popup.getInvoker() == null || popup != shown || last == null || last.gesture != shownGesture)) {
            recorder.skip("menu", "the popup menu was opened by an action that was not recorded", item, null);
            return;
        }
        Target target = o == null ? new Target(Selectors.typeName(item), null, null, null, false) : o.target;
        if (o != null && !recorder.permitted("menu", target, o.component) || !recorder.allowed("menu", target, item)) {
            return;
        }
        if (o != null && o.click == null) {
            recorder.add(target.step("menu", "swing_context_menu", o.component).with("item", path));
            return;
        }
        if (o != null) {
            recorder.add(o.click);
        }
        recorder.add(new Step("menu", "swing_context_menu", null).with("item", path));
    }

    private static String text(JMenuItem item) {
        return item.getText() == null ? "" : item.getText();
    }

    private static boolean leadsTo(Container root, String path, JMenuItem item) {
        try {
            return root instanceof JMenuBar && MenuOps.find((JMenuBar) root, path) == item
                    || root instanceof JPopupMenu && MenuOps.find((JPopupMenu) root, path) == item;
        } catch (SwingPilotException e) {
            return false;
        }
    }
}
