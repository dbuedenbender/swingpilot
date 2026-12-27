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

import io.github.dbuedenbender.swingpilot.RecorderKeys.Place;
import io.github.dbuedenbender.swingpilot.RecorderLog.Step;
import io.github.dbuedenbender.swingpilot.RecorderSelector.Target;
import org.junit.After;
import org.junit.Test;

import java.awt.Component;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JPopupMenu;
import javax.swing.JScrollBar;
import javax.swing.JSpinner;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.SpinnerDateModel;
import javax.swing.SpinnerListModel;
import javax.swing.SpinnerNumberModel;
import javax.swing.table.DefaultTableModel;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** Decision logic of the user recorder; needs no window. */
public class RecorderPartsTest {

    @After
    public void clearPatterns() {
        Sensitive.setPatterns(null);
    }

    // ---------------------------------------------------------------- origin

    private static KeyEvent key(int id, long when) {
        return new KeyEvent(new JTextField(), id, when, 0, id == KeyEvent.KEY_TYPED ? KeyEvent.VK_UNDEFINED : KeyEvent.VK_A, 'a');
    }

    @Test
    public void ownEventsAreRecognisedAlsoAfterRetargeting() {
        MouseEvent own = new MouseEvent(new JPanel(), MouseEvent.MOUSE_PRESSED, 42, 0, 1, 1, 101, 101, 1, false, 1);
        InputOrigin.mark(own);
        JPanel parent = new JPanel(null);
        JButton child = new JButton();
        parent.add(child);
        child.setLocation(7, 7);
        assertTrue("as a table or window forwards it", InputOrigin.isOwn(javax.swing.SwingUtilities.convertMouseEvent(parent, own, child)));
        final MouseEvent copy = new MouseEvent(new JButton(), MouseEvent.MOUSE_PRESSED, 42, 0, 9, 9, 209, 209, 1, false, 1);
        assertTrue("forwarded by the application", Edt.query(new Callable<Boolean>() {
            @Override
            public Boolean call() {
                return InputOrigin.isOwn(copy);
            }
        }));
        assertFalse("a person's click in the same millisecond", InputOrigin.isOwn(copy));
        assertFalse(InputOrigin.isOwn(new MouseEvent(new JButton(), MouseEvent.MOUSE_RELEASED, 42, 0, 9, 9, 1, false, 1)));
        assertFalse(InputOrigin.isOwn(new MouseEvent(new JButton(), MouseEvent.MOUSE_PRESSED, 43, 0, 9, 9, 1, false, 1)));
    }

    @Test
    public void theRingForgetsOldMarksButNotForRepeatedOnes() {
        InputOrigin.mark(key(KeyEvent.KEY_PRESSED, 1));
        for (int i = 0; i < 5000; i++) {
            InputOrigin.mark(key(KeyEvent.KEY_TYPED, 2));
        }
        assertTrue("equal marks take one place", InputOrigin.isOwn(key(KeyEvent.KEY_PRESSED, 1)));
        for (int i = 0; i < 1024; i++) {
            InputOrigin.mark(key(KeyEvent.KEY_TYPED, 100 + i));
        }
        assertFalse(InputOrigin.isOwn(key(KeyEvent.KEY_PRESSED, 1)));
        assertTrue(InputOrigin.isOwn(key(KeyEvent.KEY_TYPED, 1123)));
    }

    @Test
    public void tasksNestAndAUserEventEndsTheAgentsTurn() {
        assertTrue(Edt.query(new Callable<Boolean>() {
            @Override
            public Boolean call() {
                boolean inner = Edt.query(new Callable<Boolean>() {
                    @Override
                    public Boolean call() {
                        InputOrigin.userEvent();
                        return InputOrigin.isAgentTask();
                    }
                });
                return !inner && InputOrigin.isAgentTask();
            }
        }));
        InputOrigin.robotStarts();
        assertTrue(InputOrigin.isRobotActive());
        InputOrigin.robotEnds();
        assertFalse(InputOrigin.isRobotActive());
    }

