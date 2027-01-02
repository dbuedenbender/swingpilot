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

import org.junit.BeforeClass;
import org.junit.Test;

import java.awt.BorderLayout;
import java.awt.Component;
import java.util.concurrent.Callable;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.JTree;
import javax.swing.table.DefaultTableModel;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeModel;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** Compact text screen description: content, state, limits, escaping and the reference size budget. */
public class TextViewTest {

    @BeforeClass
    public static void build() throws Exception {
        Fixture.create();
    }

    interface Showing {
        boolean isShowing();
    }

    private static final class ShowPanel extends JPanel implements Showing {
        private static final long serialVersionUID = 1L;

        @Override
        public boolean isShowing() {
            return true;
        }
    }

    private static final class ShowLabel extends JLabel implements Showing {
        private static final long serialVersionUID = 1L;

        ShowLabel(String text) {
            super(text);
        }

        @Override
        public boolean isShowing() {
            return true;
        }
    }

    private static final class ShowField extends JTextField implements Showing {
        private static final long serialVersionUID = 1L;

        ShowField(String text) {
            super(text);
        }

        @Override
        public boolean isShowing() {
            return true;
        }
    }

    private static final class ShowPassword extends JPasswordField implements Showing {
        private static final long serialVersionUID = 1L;

        ShowPassword(String text) {
            super(text);
        }

        @Override
        public boolean isShowing() {
            return true;
        }
    }

    private static final class ShowButton extends JButton implements Showing {
        private static final long serialVersionUID = 1L;

        ShowButton(String text) {
            super(text);
        }

        @Override
        public boolean isShowing() {
            return true;
        }
    }

    private static final class ShowCheck extends JCheckBox implements Showing {
        private static final long serialVersionUID = 1L;

        ShowCheck(String text, boolean selected) {
            super(text, selected);
        }

        @Override
        public boolean isShowing() {
            return true;
        }
    }

    private static final class ShowCombo extends JComboBox<String> implements Showing {
        private static final long serialVersionUID = 1L;

        ShowCombo(String... items) {
            super(items);
        }

        @Override
        public boolean isShowing() {
            return true;
        }
    }

    private static final class ShowTable extends JTable implements Showing {
        private static final long serialVersionUID = 1L;

        ShowTable(Object[][] rows, Object[] columns) {
            super(new DefaultTableModel(rows, columns));
        }

        @Override
        public boolean isShowing() {
            return true;
        }
    }

    private static final class ShowList extends JList<String> implements Showing {
        private static final long serialVersionUID = 1L;

        ShowList(String... items) {
            super(items);
        }

        @Override
        public boolean isShowing() {
            return true;
        }
    }

    private static final class ShowTree extends JTree implements Showing {
        private static final long serialVersionUID = 1L;

        ShowTree() {
            super(treeModel());
            expandRow(0);
        }

        private static DefaultTreeModel treeModel() {
            DefaultMutableTreeNode root = new DefaultMutableTreeNode("Root");
            root.add(new DefaultMutableTreeNode("Child"));
            return new DefaultTreeModel(root);
        }

        @Override
        public boolean isShowing() {
            return true;
        }
    }

    private static final class ShowTabs extends JTabbedPane implements Showing {
        private static final long serialVersionUID = 1L;

        @Override
        public boolean isShowing() {
            return true;
        }
    }

    private static final class ShowMenuBar extends JMenuBar implements Showing {
        private static final long serialVersionUID = 1L;

        @Override
        public boolean isShowing() {
            return true;
        }
    }

    private static final class ShowMenu extends JMenu implements Showing {
        private static final long serialVersionUID = 1L;

        ShowMenu(String text) {
            super(text);
        }

        @Override
        public boolean isShowing() {
            return true;
        }
    }

    private static String outline(final Component root, final int maxDepth, final int limit) {
        return Fixture.onEdt(new Callable<String>() {
            @Override
            public String call() {
                return TextView.outline(root, "window \"Test\" JFrame window=0 uid=c0", maxDepth, limit);
            }
        });
    }

