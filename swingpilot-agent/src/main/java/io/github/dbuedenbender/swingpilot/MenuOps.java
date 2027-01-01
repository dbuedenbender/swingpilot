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
import java.awt.Window;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import javax.swing.JComponent;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.MenuSelectionManager;
import javax.swing.RootPaneContainer;

/**
 * Menu bar entries and context menus. Menu items are fired with {@link JMenuItem#doClick}, which runs their
 * action listeners without opening the menus first.
 */
final class MenuOps {

    private MenuOps() {
    }

    /**
     * {@code path=File > Export > PDF} (or {@code menu} and {@code item}). The menu bar is the one of the
     * {@code selector} or of the window ({@code window}, default: the focused one). A path that ends at a menu
     * opens it.
     */
    static Map<String, Object> menu(final Map<String, String> p) {
        final String path = menuPath(p);
        final long waitMs = Params.waitMs(p);
        return Edt.waitForTarget(waitMs, new Callable<Map<String, Object>>() {
            @Override
            public Map<String, Object> call() {
                Edt.Resolved resolved;
                try {
                    resolved = menuBar(p);
                } catch (SwingPilotException e) {
                    if (Codes.NODE_NOT_FOUND.equals(e.code) || Codes.WINDOW_NOT_FOUND.equals(e.code)) {
                        return Edt.waiting(Edt.Problem.of(e, "not-found"));
                    }
                    throw e;
                }
                JMenuBar bar = (JMenuBar) resolved.component;
                Edt.Problem ready = Edt.readiness(bar, "menu bar");
                if (ready != null) {
                    return Edt.waiting(ready);
                }
                String[] parts = split(path);
                List<String> available = new ArrayList<>();
                JMenu top = null;
                for (int i = 0; i < bar.getMenuCount(); i++) {
                    JMenu m = bar.getMenu(i);
                    if (m != null) {
                        available.add(m.getText());
                        if (parts[0].equals(m.getText())) {
                            top = m;
                        }
                    }
                }
                if (top == null) {
                    top = (JMenu) entryReading(bar.getComponents(), JMenu.class, parts[0]);
                }
                if (top == null) {
                    return Edt.waiting(new Edt.Problem(404, Codes.MENU_NOT_FOUND,
                            "no menu '" + parts[0] + "'. Menus: " + available, "not-found", null));
                }
                JMenuItem item = top;
                for (int i = 1; i < parts.length; i++) {
                    if (!(item instanceof JMenu)) {
                        return Edt.waiting(new Edt.Problem(404, Codes.MENU_NOT_FOUND,
                                "'" + item.getText() + "' has no submenu", "not-found", null));
                    }
                    try {
                        item = child((JMenu) item, parts[i]);
                    } catch (SwingPilotException e) {
                        if (Codes.MENU_NOT_FOUND.equals(e.code)) {
                            return Edt.waiting(Edt.Problem.of(e, "not-found"));
                        }
                        throw e;
                    }
                }
                Map<String, Object> result;
                try {
                    result = fire(item, path);
                } catch (SwingPilotException e) {
                    if (Codes.NODE_DISABLED.equals(e.code)) {
                        return Edt.waiting(Edt.Problem.of(e, "disabled"));
                    }
                    throw e;
                }
                resolved.warn(result);
                return result;
            }
        });
    }

    private static String menuPath(Map<String, String> p) {
        if (Params.has(p, "path")) {
            return p.get("path");
        }
        String menu = Params.req(p, "menu");
        return Params.has(p, "item") ? menu + " > " + p.get("item") : menu;
    }

    private static String[] split(String path) {
        String[] parts = path.trim().split("\\s*>\\s*");
        if (parts.length == 0 || parts[0].isEmpty()) {
            throw new SwingPilotException(400, Codes.BAD_REQUEST, "menu path is empty");
        }
        return parts;
    }