    // ---------------------------------------------------------------- secrets

    @Test
    public void namesThatSoundLikeSecrets() {
        for (String s : new String[]{"pinField", "userPin", "PIN", "pin_code", "PINCode", "newPassword", "api-key", "API Key:",
            "Kennwort:", "accessToken", "client_secret", "Passwort"}) {
            assertTrue(s, Sensitive.soundsSecret(s));
        }
        for (String s : new String[]{"spinner", "shippingField", "pinned", "opinion", "name", "", null}) {
            assertFalse(s, Sensitive.soundsSecret(s));
        }
    }

    @Test
    public void sensitiveByTypePropertyListNameAndLabel() {
        assertTrue(Sensitive.isSensitive(new JPasswordField()));
        JPanel panel = new JPanel();
        JTextField field = new JTextField();
        panel.add(field);
        assertFalse(Sensitive.isSensitive(field));
        panel.putClientProperty("swingpilot.sensitive", "true");
        assertTrue("through the ancestor", Sensitive.isSensitive(field));
        panel.putClientProperty("swingpilot.sensitive", Boolean.TRUE);
        assertTrue(Sensitive.isSensitive(field));
        panel.putClientProperty("swingpilot.sensitive", Boolean.FALSE);
        assertFalse(Sensitive.isSensitive(field));
        panel.setName("bank");
        Sensitive.setPatterns(Arrays.asList("bank", "text=Iban"));
        assertTrue(Sensitive.isSensitive(field));
        Sensitive.setPatterns(null);
        new JLabel("PIN:").setLabelFor(field);
        assertTrue(Sensitive.isSensitive(field));
        JButton reset = new JButton("Reset");
        reset.setName("resetPassword");
        assertFalse("a button holds no typed text", Sensitive.isSensitive(reset));
    }

    @Test
    public void anInvalidSensitivePatternIsRejected() {
        for (String bad : new String[]{"#css", "ref=JFrame[0]"}) {
            try {
                Sensitive.setPatterns(Collections.singletonList(bad));
                fail(bad);
            } catch (IllegalArgumentException e) {
                assertTrue(e.getMessage(), e.getMessage().startsWith("sensitive pattern"));
            }
        }
    }

    @Test
    public void variablesPerFieldAndText() {
        RecorderSecrets s = new RecorderSecrets();
        JPasswordField a = new JPasswordField("one");
        JTextField b = new JTextField("two");
        String one = s.digest(a);
        assertFalse(one.contains("one"));
        assertNotEquals("salted per recording", one, new RecorderSecrets().digest(a));
        assertEquals("password", s.variable(a, null, one));
        assertEquals("password", s.variable(a, null, one));
        assertEquals("password2", s.variable(a, "not a name", s.digest(b)));
        assertEquals("pin", s.variable(b, "pin", s.digest(b)));
        assertEquals("pin2", s.variable(b, "pin", one));
        assertEquals(Arrays.asList("password", "password2", "pin", "pin2"), s.names());
        assertEquals("pin2", s.known("one"));
        assertNull(s.known("three"));
        assertNull(s.known(""));
        char[] typed = "abc".toCharArray();
        s.digest(typed);
        assertEquals("the array is wiped", "\0\0\0", new String(typed));
    }

    // ---------------------------------------------------------------- keys

    private static boolean step(int code, int modifiers, char ch, Place place) {
        return RecorderKeys.isStep(new KeyEvent(new JPanel(), KeyEvent.KEY_PRESSED, 1, modifiers, code, ch), place, false);
    }

