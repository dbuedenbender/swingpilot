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

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Toolkit;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import javax.swing.DefaultCellEditor;
import javax.swing.DefaultComboBoxModel;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JList;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.plaf.basic.ComboPopup;
import javax.swing.table.DefaultTableModel;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeFalse;

/** The user recorder with real windows: menus, popups, dialogs, cell editors, focus and a replayed recording. */
@Category(UiTest.class)
public class UserRecorderUiTest {

    private final List<App> open = new ArrayList<>();
    private App app;
    private UserRecorder recorder;

    /** A small application that logs what its listeners see. */
    private static final class App {
        final StringBuffer log = new StringBuffer();
        final JFrame frame = new JFrame("Recorder UI Test");
        final JMenuItem save = item("Save");
        final JMenuItem detail = item("Detail");
        final JMenuItem remove = item("Remove");
        final JMenuItem paste = item("Copy all");
        final JTextField name = named(new JTextField(8), "nameField");
        final JPasswordField password = named(new JPasswordField(8), "loginField");
        final JButton ok = named(new JButton("OK"), "okButton");
        final JButton drop = named(new JButton("More"), "dropButton");
        final JCheckBox active = named(new JCheckBox("Active"), "activeBox");
        final JComboBox<String> country = named(new JComboBox<>(new String[]{"Germany", "Austria", "France"}), "country");
        final JComboBox<String> city = named(new JComboBox<>(new String[]{"Ulm", "Bonn"}), "city");
        final JList<String> notes = named(new JList<>(new String[60]), "notes");
        final JSpinner amount = named(new JSpinner(), "amount");
        final JTable table;

        private static <T extends Component> T named(T c, String name) {
            c.setName(name);
            return c;
        }

        private JMenuItem item(final String text) {
            JMenuItem i = new JMenuItem(text);
            i.addActionListener(logs(text));
            return i;
        }

        private ActionListener logs(final String text) {
            return new ActionListener() {
                @Override
                public void actionPerformed(ActionEvent e) {
                    log.append(text).append(';');
                }
            };
        }

        App() {
            JMenu file = new JMenu("File");
            save.setAccelerator(KeyStroke.getKeyStroke("control S"));
            file.add(save);
            JMenu more = new JMenu("More");
            more.add(detail);
            file.add(more);
            JMenuBar bar = new JMenuBar();
            bar.add(file);
            frame.setJMenuBar(bar);

            table = named(new JTable(new DefaultTableModel(new Object[][]{{"A", "one", ""}, {"B", "two", ""}, {"C", "one", ""}},
                    new Object[]{"Code", "Kind", "Lookup"})), "table");
            table.getColumnModel().getColumn(1).setCellEditor(new DefaultCellEditor(new JComboBox<>(new String[]{"one", "two", "three"})));
            table.getColumnModel().getColumn(2).setCellEditor(new TableAndCommitUiTest.LookupEditor());
            final JPopupMenu rowMenu = new JPopupMenu();
            rowMenu.add(remove);
            table.addMouseListener(new MouseAdapter() {
                @Override
                public void mousePressed(MouseEvent e) {
                    if (e.getButton() == MouseEvent.BUTTON3) {
                        int row = table.rowAtPoint(e.getPoint());
                        table.setRowSelectionInterval(row, row);
                        rowMenu.show(table, e.getX(), e.getY());
                    }
                }
            });
            JPopupMenu nameMenu = new JPopupMenu();
            nameMenu.add(paste);
            name.setComponentPopupMenu(nameMenu);
            name.addActionListener(logs("name"));
            ok.addActionListener(logs("ok"));
            final JPopupMenu dropMenu = new JPopupMenu();
            dropMenu.add(item("First"));
            drop.addActionListener(new ActionListener() {
                @Override
                public void actionPerformed(ActionEvent e) {
                    dropMenu.show(drop, 0, drop.getHeight());
                }
            });
            city.setEditable(true);

            JPanel form = new JPanel(new FlowLayout());
            for (Component c : new Component[]{name, password, ok, drop, active, country, city}) {
                form.add(c);
            }
            frame.getContentPane().add(form, BorderLayout.NORTH);
            frame.getContentPane().add(new JScrollPane(table));
            notes.setFixedCellHeight(20);
            frame.getContentPane().add(new JScrollPane(notes), BorderLayout.EAST);
            frame.getContentPane().add(amount, BorderLayout.SOUTH);
            frame.setSize(800, 400);
            frame.setVisible(true);
        }
    }

