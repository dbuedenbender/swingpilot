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
import java.awt.Container;
import java.awt.Window;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.LinkedHashMap;
import java.util.Set;
import javax.accessibility.AccessibleContext;
import javax.accessibility.AccessibleRole;
import javax.swing.AbstractButton;
import javax.swing.JLabel;
import javax.swing.JMenu;
import javax.swing.JPasswordField;
import javax.swing.text.JTextComponent;

/**
 * Window lookup and selector resolution. Must be called on the EDT.
 *
 * <p>Selectors: {@code name=<getName()>}, {@code text=<label>} (exact) and {@code text*=<part>}, {@code
 * accessible=} / {@code accessible*=} (accessible name, description or role), {@code label=} / {@code label*=}
 * (the component a JLabel is {@code labelFor}, else the one it stands next to, see {@link InferredLabel}),
 * {@code field=<field>} / {@code field=<Class>.<field>} (the Java field of the application that holds the
 * component, see {@link FieldInfo}), {@code ref=<path>} as returned by the endpoint, and a type
 * name: simple ({@code JButton}) or fully qualified, matching the class and its superclasses. A bare word that
 * starts with a lower-case letter and has no dot is a name, so {@code saveButton} means {@code name=saveButton}.
 * There are no CSS selectors. Captions written as HTML also match by the text the user sees ({@link VisibleText}).
 */
final class Selectors {

    private Selectors() {
    }

    static List<Window> windows() {
        return WindowInfo.showingWindows();
    }

    /** By index or {@code title:<text>}; without one the focused window, or the first one. */
    static Window window(String index) {
        List<Window> all = windows();
        if (all.isEmpty()) {
            throw new SwingPilotException(404, Codes.WINDOW_NOT_FOUND, "No window is showing");
        }
        if (Config.isBlank(index)) {
            for (Window w : all) {
                if (w.isFocused()) {
                    return w;
                }
            }
            return all.get(0);
        }
        String key = index.trim();
        if (key.regionMatches(true, 0, "title:", 0, 6)) {
            String needle = key.substring(6).trim().toLowerCase(Locale.ROOT);
            if (needle.isEmpty()) {
                throw new SwingPilotException(400, Codes.BAD_REQUEST, "window=title: needs a text");
            }
            List<String> titles = new ArrayList<>();
            for (Window w : all) {
                String title = WindowInfo.title(w);
                if (title != null) {
                    titles.add(title);
                    if (title.toLowerCase(Locale.ROOT).contains(needle)) {
                        return w;
                    }
                }
            }
            throw new SwingPilotException(404, Codes.WINDOW_NOT_FOUND,
                    "No window title contains '" + key.substring(6).trim() + "'. Titles: " + titles);
        }
        int i;
        try {
            i = Integer.parseInt(key);
        } catch (NumberFormatException e) {
            throw new SwingPilotException(400, Codes.BAD_REQUEST, "window must be an index or title:<text>, see /windows");
        }
        if (i < 0 || i >= all.size()) {
            throw new SwingPilotException(404, Codes.WINDOW_NOT_FOUND,
                    "Window index " + i + " not found, " + all.size() + " window(s) showing");
        }
        return all.get(i);
    }

    static Component find(String selector, String within, String nth) {
        return pickMatch(selector, findAll(selector, within), nth);
    }

    /** All matches across showing windows (or inside the first match of {@code within}). */
    static List<Component> findAll(String selector, String within) {
        List<Component> roots = new ArrayList<>();
        if (!Config.isBlank(within)) {
            roots.add(find(within, null, null));
        } else {
            roots.addAll(windows());
        }
        return findAll(selector, roots);
    }