    @Test
    public void keyNamesResolveToTheSameKey() {
        int[] codes = {KeyEvent.VK_ENTER, KeyEvent.VK_ESCAPE, KeyEvent.VK_F1, KeyEvent.VK_F12, KeyEvent.VK_F24,
            KeyEvent.VK_DELETE, KeyEvent.VK_INSERT, KeyEvent.VK_A, KeyEvent.VK_7, KeyEvent.VK_PAGE_UP, KeyEvent.VK_ADD};
        for (int code : codes) {
            assertEquals(code, InputOps.keyStroke(RecorderKeys.name(code), 0).getKeyCode());
        }
        assertNull(RecorderKeys.name(0x1000123));
        assertEquals("CTRL,SHIFT,ALT,META", RecorderKeys.modifiers(InputEvent.META_DOWN_MASK | InputEvent.ALT_DOWN_MASK
                | InputEvent.SHIFT_DOWN_MASK | InputEvent.CTRL_DOWN_MASK));
        assertNull(RecorderKeys.modifiers(0));
    }

    @Test
    public void typedCharactersNeverBecomeKeySteps() {
        int altGr = InputEvent.CTRL_DOWN_MASK | InputEvent.ALT_DOWN_MASK;
        for (Place place : Place.values()) {
            assertFalse(step(KeyEvent.VK_Q, altGr, '@', place));
            assertFalse(step(KeyEvent.VK_Q, altGr | InputEvent.ALT_GRAPH_DOWN_MASK, '@', place));
            assertFalse(step(KeyEvent.VK_A, 0, 'a', place));
            assertFalse(step(KeyEvent.VK_A, InputEvent.SHIFT_DOWN_MASK, 'A', place));
            assertFalse(step(KeyEvent.VK_TAB, 0, '\t', place));
            assertFalse(step(KeyEvent.VK_CONTROL, InputEvent.CTRL_DOWN_MASK, KeyEvent.CHAR_UNDEFINED, place));
            assertTrue(step(KeyEvent.VK_ENTER, 0, '\n', place));
            assertTrue(step(KeyEvent.VK_ESCAPE, 0, (char) 27, place));
            assertTrue(step(KeyEvent.VK_F5, 0, KeyEvent.CHAR_UNDEFINED, place));
        }
        assertFalse(step(KeyEvent.VK_NUMPAD6, InputEvent.ALT_DOWN_MASK, KeyEvent.CHAR_UNDEFINED, Place.TEXT));
        assertFalse(RecorderKeys.isStep(new KeyEvent(new JPanel(), KeyEvent.KEY_PRESSED, 1, InputEvent.ALT_DOWN_MASK,
                KeyEvent.VK_L, '@'), Place.OTHER, true));
    }

    @Test
    public void shortcutsDependOnThePlace() {
        char none = KeyEvent.CHAR_UNDEFINED;
        int ctrl = InputEvent.CTRL_DOWN_MASK;
        assertTrue(step(KeyEvent.VK_S, ctrl, (char) 19, Place.TEXT));
        assertFalse(step(KeyEvent.VK_S, ctrl, (char) 19, Place.SENSITIVE_TEXT));
        assertFalse(step(KeyEvent.VK_V, ctrl, (char) 22, Place.TEXT));
        assertFalse(step(KeyEvent.VK_A, ctrl, (char) 1, Place.CHOICE));
        assertTrue(step(KeyEvent.VK_C, ctrl, (char) 3, Place.OTHER));
        assertFalse(step(KeyEvent.VK_LEFT, ctrl, none, Place.TEXT));
        assertFalse(step(KeyEvent.VK_DOWN, 0, none, Place.CHOICE));
        assertTrue(step(KeyEvent.VK_DELETE, 0, (char) 127, Place.CHOICE));
        assertFalse(step(KeyEvent.VK_DELETE, 0, (char) 127, Place.TEXT));
        assertFalse(step(KeyEvent.VK_F10, InputEvent.SHIFT_DOWN_MASK, none, Place.OTHER));
        assertFalse(step(KeyEvent.VK_CONTEXT_MENU, 0, none, Place.OTHER));
    }

    // ---------------------------------------------------------------- selectors

    private static Target resolve(final Component c, final Component root) {
        return Edt.query(new Callable<Target>() {
            @Override
            public Target call() {
                return RecorderSelector.resolve(c, Collections.singletonList(root));
            }
        });
    }

