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
import java.awt.Rectangle;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import javax.swing.Box;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JRadioButton;
import javax.swing.JScrollPane;
import javax.swing.JSeparator;
import javax.swing.JSlider;
import javax.swing.JSpinner;
import javax.swing.JTable;
import javax.swing.JTree;
import javax.swing.JViewport;
import javax.swing.SwingConstants;
import javax.swing.text.JTextComponent;

/**
 * Guesses the label of an input component whose application never called {@code setLabelFor}, from the position
 * of both in the same container: the label directly before the field on its line, or else directly above it.
 * Whenever a second reading is possible there is no guess. Must be called on the EDT.
 */
final class InferredLabel {

    /** Hand-placed forms are a pixel or two off. */
    private static final int TOLERANCE = 2;
    /** Largest gaps between label and field, in multiples of the label's font size. */
    private static final int MAX_BESIDE = 16;
    private static final int MAX_BELOW = 2;

    private InferredLabel() {
    }

    /** The label that belongs to {@code c}, or null: no input component, a real label, nothing near, or ambiguous. */
    static JLabel of(Component c) {
        Component box = unlabeledBox(c);
        if (box == null || !usable(box)) {
            return null;
        }
        Component[] siblings = box.getParent().getComponents();
        boolean ltr = box.getParent().getComponentOrientation().isLeftToRight();
        Rectangle field = place(box, ltr);
        List<JLabel> before = new ArrayList<>();
        List<JLabel> above = new ArrayList<>();
        for (Component s : siblings) {
            if (!(s instanceof JLabel) || !usable(s)) {
                continue;
            }
            Rectangle label = place(s, ltr);
            boolean beside = isBeside(label, field);
            // the cheap test on two rectangles comes first; target() looks at every sibling
            if ((beside || isBelow(label, field, fontSize((JLabel) s))) && isFree((JLabel) s) && target((JLabel) s, siblings, ltr) == box) {
                (beside ? before : above).add((JLabel) s);
            }
        }
        List<JLabel> candidates = before.isEmpty() ? above : before;
        return candidates.size() == 1 ? candidates.get(0) : null;
    }

    /**
     * Labels a deny pattern has to consider for {@code c}: the inferred one. A hidden or never laid out field has
     * no meaningful position but can still be driven, so there every free label next to it counts.
     */
    static List<JLabel> forLock(Component c) {
        Component box = unlabeledBox(c);
        if (box == null) {
            return Collections.emptyList();
        }
        Container parent = box.getParent();
        if (usable(box) && parent.getWidth() > 0 && parent.getHeight() > 0) {
            JLabel label = of(c);
            return label == null ? Collections.<JLabel>emptyList() : Collections.singletonList(label);
        }
        List<JLabel> all = new ArrayList<>();
        for (Component s : parent.getComponents()) {
            if (s instanceof JLabel && isFree((JLabel) s)) {
                all.add((JLabel) s);
            }
        }
        return all;
    }

    /** The input component this label describes, as placed in the container (a scroll pane for its content). */
    private static Component target(JLabel label, Component[] siblings, boolean ltr) {
        Rectangle at = place(label, ltr);
        Rectangle text = textPlace(label, at, ltr);
        List<Component> row = new ArrayList<>();
        List<Component> column = new ArrayList<>();
        int gapBefore = Integer.MAX_VALUE;
        for (Component s : siblings) {
            if (s == label || !usable(s) || isDecoration(s)) {
                continue;
            }
            Rectangle r = place(s, ltr);
            if (sameRow(at, r)) {
                if (r.x >= end(at) - TOLERANCE) {
                    row.add(s);
                } else if (isInput(content(s)) && end(r) <= at.x + TOLERANCE) {
                    gapBefore = Math.min(gapBefore, at.x - end(r));
                }
            }
            if (sameColumn(text, r) && r.y >= bottom(at) - TOLERANCE) {
                column.add(s);
            }
        }
        Component next = nearest(row, ltr, true);
        Component below = nearest(column, ltr, false);
        if (below != null && !(isInput(content(below)) && isBelow(at, place(below, ltr), fontSize(label)))) {
            below = null;
        }
        int gapNext = next == null ? Integer.MAX_VALUE : place(next, ltr).x - end(at);
        boolean colon = String.valueOf(VisibleText.of(label, label.getText())).trim().endsWith(":");
        if (gapBefore < gapNext && gapBefore <= MAX_BESIDE * fontSize(label) && !colon) {
            // closer to the field before it: a unit such as "mm"
            return null;
        }
        if (next != null && isInput(content(next)) && gapNext <= MAX_BESIDE * fontSize(label)) {
            boolean tallNeighbour = below != null && rowsTouch(place(next, ltr), place(below, ltr));
            return tallNeighbour || !isAlone(next, row, ltr, true) ? null : next;
        }
        if (below == null || !isAlone(below, column, ltr, false)) {
            return null;
        }
        for (Component s : row) {
            // something else on the label's own line: only further captions, or a column of its own
            if (!(s instanceof JLabel) && !rowsTouch(place(s, ltr), place(below, ltr))) {
                return null;
            }
        }
        return below;
    }

    private static Component nearest(List<Component> all, boolean ltr, boolean inRow) {
        Component best = null;
        for (Component c : all) {
            if (best == null || start(place(c, ltr), inRow) < start(place(best, ltr), inRow)) {
                best = c;
            }
        }
        return best;
    }

