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
package io.github.dbuedenbender.swingpilot.demo;

import java.awt.BorderLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.KeyEvent;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.Locale;
import javax.swing.BorderFactory;
import javax.swing.InputVerifier;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JFormattedTextField;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JLayeredPane;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JRootPane;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.JTree;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.text.NumberFormatter;
import javax.swing.table.DefaultTableModel;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeModel;

/**
 * Demo app for SwingPilot, Java 7 and plain Swing only. Start it with the agent:
 * {@code java -javaagent:swingpilot-agent.jar=port=8766 -jar swing-demo.jar}. Components carry names
 * ({@code setName}) where a real app would, and some deliberately do not, as in many older apps.
 */
public final class DemoApp {

    private DemoApp() {
    }

    public static void main(String[] args) {
        SwingUtilities.invokeLater(new Runnable() {
            @Override
            public void run() {
                createAndShow();
            }
        });
    }

    static JFrame createAndShow() {
        final JFrame frame = new JFrame("SwingPilot Demo");
        frame.setName("mainFrame");
        frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);

        final JLabel status = new JLabel("Ready");
        status.setName("status");
        status.setBorder(BorderFactory.createEmptyBorder(4, 8, 4, 8));

        JTabbedPane tabs = new JTabbedPane();
        tabs.setName("tabs");
        tabs.addTab("Customer", customerPanel(status));
        tabs.addTab("Orders", ordersPanel());
        tabs.addTab("Nested", nestedPanel(status));
        tabs.addTab("Posting", postingPanel(status));
        tabs.addTab("Focus", focusPanel(status));
        tabs.addTab("Security", securityPanel(status));

