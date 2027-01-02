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
import java.awt.Dimension;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.Point;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.StringSelection;
import java.awt.datatransfer.Transferable;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.KeyEvent;
import java.io.File;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.List;
import java.util.Locale;
import javax.swing.BorderFactory;
import javax.swing.DefaultListModel;
import javax.swing.DropMode;
import javax.swing.InputVerifier;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JFormattedTextField;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JLayeredPane;
import javax.swing.JList;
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
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
import javax.swing.TransferHandler;
import javax.swing.text.NumberFormatter;
import javax.swing.table.DefaultTableModel;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeModel;
import javax.swing.tree.TreePath;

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
        tabs.addTab("Drag", dragPanel(status));
        tabs.addTab("Drop targets", dropTargetPanel(status));
        tabs.addTab("File drop", fileDropPanel(status));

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
        return new CustomerPanel(status);
    }

    /** The customer form keeps its input widgets in Java fields, like an older hand-written panel. */
    private static final class CustomerPanel extends JPanel {
        private static final long serialVersionUID = 1L;
        private final JTextField name;
        private final JPasswordField password;
        private final JComboBox<String> country;
        private final JCheckBox newsletter;

        CustomerPanel(final JLabel status) {
            super(new GridBagLayout());
            setName("customerPanel");
            GridBagConstraints c = new GridBagConstraints();
            c.insets = new Insets(4, 8, 4, 8);
            c.anchor = GridBagConstraints.WEST;

            name = new JTextField(20);
            name.setName("nameField");
            JLabel nameLabel = new JLabel("Name:");
            nameLabel.setLabelFor(name);

            // no setName: reachable through its label and its Java field, as in many older apps
            password = new JPasswordField(20);
            JLabel passwordLabel = new JLabel("Password:");
            passwordLabel.setLabelFor(password);

            country = new JComboBox<>(new String[]{"Germany", "Austria", "Switzerland"});
            country.setName("countryCombo");
            JLabel countryLabel = new JLabel("Country:");
            countryLabel.setLabelFor(country);

            newsletter = new JCheckBox("Newsletter");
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

            final JLabel hotReloadResult = new JLabel(HotReloadAction.message());
            hotReloadResult.setName("hotReloadResult");
            JButton hotReload = new JButton("Hot reload");
            hotReload.setName("hotReloadButton");
            hotReload.addActionListener(new ActionListener() {
                @Override
                public void actionPerformed(ActionEvent e) {
                    hotReloadResult.setText(HotReloadAction.message());
                }
            });

            addRow(this, c, 0, nameLabel, name);
            addRow(this, c, 1, passwordLabel, password);
            addRow(this, c, 2, countryLabel, country);
            c.gridx = 1;
            c.gridy = 3;
            add(newsletter, c);
            c.gridy = 4;
            add(save, c);
            c.gridy = 5;
            add(hotReload, c);
            c.gridx = 0;
            add(hotReloadResult, c);
        }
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
        PostingForm form = new PostingForm(status);
        // its own root pane, so the default button applies to this tab only
        JRootPane pane = new JRootPane();
        pane.setName("postingPane");
        pane.setContentPane(form);
        pane.setDefaultButton(form.post);
        return pane;
    }

    private static final class PostingForm extends JPanel {
        private static final long serialVersionUID = 1L;
        private final JTextField amount = new JTextField(10);
        private final JButton post = new JButton("Post");

        PostingForm(final JLabel status) {
            setName("postingForm");
            amount.setName("amountField");
            post.setName("postButton");
            post.addActionListener(new ActionListener() {
                @Override
                public void actionPerformed(ActionEvent e) {
                    status.setText("Posted");
                }
            });
            add(new JLabel("Amount:"));
            add(amount);
            add(post);
        }
    }

    /**
     * Fixtures for the focus-before-click tests: a field whose InputVerifier only accepts "OK" and a formatted
     * field that commits on focus loss. Save reads both fields, so the contract tests can see whether the field
     * blocked the click or committed its value before the action ran.
     */
    private static JPanel focusPanel(final JLabel status) {
        return new FocusPanel(status);
    }

    private static final class FocusPanel extends JPanel {
        private static final long serialVersionUID = 1L;
        private final JTextField code = new JTextField(12);
        private final JFormattedTextField formattedAmount;

        FocusPanel(final JLabel status) {
            super(new GridBagLayout());
            setName("focusPanel");
            GridBagConstraints c = new GridBagConstraints();
            c.insets = new Insets(4, 8, 4, 8);
            c.anchor = GridBagConstraints.WEST;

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
            formattedAmount = new JFormattedTextField(formatter);
            formattedAmount.setName("formattedField");
            formattedAmount.setColumns(10);
            JLabel amountLabel = new JLabel("Amount:");
            amountLabel.setLabelFor(formattedAmount);

            JButton save = new JButton("Save focus");
            save.setName("focusSaveButton");
            save.addActionListener(new ActionListener() {
                @Override
                public void actionPerformed(ActionEvent e) {
                    status.setText("Focus saved " + code.getText().trim() + " / " + formattedAmount.getText());
                }
            });

            addRow(this, c, 0, codeLabel, code);
            addRow(this, c, 1, amountLabel, formattedAmount);
            c.gridx = 1;
            c.gridy = 2;
            add(save, c);
        }
    }
    /**
     * Fixtures for the deny list tests: a denied button beside a neighbour, a denied button under a visible glass
     * pane, a denied button under a cover label in a higher layer, and drag sources and targets for the drag deny
     * tests. The contract runner adds shieldButton, glassButton, layerButton, deniedDragSource and
     * deniedDragTarget to its deny list.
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
        JButton coveredClickButton = new JButton("Covered click");
        coveredClickButton.setName("coveredClickButton");
        coveredClickButton.setBounds(260, 40, 140, 40);
        coveredClickButton.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                status.setText("Covered clicked");
            }
        });
        layers.add(coveredClickButton, JLayeredPane.DEFAULT_LAYER);
        JLabel coveredClickCover = new JLabel("Covered cover");
        coveredClickCover.setName("coveredClickCover");
        coveredClickCover.setOpaque(true);
        coveredClickCover.setBounds(260, 40, 140, 40);
        layers.add(coveredClickCover, JLayeredPane.PALETTE_LAYER);
        layersHolder.add(layers);
        fixtures.addTab("Layers", layersHolder);
        fixtures.addTab("Drag", securityDragPanel(status));

        JPanel panel = new JPanel(new BorderLayout());
        panel.setName("securityPanel");
        panel.add(fixtures, BorderLayout.CENTER);
        return panel;
    }

    /**
     * Drag fixtures for the deny list contract tests: controlled and denied drag sources and drop targets.
     * The denied ones are named in the contract runner's deny list, so neither a drag from them nor a drop on
     * them may call their handlers.
     */
    private static JPanel securityDragPanel(final JLabel status) {
        JPanel panel = new JPanel(null);
        panel.setName("securityDragPanel");

        final DefaultListModel<String> allowedModel = new DefaultListModel<>();
        allowedModel.addElement("Alpha");
        JList<String> allowedSource = dragList("securityDragSource", allowedModel, status);
        allowedSource.setBounds(12, 12, 170, 70);
        panel.add(scroll(allowedSource, "securityDragSourceScroll"));

        final DefaultListModel<String> deniedModel = new DefaultListModel<>();
        deniedModel.addElement("Alpha");
        JList<String> deniedSource = dragList("deniedDragSource", deniedModel, status);
        deniedSource.setBounds(12, 100, 170, 55);
        panel.add(scroll(deniedSource, "deniedDragSourceScroll"));

        panel.add(dragTarget("securityDragTarget", "securityDragResult", 220, 12, 180, 70));
        panel.add(dragTarget("deniedDragTarget", "deniedDragResult", 220, 100, 180, 55));
        return panel;
    }

    private static JList<String> dragList(String name, DefaultListModel<String> model, JLabel status) {
        JList<String> list = new JList<>(model);
        list.setName(name);
        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        list.setVisibleRowCount(2);
        list.setDragEnabled(true);
        list.setSelectedIndex(0);
        list.setTransferHandler(new SourceListHandler(model, status));
        return list;
    }

    private static JScrollPane scroll(JList<String> list, String name) {
        JScrollPane pane = new JScrollPane(list);
        pane.setName(name);
        pane.setBounds(list.getBounds());
        return pane;
    }

    private static JPanel dragTarget(String name, String resultName, int x, int y, int width, int height) {
        JLabel result = new JLabel("No drops");
        result.setName(resultName);
        result.setBorder(BorderFactory.createEmptyBorder(4, 6, 4, 6));
        JPanel target = new JPanel(new BorderLayout());
        target.setName(name);
        target.setBounds(x, y, width, height);
        target.setBorder(BorderFactory.createTitledBorder("Drop here"));
        target.add(result, BorderLayout.CENTER);
        target.setTransferHandler(new DropTargetHandler(result));
        return target;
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

    /**
     * Fixtures for the TransferHandler drag tests: a drag-enabled list with a copy/move handler, a target that
     * accepts text and shows the drop point and action, a target that rejects every drop, and a reset button.
     */
    private static JPanel dragPanel(final JLabel status) {
        final DefaultListModel<String> sourceModel = new DefaultListModel<>();
        sourceModel.addElement("Alpha");
        sourceModel.addElement("Beta");
        sourceModel.addElement("Gamma");
        final JList<String> source = new JList<>(sourceModel);
        source.setName("dragSource");
        source.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        source.setVisibleRowCount(3);
        source.setDragEnabled(true);
        source.setDropMode(DropMode.ON);
        source.setSelectedIndex(0);

        final JLabel dropResult = new JLabel("No drops");
        dropResult.setName("dragDropResult");
        dropResult.setBorder(BorderFactory.createEmptyBorder(4, 6, 4, 6));
        final JPanel target = new JPanel(new BorderLayout());
        target.setName("dragDropTarget");
        target.setBorder(BorderFactory.createTitledBorder("Drop here"));
        target.setPreferredSize(new Dimension(190, 90));
        target.add(dropResult, BorderLayout.NORTH);
        target.setTransferHandler(new DropTargetHandler(dropResult));

        final JLabel rejectResult = new JLabel("Reject target ready");
        rejectResult.setName("dragRejectResult");
        rejectResult.setBorder(BorderFactory.createEmptyBorder(4, 6, 4, 6));
        final JPanel reject = new JPanel(new BorderLayout());
        reject.setName("dragRejectTarget");
        reject.setBorder(BorderFactory.createTitledBorder("Reject drops"));
        reject.setPreferredSize(new Dimension(190, 70));
        reject.add(rejectResult, BorderLayout.CENTER);
        reject.setTransferHandler(new RejectTransferHandler());

        source.setTransferHandler(new SourceListHandler(sourceModel, status));

        JScrollPane sourceScroll = new JScrollPane(source);
        sourceScroll.setPreferredSize(new Dimension(170, 100));

        JButton reset = new JButton("Reset drag");
        reset.setName("dragResetButton");
        reset.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                sourceModel.clear();
                sourceModel.addElement("Alpha");
                sourceModel.addElement("Beta");
                sourceModel.addElement("Gamma");
                source.setSelectedIndex(0);
                dropResult.setText("No drops");
                rejectResult.setText("Reject target ready");
                status.setText("Ready");
            }
        });

        JPanel panel = new JPanel(new GridBagLayout());
        panel.setName("dragPanel");
        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(4, 8, 4, 8);
        c.anchor = GridBagConstraints.NORTHWEST;
        c.gridx = 0;
        c.gridy = 0;
        panel.add(sourceScroll, c);
        c.gridx = 1;
        panel.add(target, c);
        c.gridx = 1;
        c.gridy = 1;
        panel.add(reject, c);
        c.gridx = 0;
        c.gridy = 2;
        panel.add(reset, c);
        c.gridx = 0;
        c.gridy = 3;
        c.gridwidth = 2;
        panel.add(new JLabel("Drag Alpha to a target or the reject target."), c);
        return panel;
    }

    /**
     * Fixtures for list, table and tree drop targets: a drag source and one drop target of each kind that handles
     * dropping on an element and between elements through its own TransferHandler.
     */
    private static JPanel dropTargetPanel(final JLabel status) {
        final DefaultListModel<String> sourceModel = new DefaultListModel<>();
        sourceModel.addElement("Alpha");
        sourceModel.addElement("Beta");
        sourceModel.addElement("Gamma");
        final JList<String> source = new JList<>(sourceModel);
        source.setName("dropTargetSource");
        source.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        source.setVisibleRowCount(3);
        source.setDragEnabled(true);
        source.setDropMode(DropMode.ON);
        source.setSelectedIndex(0);
        source.setTransferHandler(new SourceListHandler(sourceModel, status));
        JScrollPane sourceScroll = new JScrollPane(source);
        sourceScroll.setPreferredSize(new Dimension(130, 90));

        final DefaultListModel<String> listModel = new DefaultListModel<>();
        listModel.addElement("One");
        listModel.addElement("Two");
        listModel.addElement("Three");
        final JList<String> listTarget = new JList<>(listModel);
        listTarget.setName("dropListTarget");
        listTarget.setVisibleRowCount(3);
        listTarget.setDropMode(DropMode.ON_OR_INSERT);
        listTarget.setTransferHandler(new ListDropHandler(listModel, status));
        JScrollPane listScroll = new JScrollPane(listTarget);
        listScroll.setPreferredSize(new Dimension(130, 90));

        final DefaultTableModel tableModel = new DefaultTableModel(new Object[][]{
            {"A", "1"}, {"B", "2"}
        }, new Object[]{"Key", "Value"});
        final JTable tableTarget = new JTable(tableModel);
        tableTarget.setName("dropTableTarget");
        tableTarget.setDropMode(DropMode.ON_OR_INSERT);
        tableTarget.setTransferHandler(new TableDropHandler(tableModel, status));
        JScrollPane tableScroll = new JScrollPane(tableTarget);
        tableScroll.setPreferredSize(new Dimension(160, 90));

        final DefaultMutableTreeNode treeRoot = new DefaultMutableTreeNode("Root");
        final DefaultMutableTreeNode folder = new DefaultMutableTreeNode("Folder");
        folder.add(new DefaultMutableTreeNode("A"));
        folder.add(new DefaultMutableTreeNode("B"));
        treeRoot.add(folder);
        treeRoot.add(new DefaultMutableTreeNode("Other"));
        final DefaultTreeModel treeModel = new DefaultTreeModel(treeRoot);
        final JTree treeTarget = new JTree(treeModel);
        treeTarget.setName("dropTreeTarget");
        treeTarget.setDropMode(DropMode.ON_OR_INSERT);
        treeTarget.setTransferHandler(new TreeDropHandler(treeModel, treeTarget, status));
        treeTarget.expandRow(0);
        treeTarget.expandRow(1);
        JScrollPane treeScroll = new JScrollPane(treeTarget);
        treeScroll.setPreferredSize(new Dimension(280, 100));

        JButton reset = new JButton("Reset targets");
        reset.setName("dropTargetResetButton");
        reset.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                sourceModel.clear();
                sourceModel.addElement("Alpha");
                sourceModel.addElement("Beta");
                sourceModel.addElement("Gamma");
                source.setSelectedIndex(0);
                listModel.clear();
                listModel.addElement("One");
                listModel.addElement("Two");
                listModel.addElement("Three");
                tableModel.setDataVector(new Object[][]{
                    {"A", "1"}, {"B", "2"}
                }, new Object[]{"Key", "Value"});
                treeRoot.removeAllChildren();
                folder.removeAllChildren();
                folder.add(new DefaultMutableTreeNode("A"));
                folder.add(new DefaultMutableTreeNode("B"));
                treeRoot.add(folder);
                treeRoot.add(new DefaultMutableTreeNode("Other"));
                treeModel.reload();
                treeTarget.expandRow(0);
                treeTarget.expandRow(1);
                status.setText("Ready");
            }
        });

        JPanel panel = new JPanel(new GridBagLayout());
        panel.setName("dropTargetsPanel");
        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(2, 6, 2, 6);
        c.anchor = GridBagConstraints.NORTHWEST;
        c.gridx = 0;
        c.gridy = 0;
        panel.add(new JLabel("Source"), c);
        c.gridx = 1;
        panel.add(new JLabel("List target"), c);
        c.gridx = 2;
        panel.add(new JLabel("Table target"), c);
        c.gridy = 1;
        c.gridx = 2;
        panel.add(tableScroll, c);
        c.gridx = 1;
        panel.add(listScroll, c);
        c.gridx = 0;
        panel.add(sourceScroll, c);
        c.gridx = 0;
        c.gridy = 2;
        c.gridwidth = 2;
        panel.add(treeScroll, c);
        c.gridx = 2;
        c.gridwidth = 1;
        panel.add(reset, c);
        c.gridx = 0;
        c.gridy = 3;
        c.gridwidth = 3;
        panel.add(new JLabel("Drag Alpha onto or between items, cells, rows or nodes."), c);
        return panel;
    }

    /** A drop target that accepts local files as javaFileListFlavor for the file drop tests. */
    private static JPanel fileDropPanel(final JLabel status) {
        final JLabel dropResult = new JLabel("No files");
        dropResult.setName("fileDropResult");
        dropResult.setBorder(BorderFactory.createEmptyBorder(4, 6, 4, 6));
        JPanel target = new JPanel(new BorderLayout());
        target.setName("fileDropTarget");
        target.setBorder(BorderFactory.createTitledBorder("Drop files here"));
        target.setPreferredSize(new Dimension(300, 100));
        target.add(dropResult, BorderLayout.CENTER);
        target.setTransferHandler(new FileDropHandler(dropResult, status));

        JButton reset = new JButton("Reset files");
        reset.setName("fileDropResetButton");
        reset.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                dropResult.setText("No files");
                status.setText("Ready");
            }
        });

        JPanel panel = new JPanel(new GridBagLayout());
        panel.setName("fileDropPanel");
        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(4, 8, 4, 8);
        c.anchor = GridBagConstraints.NORTHWEST;
        c.gridx = 0;
        c.gridy = 0;
        panel.add(target, c);
        c.gridy = 1;
        panel.add(reset, c);
        c.gridy = 2;
        panel.add(new JLabel("Drop one or several files from the source list on the target."), c);
        return panel;
    }

    private static String actionLabel(int action) {
        switch (action) {
            case TransferHandler.COPY:
                return "COPY";
            case TransferHandler.MOVE:
                return "MOVE";
            default:
                return "NONE";
        }
    }

    private static String transferredText(Transferable data) {
        if (data == null) {
            return null;
        }
        try {
            if (data.isDataFlavorSupported(DataFlavor.stringFlavor)) {
                return String.valueOf(data.getTransferData(DataFlavor.stringFlavor));
            }
        } catch (Exception e) {
            return null;
        }
        return null;
    }

    private static final class FileDropHandler extends TransferHandler {
        private static final long serialVersionUID = 1L;
        private final JLabel result;
        private final JLabel status;

        FileDropHandler(JLabel result, JLabel status) {
            this.result = result;
            this.status = status;
        }

        @Override
        public boolean canImport(TransferSupport support) {
            return support.isDataFlavorSupported(DataFlavor.javaFileListFlavor);
        }

        @Override
        public boolean importData(TransferSupport support) {
            if (!canImport(support)) {
                return false;
            }
            try {
                Object data = support.getTransferable().getTransferData(DataFlavor.javaFileListFlavor);
                if (!(data instanceof List)) {
                    return false;
                }
                StringBuilder names = new StringBuilder();
                int count = 0;
                for (Object item : (List<?>) data) {
                    if (!(item instanceof File)) {
                        continue;
                    }
                    if (count > 0) {
                        names.append(", ");
                    }
                    names.append(((File) item).getName());
                    count++;
                }
                if (count == 0) {
                    return false;
                }
                result.setText(count + " file(s): " + names);
                status.setText("Dropped " + count + " file(s)");
                return true;
            } catch (Exception e) {
                return false;
            }
        }
    }

    private static final class SourceListHandler extends TransferHandler {
        private static final long serialVersionUID = 1L;
        private final DefaultListModel<String> model;
        private final JLabel status;

        SourceListHandler(DefaultListModel<String> model, JLabel status) {
            this.model = model;
            this.status = status;
        }

        @Override
        public int getSourceActions(JComponent c) {
            return COPY_OR_MOVE;
        }

        @Override
        protected Transferable createTransferable(JComponent c) {
            Object value = ((JList<?>) c).getSelectedValue();
            return value == null ? null : new StringSelection(String.valueOf(value));
        }

        @Override
        protected void exportDone(JComponent source, Transferable data, int action) {
            String value = transferredText(data);
            if (action == MOVE && value != null) {
                model.removeElement(value);
            }
            status.setText("Export " + (value == null ? "-" : value) + " " + actionLabel(action));
        }
    }

    private static final class DropTargetHandler extends TransferHandler {
        private static final long serialVersionUID = 1L;
        private final JLabel result;

        DropTargetHandler(JLabel result) {
            this.result = result;
        }

        @Override
        public boolean canImport(TransferSupport support) {
            return support.isDataFlavorSupported(DataFlavor.stringFlavor);
        }

        @Override
        public boolean importData(TransferSupport support) {
            if (!canImport(support)) {
                return false;
            }
            try {
                Object value = support.getTransferable().getTransferData(DataFlavor.stringFlavor);
                TransferHandler.DropLocation location = support.getDropLocation();
                Point point = location == null ? new Point(-1, -1) : location.getDropPoint();
                result.setText(value + " @ " + point.x + "," + point.y + " ("
                        + actionLabel(support.getDropAction()) + ")");
                return true;
            } catch (Exception e) {
                return false;
            }
        }
    }

    private static final class RejectTransferHandler extends TransferHandler {
        private static final long serialVersionUID = 1L;

        @Override
        public boolean canImport(TransferSupport support) {
            return false;
        }
    }

    private static final class ListDropHandler extends TransferHandler {
        private static final long serialVersionUID = 1L;
        private final DefaultListModel<String> model;
        private final JLabel status;

        ListDropHandler(DefaultListModel<String> model, JLabel status) {
            this.model = model;
            this.status = status;
        }

        @Override
        public boolean canImport(TransferSupport support) {
            return support.isDataFlavorSupported(DataFlavor.stringFlavor);
        }

        @Override
        public boolean importData(TransferSupport support) {
            String value = transferredText(support.getTransferable());
            if (value == null || !(support.getDropLocation() instanceof JList.DropLocation)) {
                return false;
            }
            JList.DropLocation location = (JList.DropLocation) support.getDropLocation();
            int index = location.getIndex();
            if (location.isInsert()) {
                if (index < 0 || index > model.getSize()) {
                    return false;
                }
                model.add(index, value);
                status.setText("List insert " + value + " at " + index);
            } else {
                if (index < 0 || index >= model.getSize()) {
                    return false;
                }
                model.set(index, value);
                status.setText("List drop " + value + " on " + index);
            }
            return true;
        }
    }

    private static final class TableDropHandler extends TransferHandler {
        private static final long serialVersionUID = 1L;
        private final DefaultTableModel model;
        private final JLabel status;

        TableDropHandler(DefaultTableModel model, JLabel status) {
            this.model = model;
            this.status = status;
        }

        @Override
        public boolean canImport(TransferSupport support) {
            return support.isDataFlavorSupported(DataFlavor.stringFlavor);
        }

        @Override
        public boolean importData(TransferSupport support) {
            String value = transferredText(support.getTransferable());
            if (value == null || !(support.getDropLocation() instanceof JTable.DropLocation)) {
                return false;
            }
            JTable.DropLocation location = (JTable.DropLocation) support.getDropLocation();
            int row = location.getRow();
            int column = location.getColumn();
            if (location.isInsertColumn()) {
                return false;
            }
            if (location.isInsertRow()) {
                if (row < 0 || row > model.getRowCount()) {
                    return false;
                }
                Object[] data = new Object[model.getColumnCount()];
                if (data.length > 0) {
                    data[0] = value;
                }
                model.insertRow(row, data);
                status.setText("Table insert " + value + " at row " + row);
            } else {
                if (row < 0 || row >= model.getRowCount() || column < 0 || column >= model.getColumnCount()) {
                    return false;
                }
                model.setValueAt(value, row, column);
                status.setText("Table drop " + value + " at " + row + "," + column);
            }
            return true;
        }
    }

    private static final class TreeDropHandler extends TransferHandler {
        private static final long serialVersionUID = 1L;
        private final DefaultTreeModel model;
        private final JTree tree;
        private final JLabel status;

        TreeDropHandler(DefaultTreeModel model, JTree tree, JLabel status) {
            this.model = model;
            this.tree = tree;
            this.status = status;
        }

        @Override
        public boolean canImport(TransferSupport support) {
            return support.isDataFlavorSupported(DataFlavor.stringFlavor);
        }

        @Override
        public boolean importData(TransferSupport support) {
            String value = transferredText(support.getTransferable());
            if (value == null || !(support.getDropLocation() instanceof JTree.DropLocation)) {
                return false;
            }
            JTree.DropLocation location = (JTree.DropLocation) support.getDropLocation();
            TreePath path = location.getPath();
            if (path == null || !(path.getLastPathComponent() instanceof DefaultMutableTreeNode)) {
                return false;
            }
            DefaultMutableTreeNode parent = (DefaultMutableTreeNode) path.getLastPathComponent();
            int index = location.getChildIndex();
            if (index < 0) {
                index = parent.getChildCount();
            }
            if (index > parent.getChildCount()) {
                return false;
            }
            parent.insert(new DefaultMutableTreeNode(value), index);
            model.nodesWereInserted(parent, new int[]{index});
            if (location.getChildIndex() < 0) {
                tree.expandPath(path);
                status.setText("Tree drop " + value + " on " + parent);
            } else {
                status.setText("Tree insert " + value + " under " + parent + " at " + index);
            }
            return true;
        }
    }
}