    @Test
    public void selectorOrder() throws Exception {
        Fixture f = Fixture.create();
        assertEquals("nameField", resolve(f.nameField, f.root).selector);
        assertEquals("label=Password", resolve(f.password, f.root).selector);
        assertTrue(resolve(f.password, f.root).sensitive);
        assertEquals("text=1 ", resolve(f.functionKey, f.root).selector);
        f.functionKey.setText("");
        assertEquals("tooltip=Show help", resolve(f.functionKey, f.root).selector);
        assertEquals("JMenuBar", resolve(f.menuBar, f.root).selector);
        f.saveButton.setName("OptionPane.button");
        f.saveItem.setText("Store");
        assertEquals("text=Save", resolve(f.saveButton, f.root).selector);
        f.saveButton.setName("Save button");
        assertEquals("name=Save button", resolve(f.saveButton, f.root).selector);
        assertNull("not below the roots", resolve(new JButton("x"), f.root));
    }

    @Test
    public void duplicatesUseWithinThenNth() {
        JPanel root = new JPanel();
        JPanel left = new JPanel();
        left.setName("left");
        JPanel right = new JPanel();
        right.setBorder(BorderFactory.createTitledBorder("Right"));
        JPanel plain = new JPanel();
        JTextField[] fields = new JTextField[4];
        JPanel[] parents = {left, right, plain, plain};
        for (int i = 0; i < 4; i++) {
            fields[i] = new JTextField("typed " + i);
            parents[i].add(fields[i]);
        }
        root.add(left);
        root.add(right);
        root.add(plain);
        Target t = resolve(fields[0], root);
        assertEquals("JTextField in left", t.selector + " in " + t.within);
        t = resolve(fields[1], root);
        assertEquals("JTextField in title=Right", t.selector + " in " + t.within);
        assertNull(t.warning);
        t = resolve(fields[3], root);
        assertEquals("JTextField", t.selector);
        assertEquals("3", t.nth);
        assertTrue(t.warning, t.warning.contains("4 components"));
    }

    @Test
    public void aSelectorNeverContainsFieldContent() {
        JTextField field = new JTextField("hunter2");
        field.setToolTipText("hunter2 (full text)");
        for (String s : RecorderSelector.candidates(field, false)) {
            assertFalse(s, s.contains("hunter2"));
        }
        field.setToolTipText("Search");
        assertTrue(RecorderSelector.candidates(field, false).contains("tooltip=Search"));
        field.getAccessibleContext().setAccessibleName("hunter2");
        assertEquals(Collections.singletonList("JTextField"), RecorderSelector.candidates(field, true));
        JButton b = new JButton("${x}");
        assertEquals(Collections.singletonList("JButton"), RecorderSelector.candidates(b, false));
    }

    // ---------------------------------------------------------------- table rows

    private static Object row(JTable t, int row) {
        return RecorderTables.rowArgument(t, row).value;
    }

    @Test
    public void rowsByRenderedText() throws Exception {
        Fixture f = Fixture.create();
        assertEquals("Order=#1002", row(f.table, 1));
        assertEquals(1, TableOps.row(f.table, "Order=#1002"));
        assertEquals("Order", RecorderTables.columnArgument(f.table, 0));
    }

    @Test
    public void rowsNeedAUniqueUsableCondition() {
        JTable t = new JTable(new DefaultTableModel(new Object[][]{
            {"A", "x", "p1", "a;b"}, {"A", "y", "p2", "c"}, {"B", "x", "p3", "c"}, {"B", "z;", "p4", "${v}"},
            {"C", "", "p5", "c"}, {"C", "", "p5", "c"}}, new Object[]{"Code", "Group", "Password", "a=b"}));
        assertEquals("Code=A;Group=x", row(t, 0));
        assertEquals("Group=y", row(t, 1));
        assertEquals("only Code is usable and B occurs twice", 3, row(t, 3));
        assertEquals("row recorded by index", RecorderTables.rowArgument(t, 4).warning);
        assertEquals("a=b", RecorderTables.columnArgument(t, 3));
        t.getColumnModel().getColumn(1).setHeaderValue("Code");
        assertEquals("1", RecorderTables.columnArgument(t, 1));
    }