    @Test
    public void outlineShowsRolesLabelsValuesStatesAndUids() {
        final ShowPanel root = new ShowPanel();
        root.setLayout(new BorderLayout());

        ShowMenuBar bar = new ShowMenuBar();
        ShowMenu file = new ShowMenu("File");
        file.add(new JMenuItem("Save"));
        file.add(new JMenuItem("Exit"));
        bar.add(file);
        root.add(bar, BorderLayout.NORTH);

        ShowTabs tabs = new ShowTabs();
        tabs.setName("tabs");
        ShowPanel form = new ShowPanel();
        form.setName("customerPanel");
        form.setBorder(BorderFactory.createTitledBorder("Customer"));

        ShowLabel nameLabel = new ShowLabel("Name:");
        ShowField name = new ShowField("Ada");
        name.setName("nameField");
        nameLabel.setLabelFor(name);
        form.add(nameLabel);
        form.add(name);

        ShowLabel passwordLabel = new ShowLabel("Password:");
        ShowPassword password = new ShowPassword("s3cret!");
        passwordLabel.setLabelFor(password);
        form.add(passwordLabel);
        form.add(password);

        ShowCombo country = new ShowCombo("Germany", "Austria", "Switzerland");
        country.setName("countryCombo");
        form.add(country);
        ShowCheck newsletter = new ShowCheck("Newsletter", false);
        newsletter.setName("newsletterCheck");
        form.add(newsletter);
        ShowButton save = new ShowButton("Save");
        save.setName("saveButton");
        form.add(save);
        tabs.addTab("Customer", form);
        JPanel hiddenPage = new JPanel();
        ShowButton hidden = new ShowButton("Hidden");
        hidden.setName("hiddenButton");
        hiddenPage.add(hidden);
        tabs.addTab("Orders", hiddenPage);
        tabs.addTab("Nested", new JPanel());
        root.add(tabs, BorderLayout.CENTER);

        ShowLabel status = new ShowLabel("Ready");
        status.setName("status");
        root.add(status, BorderLayout.SOUTH);

        String text = outline(root, 50, 200);
        assertTrue(text, text.startsWith("window \"Test\" JFrame window=0 uid=c0\n"));
        assertTrue(text, text.contains("menu File"));
        assertTrue(text, text.contains("closed 2 items"));
        assertTrue(text, text.contains("\"Save\"") && text.contains("\"Exit\""));
        assertTrue(text, text.contains("tabs tabs"));
        assertTrue(text, text.contains("selected=\"Customer\""));
        assertTrue(text, text.contains("\"Orders\""));
        assertTrue(text, text.contains("panel customerPanel title=\"Customer\""));
        assertTrue(text, text.contains("label text=\"Name:\""));
        assertTrue(text, text.contains("text nameField label=\"Name:\" value=\"Ada\""));
        assertTrue(text, text.contains("password label=\"Password:\" value=\"***\" redacted"));
        assertTrue(text, text.contains("combo countryCombo"));
        assertTrue(text, text.contains("value=\"Germany\""));
        assertTrue(text, text.contains("\"Germany\" | \"Austria\" | \"Switzerland\""));
        assertTrue(text, text.contains("check newsletterCheck text=\"Newsletter\" unchecked"));
        assertTrue(text, text.contains("button saveButton text=\"Save\""));
        assertTrue(text, text.contains("label status text=\"Ready\""));
        assertTrue("uids on every node", text.contains("uid=c0"));
        assertFalse("default disabled state is omitted", text.contains("disabled"));
        assertFalse("password never leaks", text.contains("s3cret!"));
        assertFalse("components in other tabs are not in the view", text.contains("hiddenButton"));
    }

    @Test
    public void layoutPanelsAreLeftOutButTheirChildrenStay() {
        ShowPanel root = new ShowPanel();
        ShowPanel wrapper = new ShowPanel();
        ShowButton inner = new ShowButton("Inner");
        inner.setName("innerButton");
        wrapper.add(inner);
        root.add(wrapper);

        String text = outline(root, 50, 200);
        assertTrue(text, text.contains("button innerButton text=\"Inner\""));
        assertFalse("unnamed layout-only panel has no line: " + text, text.contains("panel "));
    }

    @Test
    public void tableRowsColumnsAndCellsAreLimitedWithAHint() {
        ShowPanel root = new ShowPanel();
        Object[] columns = new Object[10];
        for (int i = 0; i < columns.length; i++) {
            columns[i] = "Column" + i;
        }
        Object[][] rows = new Object[12][10];
        for (int r = 0; r < rows.length; r++) {
            for (int c = 0; c < rows[r].length; c++) {
                rows[r][c] = "cell-" + r + "-" + c + "-" + "xxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxx";
            }
        }
        ShowTable table = new ShowTable(rows, columns);
        table.setName("bigTable");
        table.setRowSelectionInterval(1, 1);
        root.add(table);

        String text = outline(root, 50, 200);
        assertTrue(text, text.contains("table bigTable 12x10 selected=1"));
        assertTrue(text, text.contains("cols [10]: Column0 | Column1 | Column2 | Column3 | Column4 | Column5 | Column6 | Column7"));
        assertTrue(text, text.contains("row 0: "));
        assertTrue(text, text.contains("row 4: "));
        assertFalse("only the first rows are shown", text.contains("row 5:"));
        assertTrue(text, text.contains("showing 5 of 12 rows"));
        assertTrue(text, text.contains("showing 8 of 10 columns"));
        assertTrue(text, text.contains("cells cut at 40 chars"));
        assertTrue(text, text.contains("swing_get_node selector=uid="));
        assertTrue(text, text.contains("swing_table action=rows selector=uid="));
        assertFalse("long cells are cut", text.contains("xxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxx"));
    }

