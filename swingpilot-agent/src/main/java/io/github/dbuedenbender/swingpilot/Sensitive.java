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
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.WeakHashMap;
import javax.swing.AbstractButton;
import javax.swing.DefaultCellEditor;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JPopupMenu;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.table.TableCellEditor;
import javax.swing.table.TableCellRenderer;
import javax.swing.table.TableColumn;

/**
 * Decides whose content a recording must not contain: password fields, fields that edit a password cell or tree
 * node, editable combo boxes with password entries, components marked with the client
 * property {@code swingpilot.sensitive}, components that match {@code swingpilot.sensitive=<selectors>} (both
 * also through an ancestor), and components whose name or label sounds like a secret.
 */
final class Sensitive {

    static final String PROPERTY = "swingpilot.sensitive";

    private static final String[] WORDS = {"password", "passwort", "kennwort", "passwd", "passphrase", "pwd", "secret",
        "token", "credential", "apikey"};

    private static volatile List<String> patterns = Collections.emptyList();

    /** Columns whose editor turned out to be sensitive when it opened. */
    private static final Set<TableColumn> COLUMNS = Collections.synchronizedSet(
            Collections.newSetFromMap(new WeakHashMap<TableColumn, Boolean>()));

    private Sensitive() {
    }

    /** Same grammar as the deny list; an invalid pattern keeps the endpoint from starting. */
    static void setPatterns(List<String> selectors) {
        patterns = DenyList.validated("sensitive", selectors);
    }

    static boolean isSensitive(Component c) {
        if (isMarked(c)) {
            return true;
        }
        // a button or tab holds no typed content; "Reset password" must stay recordable
        return !(c instanceof AbstractButton) && !(c instanceof JTabbedPane)
                && (soundsSecret(c.getName()) || soundsSecret(NodeInfo.labeledBy(c)));
    }

    static void remember(TableColumn column) {
        COLUMNS.add(column);
    }

    /** A cell whose column, renderer or editor is marked; an editor of the application's own is known once it opened. */
    static boolean isMarked(JTable table, int row, int column) {
        if (COLUMNS.contains(table.getColumnModel().getColumn(column))) {
            return true;
        }
        try {
            TableCellRenderer renderer = table.getCellRenderer(row, column);
            if (renderer instanceof Component && isMarkedPart((Component) renderer)
                    || renderer != null && isMarkedPart(table.prepareRenderer(renderer, row, column))) {
                return true;
            }
            TableCellEditor editor = table.getCellEditor(row, column);
            return editor instanceof DefaultCellEditor && isMarkedPart(((DefaultCellEditor) editor).getComponent());
        } catch (RuntimeException | LinkageError e) {
            return false; // CellText shows such a cell by its own text
        }
    }

    /** Password content, client property or operator list. */
    static boolean isMarked(Component c) {
        if (CellText.isSecretField(c) || c instanceof JComboBox && ((JComboBox<?>) c).isEditable()
                && CellText.isSecret((JComboBox<?>) c)) {
            return true;
        }
        return isListed(c);
    }

    /** For a renderer or editor, which can serve other cells too; {@link CellText} knows which cells show passwords. */
    static boolean isMarkedPart(Component c) {
        return isListed(c) || c != null && soundsSecret(c.getName());
    }

    private static boolean isListed(Component c) {
        List<String> selectors = patterns;
        for (Component n = c; n != null; n = n instanceof JPopupMenu ? ((JPopupMenu) n).getInvoker() : Selectors.parent(n)) {
            Object flag = n instanceof JComponent ? ((JComponent) n).getClientProperty(PROPERTY) : null;
            if (Boolean.TRUE.equals(flag) || flag instanceof String && "true".equalsIgnoreCase(((String) flag).trim())) {
                return true;
            }
            for (String selector : selectors) {
                if (Selectors.matchesSelf(n, selector)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** {@code pin} counts only as a word of its own: pinField does, spinner does not. */
    static boolean soundsSecret(String text) {
        if (text == null || text.isEmpty()) {
            return false;
        }
        String letters = text.replaceAll("[^\\p{L}]+", "").toLowerCase(Locale.ROOT);
        for (String word : WORDS) {
            if (letters.contains(word)) {
                return true;
            }
        }
        for (String part : text.split("(?<=\\p{Ll})(?=\\p{Lu})|(?<=\\p{Lu})(?=\\p{Lu}\\p{Ll})|[^\\p{L}]+")) {
            if ("pin".equalsIgnoreCase(part)) {
                return true;
            }
        }
        return false;
    }
}