    @Test
    public void largeTablesReadVisibleRowsOnly() {
        final AtomicInteger highest = new AtomicInteger();
        JTable t = new JTable(new DefaultTableModel(5000, 2) {
            private static final long serialVersionUID = 1L;

            @Override
            public Object getValueAt(int row, int column) {
                highest.set(Math.max(highest.get(), row));
                return "v" + row;
            }
        });
        t.setSize(200, 5000 * t.getRowHeight());
        JPanel view = new JPanel(null);
        view.setSize(200, 160);
        view.add(t);
        RecorderTables.RowArgument r = RecorderTables.rowArgument(t, 3);
        assertEquals("A=v3;B=v3", r.value);
        assertEquals("row condition checked against visible rows only", r.warning);
        assertTrue("read up to row " + highest, highest.get() < 50);
    }

    // ---------------------------------------------------------------- values

    private static Step choice(Component c) throws Exception {
        return RecorderChoices.step(c, new Target("x", null, null, null, false));
    }

    @Test
    public void choicesByTextOrIndex() throws Exception {
        JComboBox<String> combo = new JComboBox<>(new String[]{"a", "b", "a", " ", "${c}"});
        combo.setSelectedIndex(1);
        assertEquals("b", choice(combo).args.get("value"));
        for (int i = 2; i < 5; i++) {
            Step s = RecorderChoices.selectStep(combo, new Target("x", null, null, null, false), i);
            assertEquals(i, s.args.get("index"));
            assertEquals(1, s.warnings.size());
        }
        combo.setSelectedIndex(-1);
        try {
            choice(combo);
            fail();
        } catch (RecorderChoices.Unsupported e) {
            assertEquals("the selection was cleared", e.getMessage());
        }
        JList<String> list = new JList<>(new String[]{"a", "b", "c"});
        list.setSelectedIndices(new int[]{0, 2});
        assertEquals("{selector=x, action=rows, indices=0,2}", choice(list).args.toString());
        list.clearSelection();
        assertEquals("{selector=x, action=clear}", choice(list).args.toString());
    }

    @Test
    public void spinnerValuesReadBack() throws Exception {
        assertEquals("1.5", RecorderChoices.spinnerText(new JSpinner(new SpinnerNumberModel(1.5, 0, 9, 0.5))));
        assertEquals("7", RecorderChoices.spinnerText(new JSpinner(new SpinnerNumberModel(7, 0, 9, 1))));
        assertEquals("low", RecorderChoices.spinnerText(new JSpinner(new SpinnerListModel(new Object[]{"low", "high"}))));
        assertTrue(RecorderChoices.spinnerText(new JSpinner(new SpinnerDateModel()))
                .matches("\\d{4}-\\d\\d-\\d\\dT\\d\\d:\\d\\d:\\d\\d"));
        try {
            RecorderChoices.spinnerText(new JSpinner(new SpinnerNumberModel(new java.math.BigDecimal("1.10"), null, null, 1)));
            fail();
        } catch (RecorderChoices.Unsupported e) {
            assertEquals("the spinner value has no text form", e.getMessage());
        }
    }

    @Test
    public void treeItemsReadBack() throws Exception {
        final Fixture f = Fixture.create();
        for (int row = 0; row < f.tree.getRowCount(); row++) {
            Object value = RecorderChoices.treeItem(new Step("tree", "", f.tree), f.tree, f.tree.getPathForRow(row)).args.get("value");
            assertEquals(new String[]{"Root", "Root > Child", "Root > Child > Leaf"}[row], value);
            assertEquals(f.tree.getPathForRow(row), Actions.treePath(f.tree, (String) value, null));
        }
        ((javax.swing.tree.DefaultMutableTreeNode) f.tree.getPathForRow(2).getLastPathComponent()).setUserObject("a > b");
        assertEquals("a > b", RecorderChoices.treeItem(new Step("tree", "", f.tree), f.tree, f.tree.getPathForRow(2)).args.get("value"));
    }

