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
import org.junit.AfterClass;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Test;
import org.junit.experimental.categories.Category;

import java.awt.Dimension;
import java.awt.EventQueue;
import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.StringSelection;
import java.awt.datatransfer.Transferable;
import java.util.Map;
import java.util.concurrent.Callable;
import javax.swing.DefaultListModel;
import javax.swing.DropMode;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTree;
import javax.swing.TransferHandler;
import javax.swing.table.DefaultTableModel;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeModel;
import javax.swing.tree.TreePath;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeFalse;

/**
 * Lists, tables and trees as content-addressed drop targets: dropping on an item, cell or node and between
 * items, rows or child nodes, for copy and move, including target positions outside the visible area.
 */
@Category(UiTest.class)
public class DropTargetsUiTest {

    private static final int COPY_OR_MOVE = TransferHandler.COPY | TransferHandler.MOVE;

    private static JFrame frame;
    private static JFrame other;
    private static DefaultListModel<String> sourceModel;
    private static JList<String> source;
    private static SourceHandler sourceHandler;

    private static DefaultListModel<String> listModel;
    private static JList<String> list;
    private static ListHandler listHandler;

    private static DefaultTableModel tableModel;
    private static JTable table;
    private static TableHandler tableHandler;

    private static DefaultTreeModel treeModel;
    private static DefaultMutableTreeNode treeRoot;
    private static JTree tree;
    private static TreeHandler treeHandler;

