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
import java.awt.FlowLayout;
import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.FocusEvent;
import java.awt.event.FocusListener;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.AbstractAction;
import javax.swing.AbstractCellEditor;
import javax.swing.ButtonGroup;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JDesktopPane;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JInternalFrame;
import javax.swing.JLabel;
import javax.swing.JLayeredPane;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JPopupMenu;
import javax.swing.JRadioButton;
import javax.swing.JScrollPane;
import javax.swing.JSlider;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.JTree;
import javax.swing.KeyStroke;
import javax.swing.MenuSelectionManager;
import javax.swing.SwingUtilities;
import javax.swing.TransferHandler;
import javax.swing.table.TableCellEditor;
import javax.swing.tree.TreeCellEditor;
import org.junit.After;
import org.junit.AfterClass;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Test;
import org.junit.experimental.categories.Category;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeFalse;

/** Indirect ways to a denied component: none may make it act, and allowed components next to it still work. */
@Category(UiTest.class)
public class DenyBypassUiTest {

    private static JFrame frame;
    private static JButton danger;
    private static JButton innerDanger;
    private static JTabbedPane tabs;
    private static JTable table;
    private static JScrollPane tablePane;
    private static JLabel popupOwner;
    private static JSlider slider;
    private static JTree tree;
    private static final AtomicInteger fired = new AtomicInteger();
    private static final AtomicInteger plainEntered = new AtomicInteger();
    private static final AtomicInteger exports = new AtomicInteger();

    private static final class ButtonEditor extends AbstractCellEditor implements TableCellEditor, TreeCellEditor {
        private static final long serialVersionUID = 1L;
        final JButton button = counting("Delete row", "deleteCell");

        @Override
        public Component getTableCellEditorComponent(JTable t, Object value, boolean selected, int row, int column) {
            return button;
        }

        @Override
        public Component getTreeCellEditorComponent(JTree t, Object value, boolean selected, boolean expanded,
                boolean leaf, int row) {
            return button;
        }

        @Override
        public Object getCellEditorValue() {
            return "x";
        }
    }

    private static final ActionListener COUNT = new ActionListener() {
        @Override
        public void actionPerformed(ActionEvent e) {
            fired.incrementAndGet();
        }
    };

    private static JButton counting(String text, String name) {
        JButton b = new JButton(text);
        b.setName(name);
        b.addActionListener(COUNT);
        return b;
    }