    // ---------------------------------------------------------------- semantic target

    @Test
    public void innerPartsBelongToTheirComponent() {
        JSpinner spinner = new JSpinner();
        assertSame(spinner, UserRecorder.semantic(((JSpinner.DefaultEditor) spinner.getEditor()).getTextField()));
        JTable table = new JTable(1, 1);
        assertSame(table, UserRecorder.semantic(table.getTableHeader()));
        JTextField editor = new JTextField();
        table.add(editor);
        assertSame(table, UserRecorder.semantic(editor));
        JScrollBar bar = new JScrollBar();
        assertNull(UserRecorder.semantic(bar.getComponentCount() > 0 ? bar.getComponent(0) : bar));
        assertNull(UserRecorder.semantic(new JPanel()));
        JComboBox<String> combo = new JComboBox<>();
        JPopupMenu popup = new JPopupMenu();
        JList<String> list = new JList<>();
        popup.add(list);
        assertSame(list, UserRecorder.semantic(list));
        assertNull(UserRecorder.comboPopupList(list));
        popup.setInvoker(combo);
        assertSame(combo, UserRecorder.semantic(list));
        assertSame(list, UserRecorder.comboPopupList(list));
        assertFalse(RecorderMenus.isPart(popup));
    }

    @Test
    public void entryPointIsTheCentreOfTheEntry() {
        JList<String> list = new JList<>(new String[]{"a", "b"});
        list.setSize(100, 200);
        Rectangle r = list.getCellBounds(1, 1);
        assertEquals(new Point(r.x + r.width / 2, r.y + r.height / 2), RecorderChoices.entryPoint(list, new Point(3, r.y + 1)));
        assertEquals(new Point(3, 190), RecorderChoices.entryPoint(list, new Point(3, 190)));
    }

    // ---------------------------------------------------------------- limits

    @Test
    public void theLogKeepsTheFirstStepsAndCountsTheRest() {
        RecorderLog log = new RecorderLog();
        for (int i = 0; i < RecorderLog.MAX_STEPS + 5; i++) {
            log.add(new Step("click", "swing_click", null).with("selector", "b" + i).warn("w"));
            log.skip("click", "r" + i, null);
            log.internal(new IllegalStateException("secret text"));
        }
        assertEquals(RecorderLog.MAX_STEPS, log.size());
        assertEquals(5, log.dropped());
        assertNull("nothing may replace a step before a hole", log.last());
        for (List<?> entries : Arrays.<List<?>>asList(log.skipped(), log.warnings())) {
            assertEquals(RecorderLog.MAX_ENTRIES, entries.size());
            assertEquals("{action=internal, reason=more entries omitted}", entries.get(199).toString());
        }
        assertTrue(log.warnings().get(1).toString().endsWith("step=2}"));
        assertFalse(log.skipped().toString().contains("secret text"));
    }

    @Test
    public void theLogLimitsTheTotalText() {
        RecorderLog log = new RecorderLog();
        char[] big = new char[RecorderText.MAX_LENGTH];
        Arrays.fill(big, 'x');
        for (int i = 0; i < 100; i++) {
            log.add(new Step("text", "swing_set_text", null).with("text", new String(big)));
        }
        assertEquals(RecorderLog.MAX_CHARS / RecorderText.MAX_LENGTH, log.size());
        log = new RecorderLog();
        for (int i = 0; i < 100; i++) {
            log.add(new Step("text", "swing_set_text", null).with("text", new String(big)));
            log.removeLast();
        }
        assertEquals("replaced steps free their text", 0, log.dropped());
    }
}
