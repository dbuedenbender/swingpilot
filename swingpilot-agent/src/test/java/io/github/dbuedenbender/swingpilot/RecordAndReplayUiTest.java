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

import java.awt.*;
import java.awt.event.*;
import java.util.*;
import java.util.List;
import java.util.concurrent.Callable;
import javax.swing.*;
import javax.swing.event.*;
import javax.swing.table.*;
import org.junit.After;
import org.junit.Test;
import org.junit.experimental.categories.Category;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** Records a sequence, replays the plan in a fresh form and compares both end states. */
@SuppressWarnings({"serial", "unchecked"})
@Category(UiTest.class)
public class RecordAndReplayUiTest {

    static final class Form {
        final StringBuffer log = new StringBuffer();
        JFrame frame;
        JTable table;
        DefaultTableModel model;
        JTextField field;
        JTextField field2;
        JTextArea area;
        JComboBox<String> city;
        JComboBox<String> kind;
        JCheckBox check;
        JCheckBox inTab;
        JTextField tabField;
        JTabbedPane tabs;
        JList<String> list;
        JSpinner spinner;
        JTree tree;
        JSlider slider;
        JButton save;
        JButton other;
        JMenu file;
        JMenuItem book;
        JMenuItem del;
        JPopupMenu cellMenu;
        JMenuItem paste;