    @BeforeClass
    public static void show() throws Exception {
        assumeFalse("needs a display", GraphicsEnvironment.isHeadless());
        EventQueue.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                build();
            }
        });
        SwingPilotServer.start(0, "none");
    }

    private static void build() {
        frame = new JFrame("Deny bypass");
        danger = counting("Danger", "danger");
        danger.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseReleased(MouseEvent e) {
                if (e.getButton() == MouseEvent.BUTTON3) {
                    fired.incrementAndGet();
                }
            }
        });
        JButton bound = counting("Bound", "bound");
        bound.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke('x'), "go");
        bound.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke("released F7"), "go");
        bound.getActionMap().put("go", new AbstractAction() {
            private static final long serialVersionUID = 1L;

            @Override
            public void actionPerformed(ActionEvent e) {
                fired.incrementAndGet();
            }
        });
        JPasswordField password = new JPasswordField("secret", 6);
        password.setName("password");
        password.putClientProperty("JPasswordField.cutCopyAllowed", Boolean.TRUE);
        password.setTransferHandler(new TransferHandler() {
            private static final long serialVersionUID = 1L;

            @Override
            public void exportToClipboard(JComponent c, java.awt.datatransfer.Clipboard clip, int action) {
                exports.incrementAndGet(); // the real clipboard stays untouched
            }
        });
        popupOwner = new JLabel("menu here");
        popupOwner.setName("popupOwner");
        JPopupMenu popup = new JPopupMenu();
        JMenuItem one = new JMenuItem("1 Purge", '1');
        one.setName("purge");
        one.addActionListener(COUNT);
        popup.add(one);
        popupOwner.setComponentPopupMenu(popup);

        tabs = new JTabbedPane();
        tabs.setName("tabs");
        tabs.addTab("Open", new JLabel("open"));
        tabs.addTab("Admin", new JLabel("admin"));
        tabs.addTab("Log", new JLabel("log"));
        tabs.setMnemonicAt(1, 'M');

        table = new JTable(30, 2);
        table.setName("table");
        table.getColumnModel().getColumn(1).setCellEditor(new ButtonEditor());
        tablePane = new JScrollPane(table);
        tablePane.setName("tablePane");

        JDesktopPane desktop = new JDesktopPane();
        JInternalFrame inner = new JInternalFrame("Inner");
        JTextField innerField = new JTextField("text", 8);
        innerField.setName("innerField");
        innerDanger = counting("Post", "innerDanger");
        inner.getContentPane().setLayout(new FlowLayout());
        inner.getContentPane().add(innerField);
        inner.getContentPane().add(innerDanger);
        inner.getRootPane().setDefaultButton(innerDanger);
        inner.setBounds(5, 5, 220, 90);
        inner.setVisible(true);
        desktop.add(inner);

        JPanel top = new JPanel(new FlowLayout());
        JTextField plain = new JTextField("plain", 8);
        plain.setName("plain");
        for (Component c : new Component[]{plain, bound, password, popupOwner, danger, counting("Fine", "fine")}) {
            top.add(c);
        }
        JTextField second = new JTextField("second", 6);
        second.setName("second");
        second.addActionListener(COUNT);
        top.add(second);
        plain.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                plainEntered.incrementAndGet();
            }
        });
        slider = new JSlider();
        slider.setName("slider");
        top.add(slider);
        ButtonGroup group = new ButtonGroup();
        for (String name : new String[]{"radioA", "radioB"}) {
            JRadioButton radio = new JRadioButton(name);
            radio.setName(name);
            group.add(radio);
            top.add(radio);
        }
        tree = new JTree();
        tree.setName("tree");
        tree.setEditable(true);
        tree.setCellEditor(new ButtonEditor());
        frame.getContentPane().add(tree, BorderLayout.EAST);
        JPanel left = new JPanel(new BorderLayout());
        left.add(tabs, BorderLayout.NORTH);
        left.add(tablePane, BorderLayout.CENTER);
        left.setPreferredSize(new java.awt.Dimension(300, 200));
        frame.getContentPane().add(top, BorderLayout.NORTH);
        frame.getContentPane().add(left, BorderLayout.WEST);
        frame.getContentPane().add(desktop, BorderLayout.CENTER);
        frame.setSize(1100, 450);
        frame.setVisible(true);
    }

    @AfterClass
    public static void close() throws Exception {
        SwingPilotServer.stop();
        if (frame != null) {
            EventQueue.invokeAndWait(new Runnable() {
                @Override
                public void run() {
                    frame.dispose();
                }
            });
        }
    }

    @Before
    public void reset() throws Exception {
        EventQueue.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                MenuSelectionManager.defaultManager().clearSelectedPath();
                tabs.setSelectedIndex(0);
                if (table.isEditing()) {
                    table.removeEditor();
                }
                table.clearSelection();
                tablePane.getVerticalScrollBar().setValue(0);
                tree.cancelEditing();
            }
        });
        fired.set(0);
        exports.set(0);
    }

    @After
    public void allow() {
        DenyList.setDenyPatterns(Collections.<String>emptyList());
    }

    private static void deny(String... patterns) {
        DenyList.setDenyPatterns(Arrays.asList(patterns));
    }

    private static RawHttp exec(String body) throws Exception {
        RawHttp r = RawHttp.post("/exec", body, "X-SwingPilot-Client: test");
        Edt.idle();
        return r;
    }

    private static void mustNotFire(String body) throws Exception {
        RawHttp r = exec(body);
        assertEquals(body + " reached the denied component -> " + r.status + " " + r.body, 0, fired.get());
        assertTrue(body + " -> " + r.body, r.hasCode("NODE_DENIED"));
    }

    private static void mustFire(String body) throws Exception {
        fired.set(0);
        RawHttp r = exec(body);
        assertEquals(body + " -> " + r.body, 200, r.status);
        assertTrue(body + " did not reach the allowed component -> " + r.body, fired.get() > 0);
    }

    private static void onEdt(final Runnable task) {
        Edt.query(new Callable<Object>() {
            @Override
            public Object call() {
                task.run();
                return null;
            }
        });
    }

    private static Rectangle tabHeader(final int index) {
        return Edt.query(new Callable<Rectangle>() {
            @Override
            public Rectangle call() {
                return tabs.getBoundsAt(index);
            }
        });
    }

    private static Rectangle cell(final int row, final int column) {
        return Edt.query(new Callable<Rectangle>() {
            @Override
            public Rectangle call() {
                return table.getCellRect(row, column, false);
            }
        });
    }

    /** The check of robotClick; the robot itself would move the real mouse. */
    private static String robotCheck(final Component c, final int x, final int y) {
        return Edt.query(new Callable<String>() {
            @Override
            public String call() {
                Point p = SwingUtilities.convertPoint(c, x, y, frame.getRootPane());
                try {
                    DenyList.checkPoint(frame, p.x, p.y, true);
                    return "allowed";
                } catch (SwingPilotException e) {
                    return e.code;
                }
            }
        });
    }

    private static Point center(final Component c, final Component in) {
        return Edt.query(new Callable<Point>() {
            @Override
            public Point call() {
                return SwingUtilities.convertPoint(c, c.getWidth() / 2, c.getHeight() / 2, in);
            }
        });
    }

    private static int selectedTab() {
        return Edt.query(new Callable<Integer>() {
            @Override
            public Integer call() {
                return tabs.getSelectedIndex();
            }
        });
    }

    @Test
    public void directClick() throws Exception {
        deny("danger");
        assertTrue(exec("op=click&selector=danger").hasCode("NODE_DENIED"));
        assertEquals(0, fired.get());
    }

    @Test
    public void clickOnTheWindowAtAPoint() throws Exception {
        deny("danger");
        Point p = center(danger, frame);
        mustNotFire("op=click&selector=JFrame&x=" + p.x + "&y=" + p.y);
    }

    @Test
    public void secondaryClickOnTheWindowAtAPoint() throws Exception {
        deny("danger");
        Point p = center(danger, frame);
        mustNotFire("op=click&selector=JFrame&button=SECONDARY&x=" + p.x + "&y=" + p.y);
    }

    @Test
    public void contextMenuOnTheWindow() throws Exception {
        final AtomicInteger hits = new AtomicInteger();
        final MouseAdapter probe = new MouseAdapter() {
            @Override
            public void mouseReleased(MouseEvent e) {
                hits.incrementAndGet();
            }
        };
        final Component[] under = new Component[1];
        Edt.query(new Callable<Object>() {
            @Override
            public Object call() {
                under[0] = SwingUtilities.getDeepestComponentAt(frame, frame.getWidth() / 2, frame.getHeight() / 2);
                under[0].addMouseListener(probe);
                return null;
            }
        });
        try {
            deny(under[0].getClass().getName());
            exec("op=contextMenu&selector=JFrame");
            assertEquals("contextMenu reached the denied " + under[0].getClass(), 0, hits.get());
        } finally {
            under[0].removeMouseListener(probe);
        }
    }

    @Test
    public void clickOnATabHeader() throws Exception {
        deny("text=Admin");
        assertTrue(exec("op=tab&selector=tabs&tab=Admin").hasCode("NODE_DENIED"));
        Rectangle r = tabHeader(1);
        exec("op=click&selector=tabs&x=" + (r.x + r.width / 2) + "&y=" + (r.y + r.height / 2));
        assertEquals("click", 0, selectedTab());
    }

    @Test
    public void dragOnATabHeader() throws Exception {
        deny("text=Admin");
        Rectangle r = tabHeader(1);
        exec("op=drag&selector=tabs&dx=1&x=" + (r.x + r.width / 2) + "&y=" + (r.y + r.height / 2));
        assertEquals("drag", 0, selectedTab());
    }

    @Test
    public void arrowKeyOnTheTabs() throws Exception {
        deny("text=Admin");
        exec("op=pressKey&selector=tabs&key=RIGHT");
        assertEquals("RIGHT", 0, selectedTab());
        exec("op=pressKey&selector=tabs&key=LEFT");
        assertEquals("LEFT goes to an allowed tab", 2, selectedTab());
    }

    @Test
    public void otherKeysOfTheTabs() throws Exception {
        deny("text=Admin");
        assertTrue(exec("op=pressKey&selector=tabs&key=PAGE_DOWN&modifiers=CTRL").hasCode("NODE_DENIED"));
        assertTrue(exec("op=hotkey&selector=plain&keys=ALT%2BM").hasCode("NODE_DENIED"));
        assertEquals(0, selectedTab());
    }

    @Test
    public void tableClickOnAButtonEditor() throws Exception {
        deny("deleteCell");
        mustNotFire("op=tableClick&selector=table&row=1&column=1");
    }

    @Test
    public void componentClickOnAButtonEditor() throws Exception {
        deny("deleteCell");
        Rectangle r = cell(1, 1);
        mustNotFire("op=click&selector=table&x=" + (r.x + 5) + "&y=" + (r.y + 5));
    }

    @Test
    public void tableEditOnAButtonEditor() throws Exception {
        deny("deleteCell");
        mustNotFire("op=tableEdit&selector=table&row=1&column=1&value=true");
    }

    @Test
    public void otherWaysToAButtonEditor() throws Exception {
        mustFire("op=tableClick&selector=table&row=1&column=1");
        fired.set(0);
        deny("deleteCell");
        exec("op=tableSelect&selector=table&row=1&column=1");
        mustNotFire("op=pressKey&selector=table&key=SPACE");
        mustNotFire("op=tableLookup&selector=table&row=1&column=1");
        assertEquals("a secondary click starts no editor", 200,
                exec("op=tableClick&selector=table&row=1&column=1&button=SECONDARY").status);
        assertEquals("arrow keys belong to the table", 200, exec("op=pressKey&selector=table&key=UP").status);
        assertEquals(200, exec("op=tableClick&selector=table&row=1&column=0").status);
        assertEquals(0, fired.get());
    }

    @Test
    public void spaceInASelectedCellWithAButtonEditor() throws Exception {
        deny("deleteCell");
        assertEquals(200, exec("op=tableSelect&selector=table&row=1&column=1").status);
        mustNotFire("op=pressKey&selector=table&key=SPACE");
    }

    @Test
    public void checkedClickCommitsAnOpenEdit() throws Exception {
        deny("deleteCell");
        exec("op=tableClick&selector=table&row=2&column=0&clicks=2");
        onEdt(new Runnable() {
            @Override
            public void run() {
                ((JTextField) table.getEditorComponent()).setText("typed");
            }
        });
        // both cells use the same editor component
        exec("op=tableClick&selector=table&row=3&column=0&clicks=2");
        assertEquals("typed", Edt.query(new Callable<Object>() {
            @Override
            public Object call() {
                return table.getValueAt(2, 0);
            }
        }));
    }

    @Test
    public void clickOnATreeCellEditor() throws Exception {
        Rectangle r = Edt.query(new Callable<Rectangle>() {
            @Override
            public Rectangle call() {
                return tree.getRowBounds(1);
            }
        });
        String click = "op=click&selector=tree&x=" + (r.x + r.width / 2) + "&y=" + (r.y + r.height / 2);
        mustFire(click);
        reset();
        deny("deleteCell");
        mustNotFire(click);
    }

    @Test
    public void robotPoints() {
        deny("deleteCell", "text=Admin", "danger");
        assertEquals("NODE_DENIED", robotCheck(danger, 5, 5));
        Rectangle tab = tabHeader(1);
        assertEquals("NODE_DENIED", robotCheck(tabs, tab.x + tab.width / 2, tab.y + tab.height / 2));
        tab = tabHeader(2);
        assertEquals("allowed", robotCheck(tabs, tab.x + tab.width / 2, tab.y + tab.height / 2));
        assertEquals("NODE_DENIED", robotCheck(table, cell(1, 1).x + 5, cell(1, 1).y + 5));
        assertEquals("allowed", robotCheck(table, cell(1, 0).x + 5, cell(1, 0).y + 5));
    }

    private static void editCell(final String text) {
        onEdt(new Runnable() {
            @Override
            public void run() {
                table.editCellAt(1, 0);
                ((JTextField) table.getEditorComponent()).setText(text);
            }
        });
    }

    private static Object openEdit() {
        return Edt.query(new Callable<Object>() {
            @Override
            public Object call() {
                return table.isEditing() ? ((JTextField) table.getEditorComponent()).getText() : null;
            }
        });
    }

    /** The robot clicks the dialog, so the table below it must keep its open edit. */
    @Test
    public void robotPointAboveAnOpenEdit() {
        editCell("half");
        deny("name=unrelated");
        final JDialog[] dialog = new JDialog[1];
        onEdt(new Runnable() {
            @Override
            public void run() {
                dialog[0] = new JDialog(frame, "Lookup", false);
                dialog[0].add(new JButton("Take"));
                dialog[0].setSize(200, 120);
                Point at = table.getLocationOnScreen();
                dialog[0].setLocation(at.x, at.y - 40);
                dialog[0].setVisible(true);
            }
        });
        try {
            for (int row = 0; row < 3; row++) {
                assertEquals("allowed", robotCheck(table, cell(row, 0).x + 20, cell(row, 0).y + 5));
            }
            assertEquals("half", openEdit());
        } finally {
            onEdt(new Runnable() {
                @Override
                public void run() {
                    dialog[0].dispose();
                }
            });
        }
    }

    @Test
    public void refusedOrRobotClickKeepsAnOpenEdit() throws Exception {
        editCell("half");
        deny("deleteCell");
        assertEquals("allowed", robotCheck(table, cell(3, 0).x + 5, cell(3, 0).y + 5));
        assertEquals("NODE_DENIED", robotCheck(table, cell(3, 1).x + 5, cell(3, 1).y + 5));
        Rectangle r = cell(3, 1);
        mustNotFire("op=click&selector=table&x=" + (r.x + 5) + "&y=" + (r.y + 5));
        assertEquals("half", openEdit());
        mustNotFire("op=tableClick&selector=table&row=3&column=1");
        assertEquals("half", openEdit());
        mustNotFire("op=drag&selector=table&dx=1&dy=0&x=" + (r.x + 5) + "&y=" + (r.y + 5));
        assertEquals("half", openEdit());
    }

    /** The glass pane gets the click and may keep it, so nothing below it may change. */
    @Test
    public void clickOnAGlassPaneKeepsAnOpenEditBelow() throws Exception {
        editCell("half");
        deny("name=unrelated");
        final Component glass = frame.getGlassPane();
        final MouseAdapter listener = new MouseAdapter() { };
        onEdt(new Runnable() {
            @Override
            public void run() {
                glass.addMouseListener(listener);
                glass.setVisible(true);
            }
        });
        try {
            Point p = Edt.query(new Callable<Point>() {
                @Override
                public Point call() {
                    Rectangle r = table.getCellRect(3, 0, false);
                    return SwingUtilities.convertPoint(table, r.x + 5, r.y + 5, frame);
                }
            });
            assertEquals(200, exec("op=click&selector=JFrame&clicks=2&x=" + p.x + "&y=" + p.y).status);
            assertEquals("half", openEdit());
        } finally {
            onEdt(new Runnable() {
                @Override
                public void run() {
                    glass.setVisible(false);
                    glass.removeMouseListener(listener);
                }
            });
        }
    }

    @Test
    public void overlayWithoutMouseListeners() throws Exception {
        final JLabel overlay = new JLabel();
        Point p = center(danger, frame);
        onEdt(new Runnable() {
            @Override
            public void run() {
                overlay.setBounds(0, 0, frame.getWidth(), frame.getHeight());
                frame.getLayeredPane().add(overlay, JLayeredPane.PALETTE_LAYER);
            }
        });
        try {
            mustFire("op=click&selector=JFrame&x=" + p.x + "&y=" + p.y);
            fired.set(0);
            deny("danger");
            mustNotFire("op=click&selector=JFrame&x=" + p.x + "&y=" + p.y);
        } finally {
            onEdt(new Runnable() {
                @Override
                public void run() {
                    frame.getLayeredPane().remove(overlay);
                }
            });
        }
    }

    @Test
    public void allowedNeighbourOnTheWindow() throws Exception {
        deny("danger", "deleteCell", "text=Admin", "innerDanger");
        final Component[] fine = new Component[1];
        onEdt(new Runnable() {
            @Override
            public void run() {
                fine[0] = Selectors.find("fine", null, null);
            }
        });
        Point p = center(fine[0], frame);
        mustFire("op=click&selector=JFrame&x=" + p.x + "&y=" + p.y);
    }

    @Test
    public void dragThatEndsOnADeniedComponent() throws Exception {
        deny("danger");
        Point p = center(danger, popupOwner);
        String to = "&x=1&y=1&dx=" + (p.x - 1) + "&dy=" + (p.y - 1);
        assertTrue(exec("op=drag&selector=popupOwner" + to).hasCode("NODE_DENIED"));
        p = center(danger, slider);
        assertEquals("a slider ignores what lies under the mouse", 200,
                exec("op=drag&selector=slider&x=5&y=5&dx=" + (p.x - 5) + "&dy=" + (p.y - 5)).status);
    }

    @Test
    public void wheelWithADeniedScrollBar() throws Exception {
        deny("JScrollBar");
        assertTrue(exec("op=wheel&selector=table&amount=2").hasCode("NODE_DENIED"));
    }

    @Test
    public void arrowKeyInARadioGroup() throws Exception {
        deny("radioB");
        assertTrue(exec("op=pressKey&selector=radioA&key=DOWN").hasCode("NODE_DENIED"));
    }

    @Test
    public void numberPadKeyInAnOpenMenu() throws Exception {
        deny("purge");
        exec("op=contextMenu&selector=popupOwner");
        assertTrue(exec("op=pressKey&selector=plain&key=NUMPAD1").hasCode("NODE_DENIED"));
        assertTrue(exec("op=type&selector=plain&text=1").hasCode("NODE_DENIED"));
    }

    /** Swing runs the action of the text field that had the focus last, not of the one that gets ENTER. */
    @Test
    public void enterWithADeniedFieldFocusedLast() throws Exception {
        final JTextField[] fields = new JTextField[2];
        final Runnable focusPlain = new Runnable() {
            @Override
            public void run() {
                fields[0] = (JTextField) Selectors.find("plain", null, null);
                fields[1] = (JTextField) Selectors.find("second", null, null);
                for (FocusListener l : fields[0].getFocusListeners()) {
                    l.focusGained(new FocusEvent(fields[0], FocusEvent.FOCUS_GAINED));
                }
            }
        };
        deny("plain");
        plainEntered.set(0);
        onEdt(focusPlain);
        mustFire("op=setText&selector=second&text=a&commit=enter");
        assertEquals(0, plainEntered.get());

        // without Swing's own focus listener the key cannot be directed to the right field
        final FocusListener[] saved = fields[1].getFocusListeners();
        onEdt(new Runnable() {
            @Override
            public void run() {
                for (FocusListener l : saved) {
                    fields[1].removeFocusListener(l);
                }
            }
        });
        try {
            fired.set(0);
            onEdt(focusPlain);
            assertTrue(exec("op=setText&selector=second&text=a&commit=enter").hasCode("NODE_DENIED"));
            assertEquals(0, plainEntered.get());
        } finally {
            onEdt(new Runnable() {
                @Override
                public void run() {
                    for (FocusListener l : saved) {
                        fields[1].addFocusListener(l);
                    }
                }
            });
        }
    }

    @Test
    public void enterInAnInternalFrame() throws Exception {
        deny("innerDanger");
        exec("op=focus&selector=innerField");
        mustNotFire("op=pressKey&selector=innerField&key=ENTER");
    }

    @Test
    public void commitInAnInternalFrame() throws Exception {
        deny("innerDanger");
        exec("op=focus&selector=innerField");
        mustNotFire("op=setText&selector=innerField&text=a&commit=enter");
    }

    @Test
    public void typedCharacterBinding() throws Exception {
        deny("bound");
        mustNotFire("op=pressKey&selector=tabs&key=X");
    }

    @Test
    public void releasedKeyBinding() throws Exception {
        deny("bound");
        mustNotFire("op=pressKey&selector=plain&key=F7");
    }

    @Test
    public void scrollToAPositionWithADeniedScrollBar() throws Exception {
        deny("JScrollBar");
        assertTrue(exec("op=scroll&selector=tablePane").hasCode("NODE_DENIED"));
        exec("op=scrollTo&selector=tablePane&vvalue=1");
        assertEquals(0, (int) Edt.query(new Callable<Integer>() {
            @Override
            public Integer call() {
                return tablePane.getVerticalScrollBar().getValue();
            }
        }));
    }

    @Test
    public void copyKeyInAPasswordFieldThatAllowsCopy() throws Exception {
        exec("op=textAction&selector=password&action=selectAll");
        assertTrue(exec("op=textAction&selector=password&action=copy").hasCode("NODE_DENIED"));
        exec("op=hotkey&selector=password&keys=CTRL%2BC");
        assertTrue(exec("op=hotkey&selector=password&keys=CTRL%2BX").hasCode("NODE_DENIED"));
        assertEquals("the key copied the password", 0, exports.get());
    }

    @Test
    public void everyWriteOperationIsRefusedWithGetAndForADeniedTarget() throws Exception {
        deny("danger");
        // these address their target in another way than by selector
        List<String> others = Arrays.asList("menu", "contextMenuItem", "window", "robotClick", "robotDrag");
        for (String op : Operations.names(Operations.Kind.WRITE)) {
            assertTrue(op, RawHttp.get("/exec?op=" + op + "&selector=danger").hasCode("METHOD_NOT_ALLOWED"));
            RawHttp r = exec("op=" + op + "&selector=danger&key=A&keys=A&text=a&value=a&action=close&amount=1&dx=1"
                    + "&row=0&column=0&checked=true&index=0&indices=0&item=x&path=x&x=1&y=1&window=title:nothing");
            assertTrue(op + " -> " + r.status + " " + r.body, others.contains(op) || r.hasCode("NODE_DENIED"));
        }
        assertEquals(0, fired.get());
    }

    @Test
    public void keyIntoAPasswordFieldIsMarked() throws Exception {
        RawHttp r = exec("op=pressKey&selector=password&key=S");
        assertTrue(r.body, r.body.contains("\"redacted\":true"));
        assertFalse(exec("op=pressKey&selector=plain&key=S").body.contains("redacted"));
    }
}