    @Before
    public void start() throws Exception {
        assumeFalse("needs a display; run with -Dtest.headless=false", GraphicsEnvironment.isHeadless());
        app = show();
        recorder = new UserRecorder(true, 60000);
        UserInput.call(recorder, "start");
    }

    private App show() throws Exception {
        final App[] shown = new App[1];
        UserInput.onEdt(new Runnable() {
            @Override
            public void run() {
                shown[0] = new App();
            }
        });
        open.add(shown[0]);
        UserInput.settle();
        return shown[0];
    }

    @After
    public void close() throws Exception {
        if (recorder != null) {
            recorder.shutdown();
            DenyList.setDenyPatterns(null);
            UserInput.onEdt(new Runnable() {
                @Override
                public void run() {
                    for (java.awt.Window w : java.awt.Window.getWindows()) {
                        w.dispose();
                    }
                }
            });
        }
    }

    private String skipped() {
        return String.valueOf(UserInput.call(recorder, "status").get("skipped"));
    }

    private void assertSteps(String... expected) {
        StringBuilder sb = new StringBuilder();
        for (String s : expected) {
            sb.append(sb.length() == 0 ? "" : "\n").append(s);
        }
        Map<String, Object> result = UserInput.call(recorder, "stop");
        assertEquals(String.valueOf(result.get("skipped")), sb.toString(), UserInput.steps(result));
    }

    private static Point centre(JTable t, int row, int column) {
        Rectangle r = t.getCellRect(row, column, false);
        return new Point(r.x + r.width / 2, r.y + r.height / 2);
    }

    /** Posts without waiting, because a listener may open a modal dialog. */
    private static void postClick(final Component c) throws Exception {
        long now = System.currentTimeMillis();
        for (int id : new int[]{MouseEvent.MOUSE_PRESSED, MouseEvent.MOUSE_RELEASED, MouseEvent.MOUSE_CLICKED}) {
            Toolkit.getDefaultToolkit().getSystemEventQueue().postEvent(new MouseEvent(c, id, now,
                    id == MouseEvent.MOUSE_PRESSED ? InputEvent.BUTTON1_DOWN_MASK : 0, 2, 2, 1, false, 1));
        }
        Thread.sleep(300);
    }

    private static <T extends Component> T showing(final Class<T> type) {
        return Edt.query(new Callable<T>() {
            @Override
            public T call() {
                for (java.awt.Window w : WindowInfo.showingWindows()) {
                    if (w instanceof JDialog) {
                        for (Component c : Selectors.findAll(type.getSimpleName(), java.util.Collections.singletonList(w))) {
                            return type.cast(c);
                        }
                    }
                }
                return null;
            }
        });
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
        assertTrue("no focus for " + c.getName(), c.isFocusOwner());
    }

    // ---------------------------------------------------------------- menus

    private void openMenu(JMenu menu) throws Exception {
        UserInput.click(menu);
        assertTrue(menu.isPopupMenuVisible());
    }

    @Test
    public void menuEntriesByMouse() throws Exception {
        int listeners = app.save.getActionListeners().length;
        openMenu(app.frame.getJMenuBar().getMenu(0));
        UserInput.click(app.save);
        openMenu(app.frame.getJMenuBar().getMenu(0));
        final JMenu more = (JMenu) app.frame.getJMenuBar().getMenu(0).getMenuComponent(1);
        UserInput.onEdt(new Runnable() {
            @Override
            public void run() {
                more.doClick(0);
            }
        });
        UserInput.settle();
        UserInput.click(app.detail);
        assertEquals("Save;Detail;", app.log.toString());
        assertSteps("swing_click_menu {selector=JMenuBar, path=File > Save}",
                "swing_click_menu {selector=JMenuBar, path=File > More > Detail}");
        assertEquals("the items' listeners are as before", listeners, app.save.getActionListeners().length);
    }

