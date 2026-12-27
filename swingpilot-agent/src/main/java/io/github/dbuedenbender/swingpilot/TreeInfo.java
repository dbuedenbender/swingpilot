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
import java.awt.Window;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.swing.AbstractButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JLayeredPane;
import javax.swing.JList;
import javax.swing.JMenu;
import javax.swing.JProgressBar;
import javax.swing.JRootPane;
import javax.swing.JScrollBar;
import javax.swing.JScrollPane;
import javax.swing.JSlider;
import javax.swing.JSpinner;
import javax.swing.JSplitPane;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JToggleButton;
import javax.swing.JTree;
import javax.swing.JViewport;
import javax.swing.RootPaneContainer;
import javax.swing.table.JTableHeader;
import javax.swing.text.JTextComponent;

/** Component tree and compact view for {@code /tree} and {@code /view}. */
final class TreeInfo {

    private TreeInfo() {
    }

    static Map<String, Object> tree(Component c, boolean full, int depth, int maxDepth) {
        return tree(c, full, depth, maxDepth, new int[]{0}, Integer.MAX_VALUE, new boolean[2]);
    }

    /** Tree with a node budget; sets {@code truncated} on the node where the budget or depth ends, and
     * {@code nodeLimit} on the root when the budget was the reason. */
    static Map<String, Object> treeLimited(Component c, boolean full, int maxDepth, int maxNodes) {
        boolean[] truncated = new boolean[2];
        Map<String, Object> root = tree(c, full, 0, maxDepth, new int[]{0}, Math.max(1, maxNodes), truncated);
        if (truncated[0]) {
            root.put("truncated", true);
        }
        if (truncated[1]) {
            root.put("nodeLimit", Math.max(1, maxNodes));
        }
        return root;
    }

    /** {@code truncated}: [0] anything was left out, [1] because of {@code maxNodes}. */
    private static Map<String, Object> tree(Component c, boolean full, int depth, int maxDepth,
            int[] count, int maxNodes, boolean[] truncated) {
        count[0]++;
        Map<String, Object> m = NodeInfo.info(c);
        List<Component> kids = children(c, full);
        if (depth >= maxDepth || count[0] >= maxNodes) {
            if (!kids.isEmpty()) {
                m.put("truncated", true);
                truncated[0] = true;
                truncated[1] |= depth < maxDepth;
            }
            return m;
        }
        if (!kids.isEmpty()) {
            List<Map<String, Object>> list = new ArrayList<>();
            for (Component k : kids) {
                if (count[0] >= maxNodes) {
                    m.put("truncated", true);
                    truncated[0] = true;
                    truncated[1] = true;
                    break;
                }
                list.add(tree(k, full, depth + 1, maxDepth, count, maxNodes, truncated));
            }
            m.put("children", list);
        }
        return m;
    }

    /**
     * Children for the tree and the view. Unless {@code full}, the internals of Swing components are left out:
     * the root pane shows its content pane and menu bar, a scroll pane its view, and combo boxes, spinners,
     * tables, lists, trees and text components show no children.
     */
    static List<Component> children(Component c, boolean full) {
        if (full) {
            return Selectors.children(c);
        }
        if (c instanceof RootPaneContainer && c instanceof Window) {
            return rootPaneChildren(((RootPaneContainer) c).getRootPane());
        }
        if (c instanceof JRootPane) {
            return rootPaneChildren((JRootPane) c);
        }
        if (c instanceof JScrollPane) {
            Component view = ((JScrollPane) c).getViewport() == null ? null : ((JScrollPane) c).getViewport().getView();
            return view == null ? Collections.<Component>emptyList() : Collections.singletonList(view);
        }
        if (c instanceof JViewport) {
            Component view = ((JViewport) c).getView();
            return view == null ? Collections.<Component>emptyList() : Collections.singletonList(view);
        }
        if (c instanceof JSplitPane) {
            List<Component> sides = new ArrayList<>();
            for (Component side : new Component[]{((JSplitPane) c).getLeftComponent(), ((JSplitPane) c).getRightComponent()}) {
                if (side != null) {
                    sides.add(side);
                }
            }
            return sides;
        }
        if (c instanceof JTabbedPane) {
            JTabbedPane tabs = (JTabbedPane) c;
            List<Component> pages = new ArrayList<>();
            for (int i = 0; i < tabs.getTabCount(); i++) {
                if (tabs.getComponentAt(i) != null) {
                    pages.add(tabs.getComponentAt(i));
                }
            }
            return pages;
        }
        if (c instanceof JMenu) {
            return Selectors.children(c);
        }
        if (c instanceof JComboBox || c instanceof JSpinner || c instanceof JTable || c instanceof JList
                || c instanceof JTree || c instanceof JTextComponent || c instanceof AbstractButton
                || c instanceof JSlider || c instanceof JScrollBar || c instanceof JProgressBar
                || c instanceof JTableHeader) {
            return Collections.emptyList();
        }
        return Selectors.children(c);
    }

