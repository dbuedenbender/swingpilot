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
import javax.swing.JComboBox;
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

    private static final long POPUP_WAIT_MS = 2000;

    private MenuOps() {
    }

    /**
     * {@code path=File > Export > PDF} (or {@code menu} and {@code item}). The menu bar is the one of the
     * {@code selector} or of the window ({@code window}, default: the focused one, then
     * its owners, then the only other window with a menu bar). A path that ends at a menu opens it.
     */
    static Map<String, Object> menu(final Map<String, String> p) {
        final String path = menuPath(p);
        return Edt.interact(new Callable<Map<String, Object>>() {
            @Override
            public Map<String, Object> call() {
                return fire(find(menuBar(p), path), path);
            }
        });
    }

    /** The entry a menu bar path leads to; opens and fires nothing. */
    static JMenuItem find(JMenuBar bar, String path) {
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
            throw new SwingPilotException(404, Codes.MENU_NOT_FOUND, "no menu '" + parts[0] + "'. Menus: " + available);
        }
        return descend(top, parts);
    }

    /** The entry a context menu path leads to; opens and fires nothing. */
    static JMenuItem find(JPopupMenu popup, String path) {
        String[] parts = split(path);
        JMenuItem item = null;
        for (Component c : popup.getComponents()) {
            if (c instanceof JMenuItem && parts[0].equals(((JMenuItem) c).getText())) {
                item = (JMenuItem) c;
            }
        }
        if (item == null) {
            throw new SwingPilotException(404, Codes.MENU_NOT_FOUND, "no item '" + parts[0] + "'. Items: " + items(popup));
        }
        return descend(item, parts);
    }

    private static JMenuItem descend(JMenuItem from, String[] parts) {
        JMenuItem item = from;
        for (int i = 1; i < parts.length; i++) {
            if (!(item instanceof JMenu)) {
                throw new SwingPilotException(404, Codes.MENU_NOT_FOUND, "'" + item.getText() + "' has no submenu");
            }
            item = child((JMenu) item, parts[i]);
        }
        return item;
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

    private static JMenuBar menuBar(Map<String, String> p) {
        if (Params.has(p, "selector")) {
            Component c = Selectors.find(p.get("selector"), p.get("within"), p.get("nth"));
            if (!(c instanceof JMenuBar)) {
                throw new SwingPilotException(400, Codes.UNSUPPORTED_NODE, Selectors.typeName(c) + " is no JMenuBar");
            }
            return (JMenuBar) c;
        }
        Window w = Selectors.window(p.get("window"));
        JMenuBar bar = w instanceof RootPaneContainer ? ((RootPaneContainer) w).getRootPane().getJMenuBar() : null;
        if (bar == null) {
            // Older applications sometimes place the bar inside a panel instead of JRootPane.setJMenuBar.
            bar = findMenuBar(w);
        }
        if (bar == null && !Params.has(p, "window")) {
            bar = menuBarOfOtherWindow(w);
        }
        if (bar == null) {
            throw new SwingPilotException(404, Codes.MENU_NOT_FOUND, "the window has no menu bar");
        }
        return bar;
    }

    /** A tool window or dialog without a menu bar has the focus: its owners first, then the only other bar. */
    private static JMenuBar menuBarOfOtherWindow(Window window) {
        for (Window w = window.getOwner(); w != null; w = w.getOwner()) {
            JMenuBar bar = w.isShowing() ? findMenuBar(w) : null;
            if (bar != null) {
                return bar;
            }
        }
        JMenuBar only = null;
        List<String> titles = new ArrayList<>();
        for (Window w : WindowInfo.showingWindows()) {
            JMenuBar bar = findMenuBar(w);
            if (bar != null) {
                only = bar;
                titles.add(WindowInfo.title(w));
            }
        }
        if (titles.size() > 1) {
            throw new SwingPilotException(404, Codes.MENU_NOT_FOUND, "the window has no menu bar, and several others have "
                    + "one; name it with window=title:<text>. Titles: " + titles);
        }
        return only;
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

    private static JMenuItem child(JMenu menu, String text) {
        List<String> available = new ArrayList<>();
        for (Component c : menu.getMenuComponents()) {
            if (c instanceof JMenuItem) {
                available.add(((JMenuItem) c).getText());
                if (text.equals(((JMenuItem) c).getText())) {
                    return (JMenuItem) c;
                }
            }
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
        Modality.report(result, Modality.blocker(Modality.windowOf(item)));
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
        if ("done".equals(result.get("status"))) {
            List<String> items = awaitPopupItems();
            if (items == null) {
                Modality.warn(result, "no context menu opened; the component may have none");
            } else {
                result.put("items", items);
            }
        }
        return result;
    }

    /** Applications also open their menu later, through invokeLater or after loading its entries. */
    private static List<String> awaitPopupItems() {
        long end = System.currentTimeMillis() + POPUP_WAIT_MS;
        while (true) {
            List<String> items = Edt.query(new Callable<List<String>>() {
                @Override
                public List<String> call() {
                    return openPopupItems();
                }
            });
            if (items != null || System.currentTimeMillis() >= end) {
                return items;
            }
            try {
                Thread.sleep(50);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new SwingPilotException(500, Codes.INTERRUPTED, "interrupted");
            }
        }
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
                JMenuItem item = find(popup, path);
                Component invoker = popup.getInvoker();
                boolean hide = CellText.receivesSecret(invoker);
                Map<String, Object> result;
                try {
                    result = fire(item, path);
                } catch (SwingPilotException e) {
                    throw e;
                } catch (RuntimeException | Error e) {
                    if (hide || CellText.receivesSecret(invoker)) {
                        throw Params.secretFailure(e);
                    }
                    throw e;
                }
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
        if (path.length > 0 && path[0] instanceof JPopupMenu && ((JPopupMenu) path[0]).isVisible()
                && !(((JPopupMenu) path[0]).getInvoker() instanceof JComboBox)) {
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
        if (c instanceof JPopupMenu && c.isShowing() && !(((JPopupMenu) c).getInvoker() instanceof JMenu)
                && !(((JPopupMenu) c).getInvoker() instanceof JComboBox)) {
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