        frame.setJMenuBar(menuBar(frame, status));
        frame.getContentPane().add(tabs, BorderLayout.CENTER);
        frame.getContentPane().add(status, BorderLayout.SOUTH);
        frame.setSize(560, 380);
        frame.setLocationByPlatform(true);
        frame.setVisible(true);
        return frame;
    }

    private static JMenuBar menuBar(final JFrame frame, final JLabel status) {
        JMenuBar bar = new JMenuBar();
        JMenu file = new JMenu("File");
        file.setMnemonic(KeyEvent.VK_F);
        JMenuItem save = new JMenuItem("Save");
        save.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_S, java.awt.event.InputEvent.CTRL_MASK));
        save.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                status.setText("Saved");
            }
        });
        JMenuItem exit = new JMenuItem("Exit");
        exit.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                frame.dispose();
            }
        });
        file.add(save);
        file.addSeparator();
        file.add(exit);
        bar.add(file);
        return bar;
    }

    private static JPanel customerPanel(final JLabel status) {
        JPanel panel = new JPanel(new GridBagLayout());
        panel.setName("customerPanel");
        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(4, 8, 4, 8);
        c.anchor = GridBagConstraints.WEST;

        final JTextField name = new JTextField(20);
        name.setName("nameField");
        JLabel nameLabel = new JLabel("Name:");
        nameLabel.setLabelFor(name);

        // no setName: reachable only through its label, as in many older apps
        final JPasswordField password = new JPasswordField(20);
        JLabel passwordLabel = new JLabel("Password:");
        passwordLabel.setLabelFor(password);

        final JComboBox<String> country = new JComboBox<>(new String[]{"Germany", "Austria", "Switzerland"});
        country.setName("countryCombo");
        JLabel countryLabel = new JLabel("Country:");
        countryLabel.setLabelFor(country);

        final JCheckBox newsletter = new JCheckBox("Newsletter");
        newsletter.setName("newsletterCheck");

        JButton save = new JButton("Save");
        save.setName("saveButton");
        save.setMnemonic(KeyEvent.VK_S);
        save.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                status.setText("Saved " + name.getText() + " (" + country.getSelectedItem() + ")"
                        + (newsletter.isSelected() ? " with newsletter" : ""));
            }
        });

        addRow(panel, c, 0, nameLabel, name);
        addRow(panel, c, 1, passwordLabel, password);
        addRow(panel, c, 2, countryLabel, country);
        c.gridx = 1;
        c.gridy = 3;
        panel.add(newsletter, c);
        c.gridy = 4;
        panel.add(save, c);
        return panel;
    }

    private static void addRow(JPanel panel, GridBagConstraints c, int row, JLabel label, java.awt.Component field) {
        c.gridx = 0;
        c.gridy = row;
        panel.add(label, c);
        c.gridx = 1;
        panel.add(field, c);
    }

    private static JPanel ordersPanel() {
        DefaultTableModel model = new DefaultTableModel(new Object[][]{
            {"1001", "Gearbox", 2, "Open"},
            {"1002", "Bearing", 10, "Shipped"},
            {"1003", "Shaft", 1, "Open"},
        }, new Object[]{"Order", "Item", "Quantity", "Status"});
        JTable table = new JTable(model);
        table.setName("ordersTable");
        table.setAutoCreateRowSorter(true);
        JPanel panel = new JPanel(new BorderLayout());
        panel.add(new JScrollPane(table), BorderLayout.CENTER);
        return panel;
    }

    /** Nested tree/table plus a modal dialog for the dialog/pending path of the contract tests. */
    private static JPanel nestedPanel(final JLabel status) {
        DefaultMutableTreeNode root = new DefaultMutableTreeNode("Root");
        DefaultMutableTreeNode child = new DefaultMutableTreeNode("Child");
        child.add(new DefaultMutableTreeNode("Leaf"));
        root.add(child);
        JTree tree = new JTree(new DefaultTreeModel(root));
        tree.setName("nestedTree");
        tree.expandRow(1);

        DefaultTableModel model = new DefaultTableModel(new Object[][]{
            {"A", "1"}, {"B", "2"}
        }, new Object[]{"Key", "Value"});
        JTable table = new JTable(model);
        table.setName("nestedTable");

        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, new JScrollPane(tree), new JScrollPane(table));
        split.setName("nestedSplit");

        JButton dialog = new JButton("Open dialog");
        dialog.setName("openDialogButton");
        dialog.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                JOptionPane.showMessageDialog(null, "Nested dialog", "Demo", JOptionPane.INFORMATION_MESSAGE);
                status.setText("Dialog closed");
            }
        });
        JPanel panel = new JPanel(new BorderLayout());
        panel.setName("nestedPanel");
        panel.add(split, BorderLayout.CENTER);
        panel.add(dialog, BorderLayout.SOUTH);
        return panel;
    }

    /** A form where ENTER fires a default button; the contract tests lock that button with the deny list. */
    private static JRootPane postingPanel(final JLabel status) {
        JTextField amount = new JTextField(10);
        amount.setName("amountField");
        JButton post = new JButton("Post");
        post.setName("postButton");
        post.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                status.setText("Posted");
            }
        });
        JPanel form = new JPanel();
        form.setName("postingForm");
        form.add(new JLabel("Amount:"));
        form.add(amount);
        form.add(post);
        // its own root pane, so the default button applies to this tab only
        JRootPane pane = new JRootPane();
        pane.setName("postingPane");
        pane.setContentPane(form);
        pane.setDefaultButton(post);
        return pane;
    }

    /**
     * Fixtures for the focus-before-click tests: a field whose InputVerifier only accepts "OK" and a formatted
     * field that commits on focus loss. Save reads both fields, so the contract tests can see whether the field
     * blocked the click or committed its value before the action ran.
     */
    private static JPanel focusPanel(final JLabel status) {
        JPanel panel = new JPanel(new GridBagLayout());
        panel.setName("focusPanel");
        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(4, 8, 4, 8);
        c.anchor = GridBagConstraints.WEST;

        final JTextField code = new JTextField(12);
        code.setName("verifiedField");
        code.setText("OK");
        code.setInputVerifier(new InputVerifier() {
            @Override
            public boolean verify(JComponent input) {
                return "OK".equals(((JTextField) input).getText().trim());
            }
        });
        JLabel codeLabel = new JLabel("Code (OK):");
        codeLabel.setLabelFor(code);

        NumberFormatter formatter = new NumberFormatter(
                new DecimalFormat("0.00", DecimalFormatSymbols.getInstance(Locale.ROOT)));
        formatter.setValueClass(Double.class);
        final JFormattedTextField amount = new JFormattedTextField(formatter);
        amount.setName("formattedField");
        amount.setColumns(10);
        JLabel amountLabel = new JLabel("Amount:");
        amountLabel.setLabelFor(amount);

        JButton save = new JButton("Save focus");
        save.setName("focusSaveButton");
        save.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                status.setText("Focus saved " + code.getText().trim() + " / " + amount.getText());
            }
        });

        addRow(panel, c, 0, codeLabel, code);
        addRow(panel, c, 1, amountLabel, amount);
        c.gridx = 1;
        c.gridy = 2;
        panel.add(save, c);
        return panel;
    }

    /**
     * Fixtures for the deny list tests: a denied button beside a neighbour, a denied button under a visible glass
     * pane and a denied button under a cover label in a higher layer. The contract runner adds shieldButton,
     * glassButton and layerButton to its deny list.
     */
    private static JPanel securityPanel(final JLabel status) {
        final JTabbedPane fixtures = new JTabbedPane();
        fixtures.setName("securityFixtures");

        JPanel shield = new JPanel(null);
        shield.setName("shieldPanel");
        JButton neighbor = new JButton("Neighbour");
        neighbor.setName("shieldNeighbor");
        neighbor.setBounds(20, 20, 120, 32);
        shield.add(neighbor);
        JButton shieldButton = deniedButton("shieldButton", "Shield clicked", status);
        shieldButton.setBounds(180, 20, 140, 32);
        shield.add(shieldButton);
        fixtures.addTab("Shield", shield);

        JRootPane glassRoot = new JRootPane();
        glassRoot.setName("glassRoot");
        JPanel glassContent = new JPanel(null);
        glassContent.setName("glassContent");
        JButton glassButton = deniedButton("glassButton", "Glass clicked", status);
        glassButton.setBounds(60, 40, 180, 40);
        glassContent.add(glassButton);
        glassRoot.setContentPane(glassContent);
        JPanel glassPane = new JPanel();
        glassPane.setName("glassPane");
        glassPane.setOpaque(false);
        glassRoot.setGlassPane(glassPane);
        glassPane.setVisible(true);
        fixtures.addTab("Glass", glassRoot);

        JPanel layersHolder = new JPanel(null);
        layersHolder.setName("layersHolder");
        JLayeredPane layers = new JLayeredPane();
        layers.setName("layersPane");
        layers.setBounds(0, 0, 420, 180);
        JButton layerButton = deniedButton("layerButton", "Layer clicked", status);
        layerButton.setBounds(60, 40, 180, 40);
        layers.add(layerButton, JLayeredPane.DEFAULT_LAYER);
        JLabel cover = new JLabel("Cover");
        cover.setName("layerCover");
        cover.setOpaque(true);
        cover.setBounds(60, 40, 180, 40);
        layers.add(cover, JLayeredPane.PALETTE_LAYER);
        layersHolder.add(layers);
        fixtures.addTab("Layers", layersHolder);

        JPanel panel = new JPanel(new BorderLayout());
        panel.setName("securityPanel");
        panel.add(fixtures, BorderLayout.CENTER);
        return panel;
    }

    private static JButton deniedButton(String name, final String result, final JLabel status) {
        JButton button = new JButton(name);
        button.setName(name);
        button.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                status.setText(result);
            }
        });
        return button;
    }
}