    @BeforeClass
    public static void showWindow() throws Exception {
        assumeFalse("needs a display; run with -Dtest.headless=false", GraphicsEnvironment.isHeadless());
        EventQueue.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                frame = new JFrame("Drop Targets UI Test");
                JPanel content = new JPanel(null);
                content.setName("dropTargetsRoot");

                sourceModel = new DefaultListModel<>();
                source = new JList<>(sourceModel);
                source.setName("dropSource");
                source.setDragEnabled(true);
                sourceHandler = new SourceHandler(sourceModel);
                source.setTransferHandler(sourceHandler);
                addScroll(content, source, 10, 10, 160, 120);

                listModel = new DefaultListModel<>();
                list = new JList<>(listModel);
                list.setName("dropList");
                list.setDropMode(DropMode.ON_OR_INSERT);
                listHandler = new ListHandler(listModel);
                list.setTransferHandler(listHandler);
                addScroll(content, list, 200, 10, 160, 120);

                tableModel = new DefaultTableModel(new Object[][]{{"A", "1"}, {"B", "2"}},
                        new Object[]{"Key", "Value"});
                table = new JTable(tableModel);
                table.setName("dropTable");
                table.setDropMode(DropMode.ON_OR_INSERT);
                tableHandler = new TableHandler(tableModel);
                table.setTransferHandler(tableHandler);
                JScrollPane tableScroll = new JScrollPane(table);
                tableScroll.setBounds(390, 10, 260, 120);
                content.add(tableScroll);

                treeModel = new DefaultTreeModel(new DefaultMutableTreeNode("Root"));
                tree = new JTree(treeModel);
                tree.setName("dropTree");
                tree.setDropMode(DropMode.ON_OR_INSERT);
                treeHandler = new TreeHandler(treeModel, tree);
                tree.setTransferHandler(treeHandler);
                JScrollPane treeScroll = new JScrollPane(tree);
                treeScroll.setBounds(10, 150, 300, 220);
                content.add(treeScroll);

                frame.setContentPane(content);
                frame.setSize(700, 420);
                frame.setVisible(true);
                frame.validate();

                other = new JFrame("Drop Targets Background Window");
                other.setName("dropOtherWindow");
                other.getContentPane().add(new JLabel("In front"));
                other.setSize(180, 80);
                other.setLocation(frame.getX() + 30, frame.getY() + 30);
                other.setVisible(true);
                other.toFront();
                other.requestFocus();
            }
        });
    }

    private static void addScroll(JPanel content, JComponent view, int x, int y, int w, int h) {
        JScrollPane scroll = new JScrollPane(view);
        scroll.setBounds(x, y, w, h);
        content.add(scroll);
    }

    @AfterClass
    public static void close() throws Exception {
        EventQueue.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                if (other != null) {
                    other.dispose();
                }
                if (frame != null) {
                    frame.dispose();
                }
            }
        });
    }

    @Before
    public void start() throws Exception {
        SwingPilotServer.start(0, "none");
        reset();
        EventQueue.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                other.toFront();
                other.requestFocus();
            }
        });
    }

    @After
    public void stop() throws Exception {
        SwingPilotServer.stop();
    }

    private static void reset() throws Exception {
        EventQueue.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                sourceModel.clear();
                sourceModel.addElement("Alpha");
                sourceModel.addElement("Beta");
                sourceModel.addElement("Gamma");
                source.setSelectedIndex(0);
                sourceHandler.reset();

                listModel.clear();
                listModel.addElement("One");
                listModel.addElement("Two");
                listModel.addElement("Three");
                list.setDropMode(DropMode.ON_OR_INSERT);
                listHandler.reset();

                tableModel.setDataVector(new Object[][]{{"A", "1"}, {"B", "2"}},
                        new Object[]{"Key", "Value"});
                table.setDropMode(DropMode.ON_OR_INSERT);
                tableHandler.reset();

                treeRoot = new DefaultMutableTreeNode("Root");
                DefaultMutableTreeNode folder = new DefaultMutableTreeNode("Folder");
                folder.add(new DefaultMutableTreeNode("A"));
                folder.add(new DefaultMutableTreeNode("B"));
                treeRoot.add(folder);
                treeRoot.add(new DefaultMutableTreeNode("Other"));
                treeModel.setRoot(treeRoot);
                tree.expandRow(0);
                tree.expandRow(1);
                treeHandler.reset();
            }
        });
    }

    private static Map<?, ?> drag(String form) throws Exception {
        RawHttp r = RawHttp.post("/drag", form, "X-SwingPilot-Client: test");
        assertEquals(form + " -> " + r, 200, r.status);
        return (Map<?, ?>) Json.parse(r.body);
    }

    private static java.util.List<?> listItems(final JList<?> target) throws Exception {
        return Edt.query(new Callable<java.util.List<?>>() {
            @Override
            public java.util.List<?> call() {
                java.util.List<Object> out = new java.util.ArrayList<>();
                for (int i = 0; i < target.getModel().getSize(); i++) {
                    out.add(target.getModel().getElementAt(i));
                }
                return out;
            }
        });
    }

    private static String cell(final JTable target, final int row, final int column) throws Exception {
        return Edt.query(new Callable<String>() {
            @Override
            public String call() {
                Object value = target.getValueAt(row, column);
                return value == null ? "" : String.valueOf(value);
            }
        });
    }

    private static int tableRows(final JTable target) throws Exception {
        return Edt.query(new Callable<Integer>() {
            @Override
            public Integer call() {
                return Integer.valueOf(target.getRowCount());
            }
        }).intValue();
    }

    private static java.util.List<String> folderChildren() throws Exception {
        return Edt.query(new Callable<java.util.List<String>>() {
            @Override
            public java.util.List<String> call() {
                DefaultMutableTreeNode folder = (DefaultMutableTreeNode) treeRoot.getChildAt(0);
                java.util.List<String> out = new java.util.ArrayList<>();
                for (int i = 0; i < folder.getChildCount(); i++) {
                    out.add(String.valueOf(folder.getChildAt(i)));
                }
                return out;
            }
        });
    }

    private static void assertLocation(Map<?, ?> result, String kind, boolean insert) {
        Map<?, ?> location = (Map<?, ?>) result.get("targetLocation");
        assertEquals("targetLocation " + result, kind, location.get("kind"));
        assertEquals("targetLocation " + result, Boolean.valueOf(insert), location.get("insert"));
    }

    private static int intField(Map<?, ?> result, String key) {
        return ((Number) ((Map<?, ?>) result.get("targetLocation")).get(key)).intValue();
    }

    private static void assertVisiblePoint(final JComponent target, final Point point) throws Exception {
        Boolean visible = Edt.query(new Callable<Boolean>() {
            @Override
            public Boolean call() {
                return Boolean.valueOf(target.getVisibleRect().contains(point));
            }
        });
        assertTrue("drop point " + point + " is not in the visible area of " + target.getName(), visible.booleanValue());
    }

    // ---------------------------------------------------------------- list

    @Test
    public void listCopyOnItemReplacesTheTargetItem() throws Exception {
        Map<?, ?> r = drag("source=dropSource&target=dropList&sourceValue=Alpha&targetValue=Two&action=copy");
        assertEquals(Boolean.TRUE, r.get("accepted"));
        assertEquals("copy", r.get("action"));
        assertEquals("copy", r.get("exportDone"));
        assertLocation(r, "listItem", false);
        assertEquals(java.util.Arrays.asList("One", "Alpha", "Three"), listItems(list));
        assertEquals(java.util.Arrays.asList("Alpha", "Beta", "Gamma"), listItems(source));
        assertFalse(listHandler.lastInsert);
        assertEquals(1, listHandler.lastIndex);
        assertEquals(TransferHandler.COPY, sourceHandler.exportAction);
    }

    @Test
    public void listMoveOnItemReplacesTheTargetItemAndRemovesTheSourceItem() throws Exception {
        Map<?, ?> r = drag("source=dropSource&target=dropList&sourceValue=Alpha&targetValue=Two&action=move");
        assertEquals(Boolean.TRUE, r.get("accepted"));
        assertEquals("move", r.get("action"));
        assertEquals("move", r.get("exportDone"));
        assertLocation(r, "listItem", false);
        assertEquals(java.util.Arrays.asList("One", "Alpha", "Three"), listItems(list));
        assertEquals(java.util.Arrays.asList("Beta", "Gamma"), listItems(source));
        assertFalse(listHandler.lastInsert);
        assertEquals(1, listHandler.lastIndex);
        assertEquals(TransferHandler.MOVE, sourceHandler.exportAction);
    }

    @Test
    public void listCopyBetweenItemsInsertsAtTheBoundary() throws Exception {
        Map<?, ?> r = drag("source=dropSource&target=dropList&sourceValue=Alpha&targetValue=Two"
                + "&targetPosition=between&action=copy");
        assertEquals(Boolean.TRUE, r.get("accepted"));
        assertEquals("copy", r.get("action"));
        assertLocation(r, "listItem", true);
        assertEquals(1, intField(r, "insertIndex"));
        assertEquals(java.util.Arrays.asList("One", "Alpha", "Two", "Three"), listItems(list));
        assertEquals(java.util.Arrays.asList("Alpha", "Beta", "Gamma"), listItems(source));
        assertTrue(listHandler.lastInsert);
        assertEquals(1, listHandler.lastIndex);
    }

    @Test
    public void listMoveBetweenItemsInsertsAfterTheTargetAndRemovesTheSourceItem() throws Exception {
        Map<?, ?> r = drag("source=dropSource&target=dropList&sourceValue=Alpha&targetValue=Three"
                + "&targetPosition=after&action=move");
        assertEquals(Boolean.TRUE, r.get("accepted"));
        assertEquals("move", r.get("action"));
        assertEquals("move", r.get("exportDone"));
        assertLocation(r, "listItem", true);
        assertEquals(3, intField(r, "insertIndex"));
        assertEquals(java.util.Arrays.asList("One", "Two", "Three", "Alpha"), listItems(list));
        assertEquals(java.util.Arrays.asList("Beta", "Gamma"), listItems(source));
        assertTrue(listHandler.lastInsert);
        assertEquals(3, listHandler.lastIndex);
    }

    // ---------------------------------------------------------------- table

    @Test
    public void tableCopyOnCellSetsTheCellValue() throws Exception {
        Map<?, ?> r = drag("source=dropSource&target=dropTable&sourceValue=Alpha"
                + "&targetRow=Key=B&targetColumn=Value&action=copy");
        assertEquals(Boolean.TRUE, r.get("accepted"));
        assertEquals("copy", r.get("action"));
        assertEquals("copy", r.get("exportDone"));
        assertLocation(r, "tableCell", false);
        assertEquals("B", cell(table, 1, 0));
        assertEquals("Alpha", cell(table, 1, 1));
        assertEquals(java.util.Arrays.asList("Alpha", "Beta", "Gamma"), listItems(source));
        assertFalse(tableHandler.lastInsertRow);
        assertEquals(1, tableHandler.lastRow);
        assertEquals(1, tableHandler.lastColumn);
    }

    @Test
    public void tableMoveOnCellSetsTheCellValueAndRemovesTheSourceItem() throws Exception {
        Map<?, ?> r = drag("source=dropSource&target=dropTable&sourceValue=Alpha"
                + "&targetRow=Key=B&targetColumn=Value&action=move");
        assertEquals(Boolean.TRUE, r.get("accepted"));
        assertEquals("move", r.get("action"));
        assertEquals("move", r.get("exportDone"));
        assertLocation(r, "tableCell", false);
        assertEquals("B", cell(table, 1, 0));
        assertEquals("Alpha", cell(table, 1, 1));
        assertEquals(java.util.Arrays.asList("Beta", "Gamma"), listItems(source));
        assertFalse(tableHandler.lastInsertRow);
        assertEquals(1, tableHandler.lastRow);
        assertEquals(1, tableHandler.lastColumn);
    }

    @Test
    public void tableCopyBetweenRowsInsertsBeforeTheTargetRow() throws Exception {
        Map<?, ?> r = drag("source=dropSource&target=dropTable&sourceValue=Alpha"
                + "&targetRow=Key=B&targetColumn=Value&targetPosition=before&action=copy");
        assertEquals(Boolean.TRUE, r.get("accepted"));
        assertEquals("copy", r.get("action"));
        assertLocation(r, "tableCell", true);
        assertEquals(1, intField(r, "insertIndex"));
        assertEquals(3, tableRows(table));
        assertEquals("A", cell(table, 0, 0));
        assertEquals("Alpha", cell(table, 1, 0));
        assertEquals("B", cell(table, 2, 0));
        assertEquals(java.util.Arrays.asList("Alpha", "Beta", "Gamma"), listItems(source));
        assertTrue(tableHandler.lastInsertRow);
        assertEquals(1, tableHandler.lastRow);
    }

    @Test
    public void tableMoveBetweenRowsInsertsAfterTheTargetRowAndRemovesTheSourceItem() throws Exception {
        Map<?, ?> r = drag("source=dropSource&target=dropTable&sourceValue=Alpha"
                + "&targetRow=Key=A&targetColumn=Value&targetPosition=after&action=move");
        assertEquals(Boolean.TRUE, r.get("accepted"));
        assertEquals("move", r.get("action"));
        assertEquals("move", r.get("exportDone"));
        assertLocation(r, "tableCell", true);
        assertEquals(1, intField(r, "insertIndex"));
        assertEquals(3, tableRows(table));
        assertEquals("A", cell(table, 0, 0));
        assertEquals("Alpha", cell(table, 1, 0));
        assertEquals("B", cell(table, 2, 0));
        assertEquals(java.util.Arrays.asList("Beta", "Gamma"), listItems(source));
        assertTrue(tableHandler.lastInsertRow);
        assertEquals(1, tableHandler.lastRow);
    }

    // ---------------------------------------------------------------- tree

    @Test
    public void treeCopyOnNodeAddsAChild() throws Exception {
        Map<?, ?> r = drag("source=dropSource&target=dropTree&sourceValue=Alpha"
                + "&targetNode=" + java.net.URLEncoder.encode("Root > Folder", "UTF-8") + "&action=copy");
        assertEquals(Boolean.TRUE, r.get("accepted"));
        assertEquals("copy", r.get("action"));
        assertEquals("copy", r.get("exportDone"));
        assertLocation(r, "treeNode", false);
        assertEquals(java.util.Arrays.asList("A", "B", "Alpha"), folderChildren());
        assertEquals(java.util.Arrays.asList("Alpha", "Beta", "Gamma"), listItems(source));
        assertEquals(-1, treeHandler.lastChildIndex);
        assertEquals("Folder", treeHandler.lastPathNode);
    }

    @Test
    public void treeMoveOnNodeAddsAChildAndRemovesTheSourceItem() throws Exception {
        Map<?, ?> r = drag("source=dropSource&target=dropTree&sourceValue=Alpha"
                + "&targetNode=" + java.net.URLEncoder.encode("Root > Folder", "UTF-8") + "&action=move");
        assertEquals(Boolean.TRUE, r.get("accepted"));
        assertEquals("move", r.get("action"));
        assertEquals("move", r.get("exportDone"));
        assertLocation(r, "treeNode", false);
        assertEquals(java.util.Arrays.asList("A", "B", "Alpha"), folderChildren());
        assertEquals(java.util.Arrays.asList("Beta", "Gamma"), listItems(source));
        assertEquals(-1, treeHandler.lastChildIndex);
        assertEquals("Folder", treeHandler.lastPathNode);
    }

    @Test
    public void treeCopyBetweenChildNodesInsertsAtThePath() throws Exception {
        Map<?, ?> r = drag("source=dropSource&target=dropTree&sourceValue=Alpha&targetNode="
                + java.net.URLEncoder.encode("Root > Folder > B", "UTF-8") + "&targetPosition=before&action=copy");
        assertEquals(Boolean.TRUE, r.get("accepted"));
        assertEquals("copy", r.get("action"));
        assertLocation(r, "treeNode", true);
        assertEquals(1, intField(r, "insertIndex"));
        assertEquals(java.util.Arrays.asList("A", "Alpha", "B"), folderChildren());
        assertEquals(java.util.Arrays.asList("Alpha", "Beta", "Gamma"), listItems(source));
        assertEquals(1, treeHandler.lastChildIndex);
        assertEquals("Folder", treeHandler.lastPathNode);
    }

    @Test
    public void treeMoveBetweenChildNodesInsertsAtThePathAndRemovesTheSourceItem() throws Exception {
        Map<?, ?> r = drag("source=dropSource&target=dropTree&sourceValue=Alpha&targetNode="
                + java.net.URLEncoder.encode("Root > Folder > A", "UTF-8") + "&targetPosition=after&action=move");
        assertEquals(Boolean.TRUE, r.get("accepted"));
        assertEquals("move", r.get("action"));
        assertEquals("move", r.get("exportDone"));
        assertLocation(r, "treeNode", true);
        assertEquals(1, intField(r, "insertIndex"));
        assertEquals(java.util.Arrays.asList("A", "Alpha", "B"), folderChildren());
        assertEquals(java.util.Arrays.asList("Beta", "Gamma"), listItems(source));
        assertEquals(1, treeHandler.lastChildIndex);
        assertEquals("Folder", treeHandler.lastPathNode);
    }

    // ---------------------------------------------------------------- scrolling and validation

    @Test
    public void targetPositionsOutsideTheVisibleAreaAreScrolledIntoView() throws Exception {
        EventQueue.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                for (int i = 1; i <= 30; i++) {
                    listModel.addElement("Item " + i);
                    tableModel.addRow(new Object[]{"Row " + i, String.valueOf(i)});
                }
                DefaultMutableTreeNode folder = (DefaultMutableTreeNode) treeRoot.getChildAt(0);
                for (int i = 1; i <= 25; i++) {
                    folder.add(new DefaultMutableTreeNode("Node " + i));
                }
                treeModel.reload();
                tree.expandRow(0);
                tree.expandRow(1);
            }
        });

        Map<?, ?> listResult = drag("source=dropSource&target=dropList&sourceValue=Alpha"
                + "&targetValue=" + java.net.URLEncoder.encode("Item 30", "UTF-8") + "&action=copy");
        assertEquals(Boolean.TRUE, listResult.get("accepted"));
        assertEquals(32, listHandler.lastIndex);
        assertVisiblePoint(list, listHandler.lastPoint);

        Map<?, ?> tableResult = drag("source=dropSource&target=dropTable&sourceValue=Alpha"
                + "&targetRow=" + java.net.URLEncoder.encode("Key=Row 30", "UTF-8")
                + "&targetColumn=Value&action=copy");
        assertEquals(Boolean.TRUE, tableResult.get("accepted"));
        assertEquals(31, tableHandler.lastRow);
        assertEquals("Alpha", cell(table, 31, 1));
        assertVisiblePoint(table, tableHandler.lastPoint);

        Map<?, ?> treeResult = drag("source=dropSource&target=dropTree&sourceValue=Alpha&targetNode="
                + java.net.URLEncoder.encode("Root > Folder > Node 25", "UTF-8") + "&action=copy");
        assertEquals(Boolean.TRUE, treeResult.get("accepted"));
        assertEquals("Node 25", treeHandler.lastPathNode);
        assertVisiblePoint(tree, treeHandler.lastPoint);
    }

    @Test
    public void impossibleDropPositionsAreRejectedBeforeTheDrop() throws Exception {
        EventQueue.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                list.setDropMode(DropMode.ON);
                table.setDropMode(DropMode.ON);
                tree.setDropMode(DropMode.ON);
            }
        });
        try {
            RawHttp listBetween = RawHttp.post("/drag",
                    "source=dropSource&target=dropList&sourceValue=Alpha&targetValue=Two"
                            + "&targetPosition=before&action=copy&waitMs=0",
                    "X-SwingPilot-Client: test");
            assertTrue(listBetween.toString(), listBetween.hasCode("UNSUPPORTED_ACTION"));
            assertEquals(java.util.Arrays.asList("One", "Two", "Three"), listItems(list));
            assertFalse(listHandler.imported);

            RawHttp badPosition = RawHttp.post("/drag",
                    "source=dropSource&target=dropList&sourceValue=Alpha&targetValue=Two"
                            + "&targetPosition=sideways&action=copy&waitMs=0",
                    "X-SwingPilot-Client: test");
            assertTrue(badPosition.toString(), badPosition.hasCode("INVALID_VALUE"));
            assertEquals(java.util.Arrays.asList("One", "Two", "Three"), listItems(list));

            RawHttp tableBetween = RawHttp.post("/drag",
                    "source=dropSource&target=dropTable&sourceValue=Alpha&targetRow=Key=B"
                            + "&targetPosition=before&action=copy&waitMs=0",
                    "X-SwingPilot-Client: test");
            assertTrue(tableBetween.toString(), tableBetween.hasCode("UNSUPPORTED_ACTION"));
            assertEquals(2, tableRows(table));
            assertFalse(tableHandler.imported);

            RawHttp treeBetween = RawHttp.post("/drag",
                    "source=dropSource&target=dropTree&sourceValue=Alpha&targetNode="
                            + java.net.URLEncoder.encode("Root > Folder > B", "UTF-8")
                            + "&targetPosition=before&action=copy&waitMs=0",
                    "X-SwingPilot-Client: test");
            assertTrue(treeBetween.toString(), treeBetween.hasCode("UNSUPPORTED_ACTION"));
            assertEquals(java.util.Arrays.asList("A", "B"), folderChildren());
            assertFalse(treeHandler.imported);
        } finally {
            EventQueue.invokeAndWait(new Runnable() {
                @Override
                public void run() {
                    list.setDropMode(DropMode.ON_OR_INSERT);
                    table.setDropMode(DropMode.ON_OR_INSERT);
                    tree.setDropMode(DropMode.ON_OR_INSERT);
                }
            });
        }
    }

    private static String transferredText(Transferable data) {
        if (data == null) {
            return null;
        }
        try {
            if (data.isDataFlavorSupported(DataFlavor.stringFlavor)) {
                return String.valueOf(data.getTransferData(DataFlavor.stringFlavor));
            }
        } catch (Exception e) {
            return null;
        }
        return null;
    }

    private static final class SourceHandler extends TransferHandler {
        private static final long serialVersionUID = 1L;
        private final DefaultListModel<String> model;
        private int exportCalls;
        private int exportAction = -1;
        private Transferable created;
        private boolean exportedSame;

        SourceHandler(DefaultListModel<String> model) {
            this.model = model;
        }

        void reset() {
            exportCalls = 0;
            exportAction = -1;
            created = null;
            exportedSame = false;
        }

        @Override
        public int getSourceActions(JComponent c) {
            return COPY_OR_MOVE;
        }

        @Override
        protected Transferable createTransferable(JComponent c) {
            Object value = ((JList<?>) c).getSelectedValue();
            created = value == null ? null : new StringSelection(String.valueOf(value));
            return created;
        }

        @Override
        protected void exportDone(JComponent source, Transferable data, int action) {
            exportCalls++;
            exportAction = action;
            exportedSame = data == created;
            if (action == TransferHandler.MOVE) {
                String value = transferredText(data);
                if (value != null) {
                    model.removeElement(value);
                }
            }
        }
    }

    private static final class ListHandler extends TransferHandler {
        private static final long serialVersionUID = 1L;
        private final DefaultListModel<String> model;
        private boolean lastInsert;
        private int lastIndex = -1;
        private Point lastPoint = new Point(-1, -1);
        private boolean imported;

        ListHandler(DefaultListModel<String> model) {
            this.model = model;
        }

        void reset() {
            lastInsert = false;
            lastIndex = -1;
            lastPoint = new Point(-1, -1);
            imported = false;
        }

        @Override
        public boolean canImport(TransferSupport support) {
            return support.isDataFlavorSupported(DataFlavor.stringFlavor);
        }

        @Override
        public boolean importData(TransferSupport support) {
            String value = transferredText(support.getTransferable());
            if (value == null || !(support.getDropLocation() instanceof JList.DropLocation)) {
                return false;
            }
            JList.DropLocation location = (JList.DropLocation) support.getDropLocation();
            lastIndex = location.getIndex();
            lastInsert = location.isInsert();
            lastPoint = location.getDropPoint();
            if (lastInsert) {
                if (lastIndex < 0 || lastIndex > model.getSize()) {
                    return false;
                }
                model.add(lastIndex, value);
            } else {
                if (lastIndex < 0 || lastIndex >= model.getSize()) {
                    return false;
                }
                model.set(lastIndex, value);
            }
            imported = true;
            return true;
        }
    }

    private static final class TableHandler extends TransferHandler {
        private static final long serialVersionUID = 1L;
        private final DefaultTableModel model;
        private boolean lastInsertRow;
        private int lastRow = -1;
        private int lastColumn = -1;
        private Point lastPoint = new Point(-1, -1);
        private boolean imported;

        TableHandler(DefaultTableModel model) {
            this.model = model;
        }

        void reset() {
            lastInsertRow = false;
            lastRow = -1;
            lastColumn = -1;
            lastPoint = new Point(-1, -1);
            imported = false;
        }

        @Override
        public boolean canImport(TransferSupport support) {
            return support.isDataFlavorSupported(DataFlavor.stringFlavor);
        }

        @Override
        public boolean importData(TransferSupport support) {
            String value = transferredText(support.getTransferable());
            if (value == null || !(support.getDropLocation() instanceof JTable.DropLocation)) {
                return false;
            }
            JTable.DropLocation location = (JTable.DropLocation) support.getDropLocation();
            lastRow = location.getRow();
            lastColumn = location.getColumn();
            lastInsertRow = location.isInsertRow();
            lastPoint = location.getDropPoint();
            if (location.isInsertColumn()) {
                return false;
            }
            if (lastInsertRow) {
                if (lastRow < 0 || lastRow > model.getRowCount()) {
                    return false;
                }
                Object[] data = new Object[model.getColumnCount()];
                if (data.length > 0) {
                    data[0] = value;
                }
                model.insertRow(lastRow, data);
            } else {
                if (lastRow < 0 || lastRow >= model.getRowCount() || lastColumn < 0
                        || lastColumn >= model.getColumnCount()) {
                    return false;
                }
                model.setValueAt(value, lastRow, lastColumn);
            }
            imported = true;
            return true;
        }
    }

    private static final class TreeHandler extends TransferHandler {
        private static final long serialVersionUID = 1L;
        private final DefaultTreeModel model;
        private final JTree tree;
        private int lastChildIndex = -2;
        private String lastPathNode;
        private Point lastPoint = new Point(-1, -1);
        private boolean imported;

        TreeHandler(DefaultTreeModel model, JTree tree) {
            this.model = model;
            this.tree = tree;
        }

        void reset() {
            lastChildIndex = -2;
            lastPathNode = null;
            lastPoint = new Point(-1, -1);
            imported = false;
        }

        @Override
        public boolean canImport(TransferSupport support) {
            return support.isDataFlavorSupported(DataFlavor.stringFlavor);
        }

        @Override
        public boolean importData(TransferSupport support) {
            String value = transferredText(support.getTransferable());
            if (value == null || !(support.getDropLocation() instanceof JTree.DropLocation)) {
                return false;
            }
            JTree.DropLocation location = (JTree.DropLocation) support.getDropLocation();
            TreePath path = location.getPath();
            if (path == null || !(path.getLastPathComponent() instanceof DefaultMutableTreeNode)) {
                return false;
            }
            DefaultMutableTreeNode parent = (DefaultMutableTreeNode) path.getLastPathComponent();
            lastChildIndex = location.getChildIndex();
            lastPathNode = String.valueOf(parent);
            lastPoint = location.getDropPoint();
            int index = lastChildIndex < 0 ? parent.getChildCount() : lastChildIndex;
            if (index < 0 || index > parent.getChildCount()) {
                return false;
            }
            parent.insert(new DefaultMutableTreeNode(value), index);
            model.nodesWereInserted(parent, new int[]{index});
            if (lastChildIndex < 0) {
                tree.expandPath(path);
            }
            imported = true;
            return true;
        }
    }
}