    @Test
    public void listsCombosTreesAndMenusShowTheirDataAndLimits() {
        ShowPanel root = new ShowPanel();
        String[] many = new String[12];
        for (int i = 0; i < many.length; i++) {
            many[i] = "item" + i;
        }
        ShowCombo combo = new ShowCombo(many);
        combo.setName("combo");
        root.add(combo);
        ShowList list = new ShowList(many);
        list.setName("list");
        list.setSelectedIndex(2);
        root.add(list);
        ShowTree tree = new ShowTree();
        tree.setName("tree");
        root.add(tree);
        ShowMenuBar bar = new ShowMenuBar();
        ShowMenu menu = new ShowMenu("Big");
        for (int i = 0; i < 25; i++) {
            menu.add(new JMenuItem("entry" + i));
        }
        bar.add(menu);
        root.add(bar);

        String text = outline(root, 50, 200);
        assertTrue(text, text.contains("combo combo"));
        assertTrue(text, text.contains("\"item0\""));
        assertTrue(text, text.contains("+2 more; swing_get_node selector=uid="));
        assertTrue(text, text.contains("list list 12 rows selected=2"));
        assertTrue(text, text.contains("tree tree 2 rows"));
        assertTrue(text, text.contains("Root [expanded]"));
        assertTrue(text, text.contains("menu Big"));
        assertTrue(text, text.contains("25 items"));
        assertTrue(text, text.contains("+5 more; swing_get_node selector=uid="));
    }

    @Test
    public void limitMaxDepthAndEscapingAreReported() {
        ShowPanel root = new ShowPanel();
        for (int i = 0; i < 5; i++) {
            ShowButton b = new ShowButton("B" + i);
            b.setName("b" + i);
            root.add(b);
        }
        String limited = outline(root, 50, 2);
        assertTrue(limited, limited.contains("button b0"));
        assertTrue(limited, limited.contains("button b1"));
        assertFalse(limited, limited.contains("button b2"));
        assertTrue(limited, limited.contains("view limit 2 reached"));
        assertTrue(limited, limited.contains("format=json"));

        ShowPanel outer = new ShowPanel();
        ShowPanel inner = new ShowPanel();
        inner.add(new ShowButton("Deep"));
        outer.add(inner);
        String shallow = outline(outer, 1, 200);
        assertTrue(shallow, shallow.contains("maxDepth 1 reached"));

        ShowPanel quoted = new ShowPanel();
        ShowLabel label = new ShowLabel("say \"hi\"\nnow");
        quoted.add(label);
        String escaped = outline(quoted, 50, 200);
        assertTrue(escaped, escaped.contains("text=\"say \\\"hi\\\"\\nnow\""));
    }

    @Test
    public void referenceDemoScreenStaysWithinTheSwing2McpBudget() {
        ShowPanel root = new ShowPanel();
        root.setLayout(new BorderLayout());
        ShowMenuBar bar = new ShowMenuBar();
        ShowMenu file = new ShowMenu("File");
        file.add(new JMenuItem("Save"));
        file.addSeparator();
        file.add(new JMenuItem("Exit"));
        bar.add(file);
        root.add(bar, BorderLayout.NORTH);

        ShowTabs tabs = new ShowTabs();
        tabs.setName("tabs");
        ShowPanel form = new ShowPanel();
        form.setName("customerPanel");
        ShowLabel nameLabel = new ShowLabel("Name:");
        ShowField name = new ShowField("");
        name.setName("nameField");
        nameLabel.setLabelFor(name);
        form.add(nameLabel);
        form.add(name);
        ShowLabel passwordLabel = new ShowLabel("Password:");
        ShowPassword password = new ShowPassword("");
        passwordLabel.setLabelFor(password);
        form.add(passwordLabel);
        form.add(password);
        ShowCombo country = new ShowCombo("Germany", "Austria", "Switzerland");
        country.setName("countryCombo");
        form.add(country);
        ShowCheck newsletter = new ShowCheck("Newsletter", false);
        newsletter.setName("newsletterCheck");
        form.add(newsletter);
        ShowButton save = new ShowButton("Save");
        save.setName("saveButton");
        form.add(save);
        ShowButton reload = new ShowButton("Hot reload");
        reload.setName("hotReloadButton");
        form.add(reload);
        ShowLabel reloadResult = new ShowLabel("Before");
        reloadResult.setName("hotReloadResult");
        form.add(reloadResult);
        tabs.addTab("Customer", form);
        for (String title : new String[]{"Orders", "Nested", "Posting", "Focus", "Security", "Drag",
                "Drop targets", "File drop"}) {
            tabs.addTab(title, new ShowPanel());
        }
        root.add(tabs, BorderLayout.CENTER);
        ShowLabel status = new ShowLabel("Ready");
        status.setName("status");
        root.add(status, BorderLayout.SOUTH);

        String text = outline(root, 50, 200);
        assertTrue("contains the tab names: " + text, text.contains("\"File drop\""));
        assertTrue("contains the combo entries: " + text, text.contains("\"Switzerland\""));
        assertTrue("contains the menu items: " + text, text.contains("\"Exit\""));
        assertTrue("stays within swing2mcp's 1414 bytes for the demo screen, was " + text.length(),
                text.length() <= 1414);
    }
}
