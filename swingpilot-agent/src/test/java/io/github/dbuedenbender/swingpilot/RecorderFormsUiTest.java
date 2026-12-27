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

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.experimental.categories.Category;

import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.GridLayout;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Window;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.AbstractListModel;
import javax.swing.DefaultCellEditor;
import javax.swing.DefaultListCellRenderer;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.JTree;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.event.ChangeEvent;
import javax.swing.event.ChangeListener;
import javax.swing.event.ListSelectionEvent;
import javax.swing.event.ListSelectionListener;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;
import javax.swing.table.JTableHeader;
import javax.swing.tree.DefaultMutableTreeNode;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** Forms whose listeners react to the input, and what a replay of the recorded steps leads to. */
@Category(UiTest.class)
public class RecorderFormsUiTest {

    private JFrame frame;
    private JPanel form;
    private UserRecorder recorder;
    private final StringBuffer log = new StringBuffer();

    @Before
    public void open() throws Exception {
        UserInput.onEdt(new Runnable() {
            @Override
            public void run() {
                frame = new JFrame("Recorder Forms Test");
                form = new JPanel(new FlowLayout());
                frame.setContentPane(form);
                frame.setSize(900, 600);
            }
        });
        recorder = new UserRecorder(true, 600000);
    }

    @After
    public void close() throws Exception {
        recorder.shutdown();
        UserInput.onEdt(new Runnable() {
            @Override
            public void run() {
                for (Window w : Window.getWindows()) {
                    w.dispose();
                }
            }
        });
    }

    private void show(final Component... all) throws Exception {
        UserInput.onEdt(new Runnable() {
            @Override
            public void run() {
                for (Component c : all) {
                    form.add(c);
                }
                frame.setVisible(true);
            }
        });
        UserInput.settle();
        UserInput.call(recorder, "start");
    }

    private static <T extends Component> T named(T c, String name) {
        c.setName(name);
        return c;
    }

    private String steps() {
        Map<String, Object> r = UserInput.call(recorder, "stop");
        String s = UserInput.steps(r) + "\nskipped=" + r.get("skipped");
        return s;
    }

    private long maxMs() {
        long ms = ((Number) UserInput.call(recorder, "status").get("captureMaxMs")).longValue();
        return ms;
    }

    private static Point centre(JTable t, int row, int column) {
        Rectangle r = t.getCellRect(row, column, false);
        return new Point(r.x + r.width / 2, r.y + r.height / 2);
    }

    private static void focus(final Component c) throws Exception {
        for (int i = 0; i < 40 && !c.isFocusOwner(); i++) {
            UserInput.onEdt(new Runnable() {
                @Override
                public void run() {
                    SwingUtilities.getWindowAncestor(c).toFront();
                    c.requestFocus();
                }
            });
            Thread.sleep(50);
        }
        assertTrue("focus", c.isFocusOwner());
    }

    private JButton button(String name, ActionListener l) {
        JButton b = named(new JButton(name), name);
        b.addActionListener(l);
        return b;
    }