    private static Edt.Resolved menuBar(Map<String, String> p) {
        if (Params.has(p, "selector")) {
            Edt.Resolved resolved = Edt.resolve(p.get("selector"), p.get("within"), p.get("nth"));
            if (!(resolved.component instanceof JMenuBar)) {
                throw new SwingPilotException(400, Codes.UNSUPPORTED_NODE, Selectors.typeName(resolved.component)
                        + " is no JMenuBar");
            }
            return resolved;
        }
        Window w = Selectors.window(p.get("window"));
        JMenuBar bar = w instanceof RootPaneContainer ? ((RootPaneContainer) w).getRootPane().getJMenuBar() : null;
        if (bar == null) {
            // Older applications sometimes place the bar inside a panel instead of JRootPane.setJMenuBar.
            bar = findMenuBar(w);
        }
        if (bar == null) {
            throw new SwingPilotException(404, Codes.MENU_NOT_FOUND, "the window has no menu bar");
        }
        return new Edt.Resolved(bar, 0);
    }

    private static JMenuBar findMenuBar(Component c) {
        if (c instanceof JMenuBar) {
            return (JMenuBar) c;
        }
        if (c instanceof Container) {
            for (Component child : ((Container) c).getComponents()) {
                JMenuBar found = findMenuBar(child);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    /** The first HTML entry that reads like {@code text}; used when no entry has that text literally. */
    static JMenuItem entryReading(Component[] entries, Class<? extends JMenuItem> type, String text) {
        for (Component c : entries) {
            if (type.isInstance(c)) {
                String caption = ((JMenuItem) c).getText();
                if (VisibleText.isHtml(caption) && VisibleText.matches(c, caption, text, false)) {
                    return (JMenuItem) c;
                }
            }
        }
        return null;
    }

    static JMenuItem child(JMenu menu, String text) {
        List<String> available = new ArrayList<>();
        for (Component c : menu.getMenuComponents()) {
            if (c instanceof JMenuItem) {
                available.add(((JMenuItem) c).getText());
                if (text.equals(((JMenuItem) c).getText())) {
                    return (JMenuItem) c;
                }
            }
        }
        JMenuItem visible = entryReading(menu.getMenuComponents(), JMenuItem.class, text);
        if (visible != null) {
            return visible;
        }
        throw new SwingPilotException(404, Codes.MENU_NOT_FOUND, "no item '" + text + "' in menu '" + menu.getText()
                + "'. Items: " + available);
    }

    /** Checks the deny list along the menu chain (and the invoker of a popup), then clicks. */
    private static Map<String, Object> fire(JMenuItem item, String path) {
        DenyList.checkDenied(path, item);
        for (Component c = item; c != null; c = c instanceof JPopupMenu ? ((JPopupMenu) c).getInvoker() : Selectors.parent(c)) {
            if (c instanceof JMenuItem && !c.isEnabled()) {
                throw new SwingPilotException(409, Codes.NODE_DISABLED, "menu entry '" + ((JMenuItem) c).getText() + "' is disabled");
            }
            if (c instanceof JMenuBar) {
                break;
            }
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("status", "done");
        result.put("path", path);
        result.put("node", NodeInfo.info(item));
        if (item instanceof JMenu) {
            result.put("items", NodeInfo.info(item).get("items"));
        }
        item.doClick(0);
        return result;
    }

    /**
     * Opens the context menu of a component: its component popup menu (also an inherited one) if it has one,
     * otherwise a secondary click with popup trigger, which reaches the app's own mouse listeners.
     */
    static Map<String, Object> contextMenu(Map<String, String> p) {
        Map<String, Object> result = Params.action(p, new Edt.Action() {
            @Override
            public void run(Component c) {
                JPopupMenu popup = c instanceof JComponent ? ((JComponent) c).getComponentPopupMenu() : null;
                if (popup != null) {
                    popup.show(c, c.getWidth() / 2, c.getHeight() / 2);
                } else {
                    InputOps.mouseClick(c, MouseEvent.BUTTON3, 1, 0, c.getWidth() / 2, c.getHeight() / 2);
                }
            }
        });
        return Edt.withDetails(result, new Callable<Map<String, Object>>() {
            @Override
            public Map<String, Object> call() {
                List<String> items = openPopupItems();
                Map<String, Object> m = new LinkedHashMap<>();
                if (items == null) {
                    m.put("warning", "no context menu opened; the component may have none");
                } else {
                    m.put("items", items);
                }
                return m;
            }
        });
    }

    /** Items of the context menu that is open now, for the agent to pick from. */
    static List<String> openPopupItems() {
        JPopupMenu popup = openPopup();
        return popup == null ? null : items(popup);
    }

    /** Fires {@code item} (a path "Sub > Item" for submenus) in the open context menu. */
    static Map<String, Object> contextMenuItem(final Map<String, String> p) {
        final String path = Params.req(p, "item");
        return Edt.interact(new Callable<Map<String, Object>>() {
            @Override
            public Map<String, Object> call() {
                JPopupMenu popup = openPopup();
                if (popup == null) {
                    throw new SwingPilotException(404, Codes.MENU_NOT_FOUND, "no context menu is open; open it with contextMenu first");
                }
                String[] parts = split(path);
                JMenuItem item = null;
                for (Component c : popup.getComponents()) {
                    if (c instanceof JMenuItem && parts[0].equals(((JMenuItem) c).getText())) {
                        item = (JMenuItem) c;
                    }
                }
                if (item == null) {
                    item = entryReading(popup.getComponents(), JMenuItem.class, parts[0]);
                }
                if (item == null) {
                    throw new SwingPilotException(404, Codes.MENU_NOT_FOUND, "no item '" + parts[0] + "'. Items: " + items(popup));
                }
                for (int i = 1; i < parts.length; i++) {
                    if (!(item instanceof JMenu)) {
                        throw new SwingPilotException(404, Codes.MENU_NOT_FOUND, "'" + item.getText() + "' has no submenu");
                    }
                    item = child((JMenu) item, parts[i]);
                }
                Map<String, Object> result = fire(item, path);
                if (popup.isVisible() && !(item instanceof JMenu)) {
                    MenuSelectionManager.defaultManager().clearSelectedPath();
                }
                return result;
            }
        });
    }

    /** The showing popup menu of the menu selection (the open context menu), if any. Must run on the EDT. */
    static JPopupMenu openPopup() {
        javax.swing.MenuElement[] path = MenuSelectionManager.defaultManager().getSelectedPath();
        if (path.length > 0 && path[0] instanceof JPopupMenu && ((JPopupMenu) path[0]).isVisible()) {
            return (JPopupMenu) path[0];
        }
        for (Window w : WindowInfo.showingWindows()) {
            JPopupMenu hit = findPopup(w);
            if (hit != null) {
                return hit;
            }
        }
        return null;
    }

    private static JPopupMenu findPopup(Component c) {
        if (c instanceof JPopupMenu && c.isShowing() && !(((JPopupMenu) c).getInvoker() instanceof JMenu)) {
            return (JPopupMenu) c;
        }
        if (c instanceof java.awt.Container) {
            for (Component child : ((java.awt.Container) c).getComponents()) {
                JPopupMenu hit = findPopup(child);
                if (hit != null) {
                    return hit;
                }
            }
        }
        return null;
    }

    private static List<String> items(JPopupMenu popup) {
        List<String> items = new ArrayList<>();
        for (Component c : popup.getComponents()) {
            if (c instanceof JMenu) {
                items.add(((JMenu) c).getText() + " >");
            } else if (c instanceof JMenuItem) {
                items.add(((JMenuItem) c).getText());
            } else if (c instanceof javax.swing.JSeparator) {
                items.add("---");
            }
        }
        return items;
    }
}