    @Test
    public void anAcceleratorIsAMenuStepAndKeepsTheTypedText() throws Exception {
        focus(app.name);
        UserInput.type(app.name, "x");
        UserInput.postKey(app.name, KeyEvent.VK_S, InputEvent.CTRL_DOWN_MASK, (char) 19);
        assertEquals("Save;", app.log.toString());
        app.save.setAccelerator(KeyStroke.getKeyStroke("control A"));
        UserInput.postKey(app.name, KeyEvent.VK_A, InputEvent.CTRL_DOWN_MASK, (char) 1);
        assertEquals("the field consumed it", "Save;", app.log.toString());
        assertSteps("swing_set_text {selector=nameField, text=x}", "swing_click_menu {selector=JMenuBar, path=File > Save}");
    }

    @Test
    public void contextMenusOfARowAFieldAndAButton() throws Exception {
        Point p = centre(app.table, 1, 0);
        UserInput.mouse(app.table, MouseEvent.MOUSE_PRESSED, p.x, p.y, 3, 1, 0);
        UserInput.settle();
        UserInput.click(app.remove);
        UserInput.onEdt(new Runnable() {
            @Override
            public void run() {
                app.name.dispatchEvent(new MouseEvent(app.name, MouseEvent.MOUSE_PRESSED, 77, InputEvent.BUTTON3_DOWN_MASK, 3, 3,
                        1, true, 3));
            }
        });
        UserInput.settle();
        UserInput.click(app.paste);
        UserInput.click(app.drop);
        JMenuItem first = Edt.query(new Callable<JMenuItem>() {
            @Override
            public JMenuItem call() {
                return MenuOps.find(MenuOps.openPopup(), "First");
            }
        });
        UserInput.click(first);
        assertEquals("Remove;Copy all;First;", app.log.toString());
        assertSteps("swing_table {selector=table, action=click, row=Code=B, column=Code, button=SECONDARY}",
                "swing_context_menu {item=Remove}", "swing_context_menu {selector=nameField, item=Copy all}",
                "swing_click {selector=dropButton}", "swing_context_menu {item=First}");
    }

