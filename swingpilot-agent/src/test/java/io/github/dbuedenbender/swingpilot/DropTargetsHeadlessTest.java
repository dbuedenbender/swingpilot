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

import org.junit.Test;

import java.awt.Rectangle;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.Callable;

import javax.swing.DefaultListModel;
import javax.swing.DropMode;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JTable;
import javax.swing.JTree;
import javax.swing.table.DefaultTableModel;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeModel;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** Content-addressed list, table and tree drag points run without a window (headless). */
public class DropTargetsHeadlessTest {

    private static Map<String, String> params(String... pairs) {
        Map<String, String> p = new LinkedHashMap<>();
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            p.put(pairs[i], pairs[i + 1]);
        }
        return p;
    }

    private interface Body {
        void run() throws Exception;
    }

    private static void edt(final Body body) {
        Edt.query(new Callable<Object>() {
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
            assertEquals(code, e.code);
        }
    }

    private static JList<String> list(DropMode mode) {
        DefaultListModel<String> model = new DefaultListModel<>();
        model.addElement("One");
        model.addElement("Two");
        model.addElement("Three");
        JList<String> list = new JList<>(model);
        list.setName("list");
        list.setSize(200, 90);
        list.setDropMode(mode);
        return list;
    }

    private static JTable table(DropMode mode) {
        DefaultTableModel model = new DefaultTableModel(new Object[][]{{"A", "1"}, {"B", "2"}},
                new Object[]{"Key", "Value"});
        JTable table = new JTable(model);
        table.setName("table");
        table.setSize(300, 120);
        table.setDropMode(mode);
        return table;
    }

    private static JTree tree(DropMode mode) {
        DefaultMutableTreeNode root = new DefaultMutableTreeNode("Root");
        DefaultMutableTreeNode folder = new DefaultMutableTreeNode("Folder");
        folder.add(new DefaultMutableTreeNode("A"));
        folder.add(new DefaultMutableTreeNode("B"));
        root.add(folder);
        root.add(new DefaultMutableTreeNode("Other"));
        JTree tree = new JTree(new DefaultTreeModel(root));
        tree.setName("tree");
        tree.setSize(260, 180);
        tree.setDropMode(mode);
        tree.expandRow(0);
        tree.expandRow(1);
        return tree;
    }

    @Test
    public void listItemsResolveOnAndBetween() {
        edt(new Body() {
            @Override
            public void run() {
                JList<String> list = list(DropMode.ON_OR_INSERT);
                Rectangle two = list.getCellBounds(1, 1);
                InputOps.DragPoint on = InputOps.dragPoint(list,
                        params("targetValue", "Two"), false);
                assertEquals(1, ((Number) on.location.get("index")).intValue());
                assertEquals("Two", on.location.get("value"));
                assertEquals("on", on.location.get("position"));
                assertEquals(Boolean.FALSE, on.location.get("insert"));
                assertEquals(1, ((Number) on.location.get("insertIndex")).intValue());
                assertTrue("point in cell", two.contains(on.x, on.y));

                InputOps.DragPoint before = InputOps.dragPoint(list,
                        params("targetValue", "Two", "targetPosition", "before"), false);
                assertEquals(Boolean.TRUE, before.location.get("insert"));
                assertEquals(1, ((Number) before.location.get("insertIndex")).intValue());
                assertEquals(two.y, before.y);

                InputOps.DragPoint between = InputOps.dragPoint(list,
                        params("targetIndex", "2", "targetPosition", "between"), false);
                assertEquals("before", between.location.get("position"));
                assertEquals(2, ((Number) between.location.get("index")).intValue());
                assertEquals(two.x + two.width / 2, before.x);

                InputOps.DragPoint after = InputOps.dragPoint(list,
                        params("targetValue", "Three", "targetPosition", "after"), false);
                assertEquals(Boolean.TRUE, after.location.get("insert"));
                assertEquals(3, ((Number) after.location.get("insertIndex")).intValue());
                Rectangle three = list.getCellBounds(2, 2);
                assertEquals(three.y + three.height - 1, after.y);

                InputOps.DragPoint source = InputOps.dragPoint(list,
                        params("sourceValue", "Two"), true);
                assertEquals("listItem", source.location.get("kind"));
                assertEquals(1, ((Number) source.location.get("index")).intValue());
                InputOps.DragPoint sourceAlias = InputOps.dragPoint(list,
                        params("value", "One"), true);
                assertEquals(0, ((Number) sourceAlias.location.get("index")).intValue());
                assertEquals("Two", InputOps.dragPoint(list, params("targetPosition", "item",
                        "targetValue", "Two"), false).location.get("value"));
                assertEquals("before", InputOps.dragPoint(list, params("targetPosition", "above",
                        "targetValue", "Two"), false).location.get("position"));
            }
        });
    }

    @Test
    public void listHorizontalWrapAndErrors() {
        edt(new Body() {
            @Override
            public void run() {
                final JList<String> list = list(DropMode.ON_OR_INSERT);
                list.setLayoutOrientation(JList.HORIZONTAL_WRAP);
                list.setSize(120, 120);
                InputOps.DragPoint before = InputOps.dragPoint(list,
                        params("targetValue", "Two", "targetPosition", "before"), false);
                Rectangle two = list.getCellBounds(1, 1);
                assertEquals(two.x, before.x);
                InputOps.DragPoint after = InputOps.dragPoint(list,
                        params("targetValue", "One", "targetPosition", "after"), false);
                Rectangle one = list.getCellBounds(0, 0);
                assertEquals(one.x + Math.max(0, one.width - 1), after.x);
            }
        });
        final JList<String> onOnly = new JList<>();
        edt(new Body() {
            @Override
            public void run() {
                final JList<String> list = list(DropMode.ON);
                fails(Codes.UNSUPPORTED_ACTION, new Body() {
                    @Override
                    public void run() {
                        InputOps.dragPoint(list,
                                params("targetValue", "Two", "targetPosition", "before"), false);
                    }
                });
                final JList<String> insertOnly = list(DropMode.INSERT);
                fails(Codes.UNSUPPORTED_ACTION, new Body() {
                    @Override
                    public void run() {
                        InputOps.dragPoint(insertOnly, params("targetValue", "Two"), false);
                    }
                });
                fails(Codes.ITEM_NOT_FOUND, new Body() {
                    @Override
                    public void run() {
                        InputOps.dragPoint(list, params("targetValue", "Nope"), false);
                    }
                });
                fails(Codes.ITEM_NOT_FOUND, new Body() {
                    @Override
                    public void run() {
                        InputOps.dragPoint(list, params("targetIndex", "9"), false);
                    }
                });
            }
        });
    }

    @Test
    public void tableCellsAndRowsResolveOnAndBetween() {
        edt(new Body() {
            @Override
            public void run() {
                JTable table = table(DropMode.ON_OR_INSERT);
                Rectangle cell = table.getCellRect(1, 1, false);
                InputOps.DragPoint on = InputOps.dragPoint(table,
                        params("targetRow", "Key=B", "targetColumn", "Value"), false);
                assertEquals("tableCell", on.location.get("kind"));
                assertEquals(1, ((Number) on.location.get("row")).intValue());
                assertEquals("Value", on.location.get("column"));
                assertEquals("2", on.location.get("value"));
                assertEquals(Boolean.FALSE, on.location.get("insert"));
                assertEquals(1, ((Number) on.location.get("insertIndex")).intValue());
                assertTrue(cell.contains(on.x, on.y));

                InputOps.DragPoint before = InputOps.dragPoint(table,
                        params("targetRow", "Key=B", "targetColumn", "Value", "targetPosition", "before"), false);
                assertEquals(Boolean.TRUE, before.location.get("insert"));
                assertEquals(1, ((Number) before.location.get("insertIndex")).intValue());
                assertEquals(cell.y, before.y);

                InputOps.DragPoint after = InputOps.dragPoint(table,
                        params("targetRow", "Key=A", "targetPosition", "after"), false);
                assertEquals(Boolean.TRUE, after.location.get("insert"));
                assertEquals(1, ((Number) after.location.get("insertIndex")).intValue());
                Rectangle first = table.getCellRect(0, 0, false);
                assertEquals(first.y + Math.max(0, first.height - 1), after.y);

                InputOps.DragPoint source = InputOps.dragPoint(table,
                        params("row", "Key=B", "column", "Key"), true);
                assertEquals("tableCell", source.location.get("kind"));
                assertEquals(1, ((Number) source.location.get("row")).intValue());
                assertEquals("B", source.location.get("value"));
                assertEquals("after", InputOps.dragPoint(table,
                        params("targetRow", "Key=A", "targetPosition", "below"), false).location.get("position"));
            }
        });
        final JTable onOnly = new JTable();
        edt(new Body() {
            @Override
            public void run() {
                final JTable table = table(DropMode.ON);
                fails(Codes.UNSUPPORTED_ACTION, new Body() {
                    @Override
                    public void run() {
                        InputOps.dragPoint(table,
                                params("targetRow", "Key=B", "targetPosition", "before"), false);
                    }
                });
                final JTable insertRows = table(DropMode.INSERT_ROWS);
                fails(Codes.UNSUPPORTED_ACTION, new Body() {
                    @Override
                    public void run() {
                        InputOps.dragPoint(insertRows, params("targetRow", "Key=B"), false);
                    }
                });
                final JTable insertCols = table(DropMode.INSERT_COLS);
                fails(Codes.UNSUPPORTED_ACTION, new Body() {
                    @Override
                    public void run() {
                        InputOps.dragPoint(insertCols,
                                params("targetRow", "Key=B", "targetPosition", "before"), false);
                    }
                });
                InputOps.DragPoint rowsBetween = InputOps.dragPoint(insertRows,
                        params("targetRow", "Key=B", "targetPosition", "before"), false);
                assertEquals(Boolean.TRUE, rowsBetween.location.get("insert"));
                InputOps.DragPoint rowsAfter = InputOps.dragPoint(insertRows,
                        params("targetRow", "Key=B", "targetPosition", "after"), false);
                assertEquals(2, ((Number) rowsAfter.location.get("insertIndex")).intValue());
            }
        });
    }

    @Test
    public void treeNodesAndChildPathsResolveOnAndBetween() {
        edt(new Body() {
            @Override
            public void run() {
                JTree tree = tree(DropMode.ON_OR_INSERT);
                InputOps.DragPoint on = InputOps.dragPoint(tree,
                        params("targetNode", "Root > Folder"), false);
                assertEquals("treeNode", on.location.get("kind"));
                assertEquals("Root > Folder", on.location.get("path"));
                assertEquals("on", on.location.get("position"));
                assertEquals(Boolean.FALSE, on.location.get("insert"));
                Rectangle folderBounds = tree.getPathBounds(tree.getPathForRow(1));
                assertEquals(folderBounds.y + folderBounds.height / 2, on.y);

                InputOps.DragPoint before = InputOps.dragPoint(tree,
                        params("targetNode", "Root > Folder > B", "targetPosition", "before"), false);
                assertEquals(Boolean.TRUE, before.location.get("insert"));
                assertEquals("Root > Folder", before.location.get("parent"));
                assertEquals(1, ((Number) before.location.get("insertIndex")).intValue());
                Rectangle bBounds = tree.getPathBounds(tree.getPathForRow(3));
                assertEquals(bBounds.y, before.y);

                InputOps.DragPoint after = InputOps.dragPoint(tree,
                        params("targetNode", "Root > Folder > A", "targetPosition", "after"), false);
                assertEquals("Root > Folder", after.location.get("parent"));
                assertEquals(1, ((Number) after.location.get("insertIndex")).intValue());
                Rectangle aBounds = tree.getPathBounds(tree.getPathForRow(2));
                assertEquals(aBounds.y + aBounds.height - 1, after.y);

                InputOps.DragPoint byIndex = InputOps.dragPoint(tree,
                        params("targetIndex", "2"), false);
                assertEquals("Root > Folder > A", byIndex.location.get("path"));
                InputOps.DragPoint source = InputOps.dragPoint(tree,
                        params("treeNode", "Root > Folder > B"), true);
                assertEquals("Root > Folder > B", source.location.get("path"));
            }
        });
        final JTree root = new JTree();
        edt(new Body() {
            @Override
            public void run() {
                final JTree onOnly = tree(DropMode.ON);
                fails(Codes.UNSUPPORTED_ACTION, new Body() {
                    @Override
                    public void run() {
                        InputOps.dragPoint(onOnly,
                                params("targetNode", "Root > Folder > B", "targetPosition", "before"), false);
                    }
                });
                final JTree insertOnly = tree(DropMode.INSERT);
                fails(Codes.UNSUPPORTED_ACTION, new Body() {
                    @Override
                    public void run() {
                        InputOps.dragPoint(insertOnly, params("targetNode", "Root > Folder"), false);
                    }
                });
                fails(Codes.TREE_ITEM_NOT_FOUND, new Body() {
                    @Override
                    public void run() {
                        InputOps.dragPoint(onOnly, params("targetNode", "Missing"), false);
                    }
                });
            }
        });
    }

    @Test
    public void invalidPositionsAndTargetsAreRejected() {
        final JPanel panel = new JPanel();
        panel.setSize(100, 100);
        edt(new Body() {
            @Override
            public void run() {
                fails(Codes.INVALID_VALUE, new Body() {
                    @Override
                    public void run() {
                        InputOps.dragPoint(panel, params("targetPosition", "before"), false);
                    }
                });
                fails(Codes.INVALID_VALUE, new Body() {
                    @Override
                    public void run() {
                        InputOps.dragPoint(panel, params("targetPosition", "sideways"), false);
                    }
                });
            }
        });
    }
}
