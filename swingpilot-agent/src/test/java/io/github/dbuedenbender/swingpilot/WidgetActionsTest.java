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

import org.junit.Before;
import org.junit.Test;

import java.awt.Color;
import java.awt.Dimension;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.JColorChooser;
import javax.swing.JComboBox;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollBar;
import javax.swing.JScrollPane;
import javax.swing.JSlider;
import javax.swing.JSpinner;
import javax.swing.JTextField;
import javax.swing.SpinnerDateModel;
import javax.swing.SpinnerNumberModel;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** Scrolling, text actions, stepping, dragging and parameter limits against components without a window. */
public class WidgetActionsTest {

    private Fixture f;

    @Before
    public void build() throws Exception {
        f = Fixture.create();
    }

    private interface Body {
        void run() throws Exception;
    }

    private static void edt(final Body body) {
        Fixture.onEdt(new Callable<Object>() {
            @Override
            public Object call() throws Exception {
                body.run();
                return null;
            }
        });
    }

    private static void fails(String code, Body body) {
        try {
            edt(body);
        } catch (SwingPilotException e) {
            assertEquals(e.getMessage(), code, e.code);
            return;
        }
        fail("expected " + code);
    }

    private static Map<String, String> params(String... kv) {
        Map<String, String> p = new HashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            p.put(kv[i], kv[i + 1]);
        }
        return p;
    }

    private static JScrollPane pane(java.awt.Component view) {
        JScrollPane pane = new JScrollPane(view);
        pane.setSize(120, 100);
        layout(pane);
        layout(pane);
        return pane;
    }

    private static void layout(java.awt.Container c) {
        c.doLayout();
        for (java.awt.Component child : c.getComponents()) {
            if (child instanceof java.awt.Container) {
                layout((java.awt.Container) child);
            }
        }
    }

    private static int y(JScrollPane pane) {
        return pane.getViewport().getViewPosition().y;
    }

    // ---------------------------------------------------------------- scrolling

    @Test
    public void scrollToShowsRowsOfListTableAndTree() {
        edt(new Body() {
            @Override
            public void run() {
                String[] items = new String[100];
                for (int i = 0; i < items.length; i++) {
                    items[i] = "item " + i;
                }
                JList<String> list = new JList<>(items);
                JScrollPane pane = pane(list);
                ScrollOps.scrollTo(list, params("index", "60"));
                assertTrue(list.getVisibleRect().intersects(list.getCellBounds(60, 60)));
                ScrollOps.scrollTo(list, params("value", "item 5"));
                assertTrue(list.getVisibleRect().intersects(list.getCellBounds(5, 5)));
                assertEquals("nothing is selected", -1, list.getSelectedIndex());
                ScrollOps.scrollTo(pane, params("vvalue", "1"));
                assertEquals(list.getHeight() - pane.getViewport().getHeight(), y(pane));

                javax.swing.JTable table = new javax.swing.JTable(200, 2);
                table.setValueAt("x", 150, 0);
                pane(table);
                ScrollOps.scrollTo(table, params("row", "A=x"));
                assertTrue(table.getVisibleRect().intersects(table.getCellRect(150, 0, true)));

                ScrollOps.scrollTo(f.tree, params("value", "Root > Child > Leaf"));
                ScrollOps.scrollTo(f.tree, params("index", "2"));
            }
        });
        fails("ROW_NOT_FOUND", new Body() {
            @Override
            public void run() {
                ScrollOps.scrollTo(f.list, params("index", "3"));
            }
        });
        fails("ROW_NOT_FOUND", new Body() {
            @Override
            public void run() {
                ScrollOps.scrollTo(f.tree, params("row", "-1"));
            }
        });
        fails("UNSUPPORTED_NODE", new Body() {
            @Override
            public void run() {
                ScrollOps.scrollTo(new JScrollPane(), params("index", "1"));
            }
        });
        fails("INVALID_VALUE", new Body() {
            @Override
            public void run() {
                ScrollOps.scrollTo(new JScrollPane(), params("vvalue", "2"));
            }
        });
    }

    @Test
    public void scrollToBringsAComponentIntoView() {
        final JPanel form = new JPanel(null);
        form.setPreferredSize(new Dimension(100, 2000));
        final JTextField far = new JTextField("far");
        far.setBounds(0, 1500, 80, 20);
        form.add(far);
        edt(new Body() {
            @Override
            public void run() {
                JScrollPane pane = pane(form);
                assertEquals(0, y(pane));
                ScrollOps.scrollTo(far, params());
                assertTrue(form.getVisibleRect().contains(far.getBounds()));
                pane.getViewport().setViewPosition(new Point(0, 0));
                ScrollOps.scrollToTarget(pane, far);
                assertTrue(form.getVisibleRect().contains(far.getBounds()));
            }
        });
        fails("INVALID_VALUE", new Body() {
            @Override
            public void run() {
                ScrollOps.scrollToTarget(pane(new JPanel()), f.saveButton);
            }
        });
        fails("NOT_SCROLLABLE", new Body() {
            @Override
            public void run() {
                ScrollOps.scrollTo(f.saveButton, params());
            }
        });
    }

    @Test
    public void scrollMovesTheBarByNotchesAndStopsAtTheEnd() {
        edt(new Body() {
            @Override
            public void run() {
                javax.swing.JTable table = new javax.swing.JTable(200, 1);
                JScrollPane pane = pane(table);
                JScrollBar bar = ScrollOps.scrollBar(table, java.awt.Adjustable.VERTICAL);
                assertEquals(pane.getVerticalScrollBar(), bar);
                ScrollOps.scroll(bar, 2);
                assertEquals(6 * table.getRowHeight(), y(pane));
                ScrollOps.scroll(bar, -1);
                assertEquals(3 * table.getRowHeight(), y(pane));
                ScrollOps.scroll(bar, 1000);
                assertEquals(table.getHeight() - pane.getViewport().getHeight(), y(pane));
            }
        });
        fails("NOT_SCROLLABLE", new Body() {
            @Override
            public void run() {
                ScrollOps.scrollBar(f.saveButton, java.awt.Adjustable.VERTICAL);
            }
        });
        fails("NOT_SCROLLABLE", new Body() {
            @Override
            public void run() {
                ScrollOps.scroll(ScrollOps.scrollBar(pane(new JPanel()), java.awt.Adjustable.VERTICAL), 1);
            }
        });
        fails("INVALID_VALUE", new Body() {
            @Override
            public void run() {
                ScrollOps.scroll(params("selector", "x", "orientation", "diagonal"));
            }
        });
        fails("BAD_REQUEST", new Body() {
            @Override
            public void run() {
                ScrollOps.wheel(params("selector", "x"));
            }
        });
    }

    // ---------------------------------------------------------------- text

    private static void text(final java.awt.Component c, final String... kv) {
        edt(new Body() {
            @Override
            public void run() throws Exception {
                TextOps.textAction(c, params(kv));
            }
        });
    }

    private static void textFails(String code, final java.awt.Component c, final String... kv) {
        fails(code, new Body() {
            @Override
            public void run() throws Exception {
                TextOps.textAction(c, params(kv));
            }
        });
    }

    @Test
    public void textActionsEditAndSelectParts() {
        final AtomicInteger released = new AtomicInteger();
        f.nameField.addKeyListener(new KeyAdapter() {
            @Override
            public void keyReleased(KeyEvent e) {
                released.incrementAndGet();
            }
        });
        text(f.nameField, "action", "append", "value", " Lovelace");
        assertEquals("Ada Lovelace", f.nameField.getText());
        assertEquals(1, released.get());
        text(f.nameField, "action", "selectRange", "start", "4");
        assertEquals("Lovelace", f.nameField.getSelectedText());
        text(f.nameField, "action", "replace", "start", "0", "end", "3", "value", "Countess");
        assertEquals("Countess Lovelace", f.nameField.getText());
        text(f.nameField, "action", "replace", "start", "8", "end", "999", "value", "");
        assertEquals("Countess", f.nameField.getText());
        text(f.nameField, "action", "selectAll");
        assertEquals("Countess", f.nameField.getSelectedText());
        text(f.nameField, "action", "caret", "start", "2");
        assertEquals(2, f.nameField.getCaretPosition());
        text(f.nameField, "action", "clear");
        assertEquals("", f.nameField.getText());
    }

    @Test
    public void textActionsRefuseWhatAUserCannotDo() {
        textFails("BAD_REQUEST", f.nameField);
        textFails("INVALID_VALUE", f.nameField, "action", "shred");
        textFails("BAD_REQUEST", f.nameField, "action", "replace");
        textFails("INVALID_VALUE", f.nameField, "action", "selectRange", "start", "2", "end", "1");
        textFails("INVALID_VALUE", f.nameField, "action", "caret", "start", "-1");
        textFails("UNSUPPORTED_NODE", f.saveButton, "action", "clear");
        textFails("ACTION_FAILED", f.nameField, "action", "copy");
        assertEquals("Ada", f.nameField.getText());
        f.nameField.setEditable(false);
        text(f.nameField, "action", "selectAll");
        for (String action : new String[]{"clear", "append", "replace", "cut", "paste"}) {
            textFails("UNSUPPORTED_ACTION", f.nameField, "action", action, "value", "x");
        }
        f.nameField.setEnabled(false);
        textFails("NODE_DISABLED", f.nameField, "action", "selectAll");
    }

    @Test
    public void passwordTextCannotBeCopied() {
        f.password.putClientProperty("JPasswordField.cutCopyAllowed", Boolean.TRUE);
        text(f.password, "action", "selectAll");
        textFails("NODE_DENIED", f.password, "action", "copy");
        textFails("NODE_DENIED", f.password, "action", "cut");
        text(f.password, "action", "append", "value", "1");
        assertEquals("secret1", new String(f.password.getPassword()));
        edt(new Body() {
            @Override
            public void run() {
                assertFalse(String.valueOf(NodeInfo.info(f.password)).contains("secret"));
            }
        });
    }

    // ---------------------------------------------------------------- editable combo boxes

    private static JComboBox<String> editableCombo(final AtomicInteger actions) {
        final JComboBox<String> combo = new JComboBox<>(new String[]{"red", "green"});
        combo.setEditable(true);
        combo.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                actions.incrementAndGet();
            }
        });
        return combo;
    }

    @Test
    public void editableComboBoxesTakeTypedAndCommittedText() {
        for (final Actions.Commit commit : new Actions.Commit[]{Actions.Commit.ENTER, Actions.Commit.TAB,
                Actions.Commit.FOCUS}) {
            for (final boolean typed : new boolean[]{true, false}) {
                final AtomicInteger actions = new AtomicInteger();
                edt(new Body() {
                    @Override
                    public void run() {
                        JComboBox<String> combo = editableCombo(actions);
                        Actions.setText(combo, "blue", commit, typed);
                        assertEquals(commit + " typed=" + typed, "blue", combo.getSelectedItem());
                    }
                });
                // on ENTER and focus loss JComboBox itself fires twice: for the new selection and for the editor
                assertTrue(commit + " typed=" + typed + " fired " + actions.get(), commit == Actions.Commit.ENTER
                        ? actions.get() == 2 : actions.get() == 1 || commit == Actions.Commit.FOCUS && actions.get() == 2);
            }
        }
        final AtomicInteger actions = new AtomicInteger();
        final AtomicInteger keys = new AtomicInteger();
        edt(new Body() {
            @Override
            public void run() {
                JComboBox<String> combo = editableCombo(actions);
                combo.getEditor().getEditorComponent().addKeyListener(new KeyAdapter() {
                    @Override
                    public void keyTyped(KeyEvent e) {
                        keys.incrementAndGet();
                    }
                });
                Actions.setText(combo, "teal", Actions.Commit.NONE, true);
                assertEquals("teal", combo.getEditor().getItem());
                assertEquals("not committed", "red", combo.getSelectedItem());
                Actions.type(combo, "!");
                assertEquals("teal!", combo.getEditor().getItem());
                Actions.setText(combo, "green");
                assertEquals("green", combo.getSelectedItem());
            }
        });
        assertEquals(5, keys.get());
        fails("NODE_DISABLED", new Body() {
            @Override
            public void run() {
                JComboBox<String> combo = editableCombo(actions);
                combo.setEnabled(false);
                Actions.type(combo, "x");
            }
        });
        fails("UNSUPPORTED_NODE", new Body() {
            @Override
            public void run() {
                Actions.type(f.country, "x");
            }
        });
    }

    // ---------------------------------------------------------------- values

    @Test
    public void stepMovesSpinnerSliderAndScrollBarWithinTheirRange() {
        edt(new Body() {
            @Override
            public void run() {
                JSpinner spinner = new JSpinner(new SpinnerNumberModel(5, 0, 10, 2));
                WidgetOps.step(spinner, params());
                assertEquals(7, spinner.getValue());
                WidgetOps.step(spinner, params("amount", "-3"));
                assertEquals(1, spinner.getValue());
                WidgetOps.step(spinner, params("amount", "100"));
                assertEquals(9, spinner.getValue());
                JSlider slider = new JSlider(0, 100, 50);
                slider.setMinorTickSpacing(5);
                WidgetOps.step(slider, params("amount", "-2"));
                assertEquals(40, slider.getValue());
                WidgetOps.step(slider, params("amount", "1000"));
                assertEquals(100, slider.getValue());
                JScrollBar bar = new JScrollBar(JScrollBar.VERTICAL, 0, 10, 0, 100);
                bar.setUnitIncrement(4);
                WidgetOps.step(bar, params("amount", "2"));
                assertEquals(8, bar.getValue());
            }
        });
        fails("UNSUPPORTED_NODE", new Body() {
            @Override
            public void run() {
                WidgetOps.step(f.saveButton, params());
            }
        });
        fails("INVALID_VALUE", new Body() {
            @Override
            public void run() {
                WidgetOps.step(f.slider, params("amount", "1001"));
            }
        });
    }

    @Test
    public void spinnerValuesOutsideTheRangeAreRejected() {
        final JSpinner number = new JSpinner(new SpinnerNumberModel(5, 0, 10, 1));
        final JSpinner date = new JSpinner(new SpinnerDateModel(new Date(), new Date(0), null, java.util.Calendar.DAY_OF_MONTH));
        edt(new Body() {
            @Override
            public void run() {
                Actions.setValue(number, "10");
            }
        });
        for (final Object[] bad : new Object[][]{{number, "11"}, {number, "-1"}, {date, "1960-01-01"},
                {new JSpinner(new SpinnerNumberModel(1.0, 0.0, 2.0, 0.1)), "NaN"}}) {
            fails("INVALID_VALUE", new Body() {
                @Override
                public void run() {
                    Actions.setValue((JSpinner) bad[0], (String) bad[1]);
                }
            });
        }
        assertEquals(10, number.getValue());
    }

    @Test
    public void colorChooserTakesAHexColor() {
        final JColorChooser[] chooser = new JColorChooser[1];
        edt(new Body() {
            @Override
            public void run() {
                chooser[0] = new JColorChooser(Color.WHITE);
                Actions.setValue(chooser[0], "#ff8000");
                assertEquals("#ff8000", NodeInfo.value(chooser[0]));
            }
        });
        assertEquals(new Color(255, 128, 0), chooser[0].getColor());
        fails("INVALID_VALUE", new Body() {
            @Override
            public void run() {
                Actions.setValue(chooser[0], "orange");
            }
        });
    }

    // ---------------------------------------------------------------- limits and keys

    @Test
    public void numbersOutOfRangeAndEndlessTextsAreRejected() {
        for (final String clicks : new String[]{"0", "4"}) {
            fails("INVALID_VALUE", new Body() {
                @Override
                public void run() {
                    InputOps.click(params("selector", "x", "clicks", clicks));
                }
            });
            fails("INVALID_VALUE", new Body() {
                @Override
                public void run() {
                    TableOps.click(params("selector", "x", "clicks", clicks));
                }
            });
        }
        fails("INVALID_VALUE", new Body() {
            @Override
            public void run() {
                Settle.apply(Operations.get("click"), params("selector", "x", "settleMs", "10001"));
            }
        });
        char[] chars = new char[Actions.MAX_TYPED + 1];
        Arrays.fill(chars, 'x');
        final String endless = new String(chars);
        fails("INVALID_VALUE", new Body() {
            @Override
            public void run() {
                Actions.type(f.nameField, endless);
            }
        });
        fails("INVALID_VALUE", new Body() {
            @Override
            public void run() {
                Actions.setText(f.nameField, endless, Actions.Commit.NONE, true);
            }
        });
        assertEquals("unchanged", "Ada", f.nameField.getText());
        edt(new Body() {
            @Override
            public void run() {
                Actions.setText(f.nameField, endless);
            }
        });
        assertEquals(endless.length(), f.nameField.getText().length());
    }

    @Test
    public void numpadKeysTypeTheirCharacter() {
        assertEquals('0', InputOps.typedChar(InputOps.keyStroke("NUMPAD0", 0)));
        assertEquals('9', InputOps.typedChar(InputOps.keyStroke("NUMPAD9", 0)));
        assertEquals('+', InputOps.typedChar(InputOps.keyStroke("ADD", 0)));
        assertEquals('-', InputOps.typedChar(InputOps.keyStroke("SUBTRACT", 0)));
        assertEquals('*', InputOps.typedChar(InputOps.keyStroke("MULTIPLY", 0)));
        assertEquals('/', InputOps.typedChar(InputOps.keyStroke("DIVIDE", 0)));
        assertEquals(java.text.DecimalFormatSymbols.getInstance().getDecimalSeparator(),
                InputOps.typedChar(InputOps.keyStroke("DECIMAL", 0)));
        assertEquals(KeyEvent.CHAR_UNDEFINED,
                InputOps.typedChar(InputOps.keyStroke("NUMPAD1", java.awt.event.InputEvent.CTRL_DOWN_MASK)));
    }

    // ---------------------------------------------------------------- drag

    @Test
    public void dragSendsPressMovesAndReleaseToTheSource() {
        final List<String> events = new ArrayList<>();
        final JPanel canvas = new JPanel();
        canvas.setBounds(new Rectangle(0, 0, 50, 50));
        MouseAdapter log = new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                events.add("press " + e.getX() + "," + e.getY());
            }

            @Override
            public void mouseDragged(MouseEvent e) {
                events.add("drag " + e.getX() + "," + e.getY() + (javax.swing.SwingUtilities.isLeftMouseButton(e) ? "" : " no button"));
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                events.add("release " + e.getX() + "," + e.getY());
            }
        };
        canvas.addMouseListener(log);
        canvas.addMouseMotionListener(log);
        edt(new Body() {
            @Override
            public void run() {
                DragOps.drag(canvas, new Point(10, 10), new Point(30, 0), 2, 0);
            }
        });
        assertEquals(Arrays.asList("press 10,10", "drag 20,5", "drag 30,0", "release 30,0"), events);
    }

    @Test
    public void dragNeedsOneDestinationAndLeavesNativeDragsToTheRobot() {
        for (final Map<String, String> p : Arrays.asList(params("selector", "x"),
                params("selector", "x", "target", "y", "dx", "1"))) {
            fails("BAD_REQUEST", new Body() {
                @Override
                public void run() {
                    DragOps.drag(p);
                }
            });
        }
        edt(new Body() {
            @Override
            public void run() {
                DragOps.refuseNativeDrag(f.nameField);
            }
        });
        fails("UNSUPPORTED_ACTION", new Body() {
            @Override
            public void run() {
                javax.swing.JTree tree = new javax.swing.JTree() {
                    private static final long serialVersionUID = 1L;

                    @Override
                    public boolean getDragEnabled() {
                        return true; // setDragEnabled throws in a headless JVM
                    }
                };
                DragOps.refuseNativeDrag(tree);
            }
        });
    }
}
