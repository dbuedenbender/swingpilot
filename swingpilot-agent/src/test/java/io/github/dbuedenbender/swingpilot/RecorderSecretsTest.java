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
import org.junit.Test;

import java.awt.Component;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Random;
import java.util.regex.Pattern;
import javax.swing.DefaultCellEditor;
import javax.swing.JComboBox;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.JTree;
import javax.swing.ListCellRenderer;
import javax.swing.table.DefaultTableModel;
import javax.swing.table.TableCellRenderer;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeCellRenderer;
import javax.swing.tree.TreeCellRenderer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** What the user recorder keeps out of its steps; needs no window. */
public class RecorderSecretsTest {

    private static final String PASSWORD = "Tr0ub4dor";

    /** Draws dots for every value, or for {@code only} one. */
    static final class Dots extends JPasswordField implements TableCellRenderer, ListCellRenderer<Object>, TreeCellRenderer {
        private static final long serialVersionUID = 1L;
        private final String only;

        Dots(String only) {
            this.only = only;
        }

        private Component show(Object value) {
            setText(String.valueOf(value));
            return this;
        }

        @Override
        public Component getTableCellRendererComponent(JTable t, Object value, boolean selected, boolean focus, int row, int column) {
            return show(value);
        }

        @Override
        public Component getListCellRendererComponent(JList<?> l, Object value, int index, boolean selected, boolean focus) {
            return show(value);
        }

        @Override
        public Component getTreeCellRendererComponent(JTree tree, Object value, boolean selected, boolean expanded,
                boolean leaf, int row, boolean focus) {
            return only == null || only.equals(String.valueOf(value)) ? show(value)
                    : new DefaultTreeCellRenderer().getTreeCellRendererComponent(tree, value, selected, expanded, leaf, row, focus);
        }
    }

    private static JTable table() {
        return new JTable(new DefaultTableModel(new Object[][]{{"A", PASSWORD}, {"A", "other"}}, new Object[]{"Code", "Entry"}));
    }

    private static Target target() {
        return new Target("x", null, null, null, false);
    }

    // ---------------------------------------------------------------- password cells, items and nodes

    @Test
    public void rowConditionsLeaveOutPasswordCells() {
        JTable t = table();
        assertEquals("Entry=" + PASSWORD, RecorderTables.rowArgument(t, 0).value);
        t.getColumnModel().getColumn(1).setCellRenderer(new Dots(null));
        assertEquals("password renderer, plain editor", 0, RecorderTables.rowArgument(t, 0).value);
        t = table();
        t.getColumnModel().getColumn(1).setCellEditor(new DefaultCellEditor(new JPasswordField()));
        assertEquals("plain renderer, password editor", 0, RecorderTables.rowArgument(t, 0).value);
        assertEquals("row recorded by index", RecorderTables.rowArgument(t, 0).warning);
    }

    @Test
    public void passwordItemsAreRecordedByIndex() {
        JList<String> list = new JList<>(new String[]{"a", PASSWORD});
        list.setCellRenderer(new Dots(null));
        assertEquals("{selector=x, index=1}", RecorderChoices.selectStep(list, target(), 1).args.toString());
        JComboBox<String> combo = new JComboBox<>(new String[]{"a", PASSWORD});
        combo.setRenderer(new Dots(null));
        assertEquals("{selector=x, index=1}", RecorderChoices.selectStep(combo, target(), 1).args.toString());
        assertFalse("its entries can still be picked", Sensitive.isSensitive(combo));
        combo.setEditable(true);
        assertTrue("text typed into it is a password", Sensitive.isSensitive(combo));
    }

