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

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.EventQueue;
import java.awt.GridLayout;
import java.util.concurrent.Callable;
import javax.swing.DefaultListCellRenderer;
import javax.swing.JButton;import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JProgressBar;
import javax.swing.JScrollPane;
import javax.swing.JSlider;
import javax.swing.JSpinner;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.JTree;
import javax.swing.KeyStroke;
import javax.swing.UIManager;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;
import javax.swing.tree.DefaultMutableTreeNode;

/** A component tree with every kind of component the endpoint knows; works headless (no window). */
final class Fixture {

    static {
        String laf = System.getProperty("test.laf");
        if (laf != null && !laf.trim().isEmpty()) {
            try {
                // UiTestListener already applied it at test run start; this keeps direct JUnit/IDE runs working.
                javax.swing.LookAndFeel current = UIManager.getLookAndFeel();
                if (current == null || !current.getClass().getName().equals(laf.trim())) {
                    UIManager.setLookAndFeel(laf.trim());
                }
            } catch (Exception e) {
                throw new ExceptionInInitializerError("cannot set look and feel " + laf + ": " + e);
            }
        }
    }

    final JPanel root = new JPanel(new BorderLayout());
    final JMenuBar menuBar = new JMenuBar();
    final JMenuItem saveItem = new JMenuItem("Save");
    final JTextField nameField = new JTextField("Ada");
    final JLabel nameLabel = new JLabel("Name:");
    final JPasswordField password = new JPasswordField("secret");
    final JLabel passwordLabel = new JLabel("Password:");
    final JButton saveButton = new JButton("Save");
    final JCheckBox newsletter = new JCheckBox("Newsletter", true);
    final JComboBox<Country> country = new JComboBox<>(new Country[]{new Country("de"), new Country("at")});
    final JList<String> list = new JList<>(new String[]{"one", "two", "three"});
    final JTable table;
    final JTree tree;
    final JSpinner spinner = new JSpinner();
    final JSlider slider = new JSlider(0, 10, 3);
    final JProgressBar progress = new JProgressBar(0, 4);
    final JTabbedPane tabs = new JTabbedPane();
    final JButton functionKey = new JButton("1 ");

    /** A value whose toString differs from what the renderer shows. */
    static final class Country {
        final String code;

        Country(String code) {
            this.code = code;
        }

        @Override
        public String toString() {
            return "Country[" + code + "]";
        }
    }

    private Fixture() {
        JMenu file = new JMenu("File");
        saveItem.setAccelerator(KeyStroke.getKeyStroke("control S"));
        file.add(saveItem);
        file.add(new JMenu("Export"));
        menuBar.add(file);

        nameField.setName("nameField");
        nameLabel.setLabelFor(nameField);
        passwordLabel.setLabelFor(password);
        saveButton.setName("saveButton");
        saveButton.setMnemonic('S');
        saveButton.setToolTipText("Saves the customer");
        newsletter.setName("newsletter");
        country.setName("country");
        country.setRenderer(new DefaultListCellRenderer() {
            private static final long serialVersionUID = 1L;

            @Override
            public Component getListCellRendererComponent(JList<?> l, Object value, int index, boolean selected, boolean focus) {
                super.getListCellRendererComponent(l, value, index, selected, focus);
                setText(value instanceof Country ? ((Country) value).code.toUpperCase() : String.valueOf(value));
                return this;
            }
        });
        list.setName("list");
        list.setSelectedIndices(new int[]{0, 2});

        table = new JTable(new DefaultTableModel(new Object[][]{{"1001", 2, true}, {"1002", 10, false}},
                new Object[]{"Order", "Qty", "Paid"}) {
            private static final long serialVersionUID = 1L;

            @Override
            public Class<?> getColumnClass(int column) {
                return column == 2 ? Boolean.class : Object.class;
            }
        });
        table.setName("orders");
        table.getColumnModel().getColumn(0).setCellRenderer(new DefaultTableCellRenderer() {
            private static final long serialVersionUID = 1L;

            @Override
            protected void setValue(Object value) {
                setText("#" + value);
            }
        });
        table.setRowSelectionInterval(1, 1);

        DefaultMutableTreeNode rootNode = new DefaultMutableTreeNode("Root");
        DefaultMutableTreeNode child = new DefaultMutableTreeNode("Child");
        child.add(new DefaultMutableTreeNode("Leaf"));
        rootNode.add(child);
        tree = new JTree(rootNode);
        tree.setName("tree");
        tree.expandRow(1);
        tree.setSelectionRow(2);

        spinner.setName("spinner");
        spinner.setValue(7);
        slider.setName("slider");
        progress.setName("progress");
        progress.setValue(1);

        JPanel form = new JPanel(new GridLayout(0, 2));
        form.setName("form");
        form.add(nameLabel);
        form.add(nameField);
        form.add(passwordLabel);
        form.add(password);
        form.add(new JLabel("Country:"));
        form.add(country);
        form.add(newsletter);
        form.add(saveButton);
        form.add(spinner);
        form.add(slider);
        form.add(progress);

        tabs.setName("tabs");
        tabs.addTab("Form", form);
        tabs.addTab("Table", new JScrollPane(table));
        tabs.addTab("Lists", new JScrollPane(list));
        tabs.addTab("Tree", tree);

        // as in older apps: a group caption as titled border, and a function key button with a padded text
        form.setBorder(javax.swing.BorderFactory.createCompoundBorder(
                javax.swing.BorderFactory.createTitledBorder("Customer"), javax.swing.BorderFactory.createEmptyBorder(2, 2, 2, 2)));
        functionKey.setToolTipText("Show help");

        root.setName("root");
        root.add(menuBar, BorderLayout.NORTH);
        root.add(tabs, BorderLayout.CENTER);
        root.add(functionKey, BorderLayout.SOUTH);
        root.setSize(600, 400);
        root.doLayout();
    }

    /** Built on the EDT, like a real application does. */
    static Fixture create() throws Exception {
        final Fixture[] f = new Fixture[1];
        EventQueue.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                f[0] = new Fixture();
            }
        });
        return f[0];
    }

    static <T> T onEdt(Callable<T> task) {
        return Edt.query(task);
    }
}
