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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.awt.Component;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.AbstractCellEditor;
import javax.swing.AbstractListModel;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JTable;
import javax.swing.JTree;
import javax.swing.table.TableCellEditor;
import javax.swing.table.TableCellRenderer;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeCellRenderer;
import javax.swing.tree.DefaultTreeModel;
import javax.swing.tree.TreePath;
import org.junit.Test;

/** Lookups in models that are large or load their data on access, and texts of password cell editors. */
public class LazyModelsTest {

    /** Shows "Customer (12)" for the node "Customer", and is slow for every other node, as a database is. */
    private static JTree slowTree(final int siblings, final AtomicInteger loaded, final String shownLater) {
        final DefaultMutableTreeNode root = new DefaultMutableTreeNode("Root");
        root.add(new DefaultMutableTreeNode("Customer"));
        for (int i = 0; i < siblings; i++) {
            root.add(new DefaultMutableTreeNode("Other " + i));
        }
        JTree tree = new JTree(new DefaultTreeModel(root) {
            private static final long serialVersionUID = 1L;

            @Override
            public int getChildCount(Object parent) {
                if (parent != root && loaded != null) {
                    loaded.incrementAndGet();
                    try {
                        Thread.sleep(10);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                }
                return super.getChildCount(parent);
            }
        });
        tree.setCellRenderer(new DefaultTreeCellRenderer() {
            private static final long serialVersionUID = 1L;

            @Override
            public Component getTreeCellRendererComponent(JTree t, Object value, boolean selected, boolean expanded,
                    boolean leaf, int row, boolean focus) {
                String text = String.valueOf(value);
                text = text.equals("Customer") ? "Customer (12)" : text.equals(shownLater) ? "Customer" : text;
                return super.getTreeCellRendererComponent(t, text, selected, expanded, leaf, row, focus);
            }
        });
        tree.collapseRow(0);
        return tree;
    }

    private static TreePath customer(final JTree tree) {
        return Edt.query(new Callable<TreePath>() {
            @Override
            public TreePath call() {
                return Actions.treePath(tree, "Customer", null);
            }
        });
    }

    @Test
    public void aTreeIsNotLoadedCompletelyAfterAMatchByOwnText() {
        AtomicInteger loaded = new AtomicInteger();
        TreePath path = customer(slowTree(500, loaded, null));
        assertEquals("Customer", path.getLastPathComponent().toString());
        assertTrue("children of " + loaded + " nodes were loaded", loaded.get() < 100);
    }

    @Test
    public void aNodeThatShowsTheValueStillWins() {
        assertEquals("Other 7", customer(slowTree(20, null, "Other 7")).getLastPathComponent().toString());
    }

    @Test
    public void scrollingToAListItemReadsNoItemsBehindIt() {
        final AtomicInteger last = new AtomicInteger();
        final JList<String> list = new JList<>(new AbstractListModel<String>() {
            private static final long serialVersionUID = 1L;

            @Override
            public int getSize() {
                return 200000;
            }

            @Override
            public String getElementAt(int index) {
                last.set(Math.max(last.get(), index));
                return "Item " + index;
            }
        });
        list.setFixedCellHeight(16);
        list.setFixedCellWidth(100);
        int index = Edt.query(new Callable<Integer>() {
            @Override
            public Integer call() {
                last.set(0);
                return Actions.listIndex(list, "Item 3", null);
            }
        });
        assertEquals(3, index);
        assertEquals(3, last.get());
    }

    private static final class LabelEditor extends AbstractCellEditor implements TableCellEditor {
        private static final long serialVersionUID = 1L;
        private final JLabel label = new JLabel();
        private final JPanel panel = new JPanel();

        LabelEditor() {
            panel.add(label);
        }

        @Override
        public Component getTableCellEditorComponent(JTable table, Object value, boolean selected, int row, int column) {
            label.setText(String.valueOf(value));
            return panel;
        }

        @Override
        public Object getCellEditorValue() {
            return label.getText();
        }
    }

    @Test
    public void theViewDoesNotNameTheEditorOfAPasswordCellByItsText() {
        final JTable table = new JTable(new Object[][]{{"s3cret"}}, new Object[]{"Code"});
        final LabelEditor editor = new LabelEditor();
        table.getColumnModel().getColumn(0).setCellEditor(editor);
        Edt.query(new Callable<Object>() {
            @Override
            public Object call() {
                assertTrue(table.editCellAt(0, 0));
                assertSame(table, editor.panel.getParent());
                editor.label.getAccessibleContext().setAccessibleName("Code s3cret");
                assertEquals("an ordinary cell", "Code s3cret", NodeInfo.ownAccessibleName(editor.label));
                table.getColumnModel().getColumn(0).setCellRenderer(new TableCellRenderer() {
                    @Override
                    public Component getTableCellRendererComponent(JTable t, Object value, boolean selected,
                            boolean focus, int row, int column) {
                        return new JPasswordField(String.valueOf(value));
                    }
                });
                assertNull(NodeInfo.ownAccessibleName(editor.label));
                return null;
            }
        });
    }
}