        Form() {
            frame = new JFrame("Record and Replay Test");
            JPanel p = new JPanel(new FlowLayout());
            frame.setContentPane(p);
            model = new DefaultTableModel(new Object[][]{{"A", "1", false}, {"B", "2", false}, {"C", "3", false}, {"D", "4", false}},
                    new Object[]{"Code", "Qty", "Ok"}) {
                @Override
                public Class<?> getColumnClass(int c) {
                    return c == 2 ? Boolean.class : Object.class;
                }
            };
            table = name(new JTable(model), "table");
            table.setAutoCreateRowSorter(true);
            JScrollPane sp = new JScrollPane(table);
            sp.setPreferredSize(new Dimension(300, 120));
            p.add(sp);
            field = name(new JTextField(8), "field");
            field2 = name(new JTextField(8), "field2");
            area = name(new JTextArea(2, 8), "area");
            city = name(new JComboBox<>(new String[]{"Ulm", "Bonn", "Kiel"}), "city");
            city.setEditable(true);
            kind = name(new JComboBox<>(new String[]{"x", "y", "z"}), "kind");
            check = name(new JCheckBox("check"), "check");
            inTab = name(new JCheckBox("inTab"), "inTab");
            tabField = name(new JTextField(5), "tabField");
            tabs = name(new JTabbedPane(), "tabs");
            JPanel one = new JPanel();
            one.add(inTab);
            one.add(tabField);
            tabs.addTab("One", one);
            tabs.addTab("Two", new JCheckBox("two"));
            tabs.addTab("Three", new JCheckBox("three"));
            tabs.addTab("Four", new JCheckBox("four"));
            list = name(new JList<>(new String[]{"l1", "l2", "l3"}), "list");
            spinner = name(new JSpinner(), "spinner");
            tree = name(new JTree(new String[]{"t1", "t2", "t3"}), "tree");
            tree.setEditable(true);
            slider = name(new JSlider(0, 100, 50), "slider");
            for (Component c : new Component[]{field, field2, area, city, kind, check, tabs, list, spinner, tree, slider}) {
                p.add(c);
            }
            save = button("save", new Runnable() {
                @Override
                public void run() {
                    if (table.isEditing()) {
                        table.getCellEditor().stopCellEditing();
                    }
                    log.append("saved ").append(values()).append(';');
                }
            });
            other = button("other", new Runnable() {
                @Override
                public void run() {
                    log.append(table.isEditing() ? "refused;" : "other;");
                }
            });
            p.add(save);
            p.add(other);
            file = new JMenu("File");
            file.setMnemonic('F');
            book = item("Book", new Runnable() {
                @Override
                public void run() {
                    if (table.isEditing()) {
                        table.getCellEditor().stopCellEditing();
                    }
                    log.append("booked ").append(values()).append(';');
                }
            });
            book.setMnemonic('B');
            book.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_S, InputEvent.CTRL_DOWN_MASK));
            del = item("Delete", new Runnable() {
                @Override
                public void run() {
                    log.append("delete ").append(table.getSelectedRow()).append(';');
                }
            });
            del.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_DELETE, 0));
            file.add(book);
            file.add(del);
            JMenuBar bar = new JMenuBar();
            bar.add(file);
            frame.setJMenuBar(bar);
            frame.getRootPane().setDefaultButton(save);
            for (KeyStroke key : new KeyStroke[]{KeyStroke.getKeyStroke(KeyEvent.VK_F5, 0),
                KeyStroke.getKeyStroke(KeyEvent.VK_D, InputEvent.CTRL_DOWN_MASK)}) {
                final String text = key.toString();
                frame.getRootPane().registerKeyboardAction(new ActionListener() {
                    @Override
                    public void actionPerformed(ActionEvent e) {
                        log.append(text).append(';');
                    }
                }, key, JComponent.WHEN_IN_FOCUSED_WINDOW);
            }
            frame.setSize(900, 700);
            frame.setVisible(true);
        }

        JButton button(String n, final Runnable r) {
            JButton b = name(new JButton(n), n);
            b.addActionListener(new ActionListener() {
                @Override
                public void actionPerformed(ActionEvent e) {
                    r.run();
                }
            });
            return b;
        }

        JMenuItem item(String n, final Runnable r) {
            JMenuItem b = new JMenuItem(n);
            b.addActionListener(new ActionListener() {
                @Override
                public void actionPerformed(ActionEvent e) {
                    r.run();
                }
            });
            return b;
        }

        String values() {
            return model.getDataVector() + "|" + field.getText() + "|" + field2.getText() + "|" + area.getText() + "|" + city.getSelectedItem()
                    + "|" + kind.getSelectedItem() + "|" + check.isSelected() + "|" + inTab.isSelected() + "|" + tabField.getText() + "|" + spinner.getValue();
        }

        String state() {
            return values() + "\n rows=" + Arrays.toString(table.getSelectedRows()) + " editing=" + table.isEditing() + " tab="
                    + tabs.getSelectedIndex() + " list=" + list.getSelectedValuesList() + " menu="
                    + RecorderMenus.isOpen() + " popup=" + kind.isPopupVisible() + city.isPopupVisible()
                    + " tree=" + Arrays.toString(tree.getSelectionRows()) + tree.getRowCount() + tree.isEditing() + " slider=" + slider.getValue() + "\n log=" + log;
        }
    }

    static <T extends Component> T name(T c, String n) {
        c.setName(n);
        return c;
    }

    abstract static class Person {
        void prepare(Form f) {
        }

        abstract void act(Form f) throws Exception;
    }

    private static Form open(final Person p) throws Exception {
        final Form[] f = new Form[1];
        UserInput.onEdt(new Runnable() {
            @Override
            public void run() {
                f[0] = new Form();
                p.prepare(f[0]);
                f[0].frame.validate();
            }
        });
        UserInput.settle();
        focus(f[0].other);
        return f[0];
    }

    static void focus(final Component c) throws Exception {
        for (int i = 0; i < 60 && !c.isFocusOwner(); i++) {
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

    static Component owner() throws Exception {
        UserInput.settle();
        Thread.sleep(30);
        final Component[] c = new Component[1];
        UserInput.onEdt(new Runnable() {
            @Override
            public void run() {
                c[0] = KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
            }
        });
        return c[0];
    }

    /** A key as from the keyboard: to the focus owner, through the queue. */
    static void press(int code, int mod) throws Exception {
        Component c = owner();
        EventQueue q = Toolkit.getDefaultToolkit().getSystemEventQueue();
        char ch = InputOps.typedChar(KeyStroke.getKeyStroke(code, mod));
        long w = System.currentTimeMillis();
        q.postEvent(new KeyEvent(c, KeyEvent.KEY_PRESSED, w, mod, code, ch));
        if (ch != KeyEvent.CHAR_UNDEFINED) {
            q.postEvent(new KeyEvent(c, KeyEvent.KEY_TYPED, w, mod, KeyEvent.VK_UNDEFINED, ch));
        }
        q.postEvent(new KeyEvent(c, KeyEvent.KEY_RELEASED, w, mod, code, ch));
        UserInput.settle();
    }

    static void type(String s) throws Exception {
        for (char ch : s.toCharArray()) {
            press(KeyEvent.getExtendedKeyCodeForChar(ch), 0);
        }
    }

    static void cell(JTable t, int row, int col, int clicks) throws Exception {
        Rectangle r = t.getCellRect(row, col, false);
        UserInput.click(t, r.x + r.width / 2, r.y + r.height / 2, clicks, 0);
        focusClicked(t);
    }

    /** The real mouse moves the focus; synthetic clicks do so by themselves only through the UI. */
    static void focusClicked(JTable t) throws Exception {
        owner();
    }

    private String run(Person person) throws Exception {
        String[] r = recordAndReplay(person);
        assertEquals(r[0], r[1], r[2]);
        return r[0];
    }

    /** The plan with its messages, the end state of the recorded form and the one of the replayed form. */
    private String[] recordAndReplay(Person person) throws Exception {
        Form f = open(person);
        UserRecorder rec = new UserRecorder(true, 600000);
        Map<String, Object> plan;
        String recorded;
        try {
            UserInput.call(rec, "start");
            person.act(f);
            owner();
            recorded = state(f);
            plan = UserInput.call(rec, "stop");
        } finally {
            rec.shutdown();
        }
        dispose();
        Form g = open(person);
        StringBuilder trouble = new StringBuilder();
        for (Object o : (List<?>) plan.get("steps")) {
            Map<?, ?> step = (Map<?, ?>) o;
            try {
                Map<String, Object> a = replay(String.valueOf(step.get("tool")), (Map<?, ?>) step.get("args"));
                if (a != null && !"pending".equals(a.get("status")) && !"done".equals(a.get("status"))) {
                    trouble.append(step).append(" -> ").append(a).append('\n');
                }
            } catch (SwingPilotException e) {
                trouble.append(step).append(" -> ").append(e.code).append(' ').append(e.getMessage()).append('\n');
            }
        }
        owner();
        String replayed = state(g);
        dispose();
        String text = "\n--- plan\n" + UserInput.steps(plan) + "\nskipped=" + plan.get("skipped") + "\nwarnings=" + plan.get("warnings")
                + "\nerrors=" + trouble + "\n";
        return new String[]{text, recorded, replayed + (trouble.length() > 0 ? "\n" + trouble : "")};
    }

    static String state(final Form f) {
        return Edt.query(new Callable<String>() {
            @Override
            public String call() {
                return f.state();
            }
        });
    }

    static Map<String, Object> replay(String tool, Map<?, ?> args) {
        Map<String, String> p = new HashMap<>();
        for (Map.Entry<?, ?> e : args.entrySet()) {
            p.put(String.valueOf(e.getKey()), String.valueOf(e.getValue()));
        }
        String action = p.get("action");
        String op;
        switch (tool) {
            case "swing_wait_for": return null;
            case "swing_click": op = "click"; break;
            case "swing_set_text": op = "setText"; break;
            case "swing_press_key": op = "pressKey"; break;
            case "swing_select": op = "select"; break;
            case "swing_set_checked": op = "check"; break;
            case "swing_set_value": op = "value"; break;
            case "swing_set_expanded": op = "expand"; break;
            case "swing_tab": op = "tab"; break;
            case "swing_click_menu": op = "menu"; break;
            case "swing_context_menu": op = p.containsKey("selector") ? "contextMenu" : "contextMenuItem"; break;
            case "swing_selection": op = "clear".equals(action) ? "clearSelection" : "selectRows"; break;
            case "swing_table": op = "table" + Character.toUpperCase(action.charAt(0)) + action.substring(1); break;
            default: throw new IllegalStateException(tool);
        }
        Map<String, Object> a = Operations.get(op).handler.apply(p);
        if ("contextMenu".equals(op) && p.containsKey("item")) {
            a = Operations.get("contextMenuItem").handler.apply(p);
        }
        Edt.idle();
        return a;
    }

    @After
    public void dispose() throws Exception {
        UserInput.onEdt(new Runnable() {
            @Override
            public void run() {
                MenuSelectionManager.defaultManager().clearSelectedPath();
                for (Window w : Window.getWindows()) {
                    w.dispose();
                }
            }
        });
    }

    // ------------------------------------------------------------ tables

    @Test
    public void f2EditEnter() throws Exception {
        run(new Person() {
            @Override
            void act(Form f) throws Exception {
                cell(f.table, 0, 1, 1);
                focus(f.table);
                press(KeyEvent.VK_F2, 0);
                type("5");
                press(KeyEvent.VK_ENTER, 0);
            }
        });
    }

    @Test
    public void f2EditThenSaveButton() throws Exception {
        run(new Person() {
            @Override
            void act(Form f) throws Exception {
                cell(f.table, 0, 1, 1);
                focus(f.table);
                press(KeyEvent.VK_F2, 0);
                type("5");
                UserInput.click(f.save);
            }
        });
    }

    @Test
    public void typedIntoSelectedCells() throws Exception {
        run(new Person() {
            @Override
            void act(Form f) throws Exception {
                cell(f.table, 0, 1, 1);
                focus(f.table);
                type("7");
                press(KeyEvent.VK_ENTER, 0);
                type("8");
                press(KeyEvent.VK_ENTER, 0);
                press(KeyEvent.VK_DOWN, 0);
                UserInput.click(f.save);
            }
        });
    }

    @Test
    public void doubleClickEditsWithTab() throws Exception {
        run(new Person() {
            @Override
            void act(Form f) throws Exception {
                cell(f.table, 1, 0, 2);
                type("x");
                press(KeyEvent.VK_TAB, 0);
                type("9");
                press(KeyEvent.VK_TAB, 0);
                press(KeyEvent.VK_SPACE, 0);
                UserInput.click(f.other);
            }
        });
    }

    @Test
    public void checkBoxCellsAndMultiSelection() throws Exception {
        run(new Person() {
            @Override
            void act(Form f) throws Exception {
                cell(f.table, 1, 2, 1);
                cell(f.table, 3, 2, 1);
                cell(f.table, 0, 0, 1);
                Rectangle r = f.table.getCellRect(2, 0, false);
                UserInput.click(f.table, r.x + 5, r.y + 5, 1, InputEvent.CTRL_DOWN_MASK);
                focus(f.table);
                press(KeyEvent.VK_DELETE, 0);
            }
        });
    }

    @Test
    public void editThenAccelerator() throws Exception {
        run(new Person() {
            @Override
            void act(Form f) throws Exception {
                cell(f.table, 0, 1, 2);
                type("5");
                press(KeyEvent.VK_S, InputEvent.CTRL_DOWN_MASK);
            }
        });
    }

    @Test
    public void editTwiceThenEscape() throws Exception {
        run(new Person() {
            @Override
            void act(Form f) throws Exception {
                cell(f.table, 0, 1, 2);
                type("5");
                cell(f.table, 1, 1, 2);
                type("6");
                press(KeyEvent.VK_ESCAPE, 0);
                UserInput.click(f.save);
            }
        });
    }

    @Test
    public void sortDescendingThenEditInTheSortedColumn() throws Exception {
        run(new Person() {
            @Override
            void prepare(Form f) {
                ((DefaultRowSorter<?, ?>) f.table.getRowSorter()).setSortsOnUpdates(true);
            }

            @Override
            void act(Form f) throws Exception {
                JTableHeader h = f.table.getTableHeader();
                Rectangle r = h.getHeaderRect(0);
                UserInput.click(h, r.x + 20, r.y + 5, 1, 0);
                cell(f.table, 0, 0, 2);
                type("z");
                press(KeyEvent.VK_ENTER, 0);
                cell(f.table, 0, 1, 2);
                type("1");
                UserInput.click(f.save);
            }
        });
    }

    @Test
    public void pasteIntoACellEditorFromItsMenu() throws Exception {
        run(new Person() {
            @Override
            void prepare(final Form f) {
                final JTextField ed = new JTextField();
                f.paste = f.item("Paste", new Runnable() {
                    @Override
                    public void run() {
                        ed.replaceSelection("P");
                    }
                });
                JPopupMenu m = new JPopupMenu();
                m.add(f.paste);
                ed.setComponentPopupMenu(m);
                f.table.getColumnModel().getColumn(1).setCellEditor(new DefaultCellEditor(ed));
            }

            @Override
            void act(final Form f) throws Exception {
                cell(f.table, 0, 1, 2);
                rightClick(f.table.getEditorComponent());
                UserInput.click(f.paste);
                UserInput.click(f.file);
                UserInput.click(f.book);
            }
        });
    }

    static void rightClick(Component c) throws Exception {
        UserInput.mouse(c, MouseEvent.MOUSE_PRESSED, 3, 3, 3, 1, 0);
        final Component x = c;
        UserInput.onEdt(new Runnable() {
            @Override
            public void run() {
                x.dispatchEvent(new MouseEvent(x, MouseEvent.MOUSE_RELEASED, System.currentTimeMillis() + 100000, 0, 3, 3, 1, true, 3));
            }
        });
        UserInput.settle();
    }

    // ------------------------------------------------------------ forms

    @Test
    public void tabsWithCtrlPageDownFromACheckBox() throws Exception {
        run(new Person() {
            @Override
            void act(Form f) throws Exception {
                focus(f.inTab);
                press(KeyEvent.VK_PAGE_DOWN, InputEvent.CTRL_DOWN_MASK);
            }
        });
    }

    @Test
    public void tabsWithCtrlPageDownFromATextField() throws Exception {
        run(new Person() {
            @Override
            void act(Form f) throws Exception {
                focus(f.tabField);
                type("ab");
                press(KeyEvent.VK_PAGE_DOWN, InputEvent.CTRL_DOWN_MASK);
                UserInput.click(f.save);
            }
        });
    }

    @Test
    public void textFieldsAndMenuKeys() throws Exception {
        run(new Person() {
            @Override
            void act(Form f) throws Exception {
                focus(f.field);
                type("ab");
                press(KeyEvent.VK_TAB, 0);
                type("cd");
                press(KeyEvent.VK_F, InputEvent.ALT_DOWN_MASK);
                press(KeyEvent.VK_B, 0);
                focus(f.area);
                type("a");
                press(KeyEvent.VK_ENTER, 0);
                type("b");
                focus(f.field);
                type("x");
                press(KeyEvent.VK_ENTER, 0);
            }
        });
    }

    @Test
    public void comboBoxes() throws Exception {
        run(new Person() {
            @Override
            void act(Form f) throws Exception {
                focus(f.city.getEditor().getEditorComponent());
                type("m");
                press(KeyEvent.VK_ENTER, 0);
                focus(f.kind);
                press(KeyEvent.VK_DOWN, 0);
                press(KeyEvent.VK_ENTER, 0);
                focus(f.city.getEditor().getEditorComponent());
                press(KeyEvent.VK_DOWN, 0);
                press(KeyEvent.VK_DOWN, 0);
                press(KeyEvent.VK_ENTER, 0);
                press(KeyEvent.VK_ENTER, 0);
            }
        });
    }

    @Test
    public void comboTypedThenClickedElsewhere() throws Exception {
        run(new Person() {
            @Override
            void act(Form f) throws Exception {
                focus(f.city.getEditor().getEditorComponent());
                type("m");
                focus(f.field);
                UserInput.click(f.save);
            }
        });
    }

    @Test
    public void listCheckSpinner() throws Exception {
        run(new Person() {
            @Override
            void act(Form f) throws Exception {
                UserInput.click(f.check);
                Rectangle r = f.list.getCellBounds(1, 1);
                UserInput.click(f.list, r.x + 2, r.y + 2, 1, 0);
                focus(f.list);
                press(KeyEvent.VK_DOWN, 0);
                JTextField ed = ((JSpinner.DefaultEditor) f.spinner.getEditor()).getTextField();
                focus(ed);
                type("4");
                press(KeyEvent.VK_ENTER, 0);
                press(KeyEvent.VK_UP, 0);
                UserInput.click(f.save);
            }
        });
    }

    @Test
    public void deleteAcceleratorAfterTheMenuWasUsed() throws Exception {
        run(new Person() {
            @Override
            void act(Form f) throws Exception {
                cell(f.table, 2, 0, 1);
                UserInput.click(f.file);
                UserInput.click(f.del);
                focus(f.table);
                press(KeyEvent.VK_DELETE, 0);
                press(KeyEvent.VK_UP, 0);
                press(KeyEvent.VK_DELETE, 0);
                press(KeyEvent.VK_ESCAPE, 0);
            }
        });
    }

    /** An open cell edit, other controls in between, then a menu. */
    @Test
    public void openEditAcrossOtherControls() throws Exception {
        run(new Person() {
            @Override
            void act(Form f) throws Exception {
                cell(f.table, 0, 1, 2);
                type("5");
                UserInput.click(f.check);
                focus(f.field);
                type("t");
                cell(f.table, 1, 1, 2);
                type("6");
                UserInput.click(f.file);
                UserInput.click(f.book);
            }
        });
    }

    /** A check box fires an entry of a menu that was open before. */
    @Test
    public void menuFiredByOtherInput() throws Exception {
        run(new Person() {
            @Override
            void prepare(final Form f) {
                f.field.addActionListener(new ActionListener() {
                    @Override
                    public void actionPerformed(ActionEvent e) {
                        f.book.doClick(0);
                    }
                });
                f.kind.addActionListener(new ActionListener() {
                    @Override
                    public void actionPerformed(ActionEvent e) {
                        f.del.doClick(0);
                    }
                });
            }

            @Override
            void act(Form f) throws Exception {
                UserInput.click(f.file);
                UserInput.click(f.book);
                focus(f.field);
                type("t");
                press(KeyEvent.VK_ENTER, 0);
                focus(f.kind);
                press(KeyEvent.VK_DOWN, 0);
                press(KeyEvent.VK_ESCAPE, 0);
            }
        });
    }

    @Test
    public void deleteKeyStartsAnEdit() throws Exception {
        run(new Person() {
            @Override
            void act(Form f) throws Exception {
                f.del.setAccelerator(null);
                cell(f.table, 0, 1, 1);
                focus(f.table);
                press(KeyEvent.VK_DELETE, 0);
                type("5");
                press(KeyEvent.VK_ENTER, 0);
            }
        });
    }

    /** F2 edits in two rows; the save action of this application refuses to run while a cell is open. */
    @Test
    public void f2EditsThenAnActionThatNeedsAClosedEditor() throws Exception {
        run(new Person() {
            @Override
            void prepare(final Form f) {
                f.other.addActionListener(new ActionListener() {
                    @Override
                    public void actionPerformed(ActionEvent e) {
                        f.log.append(f.table.isEditing() ? "refused;" : "closed;");
                    }
                });
                f.frame.getRootPane().setDefaultButton(null);
            }

            @Override
            void act(Form f) throws Exception {
                cell(f.table, 0, 1, 1);
                focus(f.table);
                press(KeyEvent.VK_F2, 0);
                type("5");
                press(KeyEvent.VK_ENTER, 0);
                press(KeyEvent.VK_F2, 0);
                type("6");
                press(KeyEvent.VK_ENTER, 0);
                UserInput.click(f.other);
            }
        });
    }

    @Test
    public void pasteIntoACellEditorThenSaveButton() throws Exception {
        run(new Person() {
            @Override
            void prepare(final Form f) {
                final JTextField ed = new JTextField();
                f.paste = f.item("Paste", new Runnable() {
                    @Override
                    public void run() {
                        ed.replaceSelection("P");
                    }
                });
                JPopupMenu m = new JPopupMenu();
                m.add(f.paste);
                ed.setComponentPopupMenu(m);
                f.table.getColumnModel().getColumn(1).setCellEditor(new DefaultCellEditor(ed));
            }

            @Override
            void act(final Form f) throws Exception {
                cell(f.table, 0, 1, 2);
                rightClick(f.table.getEditorComponent());
                UserInput.click(f.paste);
                UserInput.click(f.save);
            }
        });
    }

    /** Opens a modal dialog with a field and OK as default button. */
    private static Person dialog(final int code, final int mod, final boolean escape) {
        return new Person() {
            JDialog d;
            JTextField in;

            @Override
            void prepare(final Form f) {
                d = new JDialog(f.frame, "Input", true);
                in = name(new JTextField(8), "in");
                JButton ok = f.button("ok", new Runnable() {
                    @Override
                    public void run() {
                        f.log.append("ok ").append(in.getText()).append(';');
                        d.setVisible(false);
                    }
                });
                d.setLayout(new FlowLayout());
                d.add(in);
                d.add(ok);
                d.getRootPane().setDefaultButton(ok);
                d.getRootPane().registerKeyboardAction(new ActionListener() {
                    @Override
                    public void actionPerformed(ActionEvent e) {
                        f.log.append("cancel;");
                        d.setVisible(false);
                    }
                }, KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
                d.pack();
                JMenuItem open = f.item("Open", new Runnable() {
                    @Override
                    public void run() {
                        d.setVisible(true);
                    }
                });
                open.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_O, InputEvent.CTRL_DOWN_MASK));
                f.file.add(open);
                f.other.setMnemonic('O');
                f.other.addActionListener(new ActionListener() {
                    @Override
                    public void actionPerformed(ActionEvent e) {
                        d.setVisible(true);
                    }
                });
            }

            @Override
            void act(Form f) throws Exception {
                for (int i = 0; i < 2; i++) {
                    focus(f.field);
                    type("a");
                    post(code, mod);
                    Thread.sleep(400);
                    focus(in);
                    type("b");
                    press(escape ? KeyEvent.VK_ESCAPE : KeyEvent.VK_ENTER, 0);
                    Thread.sleep(300);
                }
            }
        };
    }

    static void post(int code, int mod) throws Exception {
        Component c = owner();
        EventQueue q = Toolkit.getDefaultToolkit().getSystemEventQueue();
        long w = System.currentTimeMillis();
        q.postEvent(new KeyEvent(c, KeyEvent.KEY_PRESSED, w, mod, code, KeyEvent.CHAR_UNDEFINED));
        q.postEvent(new KeyEvent(c, KeyEvent.KEY_RELEASED, w, mod, code, KeyEvent.CHAR_UNDEFINED));
    }

    @Test
    public void dialogByAcceleratorAndEnter() throws Exception {
        runPending(dialog(KeyEvent.VK_O, InputEvent.CTRL_DOWN_MASK, false));
    }

    @Test
    public void dialogByMnemonicAndEnter() throws Exception {
        runPending(dialog(KeyEvent.VK_O, InputEvent.ALT_DOWN_MASK, false));
    }

    @Test
    public void dialogByAcceleratorAndEscape() throws Exception {
        runPending(dialog(KeyEvent.VK_O, InputEvent.CTRL_DOWN_MASK, true));
    }

    private void runPending(Person p) throws Exception {
        System.setProperty("swingpilot.actionTimeoutMs", "500");
        try {
            run(p);
        } finally {
            System.clearProperty("swingpilot.actionTimeoutMs");
        }
    }

    /** What was entered during a pause must not get into the plan. */
    @Test
    public void cellEditedDuringThePauseAndAgainAfterIt() throws Exception {
        Form f = open(new Person() {
            @Override
            void act(Form g) {
            }
        });
        UserRecorder rec = new UserRecorder(true, 600000);
        try {
            UserInput.call(rec, "start");
            UserInput.call(rec, "pause");
            cell(f.table, 0, 1, 2);
            type("private");
            press(KeyEvent.VK_ENTER, 0);
            UserInput.call(rec, "resume");
            cell(f.table, 0, 1, 2);
            type("x");
            press(KeyEvent.VK_ENTER, 0);
            Map<String, Object> plan = UserInput.call(rec, "stop");
            String text = UserInput.steps(plan) + " skipped=" + plan.get("skipped");
            assertTrue(text, !text.contains("private"));
        } finally {
            rec.shutdown();
        }
    }

    @Test
    public void headerClickedWhileACellIsOpen() throws Exception {
        run(new Person() {
            @Override
            void act(Form f) throws Exception {
                cell(f.table, 0, 0, 2);
                type("z");
                JTableHeader h = f.table.getTableHeader();
                Rectangle r = h.getHeaderRect(1);
                UserInput.click(h, r.x + 20, r.y + 5, 1, 0);
                UserInput.click(h, r.x + 20, r.y + 5, 1, 0);
                UserInput.click(f.save);
                cell(f.table, 0, 1, 1);
            }
        });
    }

    @Test
    public void comboBoxCell() throws Exception {
        run(new Person() {
            JComboBox<String> c;

            @Override
            void prepare(Form f) {
                c = new JComboBox<>(new String[]{"1", "2", "3", "4"});
                f.table.getColumnModel().getColumn(1).setCellEditor(new DefaultCellEditor(c));
            }

            @Override
            void act(Form f) throws Exception {
                cell(f.table, 0, 1, 1);
                focus(c);
                press(KeyEvent.VK_DOWN, 0);
                press(KeyEvent.VK_DOWN, 0);
                press(KeyEvent.VK_ENTER, 0);
                UserInput.click(f.save);
            }
        });
    }

    @Test
    public void pasteInAFieldBetweenTyping() throws Exception {
        run(new Person() {
            @Override
            void prepare(final Form f) {
                f.paste = f.item("Paste", new Runnable() {
                    @Override
                    public void run() {
                        f.field.replaceSelection("P");
                    }
                });
                JPopupMenu m = new JPopupMenu();
                m.add(f.paste);
                f.field.setComponentPopupMenu(m);
            }

            @Override
            void act(final Form f) throws Exception {
                focus(f.field);
                type("ab");
                rightClick(f.field);
                UserInput.click(f.paste);
                type("c");
                press(KeyEvent.VK_ENTER, 0);
            }
        });
    }

    @Test
    public void fieldFilledOnFocusThenChanged() throws Exception {
        run(new Person() {
            @Override
            void prepare(final Form f) {
                f.field.addFocusListener(new FocusAdapter() {
                    @Override
                    public void focusLost(FocusEvent e) {
                        f.field.setText(f.field.getText().toUpperCase());
                        f.field2.setText("for " + f.field.getText());
                    }
                });
            }

            @Override
            void act(final Form f) throws Exception {
                focus(f.field);
                type("ab");
                press(KeyEvent.VK_TAB, 0);
                type("c");
                press(KeyEvent.VK_ENTER, 0);
            }
        });
    }

    // ------------------------------------------------------------ keys and their effects

    private static Component start(Form f, String name) throws Exception {
        switch (name) {
            case "table": cell(f.table, 0, 1, 1); focus(f.table); return f.table;
            case "cell": cell(f.table, 0, 1, 2); return f.table;
            case "check cell": cell(f.table, 0, 2, 1); focus(f.table); return f.table;
            case "tree": UserInput.click(f.tree, 20, f.tree.getRowBounds(1).y + 3, 1, 0); focus(f.tree); return f.tree;
            case "list": UserInput.click(f.list, 2, 2, 1, 0); focus(f.list); return f.list;
            case "kind": focus(f.kind); return f.kind;
            case "city": focus(f.city.getEditor().getEditorComponent()); return f.city;
            case "tabs": focus(f.tabs); return f.tabs;
            case "in tab": focus(f.inTab); return f.inTab;
            case "tab field": focus(f.tabField); return f.tabField;
            case "spinner": focus(((JSpinner.DefaultEditor) f.spinner.getEditor()).getTextField()); return f.spinner;
            case "slider": focus(f.slider); return f.slider;
            case "field": focus(f.field); return f.field;
            case "area": focus(f.area); return f.area;
            case "check": focus(f.check); return f.check;
            default: throw new IllegalArgumentException(name);
        }
    }

    private static void press(String keys) throws Exception {
        for (String key : keys.split(" ")) {
            KeyStroke k = KeyStroke.getKeyStroke(key.replace('+', ' '));
            press(k.getKeyCode(), k.getModifiers() & (InputEvent.CTRL_DOWN_MASK | InputEvent.SHIFT_DOWN_MASK | InputEvent.ALT_DOWN_MASK));
        }
    }

    /**
     * A key and its effect must not both be in the plan, and none of them may be missing. A sequence that cannot be
     * replayed has to say so in {@code skipped} or {@code warnings}; those are marked with "?".
     */
    @Test
    public void everySequenceOfKeysLeadsToTheSameState() throws Exception {
        String[][] sequences = {
            {"table", "F2 ESCAPE", "F2 ENTER", "F2 5 TAB", "F2 F2 5 ENTER", "F2 5 ENTER F2 6 ENTER", "DELETE ESCAPE", "DELETE 5 ENTER",
                "DELETE ENTER", "BACK_SPACE 5 ENTER", "F5 5 ENTER", "?F5 ESCAPE", "F5", "F2", "DELETE", "?F2 5", "5 F5 6 ENTER", "ctrl+D 5 ENTER", "5 ESCAPE",
                "INSERT 5 ENTER", "5 ctrl+H 6 ENTER", "ENTER ENTER", "DOWN DOWN ENTER UP", "ESCAPE", "TAB F2 7 ENTER", "LEFT F2 7 ENTER",
                "PAGE_DOWN", "ctrl+END F2 ENTER", "ctrl+A", "?SPACE", "shift+DOWN DELETE ESCAPE"},
            {"cell", "ESCAPE", "ENTER", "5 ESCAPE", "TAB 6 ENTER", "5 ENTER", "F2 5 ENTER", "ESCAPE F2 7 ENTER"},
            {"check cell", "SPACE", "DOWN SPACE", "F2 ESCAPE"},
            {"tree", "DOWN", "DOWN ENTER", "F2 ESCAPE", "F2 ENTER DOWN", "?F2 X ENTER", "SPACE", "END", "DELETE", "F5", "?ctrl+A", "F2 F5 ESCAPE"},
            {"list", "DOWN", "DOWN ENTER", "SPACE", "END DELETE", "PAGE_DOWN", "ctrl+A", "F5 DOWN", "ESCAPE"},
            {"kind", "DOWN DOWN ENTER", "alt+DOWN DOWN ENTER", "alt+DOWN ESCAPE", "F4 DOWN ENTER", "F4 ESCAPE", "F4 F4", "END", "ENTER",
                "SPACE DOWN ENTER", "F5", "PAGE_DOWN ESCAPE", "Z ENTER"},
            {"city", "DOWN DOWN ENTER", "F4 ESCAPE", "F4 DOWN ENTER", "M ENTER", "M ESCAPE", "M F5"},
            {"tabs", "RIGHT", "ctrl+PAGE_DOWN", "END", "ENTER"},
            {"in tab", "ctrl+PAGE_DOWN", "ctrl+PAGE_UP", "SPACE ctrl+PAGE_DOWN", "ctrl+D", "ctrl+UP", "ctrl+TAB"},
            {"tab field", "A ctrl+PAGE_DOWN", "A ctrl+H B ENTER"},
            {"spinner", "UP", "4 ENTER", "UP ENTER", "4 F5 ENTER", "DOWN ESCAPE"},
            {"slider", "RIGHT", "PAGE_UP", "END", "HOME ENTER", "RIGHT F5"},
            {"field", "A B LEFT ctrl+H ENTER", "A F5 B ENTER", "A ESCAPE B TAB", "ENTER", "A F10 ESCAPE", "A alt+F B"},
            {"area", "A ENTER B", "A ctrl+D B", "A PAGE_UP B"},
            {"check", "SPACE", "SPACE ENTER", "F5 SPACE", "ctrl+D"}};
        StringBuilder wrong = new StringBuilder();
        for (final String[] group : sequences) {
            for (int i = 1; i < group.length; i++) {
                final boolean reported = group[i].startsWith("?");
                final String keys = reported ? group[i].substring(1) : group[i];
                String[] r = recordAndReplay(new Person() {
                    @Override
                    void prepare(Form f) {
                        f.del.setAccelerator(null);
                        InputMap map = f.kind.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT);
                        map.put(KeyStroke.getKeyStroke(KeyEvent.VK_F4, 0), "togglePopup"); // as in the Windows look and feel
                        map = f.city.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT);
                        map.put(KeyStroke.getKeyStroke(KeyEvent.VK_F4, 0), "togglePopup");
                    }

                    @Override
                    void act(Form f) throws Exception {
                        start(f, group[0]);
                        press(keys);
                        UserInput.click(f.other);
                    }
                });
                boolean silent = r[0].contains("skipped=[]\nwarnings=[]");
                if (reported ? silent : !r[1].equals(r[2])) {
                    wrong.append("\n######## ").append(group[0]).append(": ").append(keys).append(r[0]).append(r[1])
                            .append("\n--- replayed\n").append(r[2]);
                }
            }
        }
        assertEquals("", wrong.toString());
    }

    /** The paste entry of a cell editor cannot be opened on replay; the menu entry after it ends the edit. */
    @Test
    public void anUnusedMenuOfACellEditorIsReported() throws Exception {
        String[] r = recordAndReplay(new Person() {
            @Override
            void prepare(final Form f) {
                JTextField ed = new JTextField();
                f.paste = f.item("Copy", new Runnable() {
                    @Override
                    public void run() {
                        f.log.append("copied;");
                    }
                });
                JPopupMenu m = new JPopupMenu();
                m.add(f.paste);
                ed.setComponentPopupMenu(m);
                f.table.getColumnModel().getColumn(1).setCellEditor(new DefaultCellEditor(ed));
            }

            @Override
            void act(final Form f) throws Exception {
                cell(f.table, 0, 1, 2);
                rightClick(f.table.getEditorComponent());
                UserInput.click(f.paste);
                press(KeyEvent.VK_ESCAPE, 0);
            }
        });
        assertTrue(r[0], r[0].contains("an entry of a cell editor's menu cannot be replayed"));
        assertTrue(r[0], !r[0].contains("SECONDARY") && !r[0].contains("clicks=2"));
    }

    @Test
    public void valuesOfThePauseStayOutOfRowConditionsAndLaterEdits() throws Exception {
        final Form f = open(new Person() {
            @Override
            void act(Form g) {
            }
        });
        UserRecorder rec = new UserRecorder(true, 600000);
        try {
            UserInput.call(rec, "start");
            UserInput.call(rec, "pause");
            cell(f.table, 0, 0, 2);
            type("private");
            press(KeyEvent.VK_ENTER, 0);
            UserInput.call(rec, "resume");
            for (int i = 0; i < 2; i++) {
                cell(f.table, 0, 0, 2);
                type("x");
                press(KeyEvent.VK_ENTER, 0);
            }
            cell(f.table, 1, 1, 2);
            type("7");
            press(KeyEvent.VK_ENTER, 0);
            UserInput.click(f.table, 5, 5, 1, 0);
            Map<String, Object> plan = UserInput.call(rec, "stop");
            String text = UserInput.steps(plan) + " skipped=" + plan.get("skipped");
            assertTrue(text, !text.contains("private"));
            assertTrue(text, text.contains("entered while the recording was paused"));
            assertTrue("other cells as before: " + text, text.contains("action=edit, row=Code=B, column=Qty, value=27"));
        } finally {
            rec.shutdown();
        }
    }
}