    static Map<String, Object> matches(String selector, String within, int limit) {
        List<Component> all = findAll(selector, within);
        int max = Math.max(1, Math.min(200, limit));
        List<Map<String, Object>> nodes = new ArrayList<>();
        for (int i = 0; i < all.size() && i < max; i++) {
            nodes.add(NodeInfo.info(all.get(i)));
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("count", all.size());
        m.put("truncated", all.size() > nodes.size());
        m.put("matches", nodes);
        return m;
    }

    static String normalize(String selector) {
        if (Config.isBlank(selector)) {
            throw new SwingPilotException(400, Codes.INVALID_SELECTOR, "selector is required");
        }
        String s = selector.trim();
        for (String prefix : new String[]{"name=", "text=", "text*=", "accessible=", "accessible*=",
                "label=", "label*=", "field=", "tooltip=", "tooltip*=", "title=", "title*=", "ref=", "uid=", "type="}) {
            if (s.startsWith(prefix)) {
                return s;
            }
        }
        if (s.matches("[a-z_$][A-Za-z0-9_$\\-]*")) {
            return "name=" + s;
        }
        if (s.matches("[A-Za-z_$][A-Za-z0-9_$]*(\\.[A-Za-z_$][A-Za-z0-9_$]*)*")) {
            return "type=" + s;
        }
        throw new SwingPilotException(400, Codes.INVALID_SELECTOR, "Selector '" + selector + "' is not valid. Use "
                + "name=, text=, text*=, tooltip=, title=, accessible=, label=, field=, ref= or a type name such as JButton; there are no "
                + "CSS selectors.");
    }

    /** Matches below the given roots, in tree order without duplicates; text-like selectors put showing ones first. */
    static List<Component> findAll(String selector, List<? extends Component> roots) {
        String sel = normalize(selector);
        int eq = sel.indexOf('=');
        String kind = sel.substring(0, eq);
        String value = sel.substring(eq + 1);
        if (value.isEmpty()) {
            throw new SwingPilotException(400, Codes.INVALID_SELECTOR, "Selector '" + selector + "' is incomplete");
        }
        List<Component> result = new ArrayList<>();
        Set<Component> seen = Collections.newSetFromMap(new IdentityHashMap<Component, Boolean>());
        for (Component root : roots) {
            List<Component> found = new ArrayList<>();
            if ("ref".equals(kind)) {
                Component hit = findByPath(root, value);
                if (hit != null) {
                    found.add(hit);
                }
            } else if ("uid".equals(kind)) {
                Component hit = ComponentRegistry.find(value);
                if (under(root, hit)) {
                    found.add(hit);
                }
            } else {
                collect(root, kind, value, found);
            }
            for (Component c : found) {
                if (seen.add(c)) {
                    result.add(c);
                }
            }
        }
        if (result.isEmpty() && kind.startsWith("label")) {
            // no real label has this text: fall back to labels that only stand next to a field
            for (Component root : roots) {
                collectInferred(root, value, kind.equals("label*"), seen, result);
            }
        }
        boolean textLike = kind.startsWith("text") || kind.startsWith("accessible") || kind.startsWith("label")
                || kind.startsWith("tooltip") || kind.startsWith("title");
        return textLike ? preferShowing(result) : result;
    }

    private static void collect(Component c, String kind, String value, List<Component> out) {
        if (kind.startsWith("label")) {
            Component target = c instanceof JLabel ? ((JLabel) c).getLabelFor() : null;
            if (target != null && matchesLabel((JLabel) c, value, kind.equals("label*"))) {
                out.add(target);
            }
        } else if (matchesSelf(c, kind, value)) {
            out.add(c);
        }
        for (Component child : children(c)) {
            collect(child, kind, value, out);
        }
    }

    private static void collectInferred(Component c, String value, boolean contains, Set<Component> seen, List<Component> out) {
        JLabel label = InferredLabel.of(c);
        if (label != null && matchesLabel(label, value, contains) && seen.add(c)) {
            out.add(c);
        }
        for (Component child : children(c)) {
            collectInferred(child, value, contains, seen, out);
        }
    }

    /**
     * True when {@code c} itself matches the selector (no search below it). Used by the deny list, where
     * {@code ref=} and {@code uid=} are not allowed: they name a position or a component of the current run.
     */
    static boolean matchesSelf(Component c, String selector) {
        String sel = normalize(selector);
        int eq = sel.indexOf('=');
        String kind = sel.substring(0, eq);
        if ("ref".equals(kind) || "uid".equals(kind)) {
            throw new SwingPilotException(400, Codes.INVALID_SELECTOR, "'" + selector + "' cannot be used here");
        }
        return matchesSelf(c, kind, sel.substring(eq + 1));
    }

    private static boolean matchesSelf(Component c, String kind, String value) {
        switch (kind) {
            case "name":
                return value.equals(c.getName());
            case "type":
                return isType(c, value);
            case "text":
            case "text*":
                return VisibleText.matches(c, textOf(c), value, kind.equals("text*"));
            case "tooltip":
            case "tooltip*":
                return VisibleText.matches(tooltipOf(c), value, kind.equals("tooltip*"));
            case "title":
            case "title*":
                return VisibleText.matches(TreeInfo.borderTitle(c), value, kind.equals("title*"));
            case "accessible":
            case "accessible*":
                return matchesAccessible(c, value, kind.equals("accessible*"));
            case "label":
            case "label*":
                boolean contains = kind.equals("label*");
                for (JLabel label : InferredLabel.forLock(c)) {
                    if (matchesLabel(label, value, contains)) {
                        return true;
                    }
                }
                return hasLabel(root(c), c, value, contains);
            case "field":
                return FieldInfo.matches(c, value);
            default:
                throw new SwingPilotException(400, Codes.INVALID_SELECTOR, "Unknown selector kind '" + kind + "'");
        }
    }

    /** Searches the labels, because a component only knows the last label that was set for it. */
    private static boolean hasLabel(Component from, Component target, String value, boolean contains) {
        if (from instanceof JLabel && ((JLabel) from).getLabelFor() == target
                && matchesLabel((JLabel) from, value, contains)) {
            return true;
        }
        for (Component child : children(from)) {
            if (hasLabel(child, target, value, contains)) {
                return true;
            }
        }
        return false;
    }

    private static Component root(Component c) {
        Component root = c;
        while (root.getParent() != null) {
            root = root.getParent();
        }
        return root;
    }

    /** Labels usually end with a colon: {@code label=Name} finds the field of "Name:". */
    private static boolean matchesLabel(JLabel label, String value, boolean contains) {
        String text = label.getText();
        if (text == null || contains) {
            return VisibleText.matches(label, text, value, contains);
        }
        for (String caption : new String[]{text, VisibleText.of(label, text)}) {
            String trimmed = caption.trim();
            if (VisibleText.matches(label, trimmed, value, false)
                    || trimmed.endsWith(":") && trimmed.substring(0, trimmed.length() - 1).trim().equals(value)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Exact matches also ignore leading and trailing blanks, which older apps put into button texts
     * ("1 " on a function key button); {@code *=} matches a part.
     */
    static boolean matchesText(String actual, String value, boolean contains) {
        if (actual == null) {
            return false;
        }
        return contains ? actual.contains(value) : actual.equals(value) || actual.trim().equals(value.trim());
    }

    /** The tooltip, which is often the only text of an icon button. */
    static String tooltipOf(Component c) {
        return c instanceof javax.swing.JComponent ? ((javax.swing.JComponent) c).getToolTipText() : null;
    }

    /**
     * Text a {@code text=} selector compares: buttons, menu items, labels and text components. A password is
     * never returned, or {@code text=} would become a guessing oracle.
     */
    static String textOf(Component c) {
        if (c instanceof JPasswordField) {
            return null;
        }
        if (c instanceof AbstractButton) {
            return ((AbstractButton) c).getText();
        }
        if (c instanceof JLabel) {
            return ((JLabel) c).getText();
        }
        if (c instanceof JTextComponent) {
            return ((JTextComponent) c).getText();
        }
        return null;
    }

    static boolean isType(Component c, String type) {
        for (Class<?> t = c.getClass(); t != null && t != Object.class; t = t.getSuperclass()) {
            if (t.getName().equals(type) || t.getSimpleName().equals(type)) {
                return true;
            }
        }
        return false;
    }

    private static boolean matchesAccessible(Component c, String needle, boolean contains) {
        AccessibleContext ac = c.getAccessibleContext();
        if (ac == null) {
            return false;
        }
        for (String text : new String[]{ac.getAccessibleName(), ac.getAccessibleDescription(), role(ac)}) {
            if (text == null) {
                continue;
            }
            // the name of a button is its caption, which may be HTML
            String visible = c instanceof JTextComponent ? text : VisibleText.of(text);
            if (contains ? text.contains(needle) || visible.contains(needle)
                    : text.equalsIgnoreCase(needle) || visible.equalsIgnoreCase(needle)) {
                return true;
            }
        }
        return false;
    }

    static String role(AccessibleContext ac) {
        AccessibleRole role = ac.getAccessibleRole();
        return role == null ? null : role.toDisplayString(Locale.ENGLISH);
    }

    /**
     * Logical children: the components of a container, and for a JMenu its menu items, which live in a popup
     * that exists only while the menu is open. Paths ({@link #path}) use the same list.
     */
    static List<Component> children(Component c) {
        if (c instanceof JMenu) {
            return Arrays.asList(((JMenu) c).getMenuComponents());
        }
        if (c instanceof Container) {
            return Arrays.asList(((Container) c).getComponents());
        }
        return Collections.emptyList();
    }

    static Component parent(Component c) {
        Component p = c.getParent();
        if (c instanceof javax.swing.JMenuItem && p instanceof javax.swing.JPopupMenu
                && ((javax.swing.JPopupMenu) p).getInvoker() instanceof JMenu) {
            return ((javax.swing.JPopupMenu) p).getInvoker();
        }
        return p;
    }

    /**
     * Path such as {@code JFrame[0]/JRootPane[0]/JLayeredPane[1]/JPanel[0]/JButton[2]}: type and index among
     * the parent's children. The window itself is {@code [0]}; {@code ref=} tries every showing window in turn.
     * Stable as long as the component structure does not change.
     */
    static String path(Component c) {
        List<String> parts = new ArrayList<>();
        for (Component n = c; n != null; n = parent(n)) {
            Component p = parent(n);
            int index = p == null ? 0 : children(p).indexOf(n);
            parts.add(0, typeName(n) + "[" + Math.max(0, index) + "]");
        }
        StringBuilder sb = new StringBuilder();
        for (String part : parts) {
            if (sb.length() > 0) {
                sb.append('/');
            }
            sb.append(part);
        }
        return sb.toString();
    }

    /**
     * Resolves a path below {@code root}. When {@code root} is a window, the path starts with the window;
     * otherwise (a {@code within} scope) the path is absolute and must lead into the scope.
     */
    static Component findByPath(Component root, String path) {
        String[] parts = path.split("/");
        if (!(root instanceof Window)) {
            for (Window w : windows()) {
                Component hit = findByPath(w, path);
                if (hit != null && isAncestor(root, hit)) {
                    return hit;
                }
            }
            return null;
        }
        if (parts.length == 0 || !pathType(parts[0]).equals(typeName(root))) {
            return null;
        }
        Component current = root;
        for (int i = 1; i < parts.length; i++) {
            List<Component> kids = children(current);
            int index = pathIndex(parts[i]);
            if (index < 0 || index >= kids.size()) {
                return null;
            }
            Component next = kids.get(index);
            String type = pathType(parts[i]);
            if (!type.isEmpty() && !type.equals(typeName(next))) {
                return null;
            }
            current = next;
        }
        return current;
    }

    private static boolean isAncestor(Component ancestor, Component c) {
        for (Component n = c; n != null; n = parent(n)) {
            if (n == ancestor) {
                return true;
            }
        }
        return false;
    }

    private static String pathType(String part) {
        int bracket = part.lastIndexOf('[');
        return bracket < 0 ? part : part.substring(0, bracket);
    }

    private static int pathIndex(String part) {
        int bracket = part.lastIndexOf('[');
        int end = part.endsWith("]") ? part.length() - 1 : part.length();
        if (bracket < 0 || bracket + 1 >= end) {
            return 0;
        }
        try {
            return Integer.parseInt(part.substring(bracket + 1, end));
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /** Simple class name; anonymous classes use their nearest named superclass. */
    static String typeName(Component c) {
        Class<?> type = c.getClass();
        while (type.getSimpleName().isEmpty() && type.getSuperclass() != null) {
            type = type.getSuperclass();
        }
        return type.getSimpleName();
    }

    /** Picks the nth match (0-based, "last" allowed) and reports a helpful error when there is none. */
    static Component pickMatch(String selector, List<Component> all, String nth) {
        if (all.isEmpty()) {
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("selector", selector);
            details.put("nth", nth);
            details.put("matches", 0);
            details.put("candidates", candidates(all, 5));
            details.put("hint", "Call swing_get_view or swing_find to list the components of the active window.");
            throw new SwingPilotException(404, Codes.NODE_NOT_FOUND,
                    "No component matches selector '" + selector + "'", details);
        }
        int index = 0;
        if (!Config.isBlank(nth)) {
            String n = nth.trim();
            if ("last".equalsIgnoreCase(n)) {
                index = all.size() - 1;
            } else {
                try {
                    index = Integer.parseInt(n);
                } catch (NumberFormatException e) {
                    throw new SwingPilotException(400, Codes.INVALID_SELECTOR, "nth must be an integer or 'last'");
                }
                if (index < 0) {
                    throw new SwingPilotException(400, Codes.INVALID_SELECTOR, "nth must be >= 0");
                }
            }
        }
        if (index >= all.size()) {
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("selector", selector);
            details.put("nth", nth);
            details.put("matches", all.size());
            details.put("candidates", candidates(all, 5));
            details.put("hint", "Use nth=<index> within 0.." + (all.size() - 1) + " or a more specific selector.");
            throw new SwingPilotException(404, Codes.NODE_NOT_FOUND, "nth=" + nth + " but selector '" + selector
                    + "' has only " + all.size() + " match(es): " + describe(all, 5), details);
        }
        return all.get(index);
    }

    /** Stable reordering: showing components come first. */
    private static List<Component> preferShowing(List<Component> nodes) {
        if (nodes.size() < 2) {
            return nodes;
        }
        List<Component> showing = new ArrayList<>(nodes.size());
        List<Component> hidden = new ArrayList<>();
        for (Component c : nodes) {
            (c.isShowing() ? showing : hidden).add(c);
        }
        showing.addAll(hidden);
        return showing;
    }

    /** Structured candidates for error details; never includes password contents. */
    static List<Map<String, Object>> candidates(List<Component> nodes, int max) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (int i = 0; i < nodes.size() && i < max; i++) {
            Component c = nodes.get(i);
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("type", typeName(c));
            if (c.getName() != null) {
                m.put("name", c.getName());
            }
            String text = textOf(c);
            if (text != null && !text.isEmpty()) {
                m.put("text", text);
            }
            m.put("ref", path(c));
            m.put("uid", ComponentRegistry.uid(c));
            out.add(m);
        }
        return out;
    }

    /** True when {@code c} is {@code root} or below it (window or component subtree). */
    private static boolean under(Component root, Component c) {
        for (Component cur = c; cur != null; cur = cur.getParent()) {
            if (cur == root) {
                return true;
            }
        }
        return false;
    }

    /** Compact description for ambiguity messages: {@code JButton name=save "Save", JLabel "Name:"}. */
    static String describe(List<Component> nodes, int max) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < nodes.size() && i < max; i++) {
            Component c = nodes.get(i);
            if (sb.length() > 0) {
                sb.append(", ");
            }
            sb.append(typeName(c));
            if (c.getName() != null) {
                sb.append(" name=").append(c.getName());
            }
            String text = textOf(c);
            if (text != null && !text.isEmpty()) {
                sb.append(" \"").append(text.length() > 30 ? text.substring(0, 30) + "..." : text).append('"');
            }
        }
        if (nodes.size() > max) {
            sb.append(", ... (").append(nodes.size() - max).append(" more)");
        }
        return sb.toString();
    }
}
