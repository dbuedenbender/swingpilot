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
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Pattern;
import javax.swing.AbstractButton;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JTable;
import javax.swing.JTree;
import javax.swing.text.JTextComponent;

/**
 * Finds a selector that leads back to a component. Never uses the content of a text component, which could be
 * what the person typed.
 */
final class RecorderSelector {

    private static final int MAX_LENGTH = 200;
    private static final int MAX_TEXT = 80;
    private static final int MAX_SCOPES = 5;
    /** Names that AWT, Swing or the look and feel generate. */
    private static final Pattern GENERATED = Pattern.compile("(OptionPane|ComboBox|Spinner)\\..*"
            + "|.*\\.(contentPane|glassPane|layeredPane)|(frame|dialog|win|panel)\\d+");

    private RecorderSelector() {
    }

    /** Selector arguments of a step. */
    static final class Target {
        final String selector;
        final String within;
        final String nth;
        final String warning;
        final boolean sensitive;

        Target(String selector, String within, String nth, String warning, boolean sensitive) {
            this.selector = selector;
            this.within = within;
            this.nth = nth;
            this.warning = warning;
            this.sensitive = sensitive;
        }

        RecorderLog.Step step(String action, String tool, Component c) {
            RecorderLog.Step s = new RecorderLog.Step(action, tool, c).with("selector", selector);
            if (within != null) {
                s.with("within", within);
            }
            if (nth != null) {
                s.with("nth", nth);
            }
            return s.warn(warning);
        }
    }

    /** Null when nothing leads to the component, e.g. because its window is closed. */
    static Target resolve(Component c, List<? extends Component> roots) {
        boolean sensitive = Sensitive.isSensitive(c);
        // the other candidates create the accessible context, which leaves listeners in some components
        String name = named(c);
        if (name != null && !name.contains("${") && isOnly(c, matches(name, roots))) {
            return new Target(name, null, null, null, sensitive);
        }
        List<String> candidates = candidates(c, sensitive);
        for (String s : candidates) {
            if (isOnly(c, matches(s, roots))) {
                return new Target(s, null, null, null, sensitive);
            }
        }
        int scopes = 0;
        for (Component a = Selectors.parent(c); a != null && scopes < MAX_SCOPES; a = Selectors.parent(a)) {
            String within = scope(a);
            if (within == null || !isOnly(a, matches(within, roots))) {
                continue;
            }
            scopes++;
            for (String s : candidates) {
                if (isOnly(c, matches(s, Collections.singletonList(a)))) {
                    return new Target(s, within, null, null, sensitive);
                }
            }
        }
        for (String s : candidates) {
            List<Component> all = matches(s, roots);
            int index = indexOf(c, all);
            if (index >= 0) {
                return new Target(s, null, String.valueOf(index), "selector matches " + all.size()
                        + " components, recorded with nth; give the component a name", sensitive);
            }
        }
        String ref = "ref=" + Selectors.path(c);
        List<Component> all = matches(ref, roots);
        int index = indexOf(c, all);
        return index < 0 ? null : new Target(ref, null, all.size() == 1 ? null : String.valueOf(index),
                "recorded by position in the component tree; give the component a name", sensitive);
    }

    static List<String> candidates(Component c, boolean sensitive) {
        List<String> out = new ArrayList<>();
        add(out, named(c));
        String label = NodeInfo.labeledBy(c);
        if (label != null) {
            add(out, prefixed("label=", label.trim().replaceFirst(":$", "").trim(), MAX_LENGTH));
        }
        String text = null;
        if (!sensitive && !showsPasswords(c)) {
            boolean field = c instanceof JTextComponent;
            if (c instanceof AbstractButton || c instanceof JLabel) {
                text = Selectors.textOf(c);
                add(out, prefixed("text=", text, MAX_TEXT));
            }
            String tooltip = Selectors.tooltipOf(c);
            // some fields repeat their content as tooltip
            String content = field && tooltip != null ? ((JTextComponent) c).getText() : null;
            if (content == null || content.isEmpty() || !tooltip.contains(content)) {
                add(out, prefixed("tooltip=", tooltip, MAX_TEXT));
            }
            if (!field && c.getAccessibleContext() != null) {
                String name = c.getAccessibleContext().getAccessibleName();
                add(out, name == null || name.equals(text) ? null : prefixed("accessible=", name, MAX_TEXT));
            }
        }
        String type = Selectors.typeName(c);
        add(out, type.matches("[A-Z][A-Za-z0-9_$]*") ? type : null);
        return out;
    }

    /** Applications copy the text under the mouse into the tooltip or accessible name of a table, list or tree. */
    private static boolean showsPasswords(Component c) {
        if (c instanceof JTable) {
            JTable table = (JTable) c;
            for (int column = 0; column < table.getColumnCount(); column++) {
                if (CellText.isSecretColumn(table, column)) {
                    return true;
                }
            }
            return false;
        }
        if (c instanceof JTree) {
            JTree tree = (JTree) c;
            return tree.getModel() != null && tree.getModel().getRoot() != null
                    && CellText.isSecret(tree, tree.getModel().getRoot());
        }
        return c instanceof JList && CellText.isSecret((JList<?>) c)
                || c instanceof JComboBox && CellText.isSecret((JComboBox<?>) c);
    }

    private static String scope(Component a) {
        String name = named(a);
        return name != null ? name : prefixed("title=", TreeInfo.borderTitle(a), MAX_TEXT);
    }

    private static String named(Component c) {
        String name = c.getName();
        if (name == null || GENERATED.matcher(name).matches()) {
            return null;
        }
        return name.matches("[a-z_$][A-Za-z0-9_$\\-]*") ? name : prefixed("name=", name, MAX_LENGTH);
    }

    private static String prefixed(String prefix, String value, int max) {
        return Config.isBlank(value) || value.length() > max ? null : prefix + value;
    }

    /** A replay would take {@code ${...}} for a variable. */
    private static void add(List<String> out, String candidate) {
        if (candidate != null && candidate.length() <= MAX_LENGTH + 10 && !candidate.contains("${")) {
            out.add(candidate);
        }
    }

    private static List<Component> matches(String selector, List<? extends Component> roots) {
        try {
            return Selectors.findAll(selector, roots);
        } catch (SwingPilotException e) {
            return Collections.emptyList();
        }
    }

    private static boolean isOnly(Component c, List<Component> all) {
        return all.size() == 1 && all.get(0) == c;
    }

    private static int indexOf(Component c, List<Component> all) {
        for (int i = 0; i < all.size(); i++) {
            if (all.get(i) == c) {
                return i;
            }
        }
        return -1;
    }
}