    @Test
    public void itemsFiredByCodeOrDeniedAreNoSteps() throws Exception {
        DenyList.setDenyPatterns(java.util.Collections.singletonList("text=Save"));
        openMenu(app.frame.getJMenuBar().getMenu(0));
        UserInput.click(app.save);
        assertTrue(skipped(), skipped().contains("NODE_DENIED"));
        openMenu(app.frame.getJMenuBar().getMenu(0));
        final Timer timer = new Timer(10, new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                app.detail.doClick(0);
                app.active.doClick(0);
            }
        });
        timer.setRepeats(false);
        timer.start();
        Thread.sleep(200);
        UserInput.settle();
        assertTrue(app.active.isSelected());
        assertSteps();
    }

    // ---------------------------------------------------------------- combo boxes

    private static JList<?> popupOf(final JComboBox<?> combo) {
        return Edt.query(new Callable<JList<?>>() {
            @Override
            public JList<?> call() {
                combo.setPopupVisible(true);
                return ((ComboPopup) combo.getUI().getAccessibleChild(combo, 0)).getList();
            }
        });
    }

    private static void pick(JComboBox<?> combo, final int index) throws Exception {
        final JList<?> list = popupOf(combo);
        UserInput.onEdt(new Runnable() {
            @Override
            public void run() {
                list.setSelectedIndex(index);
            }
        });
        Rectangle r = list.getCellBounds(index, index);
        UserInput.click(list, r.x + 2, r.y + 2, 1, 0);
    }

    @Test
    public void comboEntriesAreReadBeforeTheApplicationReplacesThem() throws Exception {
        app.country.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                app.country.setModel(new DefaultComboBoxModel<>(new String[]{"other"}));
            }
        });
        pick(app.country, 1);
        assertEquals("other", app.country.getSelectedItem());
        pick(app.city, 1);
        Component editor = app.city.getEditor().getEditorComponent();
        focus(editor);
        UserInput.type(editor, "!");
        UserInput.click(app.ok);
        assertSteps("swing_select {selector=country, value=Austria}", "swing_select {selector=city, value=Bonn}",
                "swing_set_text {selector=city, text=Bonn!}", "swing_click {selector=okButton}");
    }

    // ---------------------------------------------------------------- cell editors

    @Test
    public void comboCellAndLookupCell() throws Exception {
        UserInput.click(app.table, centre(app.table, 0, 1));
        assertTrue(app.table.isEditing());
        pick((JComboBox<?>) app.table.getEditorComponent(), 2);
        assertEquals("three", app.table.getValueAt(0, 1));

        Point p = centre(app.table, 1, 2);
        UserInput.click(app.table, p);
        AbstractButtonHolder button = new AbstractButtonHolder(app.table);
        postClick(button.get());
        JButton take = showing(JButton.class);
        assertNotNull("the lookup dialog is open", take);
        UserInput.click(take);
        UserInput.settle();
        assertSteps("swing_table {selector=table, action=edit, row=Code=A, column=Kind, value=three}",
                "swing_table {selector=table, action=lookup, row=Code=B, column=Lookup, buttonIndex=0}",
                "swing_wait_for {selector=text=Take, visible=true, timeoutMs=10000}", "swing_click {selector=text=Take}");
    }

    @Test
    public void aPasswordEntryInAComboCellIsSkipped() throws Exception {
        JComboBox<String> entries = new JComboBox<>(new String[]{"one", "hidden"});
        entries.setRenderer(new RecorderSecretsTest.Dots(null));
        app.table.getColumnModel().getColumn(1).setCellEditor(new DefaultCellEditor(entries));
        UserInput.click(app.table, centre(app.table, 0, 1));
        pick(entries, 1);
        assertEquals("hidden", app.table.getValueAt(0, 1));
        String skipped = skipped();
        assertTrue(skipped, skipped.contains("has no text of its own"));
        String result = String.valueOf(UserInput.call(recorder, "stop"));
        assertFalse(result, result.contains("hidden") || result.contains("***"));
    }

    private static final class AbstractButtonHolder {
        private final JTable table;

        AbstractButtonHolder(JTable table) {
            this.table = table;
        }

        Component get() {
            return Edt.query(new Callable<Component>() {
                @Override
                public Component call() {
                    return TableOps.lookupButtons(table.getEditorComponent()).get(0);
                }
            });
        }
    }

    @Test
    public void aRejectedCellValueKeepsTheEditOpen() throws Exception {
        final boolean[] accept = new boolean[1];
        app.table.getColumnModel().getColumn(0).setCellEditor(new DefaultCellEditor(new JTextField()) {
            private static final long serialVersionUID = 1L;

            @Override
            public boolean stopCellEditing() {
                return accept[0] && super.stopCellEditing();
            }
        });
        Point p = centre(app.table, 0, 0);
        UserInput.click(app.table, p.x, p.y, 2, 0);
        Component editor = app.table.getEditorComponent();
        focus(editor);
        UserInput.type(editor, "1");
        UserInput.enter(editor);
        assertTrue(app.table.isEditing());
        accept[0] = true;
        UserInput.type(editor, "2");
        UserInput.enter(editor);
        assertEquals("A12", app.table.getValueAt(0, 0));
        String steps = UserInput.steps(UserInput.call(recorder, "stop"));
        assertTrue(steps, steps.startsWith("swing_table {selector=table, action=edit, row=Code=A, column=Code, value=A12}"));
    }

    // ---------------------------------------------------------------- focus and dialogs

    @Test
    public void realFocusChangesCommitTheText() throws Exception {
        focus(app.name);
        UserInput.type(app.name, "Ada");
        UserInput.enter(app.name);
        assertEquals("name;", app.log.toString());
        UserInput.type(app.name, "!");
        UserInput.click(app.ok);
        for (int i = 0; i < 20 && app.name.isFocusOwner(); i++) {
            Thread.sleep(50);
        }
        UserInput.settle();
        assertSteps("swing_set_text {selector=nameField, text=Ada, commit=enter}",
                "swing_set_text {selector=nameField, text=Ada!, commit=focus}", "swing_click {selector=okButton}");
    }

    private void opensDialog(JButton b) {
        b.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                final JDialog d = new JDialog(app.frame, "Question", true);
                JButton yes = new JButton("Yes");
                yes.addActionListener(new ActionListener() {
                    @Override
                    public void actionPerformed(ActionEvent e) {
                        d.dispose();
                    }
                });
                d.getContentPane().add(yes);
                d.pack();
                d.setLocationRelativeTo(app.frame);
                d.setVisible(true);
            }
        });
    }

    @Test
    public void theUserAnswersADialogThatAnAgentClickOpened() throws Exception {
        opensDialog(app.ok);
        Map<String, String> p = new HashMap<>();
        p.put("selector", "okButton");
        assertEquals("pending", InputOps.click(p).get("status"));
        UserInput.click(showing(JButton.class));
        UserInput.settle();
        assertSteps("swing_wait_for {selector=text=Yes, visible=true, timeoutMs=10000}", "swing_click {selector=text=Yes}");
    }

    @Test
    public void agentActionsOfEveryKindGiveNoStep() throws Exception {
        String[][] calls = {{"setText", "nameField", "text=a", "commit=enter"}, {"type", "nameField", "text=b"},
            {"pressKey", "nameField", "key=F5"}, {"check", "activeBox", "checked=true"}, {"select", "country", "value=Austria"},
            {"tableClick", "table", "row=0", "column=0"}, {"tableEdit", "table", "row=1", "column=Code", "value=Z"},
            {"tableEdit", "table", "row=1", "column=Kind", "value=three"}, {"menu", "JMenuBar", "path=File > Save"},
            {"contextMenu", "nameField"}, {"contextMenuItem", "nameField", "item=Copy all"}, {"click", "okButton", "mode=mouse"},
            {"focus", "nameField"}, {"tableSelect", "table", "row=2"}, {"hover", "okButton"},
            {"drag", "table", "x=5", "y=5", "dx=3", "dy=20"}, {"drag", "nameField", "target=notes"},
            {"wheel", "notes", "amount=2"}, {"scroll", "notes", "amount=2"}, {"scrollTo", "notes", "index=50"},
            {"popup", "country", "action=open"}, {"popup", "country", "action=close"}, {"step", "amount", "amount=2"},
            {"value", "amount", "value=7"}, {"textAction", "nameField", "action=append", "value=c"},
            {"textAction", "nameField", "action=selectAll"}, {"selectAll", "table"}, {"clearSelection", "table"},
            {"setText", "city", "text=Bonn", "commit=enter"}, {"setText", "city", "text=Ulm", "typed=true"},
            {"setText", "city", "text=Kiel", "commit=focus"}};
        for (String[] call : calls) {
            run(call[0], call[1], call);
        }
        UserInput.settle();
        assertEquals("Save;Copy all;ok;", app.log.toString().replace("name;", ""));
        assertEquals(7, app.amount.getValue());
        assertTrue(app.notes.getFirstVisibleIndex() > 30);
        assertEquals("Kiel", String.valueOf(app.city.getSelectedItem()));
        assertSteps();
    }

    private static void run(String op, String selector, String[] call) throws Exception {
        Map<String, String> p = new HashMap<>();
        p.put("selector", selector);
        for (int i = 2; i < call.length; i++) {
            int eq = call[i].indexOf('=');
            p.put(call[i].substring(0, eq), call[i].substring(eq + 1));
        }
        assertEquals(op, "done", Operations.get(op).handler.apply(p).get("status"));
    }

    @Test
    public void robotClicksGiveNoStep() throws Exception {
        focus(app.name);
        final Point at = Edt.query(new Callable<Point>() {
            @Override
            public Point call() {
                return SwingUtilities.convertPoint(app.active, 5, 8, app.frame.getRootPane());
            }
        });
        Map<String, String> p = new HashMap<>();
        p.put("x", String.valueOf(at.x));
        p.put("y", String.valueOf(at.y));
        InputOps.robotClick(p);
        assertFalse(InputOrigin.isRobotActive());
        assertSteps();
    }

    // ---------------------------------------------------------------- round trip

    private static final Map<String, String> OPERATIONS = new HashMap<>();

    static {
        String[] names = {"swing_click", "click", "swing_set_text", "setText", "swing_set_checked", "check", "swing_select", "select",
            "swing_table click", "tableClick", "swing_table edit", "tableEdit", "swing_table select", "tableSelect",
            "swing_click_menu", "menu", "swing_press_key", "pressKey"};
        for (int i = 0; i < names.length; i += 2) {
            OPERATIONS.put(names[i], names[i + 1]);
        }
    }

    private static String state(final App a) {
        return Edt.query(new Callable<String>() {
            @Override
            public String call() {
                StringBuilder sb = new StringBuilder(a.log).append(a.name.getText()).append('|')
                        .append(new String(a.password.getPassword())).append('|').append(a.active.isSelected()).append('|')
                        .append(a.country.getSelectedItem()).append('|').append(a.table.getSelectedRow());
                for (int r = 0; r < 3; r++) {
                    sb.append('|').append(CellText.rowText(a.table, r));
                }
                return sb.toString();
            }
        });
    }

    @Test
    public void aReplayLeadsToTheSameState() throws Exception {
        focus(app.name);
        UserInput.type(app.name, "Ada");
        UserInput.enter(app.name);
        focus(app.password);
        UserInput.type(app.password, "Tr0ub4dor");
        UserInput.click(app.active);
        pick(app.country, 2);
        Point p = centre(app.table, 1, 0);
        UserInput.click(app.table, p.x, p.y, 2, 0);
        UserInput.type(app.table.getEditorComponent(), "9");
        UserInput.click(app.table, centre(app.table, 0, 1));
        pick((JComboBox<?>) app.table.getEditorComponent(), 1);
        UserInput.click(app.table, centre(app.table, 2, 0));
        openMenu(app.frame.getJMenuBar().getMenu(0));
        UserInput.click(app.save);
        UserInput.click(app.ok);

        Map<String, Object> result = UserInput.call(recorder, "stop");
        String steps = UserInput.steps(result);
        assertFalse(steps, steps.contains("Tr0ub4dor"));
        assertEquals("[]", String.valueOf(result.get("skipped")));
        String expected = state(app);
        UserInput.onEdt(new Runnable() {
            @Override
            public void run() {
                app.frame.dispose();
            }
        });
        App fresh = show();
        focus(fresh.ok);
        for (Object o : (List<?>) result.get("steps")) {
            Map<?, ?> step = (Map<?, ?>) o;
            Map<String, String> args = new HashMap<>();
            for (Map.Entry<?, ?> a : ((Map<?, ?>) step.get("args")).entrySet()) {
                args.put(String.valueOf(a.getKey()), String.valueOf(a.getValue()).replace("${loginField}", "Tr0ub4dor"));
            }
            String tool = step.get("tool") + ("swing_table".equals(step.get("tool")) ? " " + args.get("action") : "");
            assertTrue(tool, OPERATIONS.containsKey(tool));
            assertEquals(step.toString(), "done", Operations.get(OPERATIONS.get(tool)).handler.apply(args).get("status"));
            Edt.idle();
        }
        assertEquals(steps, expected, state(fresh));
    }
}
