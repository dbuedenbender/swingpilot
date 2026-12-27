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

import io.github.dbuedenbender.swingpilot.internal.Json;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.junit.rules.TemporaryFolder;

import java.awt.Component;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Toolkit;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.InputEvent;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import javax.swing.AbstractListModel;
import javax.swing.ButtonGroup;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JRadioButton;
import javax.swing.JSpinner;
import javax.swing.JTextArea;
import javax.swing.JTextField;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * Records input on components without a window, so most of it also runs without a display. Lists, tables and trees
 * ask the toolkit for the shortcut key on every mouse press, which a headless JVM refuses; those tests are UiTests.
 */
public class UserRecorderTest {

    private static final int CTRL = InputEvent.CTRL_DOWN_MASK;

    @Rule
    public TemporaryFolder temp = new TemporaryFolder();

    private Fixture f;
    private JPanel more;
    private UserRecorder recorder;

    /** Treats the fixture as if its window were showing. */
    private final class WindowlessRecorder extends UserRecorder {
        WindowlessRecorder(int limitMs) {
            super(true, limitMs);
        }

        @Override
        List<? extends Component> roots() {
            return Collections.singletonList(f.root);
        }

        @Override
        boolean showing(Component c) {
            return true;
        }
    }

    @Before
    public void start() throws Exception {
        f = Fixture.create();
        more = new JPanel();
        f.root.add(more, java.awt.BorderLayout.EAST);
        f.table.setAutoCreateRowSorter(true);
        f.list.setSize(100, 100);
        layout(f.root);
        recorder = new WindowlessRecorder(60000);
        UserInput.call(recorder, "start");
    }

    @After
    public void stop() throws Exception {
        DenyList.setDenyPatterns(null);
        recorder.shutdown();
        SwingPilotServer.stop();
        UserInput.settle();
        assertEquals("no listener stays", 0, count());
    }

    private static void layout(java.awt.Container c) {
        c.doLayout();
        for (Component child : c.getComponents()) {
            if (child instanceof java.awt.Container) {
                layout((java.awt.Container) child);
            }
        }
    }

    private static int count() {
        int n = 0;
        for (java.awt.event.AWTEventListener l : Toolkit.getDefaultToolkit().getAWTEventListeners()) {
            java.awt.event.AWTEventListener real = l instanceof java.awt.event.AWTEventListenerProxy
                    ? ((java.awt.event.AWTEventListenerProxy) l).getListener() : l;
            n += real instanceof UserRecorder ? 1 : 0;
        }
        return n;
    }

    private void assertSteps(String... expected) {
        StringBuilder sb = new StringBuilder();
        for (String s : expected) {
            sb.append(sb.length() == 0 ? "" : "\n").append(s);
        }
        Map<String, Object> result = UserInput.call(recorder, "stop");
        assertEquals(String.valueOf(result.get("skipped")), sb.toString(), UserInput.steps(result));
    }

    private String skipped() {
        return String.valueOf(UserInput.call(recorder, "status").get("skipped"));
    }

    /** The result without its random id and time, which can contain any digits. */
    private static String content(Map<String, Object> result) {
        Map<String, Object> m = new HashMap<>(result);
        m.remove("recordingId");
        m.remove("startedAt");
        return Json.write(m);
    }

    private <T extends Component> T added(T c, String name) {
        c.setName(name);
        c.setSize(80, 40);
        more.add(c);
        return c;
    }

    // ---------------------------------------------------------------- buttons

    @Test
    public void buttons() throws Exception {
        UserInput.click(f.saveButton);
        UserInput.key(f.saveButton, KeyEvent.VK_SPACE, 0, ' ');
        UserInput.click(f.newsletter);
        f.saveButton.setEnabled(false);
        UserInput.click(f.saveButton);
        JButton custom = added(new JButton("c"), "custom");
        custom.addMouseListener(new MouseAdapter() {
        });
        UserInput.click(custom);
        assertSteps("swing_click {selector=saveButton}", "swing_click {selector=saveButton}",
                "swing_set_checked {selector=newsletter, checked=false}", "swing_click {selector=custom, mode=mouse}");
    }

    @Test
    public void releasingOutsideTheButtonIsNoClick() throws Exception {
        UserInput.mouse(f.saveButton, MouseEvent.MOUSE_PRESSED, 2, 2, 1, 1, 0);
        UserInput.mouse(f.saveButton, MouseEvent.MOUSE_EXITED, -5, -5, 0, 0, InputEvent.BUTTON1_DOWN_MASK);
        UserInput.mouse(f.saveButton, MouseEvent.MOUSE_RELEASED, -5, -5, 1, 1, 0);
        UserInput.settle();
        assertSteps();
    }

