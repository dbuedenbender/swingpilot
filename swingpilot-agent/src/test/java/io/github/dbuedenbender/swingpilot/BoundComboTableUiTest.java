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
import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.Test;
import org.junit.experimental.categories.Category;

import java.awt.Component;
import java.awt.EventQueue;
import java.awt.GraphicsEnvironment;
import java.awt.GridLayout;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.util.Map;
import java.util.concurrent.Callable;
import javax.swing.DefaultCellEditor;
import javax.swing.JComboBox;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.ListCellRenderer;
import javax.swing.event.ListSelectionEvent;
import javax.swing.event.ListSelectionListener;
import javax.swing.table.DefaultTableModel;

import static org.junit.Assert.assertEquals;
import static org.junit.Assume.assumeFalse;

/**
 * A combo box cell editor that behaves like a BC4J list binding in a legacy app: its items have no useful
 * {@code toString}, a panel of labels renders them, and its action listener writes the chosen id into the row
 * the table selection made current, not into the cell being edited.
 */
@Category(UiTest.class)
public class BoundComboTableUiTest {

    private static JFrame frame;
    private static JTable table;
    private static DefaultTableModel model;
    private static int currentRow = -1;

    /** A lookup row: id and name; toString stays Object's. */
    static final class Group {
        final int id;
        final String name;

        Group(int id, String name) {
            this.id = id;
            this.name = name;
        }
    }

    @BeforeClass
    public static void showWindow() throws Exception {
        assumeFalse("needs a display; run with -Dtest.headless=false", GraphicsEnvironment.isHeadless());
        EventQueue.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                model = new DefaultTableModel(new Object[][]{{"A", 1}, {"B", 2}, {"C", 1}}, new Object[]{"Code", "Group"});
                table = new JTable(model);
                table.setName("bound");
                table.getSelectionModel().addListSelectionListener(new ListSelectionListener() {
                    @Override
                    public void valueChanged(ListSelectionEvent e) {
                        currentRow = table.getSelectedRow();
                    }
                });
                final JComboBox<Group> combo = new JComboBox<>(new Group[]{
                    new Group(1, "Fillers"), new Group(2, "Polymers"), new Group(3, "Small components")});
                combo.setRenderer(new ListCellRenderer<Group>() {
                    private final JPanel panel = new JPanel(new GridLayout(1, 2));
                    private final JLabel name = new JLabel();
                    private final JLabel id = new JLabel();

                    {
                        panel.add(name);
                        panel.add(id);
                    }

                    @Override
                    public Component getListCellRendererComponent(JList<? extends Group> list, Group value, int index,
                            boolean selected, boolean focus) {
                        name.setText(value == null ? "" : value.name);
                        id.setText(value == null ? "" : String.valueOf(value.id));
                        return panel;
                    }
                });
                combo.addActionListener(new ActionListener() {
                    @Override
                    public void actionPerformed(ActionEvent e) {
                        Group g = (Group) combo.getSelectedItem();
                        if (g != null && currentRow >= 0) {
                            model.setValueAt(g.id, currentRow, 1);
                        }
                    }
                });
                table.getColumnModel().getColumn(1).setCellEditor(new DefaultCellEditor(combo) {
                    private static final long serialVersionUID = 1L;

                    @Override
                    public Object getCellEditorValue() {
                        // the binding already wrote the id; keep what the model holds now
                        return model.getValueAt(currentRow < 0 ? 0 : currentRow, 1);
                    }
                });
                table.setRowSelectionInterval(0, 0);
                frame = new JFrame("Bound Combo Test");
                frame.getContentPane().add(new JScrollPane(table));
                frame.setSize(400, 200);
                frame.setVisible(true);
            }
        });
        SwingPilotServer.start(0, "none");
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

    @Test
    public void editSelectsTheRowAndPicksTheItemByItsShownName() throws Exception {
        RawHttp r = RawHttp.post("/exec", "op=tableEdit&selector=bound&row=2&column=Group&value="
                + java.net.URLEncoder.encode("Small components", "UTF-8"), "X-SwingPilot-Client: test");
        assertEquals(r.toString(), 200, r.status);
        Edt.idle();
        String values = Edt.query(new Callable<String>() {
            @Override
            public String call() {
                return model.getValueAt(0, 1) + "," + model.getValueAt(1, 1) + "," + model.getValueAt(2, 1);
            }
        });
        assertEquals("only the edited row changes", "1,2,3", values);
        assertEquals(2, (int) Edt.query(new Callable<Integer>() {
            @Override
            public Integer call() {
                return table.getSelectedRow();
            }
        }));
        assertEquals(Boolean.FALSE, Edt.query(new Callable<Boolean>() {
            @Override
            public Boolean call() {
                return table.isEditing();
            }
        }));
    }

    @Test
    public void unknownItemListsTheShownNames() throws Exception {
        RawHttp r = RawHttp.post("/exec", "op=tableEdit&selector=bound&row=0&column=Group&value=Nope",
                "X-SwingPilot-Client: test");
        assertEquals(r.toString(), 404, r.status);
        Map<?, ?> error = (Map<?, ?>) Json.parse(r.body);
        String message = String.valueOf(error.get("error"));
        assertEquals(message, true, message.contains("Fillers") && message.contains("Small components"));
        assertEquals("a failed edit leaves no editor open", Boolean.FALSE, Edt.query(new Callable<Boolean>() {
            @Override
            public Boolean call() {
                return table.isEditing();
            }
        }));
    }
}