    @Test
    public void passwordNodesAreRecordedByIndex() throws Exception {
        DefaultMutableTreeNode root = new DefaultMutableTreeNode("Root");
        DefaultMutableTreeNode secret = new DefaultMutableTreeNode(PASSWORD);
        secret.add(new DefaultMutableTreeNode("Leaf"));
        root.add(secret);
        JTree tree = new JTree(root);
        tree.expandRow(1);
        assertEquals("Root > " + PASSWORD, item(tree, 1).args.get("value"));
        tree.setCellRenderer(new Dots(PASSWORD));
        assertEquals("{index=1}", item(tree, 1).args.toString());
        assertEquals("not by a path through the secret", "{value=Leaf}", item(tree, 2).args.toString());
        tree.setCellRenderer(new Dots(null));
        assertEquals("{index=2}", item(tree, 2).args.toString());
    }

    private static Step item(JTree tree, int row) throws Exception {
        return RecorderChoices.treeItem(new Step("tree", "", tree), tree, tree.getPathForRow(row));
    }

    @Test
    public void aPlainEditorOfAPasswordCellOrNodeIsSensitive() {
        JTable t = table();
        assertTrue(t.editCellAt(0, 1));
        assertFalse(Sensitive.isSensitive(t.getEditorComponent()));
        assertFalse(RecorderTables.isSensitive(t, 0, 1));
        t.getColumnModel().getColumn(1).setCellRenderer(new Dots(null));
        assertTrue(Sensitive.isSensitive(t.getEditorComponent()));
        assertTrue(RecorderTables.isSensitive(t, 0, 1));
        assertFalse(RecorderTables.isSensitive(t, 0, 0));

        JTree tree = new JTree(new DefaultMutableTreeNode(PASSWORD));
        JTextField field = new JTextField(PASSWORD);
        tree.setEditable(true);
        tree.startEditingAtPath(tree.getPathForRow(0));
        tree.add(field);
        assertFalse(Sensitive.isSensitive(field));
        tree.setCellRenderer(new Dots(null));
        assertEquals(tree.getEditingPath() != null, Sensitive.isSensitive(field));
    }

    @Test
    public void tooltipsAndNamesOfComponentsWithPasswordsAreNoSelectors() {
        JTable t = table();
        JList<String> list = new JList<>(new String[]{PASSWORD});
        JComboBox<String> combo = new JComboBox<>(new String[]{PASSWORD});
        JTree tree = new JTree(new DefaultMutableTreeNode(PASSWORD));
        for (javax.swing.JComponent c : new javax.swing.JComponent[]{t, list, combo, tree}) {
            c.setToolTipText(PASSWORD);
            c.getAccessibleContext().setAccessibleName(PASSWORD);
            assertTrue(RecorderSelector.candidates(c, false).toString().contains(PASSWORD));
        }
        t.getColumnModel().getColumn(1).setCellRenderer(new Dots(null));
        list.setCellRenderer(new Dots(null));
        combo.setRenderer(new Dots(null));
        tree.setCellRenderer(new Dots(null));
        for (Component c : new Component[]{t, list, combo, tree}) {
            assertEquals(Collections.singletonList(c.getClass().getSimpleName()), RecorderSelector.candidates(c, false));
        }
    }

    // ---------------------------------------------------------------- typed secrets in other steps

    private static RecorderSecrets knowing(String... typed) {
        RecorderSecrets s = new RecorderSecrets();
        for (String text : typed) {
            s.variable(new JPanel(), "pw", s.digest(text.toCharArray()));
        }
        return s;
    }

    @Test
    public void replacementDependsOnLengthAndKind() {
        String[][] cases = {
            {"ab", "ab", "ab"}, {"ab", "text=ab", "text=ab"},
            {"abc", "abc", "${pw}"}, {"abc", "text=abc", "text=${pw}"}, {"abc", "Code=abc;Kind=x", "Code=${pw};Kind=x"},
            {"abc", "the abc", "the abc"},
            {"1234", "Order=1234;Kind=x", "Order=${pw};Kind=x"}, {"1234", "Order=51234", "Order=51234"},
            {"1234", "1234_a 1234", "1234_a ${pw}"}, {"summer", "text=Midsummer", "text=Midsummer"},
            {"summer", "text=summer!", "text=${pw}!"}, {"a.b!", "xa.b!x", "xa.b!x"}, {"a.b!", "x a.b!x", "x ${pw}x"},
            {PASSWORD, "xx" + PASSWORD + "yy" + PASSWORD, "xx${pw}yy${pw}"}, {PASSWORD, "Tr0ub4do", "Tr0ub4do"},
            {PASSWORD, "", ""}};
        for (String[] c : cases) {
            assertEquals(c[0] + " in " + c[1], c[2], knowing(c[0]).replace(c[1]));
        }
        assertEquals("the longest one first", "${pw2} ${pw}", knowing("Secret1", "Secret1-long").replace("Secret1-long Secret1"));
        StringBuilder big = new StringBuilder();
        for (int i = 0; i < 20000; i++) {
            big.append((char) ('a' + i * 7 % 26));
        }
        assertEquals(big + "${pw}" + big, knowing(PASSWORD).replace(big + PASSWORD + big));
    }