    @Test
    public void radioGroupAndRevertedToggle() throws Exception {
        JRadioButton a = added(new JRadioButton("a", true), "a");
        JRadioButton b = added(new JRadioButton("b"), "b");
        ButtonGroup group = new ButtonGroup();
        group.add(a);
        group.add(b);
        UserInput.click(a);
        UserInput.click(b);
        final JCheckBox stubborn = added(new JCheckBox("s"), "stubborn");
        stubborn.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                stubborn.setSelected(false);
            }
        });
        UserInput.click(stubborn);
        assertSteps("swing_set_checked {selector=b, checked=true}", "swing_click {selector=stubborn}");
    }

    @Test
    public void componentsWithTheirOwnMouseListener() throws Exception {
        JLabel link = added(new JLabel("More"), "link");
        link.addMouseListener(new MouseAdapter() {
        });
        JPanel canvas = added(new JPanel(), "canvas");
        canvas.addMouseListener(new MouseAdapter() {
        });
        UserInput.click(link);
        UserInput.click(canvas, 10, 12, 2, 0);
        UserInput.mouse(canvas, MouseEvent.MOUSE_PRESSED, 1, 1, 1, 1, 0);
        UserInput.mouse(canvas, MouseEvent.MOUSE_RELEASED, 60, 1, 1, 1, 0);
        UserInput.click(added(new JPanel(), "silent"));
        assertTrue(skipped(), skipped().contains("drag inside the component"));
        assertSteps("swing_click {selector=link, mode=mouse}",
                "swing_click {selector=canvas, mode=mouse, x=10, y=12, clicks=2}");
    }

    // ---------------------------------------------------------------- text

    @Test
    public void oneStepPerEditWithItsCommit() throws Exception {
        f.nameField.addKeyListener(new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent e) {
                if (e.getKeyCode() == KeyEvent.VK_ENTER) {
                    f.nameField.setText("");
                }
            }
        });
        UserInput.type(f.nameField, "x");
        UserInput.enter(f.nameField);
        UserInput.enter(f.nameField);
        UserInput.type(f.nameField, "y");
        UserInput.key(f.nameField, KeyEvent.VK_TAB, 0, '\t');
        UserInput.type(f.nameField, "z");
        UserInput.focusLost(f.nameField, true);
        UserInput.focusLost(f.nameField, false);
        UserInput.type(f.nameField, "!");
        UserInput.click(f.saveButton);
        UserInput.focusLost(f.nameField, false);
        assertSteps("swing_set_text {selector=nameField, text=Adax, commit=enter}",
                "swing_press_key {selector=nameField, key=ENTER}",
                "swing_set_text {selector=nameField, text=y, commit=tab}",
                "swing_set_text {selector=nameField, text=yz, commit=focus}",
                "swing_set_text {selector=nameField, text=yz!, commit=focus}",
                "swing_click {selector=saveButton}");
    }

    @Test
    public void unchangedTextEscapeAndStop() throws Exception {
        UserInput.type(f.nameField, "q");
        UserInput.key(f.nameField, KeyEvent.VK_BACK_SPACE, 0, '\b');
        UserInput.focusLost(f.nameField, false);
        UserInput.type(f.nameField, "1");
        UserInput.key(f.nameField, KeyEvent.VK_ESCAPE, 0, (char) 27);
        UserInput.key(f.nameField, KeyEvent.VK_F5);
        UserInput.key(f.nameField, KeyEvent.VK_S, CTRL, (char) 19);
        UserInput.type(f.nameField, "2");
        assertSteps("swing_press_key {selector=nameField, key=ESCAPE}",
                "swing_set_text {selector=nameField, text=Ada1}", "swing_press_key {selector=nameField, key=F5}",
                "swing_press_key {selector=nameField, key=S, modifiers=CTRL}",
                "swing_set_text {selector=nameField, text=Ada12}");
    }

    @Test
    public void enterInATextAreaIsText() throws Exception {
        JTextArea area = added(new JTextArea(), "area");
        UserInput.type(area, "a");
        UserInput.enter(area);
        UserInput.type(area, "b");
        UserInput.focusLost(area, false);
        assertSteps("swing_set_text {selector=area, text=a\nb, commit=focus}");
    }

    @Test
    public void aLiteralVariableAndAnOversizedTextAreSkipped() throws Exception {
        UserInput.type(f.nameField, "${home}");
        UserInput.focusLost(f.nameField, false);
        char[] big = new char[RecorderText.MAX_LENGTH + 1];
        Arrays.fill(big, 'x');
        JTextField large = added(new JTextField(new String(big)), "large");
        UserInput.type(large, "y");
        UserInput.focusLost(large, false);
        String skipped = skipped();
        assertFalse(skipped, skipped.contains("home"));
        assertTrue(skipped, skipped.contains("a replay would read as a variable") && skipped.contains("longer than"));
        assertSteps();
    }

    @Test
    public void passwordsNeverLeaveTheField() throws Exception {
        UserInput.click(f.password);
        UserInput.type(f.password, "Zq7");
        UserInput.key(f.password, KeyEvent.VK_Q, CTRL | InputEvent.ALT_DOWN_MASK, '@');
        UserInput.key(f.password, KeyEvent.VK_NUMPAD6, InputEvent.ALT_DOWN_MASK, KeyEvent.CHAR_UNDEFINED);
        UserInput.key(f.password, KeyEvent.VK_X, CTRL, (char) 24);
        UserInput.enter(f.password);
        UserInput.type(f.password, "Zq8");
        UserInput.focusLost(f.password, false);
        // "show password": the same text again in an ordinary field
        f.nameField.setText("");
        String typed = new String(f.password.getPassword());
        UserInput.type(f.nameField, typed);
        UserInput.focusLost(f.nameField, false);
        Map<String, Object> result = UserInput.call(recorder, "stop");
        assertFalse(Json.write(result), Json.write(result).contains("Zq"));
        assertEquals("[password, password2]", String.valueOf(result.get("secrets")));
        assertSteps("swing_set_text {selector=label=Password, text=${password}, sensitive=true, commit=enter}",
                "swing_set_text {selector=label=Password, text=${password2}, sensitive=true, commit=focus}",
                "swing_set_text {selector=nameField, text=${password2}, sensitive=true, commit=focus}");
    }

    @Test
    public void aTypedSecretIsReplacedInEarlierAndLaterSteps() throws Exception {
        JButton hello = added(new JButton("Hello Zq7-xy"), null);
        JButton denied = added(new JButton("Drop Zq7-xy"), null);
        DenyList.setDenyPatterns(Collections.singletonList("text*=Drop"));
        UserInput.click(hello);
        UserInput.type(f.nameField, " Zq7-xy");
        UserInput.focusLost(f.nameField, false);
        f.password.setText("");
        UserInput.type(f.password, "Zq7-xy");
        UserInput.focusLost(f.password, false);
        UserInput.click(denied);
        UserInput.click(hello);
        assertFalse("while it runs", skipped().contains("Zq7"));
        Map<String, Object> result = UserInput.call(recorder, "stop");
        assertFalse(content(result), content(result).contains("Zq7"));
        assertTrue(skipped(), skipped().contains("target=text=Drop ***"));
        assertSteps("swing_click {selector=text=Hello ${password}}",
                "swing_set_text {selector=nameField, text=Ada ${password}, commit=focus}",
                "swing_set_text {selector=label=Password, text=${password}, sensitive=true, commit=focus}",
                "swing_click {selector=text=Hello ${password}}");
    }

    @Test
    @Category(UiTest.class)
    public void sensitiveFieldsAndChoices() throws Exception {
        JTextField pin = added(new JTextField(), "pinField");
        UserInput.type(pin, "8361");
        UserInput.focusLost(pin, false);
        pin.setText("");
        UserInput.type(pin, "5");
        UserInput.key(pin, KeyEvent.VK_BACK_SPACE, 0, '\b');
        f.list.putClientProperty(Sensitive.PROPERTY, true);
        UserInput.click(f.list, f.list.getCellBounds(1, 1).getLocation());
        String skipped = skipped();
        assertTrue(skipped, skipped.contains("sensitive component, target=JList"));
        Map<String, Object> result = UserInput.call(recorder, "stop");
        assertFalse(content(result), content(result).contains("8361") || content(result).contains("two"));
        assertSteps("swing_set_text {selector=pinField, text=${pinField}, sensitive=true, commit=focus}");
    }

    @Test
    public void clearingASensitiveField() throws Exception {
        JTextField pin = added(new JTextField("1"), "pinField");
        UserInput.type(pin, "");
        UserInput.key(pin, KeyEvent.VK_BACK_SPACE, 0, '\b');
        UserInput.focusLost(pin, false);
        assertEquals("", pin.getText());
        assertSteps("swing_set_text {selector=pinField, text=, sensitive=true, commit=focus}");
    }

    // ---------------------------------------------------------------- choices

    @Test
    @Category(UiTest.class)
    public void listsTabsCombosSlidersAndSpinners() throws Exception {
        UserInput.click(f.list, f.list.getCellBounds(1, 1).getLocation());
        UserInput.click(f.list, 2, f.list.getCellBounds(2, 2).y + 2, 1, CTRL);
        UserInput.key(f.list, KeyEvent.VK_UP);
        UserInput.key(f.list, KeyEvent.VK_UP);
        UserInput.key(f.country, KeyEvent.VK_C, 0, 'c');
        UserInput.key(f.slider, KeyEvent.VK_RIGHT);
        UserInput.key(f.slider, KeyEvent.VK_RIGHT);
        assertSteps("swing_select {selector=list, value=two}", "swing_selection {selector=list, action=rows, indices=1,2}",
                "swing_select {selector=list, value=one}", "swing_select {selector=country, value=AT}",
                "swing_set_value {selector=slider, value=5}");
    }

    @Test
    @Category(UiTest.class)
    public void aDoubleClickInAListKeepsItsPosition() throws Exception {
        Rectangle r = f.list.getCellBounds(1, 1);
        UserInput.click(f.list, r.x + 1, r.y + 1, 2, 0);
        assertSteps("swing_select {selector=list, value=two}", "swing_click {selector=list, mode=mouse, clicks=2, x="
                + (r.x + r.width / 2) + ", y=" + (r.y + r.height / 2) + "}");
    }

    @Test
    public void spinnerEditorAndArrows() throws Exception {
        final JTextField editor = ((JSpinner.DefaultEditor) f.spinner.getEditor()).getTextField();
        UserInput.onEdt(new Runnable() {
            @Override
            public void run() {
                editor.setText("");
            }
        });
        editor.addKeyListener(new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent e) {
                if (e.getKeyCode() == KeyEvent.VK_ENTER) {
                    // the field's own action needs the keyboard focus
                    try {
                        f.spinner.commitEdit();
                    } catch (java.text.ParseException ex) {
                        throw new IllegalStateException(ex);
                    }
                }
            }
        });
        UserInput.type(editor, "42");
        UserInput.enter(editor);
        assertEquals(42, f.spinner.getValue());
        UserInput.enter(editor);
        assertSteps("swing_set_value {selector=spinner, value=42}", "swing_press_key {selector=spinner, key=ENTER}");
    }

    @Test
    @Category(UiTest.class)
    public void treeSelectAndExpand() throws Exception {
        Rectangle child = f.tree.getRowBounds(1);
        UserInput.click(f.tree, child.x + child.width / 2, child.y + child.height / 2, 1, 0);
        UserInput.key(f.tree, KeyEvent.VK_LEFT);
        UserInput.key(f.tree, KeyEvent.VK_UP);
        UserInput.key(f.tree, KeyEvent.VK_DELETE, 0, (char) 127);
        assertSteps("swing_select {selector=tree, value=Root > Child}",
                "swing_set_expanded {selector=tree, value=Root > Child, expanded=false}",
                "swing_select {selector=tree, value=Root}", "swing_press_key {selector=tree, key=DELETE}");
    }

    // ---------------------------------------------------------------- tables

    private Point cell(int row, int column) {
        Rectangle r = f.table.getCellRect(row, column, false);
        return new Point(r.x + 3, r.y + 3);
    }

    @Test
    @Category(UiTest.class)
    public void tableClicksAndSelection() throws Exception {
        UserInput.click(f.table, cell(0, 0));
        UserInput.click(f.table, cell(1, 0).x, cell(1, 0).y, 1, CTRL);
        UserInput.key(f.table, KeyEvent.VK_UP);
        assertSteps("swing_table {selector=orders, action=click, row=Order=#1001, column=Order}",
                "swing_selection {selector=orders, action=rows, indices=0,1}",
                "swing_table {selector=orders, action=select, row=Order=#1001}");
    }

    @Test
    @Category(UiTest.class)
    public void cellEditReplacesItsClicks() throws Exception {
        UserInput.click(f.table, cell(0, 1).x, cell(0, 1).y, 2, 0);
        final Component editor = f.table.getEditorComponent();
        UserInput.onEdt(new Runnable() {
            @Override
            public void run() {
                ((JTextField) editor).setText("");
            }
        });
        UserInput.type(editor, "99");
        UserInput.enter(editor);
        assertEquals("99", String.valueOf(f.table.getValueAt(0, 1)));
        UserInput.click(f.table, cell(1, 1).x, cell(1, 1).y, 2, 0);
        UserInput.type(f.table.getEditorComponent(), "5");
        UserInput.onEdt(new Runnable() {
            @Override
            public void run() {
                KeyEvent esc = new KeyEvent(f.table, KeyEvent.KEY_PRESSED, 1, 0, KeyEvent.VK_ESCAPE, (char) 27);
                java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().redispatchEvent(f.table, esc);
            }
        });
        UserInput.settle();
        assertFalse(f.table.isEditing());
        assertSteps("swing_table {selector=orders, action=edit, row=Order=#1001, column=Qty, value=99}",
                "swing_table {selector=orders, action=select, row=Order=#1002}",
                "swing_table {selector=orders, action=click, row=Order=#1002, column=Qty}");
    }

    @Test
    @Category(UiTest.class)
    public void checkBoxCellsAndSensitiveColumns() throws Exception {
        UserInput.click(f.table, cell(1, 2));
        assertEquals(true, f.table.getValueAt(1, 2));
        f.table.getColumnModel().getColumn(1).setHeaderValue("PIN");
        UserInput.click(f.table, cell(0, 1).x, cell(0, 1).y, 2, 0);
        UserInput.type(f.table.getEditorComponent(), "77");
        UserInput.enter(f.table.getEditorComponent());
        Map<String, Object> result = UserInput.call(recorder, "stop");
        assertFalse(content(result), content(result).contains("77"));
        assertSteps("swing_table {selector=orders, action=edit, row=Order=#1002, column=Paid, value=true}",
                "swing_table {selector=orders, action=edit, row=Order=#1001, column=PIN, value=${PIN}, sensitive=true}",
                "swing_table {selector=orders, action=select, row=Order=#1002}");
    }

    @Test
    @Category(UiTest.class)
    public void aPasswordCellWithAPlainEditorIsRecordedAsVariable() throws Exception {
        f.table.getColumnModel().getColumn(1).setCellRenderer(new RecorderSecretsTest.Dots(null));
        UserInput.click(f.table, cell(0, 1).x, cell(0, 1).y, 2, 0);
        Component editor = f.table.getEditorComponent();
        assertFalse(editor instanceof JPasswordField);
        UserInput.type(editor, "Zq7");
        UserInput.enter(editor);
        assertEquals("2Zq7", String.valueOf(f.table.getValueAt(0, 1)));
        Map<String, Object> result = UserInput.call(recorder, "stop");
        assertFalse(content(result), content(result).contains("Zq"));
        assertTrue(UserInput.steps(result), UserInput.steps(result).startsWith(
                "swing_table {selector=orders, action=edit, row=Order=#1001, column=Qty, value=${Qty}, sensitive=true}"));
    }

    /** Such an editor is no DefaultCellEditor, so it shows only when it opens that the cell holds a password. */
    private static final class PasswordEditor extends javax.swing.AbstractCellEditor implements javax.swing.table.TableCellEditor {
        private static final long serialVersionUID = 1L;
        private final JPasswordField field = new JPasswordField();

        @Override
        public Component getTableCellEditorComponent(javax.swing.JTable t, Object value, boolean selected, int row, int column) {
            field.setText(String.valueOf(value));
            return field;
        }

        @Override
        public Object getCellEditorValue() {
            return new String(field.getPassword());
        }
    }

    @Test
    @Category(UiTest.class)
    public void aClickThatOpensAPasswordEditorForgetsTheCellText() throws Exception {
        f.table.setValueAt("Zq71", 0, 0);
        f.table.getColumnModel().getColumn(0).setCellRenderer(null);
        f.table.getColumnModel().getColumn(0).setCellEditor(new PasswordEditor());
        UserInput.click(f.table, cell(0, 0));
        assertTrue(f.table.getEditorComponent() instanceof JPasswordField);
        UserInput.onEdt(new Runnable() {
            @Override
            public void run() {
                f.table.getCellEditor().cancelCellEditing();
            }
        });
        Map<String, Object> result = UserInput.call(recorder, "stop");
        assertFalse(content(result), content(result).contains("Zq"));
        assertSteps("swing_table {selector=orders, action=select, row=Qty=2}");
    }

    @Test
    @Category(UiTest.class)
    public void passwordEntriesOfListsAndTreesStayOut() throws Exception {
        RecorderSecretsTest.Dots dots = new RecorderSecretsTest.Dots(null);
        f.list.setCellRenderer(dots);
        f.tree.setCellRenderer(dots);
        UserInput.click(f.list, f.list.getCellBounds(1, 1).getLocation());
        Rectangle child = f.tree.getRowBounds(1);
        UserInput.click(f.tree, child.x + child.width / 2, child.y + child.height / 2, 1, 0);
        Map<String, Object> result = UserInput.call(recorder, "stop");
        assertFalse(content(result), content(result).contains("two") || content(result).contains("Child")
                || content(result).contains("***"));
        assertSteps("swing_select {selector=list, index=1}", "swing_select {selector=tree, index=1}");
    }

    @Test
    public void sortByHeader() throws Exception {
        f.table.getTableHeader().setSize(300, 20);
        UserInput.click(f.table.getTableHeader(), 5, 5, 1, 0);
        UserInput.click(f.table.getTableHeader(), 5, 5, 1, 0);
        assertSteps("swing_table {selector=orders, action=sort, column=Order, order=ASCENDING}",
                "swing_table {selector=orders, action=sort, column=Order, order=DESCENDING}");
    }

    // ---------------------------------------------------------------- what must not be recorded

    @Test
    public void swingPilotsOwnInputIsIgnored() throws Exception {
        Edt.query(new Callable<Object>() {
            @Override
            public Object call() {
                InputOps.mouseClick(f.saveButton, MouseEvent.BUTTON1, 1, 0, 2, 2);
                Actions.type(f.nameField, "agent");
                Actions.setText(f.nameField, "agent", Actions.Commit.ENTER, false);
                Actions.setChecked(f.newsletter, false);
                f.saveItem.doClick(0);
                return null;
            }
        });
        UserInput.settle();
        assertSteps();
    }

    @Test
    public void changesByTheApplicationAreNotAttributed() throws Exception {
        f.saveButton.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                f.list.setSelectedIndex(1);
                f.tabs.setSelectedIndex(2);
            }
        });
        UserInput.click(f.saveButton);
        assertSteps("swing_click {selector=saveButton}");
    }

    @Test
    @Category(UiTest.class)
    public void deniedStepsAreSkipped() throws Exception {
        DenyList.setDenyPatterns(Arrays.asList("saveButton", "nameField", "list", "orders", "text=Table"));
        UserInput.click(f.saveButton);
        UserInput.type(f.nameField, "x");
        UserInput.focusLost(f.nameField, false);
        UserInput.key(f.nameField, KeyEvent.VK_F5);
        UserInput.click(f.list, f.list.getCellBounds(1, 1).getLocation());
        UserInput.click(f.table, cell(0, 0));
        UserInput.key(f.tabs, KeyEvent.VK_RIGHT);
        List<?> skipped = (List<?>) UserInput.call(recorder, "status").get("skipped");
        for (Object entry : skipped) {
            assertTrue(entry.toString(), entry.toString().contains("NODE_DENIED"));
        }
        assertEquals(skipped.toString(), f.tabs.getSelectedIndex() == 1 ? 6 : 5, skipped.size());
        assertSteps();
    }

    @Test
    @Category(UiTest.class)
    public void anExceptionReachesNeitherTheApplicationNorTheMessage() throws Exception {
        // CellText catches exceptions of renderers, but not those of the application's model
        f.list.setModel(new AbstractListModel<String>() {
            private static final long serialVersionUID = 1L;

            @Override
            public int getSize() {
                return 3;
            }

            @Override
            public String getElementAt(int i) {
                if (fromRecorder()) {
                    throw new IllegalStateException("private data");
                }
                return "item " + i;
            }

            private boolean fromRecorder() {
                for (StackTraceElement e : new Throwable().getStackTrace()) {
                    if (e.getClassName().endsWith("RecorderChoices")) {
                        return true;
                    }
                }
                return false;
            }
        });
        Rectangle r = f.list.getCellBounds(1, 1);
        UserInput.click(f.list, r.x + 1, r.y + 1, 1, 0);
        assertEquals(1, f.list.getSelectedIndex());
        assertEquals("[{action=internal, reason=java.lang.IllegalStateException}]", skipped());
        UserInput.click(f.saveButton);
        assertSteps("swing_click {selector=saveButton}");
    }

    // ---------------------------------------------------------------- states and endpoint

    /** SwingPilot's own events are told apart by their time, too. */
    @Test
    public void aClickInTheSameMillisecondAsAnAgentsClickIsRecorded() throws Exception {
        UserInput.onEdt(new Runnable() {
            @Override
            public void run() {
                for (int i = 1; i <= 3; i++) {
                    for (int id : new int[]{MouseEvent.MOUSE_PRESSED, MouseEvent.MOUSE_RELEASED, MouseEvent.MOUSE_CLICKED}) {
                        InputOrigin.mark(new MouseEvent(f.saveButton, id, UserInput.when() + i, 0, 1, 1, 101, 101, 1, false, 1));
                    }
                }
            }
        });
        UserInput.click(f.saveButton);
        assertSteps("swing_click {selector=saveButton}");
    }

    @Test
    public void valuesOfAPauseAreFoundAlsoAfterRowsMoved() {
        Edt.query(new java.util.concurrent.Callable<Void>() {
            @Override
            public Void call() {
                javax.swing.table.DefaultTableModel model = new javax.swing.table.DefaultTableModel(
                        new Object[][]{{"a", "1"}, {"b", null}}, new Object[]{"Code", "Qty"});
                javax.swing.JTable t = new javax.swing.JTable(model);
                java.util.List<Component> all = java.util.Collections.<Component>singletonList(t);
                RecorderPausedCells cells = new RecorderPausedCells(recorder);
                assertFalse(cells.contains(t, 0, 0));
                cells.paused(all);
                model.setValueAt("private", 1, 1);
                cells.resumed(all);
                model.insertRow(0, new Object[]{"c", "3"});
                assertTrue(cells.contains(t, 2, 1));
                assertFalse("typed after the pause", cells.contains(t, 0, 1));
                assertFalse("as before the pause", cells.contains(t, 1, 1));
                cells.add(t, 1, "privatex");
                cells.paused(all);
                cells.resumed(all);
                model.setValueAt("privatex", 0, 1);
                assertTrue("a second pause keeps the first", cells.contains(t, 2, 1) && cells.contains(t, 0, 1));
                cells.paused(all);
                model.setRowCount(501);
                cells.resumed(all);
                assertTrue("too many rows to compare", cells.contains(t, 0, 0));
                assertFalse("an empty cell holds nothing", cells.contains(t, 400, 0));
                cells.forget();
                assertFalse(cells.contains(t, 0, 0));
                javax.swing.JTable shownInPause = new javax.swing.JTable(new Object[][]{{"x"}}, new Object[]{"Code"});
                cells.paused(all);
                cells.resumed(java.util.Collections.<Component>singletonList(shownInPause));
                assertTrue(cells.contains(shownInPause, 0, 0));
                return null;
            }
        });
    }

    @Test
    public void pauseIgnoresInputAndResumeStartsAfresh() throws Exception {
        UserInput.type(f.nameField, "1");
        assertEquals("paused", UserInput.call(recorder, "pause").get("status"));
        assertEquals(0, count());
        UserInput.type(f.nameField, "2");
        UserInput.click(f.saveButton);
        assertEquals("recording", UserInput.call(recorder, "resume").get("status"));
        UserInput.type(f.nameField, "3");
        Map<String, Object> result = UserInput.call(recorder, "stop");
        assertTrue(String.valueOf(result.get("skipped")), String.valueOf(result.get("skipped")).contains(
                "entered while the recording was paused, target=nameField"));
        assertSteps("swing_set_text {selector=nameField, text=Ada1}");
    }

    @Test
    public void wrongTransitionsAreConflicts() {
        for (String action : new String[]{"start", "resume"}) {
            assertConflict(action, "recording");
        }
        UserInput.call(recorder, "pause");
        assertConflict("pause", "paused");
        UserInput.call(recorder, "stop");
        for (String action : new String[]{"start", "pause", "resume"}) {
            assertConflict(action, "stopped");
        }
        assertEquals("stop can be repeated", UserInput.call(recorder, "stop"), UserInput.call(recorder, "stop"));
        assertEquals("discarded", UserInput.call(recorder, "discard").get("status"));
        for (String action : new String[]{"pause", "resume", "stop", "discard"}) {
            assertConflict(action, "idle");
        }
        assertEquals("{status=idle}", UserInput.call(recorder, "status").toString());
    }

    private void assertConflict(String action, String state) {
        try {
            UserInput.call(recorder, action);
            fail(action + " in " + state);
        } catch (SwingPilotException e) {
            assertEquals(Codes.CONFLICT, e.code);
            assertEquals(409, e.status);
            assertEquals(state, e.details.get("status"));
            assertFalse(e.details.containsKey("recordingId"));
        }
    }

    @Test
    public void theTimeLimitEndsTheRecordingAndKeepsTheSteps() throws Exception {
        UserInput.call(recorder, "discard");
        recorder = new WindowlessRecorder(300);
        UserInput.call(recorder, "start");
        UserInput.click(f.saveButton);
        for (int i = 0; i < 100 && !"stopped".equals(recorder.state()); i++) {
            Thread.sleep(50);
        }
        assertEquals("stopped", recorder.state());
        assertEquals(0, count());
        assertTrue(skipped(), skipped().contains("recording stopped by the time limit"));
        assertSteps("swing_click {selector=saveButton}");
    }

    @Test
    public void recordingIsOffForAnythingButTrue() {
        assertTrue(UserRecorder.isEnabled(null) && UserRecorder.isEnabled(" ") && UserRecorder.isEnabled("TRUE"));
        assertFalse(UserRecorder.isEnabled("false") || UserRecorder.isEnabled("flase"));
        UserRecorder off = new UserRecorder(false, 1000);
        Map<String, String> none = new HashMap<>();
        assertEquals("{status=idle}", off.route("/record/status", false, none).toString());
        try {
            off.route("/record/start", true, none);
            fail();
        } catch (SwingPilotException e) {
            assertEquals(Codes.FORBIDDEN, e.code);
        }
    }

    private static RawHttp post(String path, String body) throws Exception {
        return RawHttp.post(path, body, "X-SwingPilot-Client: test");
    }

    @Test
    public void routesAnswerAsDocumented() throws Exception {
        File audit = new File(temp.getRoot(), "audit.jsonl");
        System.setProperty("swingpilot.auditFile", audit.getPath());
        try {
            SwingPilotServer.start(0, "none");
        } finally {
            System.clearProperty("swingpilot.auditFile");
        }
        assertEquals("{\"status\":\"idle\"}", RawHttp.get("/record/status").body);
        assertEquals(405, RawHttp.get("/record/start").status);
        assertTrue(post("/record/nope", "").hasCode("UNKNOWN_ENDPOINT"));
        assertTrue(post("/record/stop", "").hasCode("BAD_REQUEST"));
        RawHttp started = post("/record/start", "name=my+secret+plan");
        assertEquals(started.toString(), 200, started.status);
        Map<?, ?> status = (Map<?, ?>) Json.parse(started.body);
        assertEquals("my secret plan", status.get("name"));
        String id = String.valueOf(status.get("recordingId"));
        assertTrue(id, id.matches("[0-9a-f]{16}"));
        assertTrue(String.valueOf(status.get("startedAt")).matches("\\d{4}-\\d\\d-\\d\\dT\\d\\d:\\d\\d:\\d\\d\\.\\d{3}Z"));
        assertTrue(RawHttp.get("/health").body.contains("\"recording\":\"recording\""));
        RawHttp wrong = post("/record/stop", "recordingId=0000000000000000");
        assertEquals(409, wrong.status);
        assertFalse(wrong.body, wrong.body.contains(id));
        assertEquals(200, post("/record/stop", "recordingId=" + id).status);
        assertEquals("{\"status\":\"discarded\",\"recordingId\":\"" + id + "\",\"discardedSteps\":0}",
                post("/record/discard", "recordingId=" + id).body);
        assertFalse(new String(Files.readAllBytes(audit.toPath()), StandardCharsets.UTF_8).contains("secret"));
    }

    @Test
    public void readOnlyModeRejectsRecordingAndServerStopEndsIt() throws Exception {
        System.setProperty("swingpilot.readonly", "true");
        try {
            SwingPilotServer.start(0, "none");
            assertTrue(post("/record/start", "").hasCode("READ_ONLY"));
            assertEquals(200, RawHttp.get("/record/status").status);
        } finally {
            System.clearProperty("swingpilot.readonly");
            SwingPilotServer.stop();
        }
        recorder.shutdown();
        SwingPilotServer.start(0, "none");
        assertEquals(200, post("/record/start", "").status);
        assertEquals(1, count());
        SwingPilotServer.stop();
        UserInput.settle();
        assertEquals(0, count());
    }

    // ---------------------------------------------------------------- wire format

    private static Map<?, ?> shared(String file) throws Exception {
        File f = new File("src/test/resources/record/" + file);
        return (Map<?, ?>) Json.parse(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
    }

    private static String type(Object value) {
        return value instanceof List ? "list" : value instanceof Map ? "map" : value.getClass().getSimpleName();
    }

    private static void assertSameShape(Map<?, ?> expected, Map<?, ?> actual) {
        assertEquals(expected.keySet(), actual.keySet());
        for (Map.Entry<?, ?> e : expected.entrySet()) {
            assertEquals(String.valueOf(e.getKey()), type(e.getValue()), type(actual.get(e.getKey())));
        }
    }

    /** Argument names and types per tool and action, e.g. "swing_table click row:Long". */
    private static Set<String> arguments(Map<?, ?> result) {
        Set<String> out = new HashSet<>();
        for (Object o : (List<?>) result.get("steps")) {
            Map<?, ?> step = (Map<?, ?>) o;
            assertEquals(new HashSet<Object>(Arrays.asList("tool", "args")), step.keySet());
            Map<?, ?> args = (Map<?, ?>) step.get("args");
            for (Map.Entry<?, ?> a : args.entrySet()) {
                out.add(step.get("tool") + " " + (args.get("action") == null ? "" : args.get("action")) + " " + a.getKey()
                        + ":" + type(a.getValue()));
            }
        }
        return out;
    }

    @Test
    @Category(UiTest.class)
    public void outputHasTheShapeOfTheSharedFixtures() throws Exception {
        DenyList.setDenyPatterns(Collections.singletonList("custom"));
        UserInput.click(added(new JButton("c"), "custom"));
        f.table.setValueAt("1001", 1, 0);
        f.table.setValueAt(2, 1, 1);
        f.table.setValueAt(true, 1, 2);
        UserInput.type(f.password, "x");
        UserInput.enter(f.password);
        UserInput.click(f.table, cell(1, 0).x, cell(1, 0).y, 2, 0);
        UserInput.click(f.saveButton);
        UserInput.click(f.newsletter);
        UserInput.click(f.list, f.list.getCellBounds(1, 1).getLocation());
        UserInput.key(f.nameField, KeyEvent.VK_S, CTRL, (char) 19);
        Rectangle child = f.tree.getRowBounds(1);
        UserInput.click(f.tree, child.x + child.width / 2, child.y + child.height / 2, 1, 0);
        UserInput.key(f.tree, KeyEvent.VK_LEFT);
        Map<?, ?> status = (Map<?, ?>) Json.parse(Json.write(UserInput.call(recorder, "status")));
        Map<?, ?> result = (Map<?, ?>) Json.parse(Json.write(UserInput.call(recorder, "stop")));
        Map<?, ?> wanted = shared("record-result.json");
        assertSameShape(shared("record-status.json"), status);
        assertSameShape(wanted, result);
        for (String list : new String[]{"skipped", "warnings"}) {
            assertSameShape((Map<?, ?>) ((List<?>) wanted.get(list)).get(0), (Map<?, ?>) ((List<?>) result.get(list)).get(0));
        }
        Set<String> unknown = arguments(result);
        assertTrue(unknown.toString(), unknown.size() > 15);
        unknown.removeAll(arguments(wanted));
        assertEquals(Collections.emptySet(), unknown);
    }
}