    /** The save button ends the cell edit itself, the usual idiom in table forms. */
    @Test
    public void aCellEditEndedByTheSaveButtonComesBeforeTheClick() throws Exception {
        final JTable t = named(new JTable(new DefaultTableModel(new Object[][]{{"A", "1"}, {"B", "2"}}, new Object[]{"Code", "Qty"})), "table");
        JButton save = button("save", new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                if (t.isEditing()) {
                    t.getCellEditor().stopCellEditing();
                }
                log.append("saved ").append(t.getValueAt(0, 1));
            }
        });
        show(t, save);
        Point p = centre(t, 0, 1);
        UserInput.click(t, p.x, p.y, 2, 0);
        focus(t.getEditorComponent());
        UserInput.type(t.getEditorComponent(), "5");
        UserInput.click(save);
        assertEquals("saved 15", log.toString());
        String s = steps();
        assertTrue(s, s.indexOf("action=edit") >= 0 && s.indexOf("action=edit") < s.indexOf("selector=save"));
    }

    @Test
    public void aMenuItemFiredByTheApplicationIsNoSecondStep() throws Exception {
        final JMenuItem item = new JMenuItem("Book");
        item.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                log.append("booked;");
            }
        });
        final JMenu menu = new JMenu("File");
        menu.add(item);
        UserInput.onEdt(new Runnable() {
            @Override
            public void run() {
                JMenuBar bar = new JMenuBar();
                bar.add(menu);
                frame.setJMenuBar(bar);
            }
        });
        JButton toolbar = button("book", new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                item.doClick(0);
            }
        });
        show(toolbar);
        UserInput.click(menu);
        UserInput.click(item);
        UserInput.click(toolbar);
        assertEquals("booked;booked;", log.toString());
        String s = steps();
        assertEquals(s, 1, s.split("File > Book", -1).length - 1);
    }

    @Test
    public void aListWhoseListenerMovesTheEntryRecordsTheEntry() throws Exception {
        final DefaultListModel<String> m = new DefaultListModel<>();
        m.addElement("one");
        m.addElement("two");
        final JList<String> list = named(new JList<>(m), "list");
        list.addListSelectionListener(new ListSelectionListener() {
            @Override
            public void valueChanged(ListSelectionEvent e) {
                if (!e.getValueIsAdjusting() && list.getSelectedValue() != null) {
                    log.append(list.getSelectedValue()).append(';');
                    list.clearSelection();
                }
            }
        });
        show(list);
        Rectangle r = list.getCellBounds(1, 1);
        UserInput.click(list, r.x + 2, r.y + 2, 1, 0);
        assertEquals("two;", log.toString());
        String s = steps();
        assertTrue(s, s.contains("value=two"));
    }

    @Test
    public void aTabThatOpensAnotherOneIsRecordedAsClicked() throws Exception {
        final JTabbedPane tabs = named(new JTabbedPane(), "tabs");
        tabs.addTab("First", new JLabel("first page of the tabs"));
        tabs.addTab("+", new JLabel(""));
        tabs.addChangeListener(new ChangeListener() {
            private boolean busy;
            @Override
            public void stateChanged(ChangeEvent e) {
                int i = tabs.getSelectedIndex();
                if (!busy && i >= 0 && "+".equals(tabs.getTitleAt(i))) {
                    busy = true;
                    tabs.insertTab("New", null, new JLabel("new"), null, i);
                    tabs.setSelectedIndex(i);
                    busy = false;
                }
            }
        });
        show(tabs);
        Rectangle r = tabs.getBoundsAt(1);
        UserInput.click(tabs, r.x + r.width / 2, r.y + r.height / 2, 1, 0);
        assertEquals(3, tabs.getTabCount());
        String s = steps();
        assertTrue(s, s.contains("tab=+"));
    }

    @Test
    public void aCellWhoseEditorOrRendererIsMarkedSensitiveStaysOutOfRowConditions() throws Exception {
        JTextField editor = new JTextField();
        editor.putClientProperty("swingpilot.sensitive", Boolean.TRUE);
        DefaultTableCellRenderer renderer = new DefaultTableCellRenderer();
        renderer.putClientProperty("swingpilot.sensitive", Boolean.TRUE);
        JTable t = named(new JTable(new DefaultTableModel(new Object[][]{{"K-4711-geheim", "1"}, {"K-0815-geheim", "2"}},
                new Object[]{"Code", "Qty"})), "table");
        t.getColumnModel().getColumn(0).setCellEditor(new DefaultCellEditor(editor));
        t.getColumnModel().getColumn(0).setCellRenderer(renderer);
        show(t);
        Point p = centre(t, 0, 0);
        UserInput.click(t, p.x, p.y, 2, 0);
        assertTrue(t.isEditing());
        UserInput.type(t.getEditorComponent(), "x");
        UserInput.click(t, centre(t, 1, 1));
        String s = steps();
        assertFalse(s, s.contains("geheim"));
    }

    @Test
    public void enterInAnEditableComboBoxAlsoPressesTheDefaultButton() throws Exception {
        final JComboBox<String> combo = named(new JComboBox<>(new String[]{"Ulm", "Bonn"}), "city");
        combo.setEditable(true);
        final JButton ok = button("ok", new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                log.append("ok");
            }
        });
        show(combo, ok);
        UserInput.onEdt(new Runnable() {
            @Override
            public void run() {
                frame.getRootPane().setDefaultButton(ok);
            }
        });
        Component editor = combo.getEditor().getEditorComponent();
        focus(editor);
        UserInput.type(editor, "x");
        UserInput.postKey(editor, KeyEvent.VK_ENTER, 0, '\n');
        String s = steps();
        assertTrue(s, log.length() == 0 || s.contains("ENTER") || s.contains("commit=enter"));
    }

    @Test
    public void textPastedFromTheContextMenuIsRecordedAsText() throws Exception {
        final JTextField field = named(new JTextField(10), "field");
        JMenuItem paste = new JMenuItem("Paste");
        paste.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                field.replaceSelection("from clipboard");
            }
        });
        JPopupMenu menu = new JPopupMenu();
        menu.add(paste);
        field.setComponentPopupMenu(menu);
        JButton ok = button("ok", null);
        show(field, ok);
        focus(field);
        UserInput.onEdt(new Runnable() {
            @Override
            public void run() {
                field.dispatchEvent(new MouseEvent(field, MouseEvent.MOUSE_PRESSED, 77, InputEvent.BUTTON3_DOWN_MASK, 3, 3, 1, true, 3));
            }
        });
        UserInput.settle();
        UserInput.click(paste);
        UserInput.click(ok);
        assertEquals("from clipboard", field.getText());
        String s = steps();
        assertTrue(s, s.contains("text=from clipboard") || s.contains("reason"));
    }

    @Test
    public void rowsSelectedAfterTwoSortsAreTheSameOnReplay() throws Exception {
        DefaultTableModel model = new DefaultTableModel(new Object[][]{{"x", "3"}, {"x", "1"}, {"y", "2"}, {"x", "2"}}, new Object[]{"Kind", "No"});
        JTable t = named(new JTable(model), "table");
        t.setAutoCreateRowSorter(true);
        JScrollPane scroll = new JScrollPane(t);
        show(scroll);
        JTableHeader h = t.getTableHeader();
        for (int column : new int[]{1, 0}) {
            Rectangle r = h.getHeaderRect(column);
            UserInput.click(h, r.x + r.width / 2, r.y + r.height / 2, 1, 0);
        }
        UserInput.click(t, centre(t, 0, 0));
        Point p = centre(t, 1, 0);
        UserInput.click(t, p.x, p.y, 1, InputEvent.CTRL_DOWN_MASK);
        String selected = selectedRows(t);
        String s = steps();
        final Map<String, String> args = new HashMap<>();
        final JTable replayed = new JTable(model);
        replayed.setAutoCreateRowSorter(true);
        for (final String column : new String[]{"No", "Kind"}) {
            args.put("column", column);
            args.put("order", "ASCENDING");
            Edt.query(new Callable<Object>() {
                @Override
                public Object call() {
                    TableOps.sort(replayed, args);
                    return null;
                }
            });
        }
        Edt.query(new Callable<Object>() {
            @Override
            public Object call() {
                Actions.selectRows(replayed, "0,1");
                return null;
            }
        });
        assertTrue(s, s.contains("indices=0,1"));
        assertEquals(s, selected, selectedRows(replayed));
    }

    private static String selectedRows(JTable t) {
        StringBuilder sb = new StringBuilder();
        for (int r : t.getSelectedRows()) {
            sb.append(t.getValueAt(r, 0)).append(t.getValueAt(r, 1)).append(' ');
        }
        return sb.toString();
    }

    @Test
    public void aRenamedTreeNodeIsRecordedOrReported() throws Exception {
        DefaultMutableTreeNode root = new DefaultMutableTreeNode("Root");
        final DefaultMutableTreeNode leaf = new DefaultMutableTreeNode("Leaf");
        root.add(leaf);
        final JTree tree = named(new JTree(root), "tree");
        tree.setEditable(true);
        show(tree);
        focus(tree);
        UserInput.onEdt(new Runnable() {
            @Override
            public void run() {
                tree.setSelectionRow(1);
                tree.startEditingAtPath(tree.getPathForRow(1));
            }
        });
        Component editor = null;
        for (Component c : Selectors.findAll("JTextField", Collections.singletonList(tree))) {
            editor = c;
        }
        focus(editor);
        UserInput.type(editor, "New");
        UserInput.postKey(editor, KeyEvent.VK_ENTER, 0, '\n');
        assertEquals("LeafNew", String.valueOf(leaf.getUserObject()));
        String s = steps();
        assertTrue(s, s.contains("LeafNew") || s.contains("reason"));
    }

    @Test
    public void aTabChangedWithTheKeyboardFromInsideThePageIsRecorded() throws Exception {
        JTabbedPane tabs = named(new JTabbedPane(), "tabs");
        // wide, because CTRL+PAGE_DOWN stays in the row of tabs and two tabs wrap in a narrow pane
        JTextField field = named(new JTextField(30), "field");
        tabs.addTab("First", field);
        tabs.addTab("Second", new JLabel("second"));
        show(tabs);
        focus(field);
        UserInput.key(field, KeyEvent.VK_PAGE_DOWN, InputEvent.CTRL_DOWN_MASK, KeyEvent.CHAR_UNDEFINED);
        assertEquals(1, tabs.getSelectedIndex());
        String s = steps();
        assertTrue(s, s.contains("Second") || s.contains("PAGE_DOWN") || s.contains("reason"));
    }

    @Test
    public void textSetByTheApplicationAfterAClickIsNotThePersons() throws Exception {
        final JTextField field = named(new JTextField(10), "field");
        JTextField other = named(new JTextField(10), "other");
        show(field, other);
        UserInput.click(field);
        UserInput.onEdt(new Runnable() {
            @Override
            public void run() {
                field.setText("loaded by the application");
            }
        });
        UserInput.click(other);
        String s = steps();
        assertFalse(s, s.contains("loaded by"));
    }

    @Test
    public void aMenuOpenedByItsMnemonicIsClosedAfterTheReplay() throws Exception {
        final JMenuItem item = new JMenuItem("Book");
        item.setMnemonic('B');
        item.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                log.append("booked;");
            }
        });
        final JMenu menu = new JMenu("File");
        menu.setMnemonic('F');
        menu.add(item);
        UserInput.onEdt(new Runnable() {
            @Override
            public void run() {
                JMenuBar bar = new JMenuBar();
                bar.add(menu);
                frame.setJMenuBar(bar);
            }
        });
        JTextField field = named(new JTextField(10), "field");
        show(field);
        focus(field);
        UserInput.key(field, KeyEvent.VK_F, InputEvent.ALT_DOWN_MASK, 'f');
        assertTrue(menu.isPopupMenuVisible());
        UserInput.postKey(field, KeyEvent.VK_B, 0, 'b');
        assertEquals("booked;", log.toString());
        assertFalse(menu.isPopupMenuVisible());
        Map<String, Object> result = UserInput.call(recorder, "stop");
        String s = UserInput.steps(result);
        focus(field);
        for (Object o : (List<?>) result.get("steps")) {
            Map<?, ?> step = (Map<?, ?>) o;
            Map<String, String> args = new HashMap<>();
            for (Map.Entry<?, ?> a : ((Map<?, ?>) step.get("args")).entrySet()) {
                args.put(String.valueOf(a.getKey()), String.valueOf(a.getValue()));
            }
            if ("swing_set_text".equals(step.get("tool"))) {
                continue; // the posted KEY_TYPED reaches the field only in this test
            }
            Operations.get("swing_press_key".equals(step.get("tool")) ? "pressKey" : "menu").handler.apply(args);
            Edt.idle();
        }
        assertEquals("booked;booked;", log.toString());
        assertFalse(s + " leaves the menu open", menu.isPopupMenuVisible());
    }

    @Test
    public void aCellEditEndedByLeavingTheTableComesBeforeTheClick() throws Exception {
        final JTable t = named(new JTable(new DefaultTableModel(new Object[][]{{"A", "1"}}, new Object[]{"Code", "Qty"})), "table");
        t.putClientProperty("terminateEditOnFocusLost", Boolean.TRUE);
        JButton save = button("save", null);
        show(t, save);
        Point p = centre(t, 0, 1);
        UserInput.click(t, p.x, p.y, 2, 0);
        focus(t.getEditorComponent());
        UserInput.type(t.getEditorComponent(), "5");
        UserInput.mouse(save, MouseEvent.MOUSE_PRESSED, 2, 2, 1, 1, 0);
        for (int i = 0; i < 20 && !save.isFocusOwner(); i++) {
            Thread.sleep(50);
        }
        UserInput.settle();
        UserInput.mouse(save, MouseEvent.MOUSE_RELEASED, 2, 2, 1, 1, 0);
        UserInput.settle();
        assertEquals("15", t.getValueAt(0, 1));
        String s = steps();
        assertTrue(s, s.indexOf("action=edit") >= 0 && s.indexOf("action=edit") < s.indexOf("selector=save"));
    }

    @Test
    public void textTypedDuringAPauseStaysOut() throws Exception {
        JTextField field = named(new JTextField(20), "field");
        show(field);
        focus(field);
        UserInput.call(recorder, "pause");
        UserInput.type(field, "private");
        UserInput.call(recorder, "resume");
        UserInput.type(field, "x");
        String s = steps();
        assertFalse(s, s.contains("private"));
    }

    @Test
    public void noListenerStaysOnATable() throws Exception {
        JTable t = named(new JTable(new DefaultTableModel(3, 2)), "table");
        AbstractTableModel m = (AbstractTableModel) t.getModel();
        int before = m.getTableModelListeners().length;
        show(t);
        UserInput.click(t, centre(t, 1, 1));
        steps();
        assertEquals(before, m.getTableModelListeners().length);
    }

    // ------------------------------------------------------------ time on the event thread

    private static final long BUDGET = 200;

    @Test
    public void costOfASelectorInALargeWindow() throws Exception {
        final JPanel big = new JPanel(new GridLayout(0, 50));
        JButton target = null;
        for (int i = 0; i < 100; i++) {
            JPanel p = named(new JPanel(new GridLayout(0, 10)), "row");
            for (int k = 0; k < 50; k++) {
                target = new JButton("Edit");
                p.add(target);
            }
            big.add(p);
        }
        show(big);
        for (int i = 0; i < 3; i++) {
            UserInput.click(target, 1, 1, 1, 0);
        }
        long ms = maxMs();
        steps();
        assertTrue(ms + " ms", ms < BUDGET);
    }

    @Test
    public void costOfAClickInATreeWith2000Rows() throws Exception {
        DefaultMutableTreeNode root = new DefaultMutableTreeNode("Root");
        for (int i = 0; i < 1990; i++) {
            root.add(new DefaultMutableTreeNode("Node " + i));
        }
        JTree tree = named(new JTree(root), "tree");
        show(new JScrollPane(tree));
        for (int i = 0; i < 3; i++) {
            Rectangle r = tree.getRowBounds(1900 + i);
            UserInput.click(tree, r.x + 5, r.y + 5, 1, 0);
        }
        long ms = maxMs();
        assertTrue(ms + " ms", ms < BUDGET);
    }

    @Test
    public void costOfAClickInAWideTable() throws Exception {
        JTable t = named(new JTable(new DefaultTableModel(400, 200)), "table");
        t.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        show(new JScrollPane(t));
        for (int i = 0; i < 3; i++) {
            UserInput.click(t, centre(t, i, 1));
        }
        long ms = maxMs();
        assertTrue(ms + " ms", ms < BUDGET);
    }

    @Test
    public void costOfAKeyInAListWithEverythingSelected() throws Exception {
        JList<Integer> list = named(new JList<>(new AbstractListModel<Integer>() {
            @Override
            public int getSize() {
                return 1000000;
            }
            @Override
            public Integer getElementAt(int i) {
                return i;
            }
        }), "list");
        list.setFixedCellHeight(15);
        list.setFixedCellWidth(100);
        list.setSelectionInterval(0, 999999);
        show(new JScrollPane(list));
        for (int i = 0; i < 3; i++) {
            UserInput.key(list, KeyEvent.VK_SPACE);
        }
        long ms = maxMs();
        assertTrue(ms + " ms", ms < BUDGET);
    }

    // ------------------------------------------------------------ more of the same kinds

    private JMenu menuBar(final JMenuItem item) throws Exception {
        final JMenu menu = new JMenu("File");
        menu.add(item);
        UserInput.onEdt(new Runnable() {
            @Override
            public void run() {
                JMenuBar bar = new JMenuBar();
                bar.add(menu);
                frame.setJMenuBar(bar);
            }
        });
        return menu;
    }

    private JTable table() {
        return named(new JTable(new DefaultTableModel(new Object[][]{{"A", "1"}, {"B", "2"}}, new Object[]{"Code", "Qty"})), "table");
    }

    private static void edit(JTable t, int row, int column, String typed) throws Exception {
        Point p = centre(t, row, column);
        UserInput.click(t, p.x, p.y, 2, 0);
        focus(t.getEditorComponent());
        UserInput.type(t.getEditorComponent(), typed);
    }

    private String onlySteps() {
        return UserInput.steps(UserInput.call(recorder, "stop"));
    }

    @Test
    public void aCellEditComesBeforeTheStepThatEndedItAndAfterEarlierOnes() throws Exception {
        final JTable t = table();
        JButton other = button("other", null);
        JButton save = button("save", new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                t.getCellEditor().stopCellEditing();
            }
        });
        show(t, other, save);
        UserInput.click(t, centre(t, 1, 0));
        edit(t, 0, 1, "5");
        UserInput.click(other);
        assertTrue(t.isEditing());
        UserInput.click(save);
        UserInput.click(other);
        assertEquals("swing_table {selector=table, action=click, row=Code=B, column=Code}\n"
                + "swing_table {selector=table, action=click, row=Code=A, column=Qty, clicks=2}\n"
                + "swing_click {selector=other}\n"
                + "swing_table {selector=table, action=edit, row=Code=A, column=Qty, value=15}\n"
                + "swing_click {selector=save}\nswing_click {selector=other}", onlySteps());
    }

    @Test
    public void aCellEditEndedByAMenuEntryComesBeforeIt() throws Exception {
        final JTable t = table();
        JMenuItem save = new JMenuItem("Save");
        save.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                t.getCellEditor().stopCellEditing();
            }
        });
        JMenu menu = menuBar(save);
        show(t);
        edit(t, 0, 1, "5");
        UserInput.click(menu);
        UserInput.click(save);
        assertEquals("15", t.getValueAt(0, 1));
        assertEquals("swing_table {selector=table, action=edit, row=Code=A, column=Qty, value=15}\n"
                + "swing_click_menu {selector=JMenuBar, path=File > Save}", onlySteps());
    }

    /** The entry that the person chose stays a step, however it was chosen; the one it fires is none. */
    @Test
    public void aMenuEntryThatFiresAnotherOneIsOneStep() throws Exception {
        final JMenuItem print = new JMenuItem("Print");
        JMenuItem book = new JMenuItem("Book");
        book.setMnemonic('B');
        book.setAccelerator(KeyStroke.getKeyStroke("control B"));
        book.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                log.append("booked;");
                print.doClick(0);
            }
        });
        JMenu menu = menuBar(book);
        menu.add(print);
        JTextField field = named(new JTextField(10), "field");
        show(field);
        UserInput.click(menu);
        UserInput.click(book);
        focus(field);
        UserInput.postKey(field, KeyEvent.VK_B, InputEvent.CTRL_DOWN_MASK, (char) 2);
        UserInput.click(menu);
        // without KEY_TYPED, which a posted event would bring to the field
        java.awt.Toolkit.getDefaultToolkit().getSystemEventQueue().postEvent(new KeyEvent(field, KeyEvent.KEY_PRESSED,
                System.currentTimeMillis(), 0, KeyEvent.VK_B, 'b'));
        UserInput.settle();
        assertEquals("booked;booked;booked;", log.toString());
        String step = "swing_click_menu {selector=JMenuBar, path=File > Book}";
        assertEquals(step + "\n" + step + "\n" + step, onlySteps());
    }

    @Test
    public void aMenuEntryFiredAfterInputWithoutAStepIsReported() throws Exception {
        final JMenuItem book = new JMenuItem("Book");
        JMenu menu = menuBar(book);
        JLabel label = named(new JLabel("book"), "label");
        final JTextField field = named(new JTextField("text", 10), "field");
        field.addCaretListener(new javax.swing.event.CaretListener() {
            @Override
            public void caretUpdate(javax.swing.event.CaretEvent e) {
                if (e.getDot() == 0) {
                    book.doClick(0);
                }
            }
        });
        show(label, field);
        UserInput.click(menu);
        UserInput.click(book);
        int middle = field.getHeight() / 2;
        UserInput.click(field, field.getWidth() - 3, middle, 1, 0);
        UserInput.click(field, 1, middle, 1, 0);
        String s = steps();
        assertEquals(s, 2, s.split("Book|fired a menu entry", -1).length - 1);
        assertTrue(s, s.contains("the application fired a menu entry after input that gave no step"));
    }

    @Test
    public void onlyFieldsChangedDuringThePauseAreLeftOut() throws Exception {
        JTextField same = named(new JTextField("old", 10), "same");
        JTextField changed = named(new JTextField("old", 10), "changed");
        final JTable t = table();
        show(same, changed, t);
        UserInput.call(recorder, "pause");
        UserInput.type(changed, "private");
        edit(t, 0, 1, "private");
        UserInput.call(recorder, "resume");
        UserInput.type(t.getEditorComponent(), "x");
        UserInput.enter(t.getEditorComponent());
        assertEquals("1privatex", t.getValueAt(0, 1));
        UserInput.type(same, "1");
        UserInput.type(changed, "2");
        changed.setText("");
        UserInput.focusLost(changed, false);
        UserInput.type(changed, "3");
        UserInput.focusLost(changed, false);
        String s = steps();
        assertFalse(s, s.contains("private"));
        assertTrue(s, s.contains("text=old1") && s.contains("{selector=changed, text=3"));
        assertTrue(s, s.contains("the cell can contain what was entered while the recording was paused"));
    }

    @Test
    public void aMarkedEditorOfTheApplicationProtectsItsColumnOnceItOpened() throws Exception {
        final JTextField editor = new JTextField();
        editor.putClientProperty("swingpilot.sensitive", Boolean.TRUE);
        JTable t = table();
        t.setValueAt("K-0815-geheim", 1, 0);
        final class Editor extends javax.swing.AbstractCellEditor implements javax.swing.table.TableCellEditor {
            private static final long serialVersionUID = 1L;

            @Override
            public Component getTableCellEditorComponent(JTable table, Object value, boolean selected, int row, int column) {
                editor.setText(String.valueOf(value));
                return editor;
            }

            @Override
            public Object getCellEditorValue() {
                return editor.getText();
            }
        }
        t.getColumnModel().getColumn(0).setCellEditor(new Editor());
        show(t);
        UserInput.click(t, centre(t, 0, 0));
        assertTrue(t.isEditing());
        UserInput.click(t, centre(t, 1, 1));
        String s = steps();
        assertFalse(s, s.contains("geheim"));
        assertTrue(s, s.contains("row=Qty=2"));
    }

    @Test
    public void aSortThatAReplayCannotRepeatHasAWarning() throws Exception {
        final JTable t = table();
        t.setAutoCreateRowSorter(true);
        show(new JScrollPane(t));
        t.getRowSorter().addRowSorterListener(new javax.swing.event.RowSorterListener() {
            @Override
            public void sorterChanged(javax.swing.event.RowSorterEvent e) {
                if (t.getRowSorter().getSortKeys().size() == 1) {
                    t.getRowSorter().setSortKeys(java.util.Arrays.asList(new javax.swing.RowSorter.SortKey(1,
                            javax.swing.SortOrder.ASCENDING), new javax.swing.RowSorter.SortKey(0, javax.swing.SortOrder.DESCENDING)));
                }
            }
        });
        JTableHeader h = t.getTableHeader();
        Rectangle r = h.getHeaderRect(1);
        UserInput.click(h, r.x + r.width / 2, r.y + r.height / 2, 1, 0);
        Map<String, Object> result = UserInput.call(recorder, "stop");
        assertTrue(result.toString(), result.get("warnings").toString().contains("sorted by further columns"));
    }

    @Test
    public void aDialogThatIsShownAgainIsWaitedForAgain() throws Exception {
        final javax.swing.JDialog[] dialog = new javax.swing.JDialog[1];
        final JButton close = button("close", new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                dialog[0].setVisible(false);
            }
        });
        JButton ask = button("ask", new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                if (dialog[0] == null) {
                    dialog[0] = new javax.swing.JDialog(frame, "Question", false);
                    dialog[0].getContentPane().add(close);
                    dialog[0].pack();
                }
                dialog[0].setVisible(true);
            }
        });
        show(ask);
        for (int i = 0; i < 2; i++) {
            UserInput.click(ask);
            UserInput.click(close);
        }
        String once = "swing_click {selector=ask}\nswing_wait_for {selector=close, visible=true, timeoutMs=10000}\n"
                + "swing_click {selector=close}\n";
        assertEquals(once + once + "skipped=[]", steps());
    }

    /** Comparing the entry with all others would render the whole list. */
    @Test
    public void aLongComboBoxInACellIsNotRenderedOnEveryEvent() throws Exception {
        final AtomicInteger rendered = new AtomicInteger();
        final String[] items = new String[20000];
        for (int i = 0; i < items.length; i++) {
            items[i] = "Article " + i;
        }
        JComboBox<String> combo = new JComboBox<>(items);
        combo.setPrototypeDisplayValue("Article 00000");
        combo.setRenderer(new DefaultListCellRenderer() {
            private static final long serialVersionUID = 1L;

            @Override
            public Component getListCellRendererComponent(JList<?> l, Object value, int index, boolean selected, boolean focus) {
                rendered.incrementAndGet();
                return super.getListCellRendererComponent(l, value, index, selected, focus);
            }
        });
        JTable t = named(new JTable(new DefaultTableModel(new Object[][]{{"A", "Article 15000"}}, new Object[]{"Code", "Article"})), "table");
        t.getColumnModel().getColumn(1).setCellEditor(new DefaultCellEditor(combo));
        show(t);
        UserInput.click(t, centre(t, 0, 1));
        assertTrue(t.isEditing());
        rendered.set(0);
        UserInput.key(combo, KeyEvent.VK_SHIFT);
        UserInput.key(combo, KeyEvent.VK_A, KeyEvent.VK_UNDEFINED, KeyEvent.CHAR_UNDEFINED);
        assertTrue(rendered + " entries rendered", rendered.get() < 200);
        combo.setSelectedIndex(15001);
        UserInput.key(combo, KeyEvent.VK_SHIFT, 0, KeyEvent.CHAR_UNDEFINED);
        final JTable table = t;
        UserInput.onEdt(new Runnable() {
            @Override
            public void run() {
                if (table.isEditing()) {
                    table.getCellEditor().stopCellEditing();
                }
            }
        });
        Map<String, Object> result = UserInput.call(recorder, "stop");
        long ms = ((Number) result.get("captureMaxMs")).longValue();
        assertTrue(ms + " ms", ms < BUDGET);
    }
}
