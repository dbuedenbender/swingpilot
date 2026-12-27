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

import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.InputEvent;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.JRadioButton;
import javax.swing.JTable;
import javax.swing.KeyStroke;
import javax.swing.ListSelectionModel;
import javax.swing.SpinnerDateModel;
import javax.swing.SpinnerListModel;
import javax.swing.SpinnerNumberModel;
import javax.swing.table.AbstractTableModel;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeCellRenderer;
import javax.swing.tree.DefaultTreeModel;
import javax.swing.tree.TreeSelectionModel;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** The component actions, run on the EDT against components without a window (headless). */
public class ActionsTest {

    private Fixture f;

    @Before
    public void build() throws Exception {
        f = Fixture.create();
    }

    @After
    public void clearDenyList() {
        DenyList.setDenyPatterns(Collections.<String>emptyList());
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
            fail("expected " + code);
        } catch (SwingPilotException e) {
            assertEquals(e.getMessage(), code, e.code);
        }
    }

    @Test
    public void setTextReplacesTextAndFiresKeyReleased() {
        final AtomicInteger released = new AtomicInteger();
        f.nameField.addKeyListener(new KeyAdapter() {
            @Override
            public void keyReleased(KeyEvent e) {
                released.incrementAndGet();
            }
        });
        edt(new Body() {
            @Override
            public void run() {
                Actions.setText(f.nameField, "Grace");
            }
        });
        assertEquals("Grace", f.nameField.getText());
        assertEquals(1, released.get());
        fails("UNSUPPORTED_NODE", new Body() {
            @Override
            public void run() {
                Actions.setText(f.saveButton, "x");
            }
        });
        f.nameField.setEditable(false);
        fails("UNSUPPORTED_ACTION", new Body() {
            @Override
            public void run() {
                Actions.setText(f.nameField, "x");
            }
        });
        f.nameField.setEditable(true);
        f.nameField.setEnabled(false);
        fails("NODE_DISABLED", new Body() {
            @Override
            public void run() {
                Actions.setText(f.nameField, "x");
            }
        });
    }

    @Test
    public void typeAppendsCharactersAsKeyEvents() {
        edt(new Body() {
            @Override
            public void run() {
                Actions.type(f.nameField, " Lovelace!");
                Actions.type(f.password, "123");
            }
        });
        assertEquals("Ada Lovelace!", f.nameField.getText());
        assertEquals("secret123", new String(f.password.getPassword()));
    }

    @Test
    public void selectsByRenderedTextOrIndex() {
        edt(new Body() {
            @Override
            public void run() {
                Actions.select(f.country, "AT", null);
                Actions.select(f.list, null, "1");
                Actions.select(f.table, "#1001 | 2 | true", null);
                Actions.select(f.tabs, "Tree", null);
                Actions.select(f.tree, "Child", null);
            }
        });
        assertEquals(1, f.country.getSelectedIndex());
        assertEquals(1, f.list.getSelectedIndex());
        assertEquals(0, f.table.getSelectedRow());
        assertEquals(3, f.tabs.getSelectedIndex());
        assertEquals("Child", f.tree.getSelectionPath().getLastPathComponent().toString());
        fails("ITEM_NOT_FOUND", new Body() {
            @Override
            public void run() {
                Actions.select(f.country, "Country[de]", null);
            }
        });
        fails("ROW_NOT_FOUND", new Body() {
            @Override
            public void run() {
                Actions.select(f.table, null, "9");
            }
        });
        fails("TAB_NOT_FOUND", new Body() {
            @Override
            public void run() {
                Actions.select(f.tabs, "Nope", null);
            }
        });
        fails("UNSUPPORTED_NODE", new Body() {
            @Override
            public void run() {
                Actions.select(f.saveButton, "x", null);
            }
        });
        fails("BAD_REQUEST", new Body() {
            @Override
            public void run() {
                Actions.select(f.list, null, null);
            }
        });
    }

    @Test
    public void treeItemsByTextPathAndIndex() {
        edt(new Body() {
            @Override
            public void run() {
                Actions.treeAction(f.tree, params("action", "collapseAll"));
                assertEquals(1, f.tree.getRowCount());
                // Leaf is hidden now; a model search finds it and makes it visible
                Actions.select(f.tree, "Leaf", null);
                assertEquals("Leaf", f.tree.getSelectionPath().getLastPathComponent().toString());
                Actions.setExpanded(f.tree, "Root > Child", null, false);
                assertFalse(f.tree.isExpanded(1));
                Actions.setExpanded(f.tree, "Child > Leaf", null, true);
                Actions.treeAction(f.tree, params("action", "expandAll"));
                assertEquals(3, f.tree.getRowCount());
                Actions.treeAction(f.tree, params("action", "select", "index", "0"));
                assertEquals(0, f.tree.getLeadSelectionRow());
            }
        });
        fails("TREE_ITEM_NOT_FOUND", new Body() {
            @Override
            public void run() {
                Actions.select(f.tree, "Nope", null);
            }
        });
        fails("UNSUPPORTED_ACTION", new Body() {
            @Override
            public void run() {
                Actions.treeAction(f.tree, params("action", "explode"));
            }
        });
    }

    @Test
    public void valuesOfSliderSpinnerAndCombo() {
        edt(new Body() {
            @Override
            public void run() {
                Actions.setValue(f.slider, "8");
                Actions.setValue(f.spinner, "42");
                Actions.setValue(f.country, "AT");
                Actions.setValue(f.nameField, "via value");
            }
        });
        assertEquals(8, f.slider.getValue());
        assertEquals(42, f.spinner.getValue());
        assertEquals(1, f.country.getSelectedIndex());
        assertEquals("via value", f.nameField.getText());
        assertEquals(Long.valueOf(5), Actions.spinnerValue(new SpinnerNumberModel(Long.valueOf(1), null, null, Long.valueOf(1)), "5"));
        assertEquals(2.5, (Double) Actions.spinnerValue(new SpinnerNumberModel(1.0, 0.0, 9.0, 0.5), "2.5"), 1e-9);
        assertEquals("b", Actions.spinnerValue(new SpinnerListModel(Arrays.asList("a", "b")), "b"));
        assertTrue(Actions.spinnerValue(new SpinnerDateModel(), "2026-11-27") instanceof java.util.Date);
        fails("ITEM_NOT_FOUND", new Body() {
            @Override
            public void run() {
                Actions.spinnerValue(new SpinnerListModel(Arrays.asList("a")), "z");
            }
        });
        fails("INVALID_VALUE", new Body() {
            @Override
            public void run() {
                Actions.setValue(f.spinner, "many");
            }
        });
        fails("UNSUPPORTED_NODE", new Body() {
            @Override
            public void run() {
                Actions.setValue(f.saveButton, "1");
            }
        });
    }

    @Test
    public void checkClicksOnlyWhenTheStateDiffers() {
        final AtomicInteger actions = new AtomicInteger();
        f.newsletter.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                actions.incrementAndGet();
            }
        });
        edt(new Body() {
            @Override
            public void run() {
                Actions.setChecked(f.newsletter, true);
                Actions.setChecked(f.newsletter, false);
            }
        });
        assertFalse(f.newsletter.isSelected());
        assertEquals(1, actions.get());
        final JRadioButton radio = new JRadioButton("r", true);
        javax.swing.ButtonGroup group = new javax.swing.ButtonGroup();
        group.add(radio);
        fails("ACTION_FAILED", new Body() {
            @Override
            public void run() {
                Actions.setChecked(radio, false);
            }
        });
        fails("UNSUPPORTED_NODE", new Body() {
            @Override
            public void run() {
                Actions.setChecked(f.saveButton, true);
            }
        });
    }

    @Test
    public void rowsAndSelectionClearing() {
        edt(new Body() {
            @Override
            public void run() {
                Actions.selectRows(f.list, "0, 1");
                Actions.selectRows(f.table, "0 1");
            }
        });
        assertEquals(2, f.list.getSelectedIndices().length);
        assertEquals(2, f.table.getSelectedRowCount());
        edt(new Body() {
            @Override
            public void run() {
                Actions.clearSelection(f.list);
                Actions.clearSelection(f.table);
                Actions.clearSelection(f.tree);
            }
        });
        assertEquals(-1, f.list.getSelectedIndex());
        fails("ROW_NOT_FOUND", new Body() {
            @Override
            public void run() {
                Actions.selectRows(f.list, "7");
            }
        });
        fails("BAD_REQUEST", new Body() {
            @Override
            public void run() {
                Actions.selectRows(f.list, " ");
            }
        });
    }

    private String sortKeys() {
        java.util.List<String> keys = new java.util.ArrayList<>();
        for (javax.swing.RowSorter.SortKey key : f.table.getRowSorter().getSortKeys()) {
            keys.add(key.getColumn() + " " + key.getSortOrder());
        }
        return keys.toString();
    }

    @Test
    public void tableCellEditSortAndSelect() {
        f.table.setAutoCreateRowSorter(true);
        edt(new Body() {
            @Override
            public void run() {
                TableOps.edit(f.table, params("row", "0", "column", "Qty", "value", "5"));
                TableOps.edit(f.table, params("row", "1", "column", "Paid", "value", "true"));
                TableOps.sort(f.table, params("column", "Order", "order", "descending"));
                assertEquals("#1002", CellText.cellText(f.table, 0, 0));
                TableOps.sort(f.table, params("column", "Qty"));
                assertEquals("like clicks on the headers", "[1 ASCENDING, 0 DESCENDING]", sortKeys());
                TableOps.sort(f.table, params("column", "Order"));
                assertEquals("[0 ASCENDING, 1 ASCENDING]", sortKeys());
                TableOps.sort(f.table, params("column", "0", "order", "UNSORTED"));
                assertEquals("[]", sortKeys());
                TableOps.select(f.table, params("row", "1", "column", "Qty"));
                TableOps.scroll(f.table, params("row", "0"));
            }
        });
        assertEquals("5", String.valueOf(f.table.getModel().getValueAt(0, 1)));
        assertEquals(Boolean.TRUE, f.table.getModel().getValueAt(1, 2));
        assertEquals(1, f.table.getSelectedRow());
        assertEquals(1, f.table.getSelectedColumn());
        fails("ITEM_NOT_FOUND", new Body() {
            @Override
            public void run() {
                TableOps.column(f.table, "Price");
            }
        });
        fails("INVALID_VALUE", new Body() {
            @Override
            public void run() {
                TableOps.sort(f.table, params("column", "Qty", "order", "sideways"));
            }
        });
        fails("UNSUPPORTED_NODE", new Body() {
            @Override
            public void run() {
                TableOps.table(f.list);
            }
        });
    }

    @Test
    public void keyNamesModifiersAndCharacters() {
        assertEquals(KeyEvent.VK_ENTER, InputOps.keyStroke("enter", 0).getKeyCode());
        assertEquals(KeyEvent.VK_ESCAPE, InputOps.keyStroke("ESC", 0).getKeyCode());
        assertEquals(KeyEvent.VK_F2, InputOps.keyStroke("VK_F2", 0).getKeyCode());
        assertEquals(KeyEvent.VK_PAGE_UP, InputOps.keyStroke("PgUp", 0).getKeyCode());
        assertEquals(KeyStroke.getKeyStroke("ctrl shift pressed S"),
                InputOps.keyStroke("S", InputOps.modifiers("CTRL+SHIFT")));
        assertEquals(InputEvent.ALT_DOWN_MASK | InputEvent.META_DOWN_MASK, InputOps.modifiers("alt, cmd"));
        assertEquals('a', InputOps.typedChar(InputOps.keyStroke("A", 0)));
        assertEquals('A', InputOps.typedChar(InputOps.keyStroke("A", InputEvent.SHIFT_DOWN_MASK)));
        assertEquals('7', InputOps.typedChar(InputOps.keyStroke("7", 0)));
        assertEquals('\n', InputOps.typedChar(InputOps.keyStroke("ENTER", 0)));
        assertEquals(KeyEvent.CHAR_UNDEFINED, InputOps.typedChar(InputOps.keyStroke("A", InputEvent.CTRL_DOWN_MASK)));
        assertEquals(KeyEvent.CHAR_UNDEFINED, InputOps.typedChar(InputOps.keyStroke("F5", 0)));
        for (String bad : new String[]{"", "NOPE", "a+b"}) {
            try {
                InputOps.keyStroke(bad, 0);
                fail(bad);
            } catch (SwingPilotException e) {
                assertEquals("INVALID_KEY", e.code);
            }
        }
        try {
            InputOps.modifiers("HYPER");
            fail();
        } catch (SwingPilotException e) {
            assertEquals("INVALID_KEY", e.code);
        }
        try {
            InputOps.button("FOURTH");
            fail();
        } catch (SwingPilotException e) {
            assertEquals("INVALID_VALUE", e.code);
        }
    }

    @Test
    public void sendKeyReachesKeyListenersAndTypesIntoTextFields() {
        edt(new Body() {
            @Override
            public void run() {
                f.nameField.setText("");
                InputOps.sendKey(f.nameField, InputOps.keyStroke("X", InputEvent.SHIFT_DOWN_MASK));
                InputOps.sendKey(f.nameField, InputOps.keyStroke("BACK_SPACE", 0));
                InputOps.sendKey(f.nameField, InputOps.keyStroke("Y", 0));
            }
        });
        assertEquals("y", f.nameField.getText());
    }

    @Test
    public void denyListBlocksComponentsAncestorsTabsAndBindings() {
        DenyList.setDenyPatterns(Arrays.asList("saveButton", "text=Tree", "label=Password", "JSlider"));
        fails("NODE_DENIED", new Body() {
            @Override
            public void run() {
                DenyList.checkDenied("saveButton", f.saveButton);
            }
        });
        fails("NODE_DENIED", new Body() {
            @Override
            public void run() {
                DenyList.checkDenied("password", f.password);
            }
        });
        fails("NODE_DENIED", new Body() {
            @Override
            public void run() {
                DenyList.checkTab(f.tabs, 3);
            }
        });
        fails("NODE_DENIED", new Body() {
            @Override
            public void run() {
                DenyList.checkKey(f.slider, InputOps.keyStroke("RIGHT", 0));
            }
        });
        edt(new Body() {
            @Override
            public void run() {
                DenyList.checkDenied("nameField", f.nameField);
                DenyList.checkTab(f.tabs, 1);
                DenyList.checkKey(f.nameField, InputOps.keyStroke("A", 0));
            }
        });
        // a menu item is denied through its menu
        DenyList.setDenyPatterns(Arrays.asList("text=File"));
        fails("NODE_DENIED", new Body() {
            @Override
            public void run() {
                DenyList.checkDenied("Save item", f.saveItem);
            }
        });
        assertFalse(DenyList.isEmpty());
        for (String bad : new String[]{"#css", "ref=JFrame[0]", "uid=12", " uid=12"}) {
            try {
                DenyList.setDenyPatterns(Collections.singletonList(bad));
                fail(bad);
            } catch (IllegalArgumentException expected) {
                // ok
            }
        }
    }

    @Test
    public void actionChecksVisibilityEnabledAmbiguityAndDenyList() {
        // headless: Selectors find nothing without windows, so Edt.action reports NODE_NOT_FOUND
        try {
            Edt.action("saveButton", null, null, false, false, new Edt.Action() {
                @Override
                public void run(java.awt.Component c) {
                    fail("must not run");
                }
            });
            fail();
        } catch (SwingPilotException e) {
            assertEquals("NODE_NOT_FOUND", e.code);
        }
        assertEquals("done", Edt.idle().get("status"));
        assertEquals("pending", Edt.pending().get("status"));
    }

    private static Map<String, String> params(String... kv) {
        Map<String, String> p = new HashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            p.put(kv[i], kv[i + 1]);
        }
        return p;
    }

    @Test
    public void selectAllAndTreeRows() {
        edt(new Body() {
            @Override
            public void run() {
                Actions.selectAll(f.list);
                Actions.selectAll(f.table);
                Actions.selectAll(f.tree);
                assertEquals(3, f.list.getSelectedIndices().length);
                assertEquals(2, f.table.getSelectedRowCount());
                assertEquals(3, f.tree.getSelectionCount());
                Actions.selectRows(f.tree, "2,0");
                int[] rows = f.tree.getSelectionRows();
                Arrays.sort(rows);
                assertEquals("[0, 2]", Arrays.toString(rows));
                javax.swing.JList<String> empty = new javax.swing.JList<>();
                Actions.selectAll(empty);
                assertTrue(empty.isSelectionEmpty());
            }
        });
        fails("UNSUPPORTED_NODE", new Body() {
            @Override
            public void run() {
                Actions.selectAll(f.saveButton);
            }
        });
        fails("UNSUPPORTED_NODE", new Body() {
            @Override
            public void run() {
                Actions.selectRows(f.saveButton, "0");
            }
        });
    }

    @Test
    public void aRefusedSelectionKeepsTheOldOne() {
        edt(new Body() {
            @Override
            public void run() {
                f.table.setRowSelectionInterval(1, 1);
                f.tree.setSelectionRow(1);
            }
        });
        fails("ROW_NOT_FOUND", new Body() {
            @Override
            public void run() {
                Actions.selectRows(f.table, "0,9");
            }
        });
        fails("ROW_NOT_FOUND", new Body() {
            @Override
            public void run() {
                Actions.selectRows(f.tree, "0,9");
            }
        });
        fails("BAD_REQUEST", new Body() {
            @Override
            public void run() {
                Actions.selectRows(f.table, ",");
            }
        });
        edt(new Body() {
            @Override
            public void run() {
                assertEquals("[1]", Arrays.toString(f.table.getSelectedRows()));
                assertEquals("[1]", Arrays.toString(f.tree.getSelectionRows()));
                f.list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
                f.table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
                f.tree.getSelectionModel().setSelectionMode(TreeSelectionModel.SINGLE_TREE_SELECTION);
                f.list.setSelectedIndex(1);
            }
        });
        fails("INVALID_VALUE", new Body() {
            @Override
            public void run() {
                Actions.selectAll(f.list);
            }
        });
        fails("INVALID_VALUE", new Body() {
            @Override
            public void run() {
                Actions.selectAll(f.table);
            }
        });
        fails("INVALID_VALUE", new Body() {
            @Override
            public void run() {
                Actions.selectAll(f.tree);
            }
        });
        fails("INVALID_VALUE", new Body() {
            @Override
            public void run() {
                Actions.selectRows(f.list, "0,1");
            }
        });
        fails("INVALID_VALUE", new Body() {
            @Override
            public void run() {
                Actions.selectRows(f.tree, "0,1");
            }
        });
        edt(new Body() {
            @Override
            public void run() {
                assertEquals(1, f.list.getSelectedIndex());
                Actions.selectRows(f.list, "2");
                assertEquals(2, f.list.getSelectedIndex());
            }
        });
    }

    @Test
    public void aSingleIntervalControlTakesOnlyAContiguousBlock() {
        edt(new Body() {
            @Override
            public void run() {
                f.list.setSelectionMode(ListSelectionModel.SINGLE_INTERVAL_SELECTION);
                f.table.setSelectionMode(ListSelectionModel.SINGLE_INTERVAL_SELECTION);
                f.tree.getSelectionModel().setSelectionMode(TreeSelectionModel.CONTIGUOUS_TREE_SELECTION);
                Actions.selectRows(f.list, "2,1");
                Actions.selectRows(f.table, "0,1");
                Actions.selectRows(f.tree, "1,2");
                assertEquals("[1, 2]", Arrays.toString(f.list.getSelectedIndices()));
                assertEquals(2, f.table.getSelectedRowCount());
                assertEquals(2, f.tree.getSelectionCount());
            }
        });
        fails("INVALID_VALUE", new Body() {
            @Override
            public void run() {
                Actions.selectRows(f.list, "0,2");
            }
        });
        fails("INVALID_VALUE", new Body() {
            @Override
            public void run() {
                Actions.selectRows(f.tree, "0,2");
            }
        });
        edt(new Body() {
            @Override
            public void run() {
                assertEquals("[1, 2]", Arrays.toString(f.list.getSelectedIndices()));
                Actions.selectAll(f.list);
                assertEquals(3, f.list.getSelectedIndices().length);
            }
        });
    }

    @Test
    public void selectReadsNoMoreEntriesThanItNeeds() {
        final java.util.Set<Integer> read = new java.util.TreeSet<>();
        final JTable table = new JTable(new AbstractTableModel() {
            private static final long serialVersionUID = 1L;

            @Override
            public int getRowCount() {
                return 500;
            }

            @Override
            public int getColumnCount() {
                return 1;
            }

            @Override
            public Object getValueAt(int row, int column) {
                read.add(row);
                return "R" + row;
            }
        });
        edt(new Body() {
            @Override
            public void run() {
                Actions.select(table, null, "400");
                assertEquals(400, table.getSelectedRow());
                assertTrue("rows read: " + read, read.isEmpty());
                Actions.select(table, "R3", null);
                assertEquals(3, table.getSelectedRow());
                assertEquals("[0, 1, 2, 3]", read.toString());
            }
        });
        fails("ROW_NOT_FOUND", new Body() {
            @Override
            public void run() {
                Actions.select(table, null, "500");
            }
        });
        fails("ROW_NOT_FOUND", new Body() {
            @Override
            public void run() {
                Actions.select(table, "R500", null);
            }
        });
        fails("ITEM_NOT_FOUND", new Body() {
            @Override
            public void run() {
                Actions.select(f.list, null, "3");
            }
        });
        fails("ITEM_NOT_FOUND", new Body() {
            @Override
            public void run() {
                Actions.select(f.country, null, "-1");
            }
        });
        fails("TABLE_TOO_SLOW", new Body() {
            @Override
            public void run() {
                Actions.selectRow(table, "R9", null, new RowSearch(System.nanoTime() - 1));
            }
        });
        edt(new Body() {
            @Override
            public void run() {
                assertEquals("a search that ran out of time changes nothing", 3, table.getSelectedRow());
            }
        });
    }

    @Test
    public void aHiddenRootIsNoTreeItem() {
        edt(new Body() {
            @Override
            public void run() {
                f.tree.setRootVisible(false);
                f.tree.clearSelection();
            }
        });
        fails("TREE_ITEM_NOT_FOUND", new Body() {
            @Override
            public void run() {
                Actions.select(f.tree, "Root", null);
            }
        });
        fails("TREE_ITEM_NOT_FOUND", new Body() {
            @Override
            public void run() {
                Actions.setExpanded(f.tree, "Root", null, false);
            }
        });
        fails("TREE_ITEM_NOT_FOUND", new Body() {
            @Override
            public void run() {
                Actions.setExpanded(f.tree, "Root > ", null, false);
            }
        });
        edt(new Body() {
            @Override
            public void run() {
                assertTrue(f.tree.isSelectionEmpty());
                assertEquals(2, f.tree.getRowCount());
                Actions.setExpanded(f.tree, "Child", null, false);
                Actions.select(f.tree, "Root > Child > Leaf", null);
                assertEquals("Leaf", f.tree.getSelectionPath().getLastPathComponent().toString());
                // a node below the hidden root may have its name
                DefaultTreeModel model = (DefaultTreeModel) f.tree.getModel();
                model.insertNodeInto(new DefaultMutableTreeNode("Root"), (DefaultMutableTreeNode) model.getRoot(), 1);
                Actions.setExpanded(f.tree, "Child", null, false);
                Actions.select(f.tree, "Root", null);
                assertEquals(2, f.tree.getSelectionPath().getPathCount());
            }
        });
    }

    @Test
    public void hiddenTreeItemsAreFoundByWhatTheRendererShows() {
        edt(new Body() {
            @Override
            public void run() {
                f.tree.setCellRenderer(new DefaultTreeCellRenderer() {
                    private static final long serialVersionUID = 1L;

                    @Override
                    public java.awt.Component getTreeCellRendererComponent(javax.swing.JTree tree, Object value, boolean selected,
                            boolean expanded, boolean leaf, int row, boolean focus) {
                        super.getTreeCellRendererComponent(tree, value, selected, expanded, leaf, row, focus);
                        setText("<" + value + ">");
                        return this;
                    }
                });
                Actions.treeAction(f.tree, params("action", "collapseAll"));
                Actions.select(f.tree, "<Leaf>", null);
                assertEquals("Leaf", f.tree.getSelectionPath().getLastPathComponent().toString());
                Actions.treeAction(f.tree, params("action", "collapseAll"));
                Actions.select(f.tree, "<Child> > <Leaf>", null);
                assertEquals("Leaf", f.tree.getSelectionPath().getLastPathComponent().toString());
                Actions.treeAction(f.tree, params("action", "collapseAll"));
                Actions.select(f.tree, "Leaf", null);
                assertEquals("Leaf", f.tree.getSelectionPath().getLastPathComponent().toString());
            }
        });
    }

    @Test
    public void expandAnswersWhatHappened() {
        edt(new Body() {
            @Override
            public void run() {
                Map<String, Object> child = Actions.setExpanded(f.tree, "Child", null, false);
                assertEquals("Child", child.get("item"));
                assertEquals(false, child.get("expanded"));
                assertEquals(2, child.get("visibleRows"));
                assertFalse(child.containsKey("warning"));
                Map<String, Object> leaf = Actions.treeAction(f.tree, params("action", "expand", "value", "Leaf"));
                assertEquals(false, leaf.get("expanded"));
                assertTrue(leaf.toString(), String.valueOf(leaf.get("warning")).startsWith("NO_CHILDREN"));
                assertTrue(Actions.treeAction(f.tree, params("action", "expandAll")).isEmpty());
            }
        });
        final javax.swing.event.TreeWillExpandListener veto = new javax.swing.event.TreeWillExpandListener() {
            @Override
            public void treeWillExpand(javax.swing.event.TreeExpansionEvent e) throws javax.swing.tree.ExpandVetoException {
                throw new javax.swing.tree.ExpandVetoException(e);
            }

            @Override
            public void treeWillCollapse(javax.swing.event.TreeExpansionEvent e) throws javax.swing.tree.ExpandVetoException {
                throw new javax.swing.tree.ExpandVetoException(e);
            }
        };
        edt(new Body() {
            @Override
            public void run() {
                f.tree.addTreeWillExpandListener(veto);
            }
        });
        fails("ACTION_FAILED", new Body() {
            @Override
            public void run() {
                Actions.setExpanded(f.tree, "Child", null, false);
            }
        });
        edt(new Body() {
            @Override
            public void run() {
                f.tree.removeTreeWillExpandListener(veto);
                Actions.setExpanded(f.tree, "Child", null, false);
                f.tree.addTreeWillExpandListener(veto);
            }
        });
        fails("ACTION_FAILED", new Body() {
            @Override
            public void run() {
                Actions.setExpanded(f.tree, "Child", null, true);
            }
        });
    }

    @Test
    public void aNodeThatLoadsItsChildrenOnExpansionExpands() {
        final DefaultMutableTreeNode root = new DefaultMutableTreeNode("Root");
        final DefaultMutableTreeNode lazy = new DefaultMutableTreeNode("Lazy");
        root.add(lazy);
        final DefaultTreeModel model = new DefaultTreeModel(root, true);
        final javax.swing.JTree tree = new javax.swing.JTree(model);
        tree.addTreeWillExpandListener(new javax.swing.event.TreeWillExpandListener() {
            @Override
            public void treeWillExpand(javax.swing.event.TreeExpansionEvent e) {
                if (lazy.getChildCount() == 0) {
                    model.insertNodeInto(new DefaultMutableTreeNode("Loaded", false), lazy, 0);
                }
            }

            @Override
            public void treeWillCollapse(javax.swing.event.TreeExpansionEvent e) {
                // nothing to load
            }
        });
        edt(new Body() {
            @Override
            public void run() {
                Map<String, Object> r = Actions.setExpanded(tree, "Lazy", null, true);
                assertEquals(true, r.get("expanded"));
                assertEquals(3, r.get("visibleRows"));
                assertFalse(r.containsKey("warning"));
            }
        });
    }
}
