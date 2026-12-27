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
import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.Callable;
import javax.swing.DefaultCellEditor;
import javax.swing.JFrame;
import javax.swing.JMenuItem;
import javax.swing.JPasswordField;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.table.DefaultTableModel;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeFalse;

/** Listeners of the application throw exceptions that quote a password; the error of an action must not repeat it. */
@Category(UiTest.class)
public class SecretFailureUiTest {

    private static final String SECRET = "s3cret-1";

    private JFrame frame;
    private JTable table;
    private JPasswordField password;
    private JTextField plain;

    private static RuntimeException failure() {
        return new IllegalArgumentException("wrong password " + SECRET);
    }

    private static final class Failing extends MouseAdapter implements ActionListener {
        @Override
        public void actionPerformed(ActionEvent e) {
            throw failure();
        }

        @Override
        public void mousePressed(MouseEvent e) {
            throw failure();
        }
    }

    @Before
    public void show() {
        assumeFalse("needs a display; run with -Dtest.headless=false", GraphicsEnvironment.isHeadless());
        Edt.query(new Callable<Object>() {
            @Override
            public Object call() {
                Failing failing = new Failing();
                JPopupMenu popup = new JPopupMenu();
                JMenuItem check = new JMenuItem("Check");
                check.addActionListener(failing);
                popup.add(check);
                password = new JPasswordField(SECRET);
                password.setName("pw");
                password.addActionListener(failing);
                password.setComponentPopupMenu(popup);
                plain = new JTextField("text");
                plain.setName("plain");
                plain.addActionListener(failing);
                table = new JTable(new DefaultTableModel(new Object[][]{{"A", SECRET}, {"B", SECRET}}, new Object[]{"Id", "Pin"}) {
                    private static final long serialVersionUID = 1L;

                    @Override
                    public void setValueAt(Object value, int row, int column) {
                        throw failure();
                    }
                });
                table.setName("table");
                table.getColumnModel().getColumn(0).setMaxWidth(60); // so the middle of the table is a password cell
                table.getColumnModel().getColumn(1).setCellEditor(new DefaultCellEditor(new JPasswordField()));
                frame = new JFrame("Secret Failure Test");
                frame.getContentPane().add(password, BorderLayout.NORTH);
                frame.getContentPane().add(new JScrollPane(table));
                frame.getContentPane().add(plain, BorderLayout.SOUTH);
                frame.setSize(400, 250);
                frame.setVisible(true);
                return null;
            }
        });
    }

    @After
    public void close() {
        if (frame != null) {
            Edt.query(new Callable<Object>() {
                @Override
                public Object call() {
                    frame.dispose();
                    return null;
                }
            });
        }
    }

    private static String error(String name, String... kv) {
        Map<String, String> p = new HashMap<>();
        for (int i = 0; i < kv.length; i += 2) {
            p.put(kv[i], kv[i + 1]);
        }
        try {
            return "no error: " + Operations.get(name).handler.apply(p);
        } catch (SwingPilotException e) {
            return e.code + " " + e.getMessage() + " " + e.details;
        }
    }

    private static void assertHidden(String error) {
        assertTrue(error, error.startsWith("ACTION_FAILED") && error.contains("IllegalArgumentException"));
        assertFalse(error, error.contains(SECRET));
    }

    private static void onEdt(final Runnable body) {
        Edt.query(new Callable<Object>() {
            @Override
            public Object call() {
                body.run();
                return null;
            }
        });
    }

    @Test
    public void keysInAPasswordField() {
        assertHidden(error("pressKey", "selector", "name=pw", "key", "ENTER"));
        assertHidden(error("hotkey", "selector", "name=pw", "keys", "ENTER"));
        assertTrue("other fields keep the message", error("pressKey", "selector", "name=plain", "key", "ENTER").contains(SECRET));
    }

    @Test
    public void aKeyInATableWithAnOpenPasswordCell() {
        onEdt(new Runnable() {
            @Override
            public void run() {
                table.changeSelection(0, 1, false, false);
                table.editCellAt(0, 1);
            }
        });
        assertHidden(error("pressKey", "selector", "name=table", "key", "ENTER"));
    }

    @Test
    public void anEntryOfTheContextMenu() {
        assertTrue(error("contextMenu", "selector", "name=pw").contains("Check"));
        assertHidden(error("contextMenuItem", "item", "Check"));
    }

    @Test
    public void theMouseOnAPasswordField() {
        onEdt(new Runnable() {
            @Override
            public void run() {
                password.addMouseListener(new Failing());
            }
        });
        assertHidden(error("click", "selector", "name=pw"));
        assertHidden(error("drag", "selector", "name=pw", "dx", "5", "dy", "0"));
        Point at = Edt.query(new Callable<Point>() {
            @Override
            public Point call() {
                return SwingUtilities.convertPoint(password, 5, 5, frame);
            }
        });
        String x = String.valueOf(at.x);
        String y = String.valueOf(at.y);
        assertHidden(error("click", "selector", "JFrame", "x", x, "y", y));
        assertHidden(error("drag", "selector", "JFrame", "x", x, "y", y, "dx", "5", "dy", "0"));
    }

    @Test
    public void theMouseOnAPasswordCell() {
        Rectangle cell = Edt.query(new Callable<Rectangle>() {
            @Override
            public Rectangle call() {
                // before the listener of the look and feel, which moves the selection
                java.awt.event.MouseListener[] own = table.getMouseListeners();
                for (java.awt.event.MouseListener l : own) {
                    table.removeMouseListener(l);
                }
                table.addMouseListener(new Failing());
                for (java.awt.event.MouseListener l : own) {
                    table.addMouseListener(l);
                }
                return table.getCellRect(1, 1, false);
            }
        });
        assertHidden(error("tableClick", "selector", "name=table", "row", "1", "column", "Pin"));
        assertHidden(error("click", "selector", "name=table", "x", String.valueOf(cell.x + 5), "y", String.valueOf(cell.y + 5)));
        String other = error("tableClick", "selector", "name=table", "row", "1", "column", "Id");
        assertTrue("other cells keep the message: " + other, other.contains(SECRET));
    }

    @Test
    public void selectingThatEndsTheEditOfAPasswordCell() {
        onEdt(new Runnable() {
            @Override
            public void run() {
                table.editCellAt(0, 1);
            }
        });
        assertHidden(error("tableSelect", "selector", "name=table", "row", "Id=B"));
        assertEquals("the edit is still open", true, Edt.query(new Callable<Boolean>() {
            @Override
            public Boolean call() {
                return table.isEditing();
            }
        }));
    }
}