    private static List<Component> rootPaneChildren(JRootPane root) {
        if (root == null) {
            return Collections.emptyList();
        }
        List<Component> kids = new ArrayList<>();
        if (root.getJMenuBar() != null) {
            kids.add(root.getJMenuBar());
        }
        if (root.getContentPane() != null) {
            kids.add(root.getContentPane());
        }
        return kids;
    }

    /** Compact flat list of showing, interesting components for AI agents; much smaller than the tree. */
    static Map<String, Object> view(Window window, int maxDepth, int limit) {
        List<Map<String, Object>> nodes = new ArrayList<>();
        boolean truncated = collectView(window, 0, maxDepth, limit, nodes);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("count", nodes.size());
        m.put("truncated", truncated);
        m.put("nodes", nodes);
        return m;
    }

    private static boolean collectView(Component c, int depth, int maxDepth, int limit, List<Map<String, Object>> out) {
        if (!c.isShowing()) {
            return false;
        }
        if (out.size() >= limit) {
            return containsInteresting(c, depth, maxDepth);
        }
        if (interesting(c)) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("depth", depth);
            m.put("type", Selectors.typeName(c));
            m.put("ref", Selectors.path(c));
            m.put("uid", ComponentRegistry.uid(c));
            if (c.getName() != null) {
                m.put("name", c.getName());
            }
            String label = NodeInfo.labeledBy(c);
            if (label != null) {
                m.put("label", label);
            }
            if (borderTitle(c) != null) {
                m.put("title", borderTitle(c));
            }
            NodeInfo.putText(c, m);
            NodeInfo.putIcon(c, m);
            Object value = NodeInfo.value(c);
            if (value != null) {
                m.put("value", value);
            }
            if (c instanceof JToggleButton) {
                m.put("selected", ((AbstractButton) c).isSelected());
            }
            if (c instanceof JComponent && ((JComponent) c).getToolTipText() != null) {
                m.put("tooltip", ((JComponent) c).getToolTipText());
            }
            String accessibleName = NodeInfo.ownAccessibleName(c);
            if (accessibleName != null) {
                m.put("accessibleName", accessibleName);
            }
            m.put("disabled", !c.isEnabled());
            m.put("focused", c.isFocusOwner());
            out.add(m);
        }
        if (depth >= maxDepth) {
            return false;
        }
        for (Component child : children(c, false)) {
            if (collectView(child, depth + 1, maxDepth, limit, out)) {
                return true;
            }
        }
        return false;
    }

    /** True when the subtree would contribute another node beyond the view limit. */
    private static boolean containsInteresting(Component c, int depth, int maxDepth) {
        if (!c.isShowing()) {
            return false;
        }
        if (interesting(c)) {
            return true;
        }
        if (depth >= maxDepth) {
            return false;
        }
        for (Component child : children(c, false)) {
            if (containsInteresting(child, depth + 1, maxDepth)) {
                return true;
            }
        }
        return false;
    }

    static boolean interesting(Component c) {
        if (c.getName() != null && !(c instanceof Window) && !(c instanceof JRootPane) && !rootPanePartName(c.getName())) {
            return true;
        }
        if (borderTitle(c) != null) {
            return true;
        }
        // custom painted components often have nothing but an accessible name
        if (c instanceof JComponent && !(c instanceof JRootPane) && !(c instanceof JLayeredPane)
                && !(c instanceof JViewport) && !(c instanceof JScrollPane) && NodeInfo.ownAccessibleName(c) != null) {
            return true;
        }
        if (c instanceof JLabel) {
            String text = ((JLabel) c).getText();
            return text != null && !text.trim().isEmpty();
        }
        return c instanceof AbstractButton || c instanceof JTextComponent || c instanceof JComboBox
                || c instanceof JList || c instanceof JTable || c instanceof JTree || c instanceof JTabbedPane
                || c instanceof JSlider || c instanceof JSpinner || c instanceof JProgressBar;
    }

    /** Title of a TitledBorder (also inside a CompoundBorder): the caption of a group of fields. */
    static String borderTitle(Component c) {
        if (!(c instanceof JComponent)) {
            return null;
        }
        return borderTitle(((JComponent) c).getBorder(), 0);
    }

    private static String borderTitle(javax.swing.border.Border border, int depth) {
        if (border instanceof javax.swing.border.TitledBorder) {
            String title = ((javax.swing.border.TitledBorder) border).getTitle();
            return title == null || title.trim().isEmpty() ? null : title;
        }
        if (border instanceof javax.swing.border.CompoundBorder && depth < 5) {
            javax.swing.border.CompoundBorder compound = (javax.swing.border.CompoundBorder) border;
            String outside = borderTitle(compound.getOutsideBorder(), depth + 1);
            return outside != null ? outside : borderTitle(compound.getInsideBorder(), depth + 1);
        }
        return null;
    }

    /** JRootPane names its parts "<root name>.contentPane" etc. ("null.contentPane" when unnamed). */
    static boolean rootPanePartName(String name) {
        return name.endsWith(".contentPane") || name.endsWith(".glassPane") || name.endsWith(".layeredPane");
    }
}