    /** The rules of SecretText in the MCP server, as a regular expression. */
    private static String expected(List<String> secrets, String text) {
        List<String> sorted = new ArrayList<>(new LinkedHashSet<>(secrets));
        Collections.sort(sorted, new Comparator<String>() {
            @Override
            public int compare(String a, String b) {
                return b.length() - a.length();
            }
        });
        StringBuilder p = new StringBuilder();
        for (String v : sorted) {
            if (v.length() < 3) {
                continue;
            }
            p.append(p.length() == 0 ? "" : "|");
            if (v.length() == 3) {
                p.append("(?<==)").append(Pattern.quote(v)).append("(?=$|;)|\\A").append(Pattern.quote(v)).append("\\z");
            } else if (v.length() >= 6 && !v.matches("\\p{L}+|\\p{N}+")) {
                p.append(Pattern.quote(v));
            } else {
                p.append(v.substring(0, 1).matches("[\\p{L}\\p{N}_]") ? "(?<!" + "[\\p{L}\\p{N}_]" + ")" : "").append(Pattern.quote(v))
                        .append(v.substring(v.length() - 1).matches("[\\p{L}\\p{N}_]") ? "(?!" + "[\\p{L}\\p{N}_]" + ")" : "");
            }
        }
        return p.length() == 0 ? text : Pattern.compile(p.toString()).matcher(text).replaceAll("<>");
    }