    /** False when another component starts before the nearest one ends, so both are equally "next". */
    private static boolean isAlone(Component nearest, List<Component> all, boolean ltr, boolean inRow) {
        Rectangle r = place(nearest, ltr);
        int limit = (inRow ? end(r) : bottom(r)) - TOLERANCE;
        for (Component c : all) {
            if (c != nearest && start(place(c, ltr), inRow) < limit) {
                return false;
            }
        }
        return true;
    }

    /** {@code c}, or the scroll pane around it, when it is an input component without a real label. */
    private static Component unlabeledBox(Component c) {
        if (!isInput(c)) {
            return null;
        }
        Component box = c;
        if (c.getParent() instanceof JViewport && c.getParent().getParent() instanceof JScrollPane
                && content(c.getParent().getParent()) == c) {
            box = c.getParent().getParent();
        }
        if (box.getParent() == null || hasRealLabel(c) || hasRealLabel(box)) {
            return null;
        }
        for (Component s : box.getParent().getComponents()) {
            if (s instanceof JLabel && (((JLabel) s).getLabelFor() == c || ((JLabel) s).getLabelFor() == box)) {
                return null;
            }
        }
        return box;
    }

    private static boolean hasRealLabel(Component c) {
        return c instanceof JComponent && ((JComponent) c).getClientProperty("labeledBy") instanceof JLabel;
    }

    private static Component content(Component c) {
        if (c instanceof JScrollPane) {
            JViewport viewport = ((JScrollPane) c).getViewport();
            return viewport == null ? null : viewport.getView();
        }
        return c;
    }

    private static boolean isInput(Component c) {
        if (c instanceof JCheckBox || c instanceof JRadioButton) {
            // with a text of its own it needs no label
            String text = Selectors.textOf(c);
            return text == null || text.trim().isEmpty();
        }
        return c instanceof JTextComponent || c instanceof JComboBox || c instanceof JSpinner || c instanceof JSlider
                || c instanceof JList || c instanceof JTable || c instanceof JTree;
    }

    /** A label with words that is not already attached to a component. */
    private static boolean isFree(JLabel label) {
        return label.getLabelFor() == null && hasWords(label);
    }

    private static boolean hasWords(JLabel label) {
        String text = VisibleText.of(label, label.getText());
        for (int i = 0; text != null && i < text.length(); i++) {
            if (Character.isLetterOrDigit(text.charAt(i))) {
                return true;
            }
        }
        return false;
    }

    /** Spacers, separators, icons and markers such as "*" do not stand between a label and its field. */
    private static boolean isDecoration(Component c) {
        return c instanceof JSeparator || c instanceof Box.Filler || c instanceof JLabel && !hasWords((JLabel) c)
                || c instanceof JPanel && ((JPanel) c).getComponentCount() == 0;
    }

    private static boolean usable(Component c) {
        return c.isVisible() && c.getWidth() > 0 && c.getHeight() > 0;
    }

    /** Bounds in reading direction: mirrored for right-to-left containers, so "after" is always a larger x. */
    private static Rectangle place(Component c, boolean ltr) {
        return new Rectangle(ltr ? c.getX() : -c.getX() - c.getWidth(), c.getY(), c.getWidth(), c.getHeight());
    }

    /** A label stretched over the whole width still describes only what is below its text. */
    private static Rectangle textPlace(JLabel label, Rectangle at, boolean ltr) {
        int alignment = label.getHorizontalAlignment();
        boolean atStart = alignment == SwingConstants.LEADING
                || alignment == (ltr ? SwingConstants.LEFT : SwingConstants.RIGHT);
        int width = atStart ? Math.max(1, Math.min(at.width, label.getPreferredSize().width)) : at.width;
        return new Rectangle(at.x, at.y, width, at.height);
    }

    private static boolean isBeside(Rectangle label, Rectangle field) {
        return sameRow(label, field) && field.x >= end(label) - TOLERANCE;
    }

    private static boolean isBelow(Rectangle label, Rectangle field, int fontSize) {
        int gap = field.y - bottom(label);
        return gap >= -TOLERANCE && gap <= MAX_BELOW * fontSize;
    }

    private static int fontSize(JLabel label) {
        return label.getFont() == null ? 12 : Math.max(12, label.getFont().getSize());
    }

    private static boolean sameRow(Rectangle a, Rectangle b) {
        return 2 * (Math.min(bottom(a), bottom(b)) - Math.max(a.y, b.y)) >= Math.min(a.height, b.height);
    }

    private static boolean sameColumn(Rectangle a, Rectangle b) {
        return 2 * (Math.min(end(a), end(b)) - Math.max(a.x, b.x)) >= Math.min(a.width, b.width);
    }

    private static boolean rowsTouch(Rectangle a, Rectangle b) {
        return Math.min(bottom(a), bottom(b)) - Math.max(a.y, b.y) > TOLERANCE;
    }

    private static int start(Rectangle r, boolean inRow) {
        return inRow ? r.x : r.y;
    }

    private static int end(Rectangle r) {
        return r.x + r.width;
    }

    private static int bottom(Rectangle r) {
        return r.y + r.height;
    }
}