    private static String random(Random r, String alphabet, int n) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < n; i++) {
            sb.append(alphabet.charAt(r.nextInt(alphabet.length())));
        }
        return sb.toString();
    }

    @Test
    public void sameRulesAsTheMcpServer() {
        Random r = new Random(7);
        String alphabet = "ab1=; _";
        JTextField field = new JTextField();
        int hits = 0;
        for (int n = 0; n < 50000; n++) {
            List<String> values = new ArrayList<>();
            for (int i = 0; i < 1 + r.nextInt(3); i++) {
                values.add(random(r, alphabet, 1 + r.nextInt(8)));
            }
            RecorderSecrets s = new RecorderSecrets();
            for (String v : values) {
                s.variable(field, "x", s.digest(v.toCharArray()));
            }
            String text = random(r, alphabet, 25);
            if (r.nextBoolean()) {
                text = text.substring(0, 8) + values.get(0) + text.substring(8);
            }
            String e = expected(values, text);
            String replaced = s.replace(text);
            if (!s.overlapped()) {
                hits += e.equals(text) ? 0 : 1;
                assertEquals(values + " in '" + text + "'", e, replaced.replaceAll("\\$\\{[^}]+\\}", "<>"));
            }
        }
        assertTrue(hits > 1000);
    }

    @Test
    public void overlappingSecretsLeaveNoTailButAWarning() {
        RecorderLog log = new RecorderLog();
        log.add(new Step("text", "swing_set_text", null).with("selector", "a").with("text", "x #abc12-geheim!9 y"));
        log.replaceSecrets(knowing("#abc12", "c12-geheim!9"));
        assertEquals("[{tool=swing_set_text, args={selector=a, text=x ${pw} y}}]", log.steps().toString());
        assertTrue(log.warnings().toString(), log.warnings().toString().contains("two typed secrets overlap in 'text'"));
    }

    @Test
    public void aSecretEqualToAComponentNameKeepsTheSelector() {
        RecorderLog log = new RecorderLog();
        log.add(new Step("text", "swing_set_text", null).with("selector", "password").with("within", "name=password")
                .with("text", "password"));
        log.add(new Step("click", "swing_click", null).with("selector", "text=password"));
        log.replaceSecrets(knowing("password"));
        assertEquals("[{tool=swing_set_text, args={selector=password, within=name=password, text=${pw}}}, "
                + "{tool=swing_click, args={selector=text=${pw}}}]", log.steps().toString());
    }

    @Test
    public void onlyVariablesOfStepsAreAskedFor() {
        RecorderSecrets s = knowing(PASSWORD);
        s.remember(s.digest("Zq7-xy".toCharArray()));
        RecorderLog log = new RecorderLog();
        log.skip("click", "drag inside the component", "text=Hello " + PASSWORD + " Zq7-xy");
        log.replaceSecrets(s);
        assertEquals("[{action=click, reason=drag inside the component, target=text=Hello *** ***}]", log.skipped().toString());
        assertEquals("[pw]", s.names().toString());
        assertEquals("[]", log.used(s.names()).toString());
        log.add(new Step("text", "swing_set_text", null).with("text", "${pw}"));
        assertEquals("[pw]", log.used(s.names()).toString());
    }

    @Test
    public void anInsertedStepLeavesNoHole() {
        RecorderLog log = new RecorderLog();
        for (int i = 0; i < RecorderLog.MAX_STEPS; i++) {
            log.add(new Step("click", "swing_click", null).with("selector", "b" + i));
        }
        log.insert(RecorderLog.MAX_STEPS - 1, new Step("table", "swing_table", null));
        assertEquals("the edit and the click behind it", 2, log.dropped());
        assertEquals(RecorderLog.MAX_STEPS - 1, log.size());
    }

    @Test
    public void aSecretWithoutAStepGetsItsVariableWhenItIsFound() {
        RecorderSecrets s = new RecorderSecrets();
        s.remember(s.digest(PASSWORD.toCharArray()));
        s.remember(s.digest(new char[0]));
        s.remember("");
        assertEquals("[]", s.names().toString());
        assertEquals("text=Hello ${password}", s.replace("text=Hello " + PASSWORD));
        assertEquals("[password]", s.names().toString());
        assertEquals("password", s.known(PASSWORD));
    }

    @Test
    public void stepsWarningsAndSkippedActionsAreCleaned() {
        RecorderLog log = new RecorderLog();
        log.add(new Step("click", "swing_click", null).with("selector", "text=Hi " + PASSWORD).with("within", "title=" + PASSWORD)
                .with("mode", "mouse").warn("matches " + PASSWORD));
        Step own = new Step("text", "swing_set_text", null).with("selector", "a").with("text", "${mouse}");
        own.variable = true;
        log.add(own);
        log.add(new Step("table", "swing_table", null).with("action", "click").with("row", 1234).with("column", "1234"));
        log.add(new Step("table", "swing_table", null).with("action", "edit").with("row", "Id=1234").with("value", "1234"));
        log.skip("click", "NODE_DENIED: " + PASSWORD, "text=" + PASSWORD);
        log.replaceSecrets(knowing(PASSWORD, "mouse", "1234"));
        assertEquals("[{tool=swing_click, args={selector=text=Hi ${pw}, within=title=${pw}, mode=mouse}}, "
                + "{tool=swing_set_text, args={selector=a, text=${mouse}}}, "
                + "{tool=swing_table, args={action=click, row=1234, column=1234}}, "
                + "{tool=swing_table, args={action=edit, row=Id=${pw3}, value=${pw3}}}]", log.steps().toString());
        assertEquals("[{action=click, reason=matches ${pw}, target=text=Hi ${pw}, step=1}]", log.warnings().toString());
        assertEquals("[{action=click, reason=NODE_DENIED: ***, target=text=***}]", log.skipped().toString());
    }
}
