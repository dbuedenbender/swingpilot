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

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.EventQueue;
import java.awt.GraphicsEnvironment;
import java.util.Arrays;
import java.util.Collections;
import java.util.Map;
import java.util.concurrent.Callable;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSlider;
import javax.swing.JSplitPane;
import javax.swing.JTable;
import javax.swing.JTree;
import javax.swing.SwingConstants;
import javax.swing.TransferHandler;
import javax.swing.table.DefaultTableModel;
import javax.swing.tree.DefaultMutableTreeNode;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeFalse;

/**
 * In-JVM drags: slider, split pane divider and table column header resize through selectors while another
 * window is in front, plus the row, tree node and pixel offset addressing and the native drag, deny and coverage
 * refusals.
 */
@Category(UiTest.class)
public class DragUiTest {

    private static JFrame frame;
    private static JFrame other;
    private static JSlider slider;
    private static JSplitPane split;
    private static JTable table;
    private static JTree tree;

    @BeforeClass
    public static void showWindow() throws Exception {
        assumeFalse("needs a display; run with -Dtest.headless=false", GraphicsEnvironment.isHeadless());
        EventQueue.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                frame = new JFrame("Drag UI Test");

                slider = new JSlider(0, 100, 20);
                slider.setName("dragSlider");

                DefaultMutableTreeNode root = new DefaultMutableTreeNode("Root");
                DefaultMutableTreeNode child = new DefaultMutableTreeNode("Child");
                child.add(new DefaultMutableTreeNode("Leaf"));
                root.add(child);
                tree = new JTree(root);
                tree.setName("dragTree");
                tree.expandRow(1);

                split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, new JScrollPane(tree),
                        new JLabel("Right side", SwingConstants.CENTER));
                split.setName("dragSplit");
                split.setContinuousLayout(true);
                split.setDividerLocation(180);

                table = new JTable(new DefaultTableModel(
                        new Object[][]{{"a", "1"}, {"b", "2"}}, new Object[]{"Name", "Value"}));
                table.setName("dragTable");
                table.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
                table.getColumnModel().getColumn(0).setPreferredWidth(160);
                table.getColumnModel().getColumn(1).setPreferredWidth(160);
                JScrollPane tableScroll = new JScrollPane(table);
                tableScroll.setPreferredSize(new Dimension(700, 180));

                JPanel content = new JPanel(new BorderLayout());
                content.add(slider, BorderLayout.NORTH);
                content.add(split, BorderLayout.CENTER);
                content.add(tableScroll, BorderLayout.SOUTH);
                frame.getContentPane().add(content);
                frame.setSize(760, 560);
                frame.setVisible(true);
                frame.validate();

                other = new JFrame("Drag Background Window");
                other.setName("dragOtherWindow");
                other.getContentPane().add(new JLabel("In front", SwingConstants.CENTER));
                other.setSize(220, 120);
                other.setLocation(frame.getX() + 40, frame.getY() + 40);
                other.setVisible(true);
                other.toFront();
                other.requestFocus();
            }
        });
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
        EventQueue.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                other.toFront();
                other.requestFocus();
                slider.setValue(20);
                split.setDividerLocation(180);
                table.clearSelection();
                for (int col = 0; col < table.getColumnCount(); col++) {
                    table.getColumnModel().getColumn(col).setWidth(160);
                    table.getColumnModel().getColumn(col).setPreferredWidth(160);
                }
                table.getTableHeader().resizeAndRepaint();
                frame.validate();
            }
        });
    }

    @After
    public void stop() throws Exception {
        SwingPilotServer.stop();
        EventQueue.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                DenyList.setDenyPatterns(Collections.<String>emptyList());
            }
        });
    }

    private static Map<?, ?> drag(String form) throws Exception {
        RawHttp r = RawHttp.post("/drag", form, "X-SwingPilot-Client: test");
        assertEquals(form + " -> " + r, 200, r.status);
        return (Map<?, ?>) Json.parse(r.body);
    }

    private static int intValue(Object value) {
        return ((Number) value).intValue();
    }

    private static void setDeny(final String... patterns) throws Exception {
        EventQueue.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                DenyList.setDenyPatterns(Arrays.asList(patterns));
            }
        });
    }

    private static void dispose(final JFrame f) throws Exception {
        EventQueue.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                f.dispose();
            }
        });
    }

    @Test
    public void sliderMovesInTheBackgroundAndReportsBeforeAndAfter() throws Exception {
        Map<?, ?> r = drag("source=dragSlider&dx=160&steps=8");
        assertEquals("done", r.get("status"));
        Map<?, ?> before = (Map<?, ?>) r.get("before");
        Map<?, ?> after = (Map<?, ?>) r.get("after");
        assertEquals(20, intValue(before.get("value")));
        int moved = intValue(after.get("value"));
        assertTrue("slider moved from 20, answer " + r, moved > 20);
        assertEquals(Boolean.TRUE, r.get("changed"));
        assertEquals(moved, Edt.query(new Callable<Integer>() {
            @Override
            public Integer call() {
                return Integer.valueOf(slider.getValue());
            }
        }).intValue());
        assertEquals(moved, intValue(r.get("afterValue")));

        EventQueue.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                slider.setValue(20);
            }
        });
        RawHttp direct = RawHttp.post("/exec", "op=drag&source=dragSlider&dx=160", "X-SwingPilot-Client: test");
        assertEquals(direct.toString(), 200, direct.status);
        assertTrue("the exec operation works too: " + direct, direct.body.contains("\"status\":\"done\""));
    }

    @Test
    public void splitDividerMovesInTheBackgroundAndReportsLocation() throws Exception {
        Map<?, ?> r = drag("source=dragSplit&target=dragSplit&dx=60");
        assertEquals("done", r.get("status"));
        Map<?, ?> before = (Map<?, ?>) r.get("before");
        Map<?, ?> after = (Map<?, ?>) r.get("after");
        assertEquals(180, intValue(before.get("dividerLocation")));
        int moved = intValue(after.get("dividerLocation"));
        assertTrue("divider moved from 180 to " + moved, moved > 210 && moved < 250);
        assertEquals(Boolean.TRUE, r.get("changed"));
        assertEquals(moved, Edt.query(new Callable<Integer>() {
            @Override
            public Integer call() {
                return Integer.valueOf(split.getDividerLocation());
            }
        }).intValue());
    }

    @Test
    public void tableColumnHeaderResizeWorksInTheBackgroundAndReportsWidths() throws Exception {
        Map<?, ?> r = drag("source=dragTable&columnHeader=Name&dx=60");
        assertEquals("done", r.get("status"));
        Map<?, ?> before = (Map<?, ?>) r.get("before");
        Map<?, ?> after = (Map<?, ?>) r.get("after");
        int beforeWidth = intValue(((Map<?, ?>) before.get("columnWidths")).get("Name"));
        int afterWidth = intValue(((Map<?, ?>) after.get("columnWidths")).get("Name"));
        assertEquals(160, beforeWidth);
        assertTrue("column width changed from " + beforeWidth + " to " + afterWidth, afterWidth > beforeWidth + 30);
        assertEquals(Boolean.TRUE, r.get("changed"));
        assertEquals(afterWidth, Edt.query(new Callable<Integer>() {
            @Override
            public Integer call() {
                return Integer.valueOf(table.getColumnModel().getColumn(0).getWidth());
            }
        }).intValue());
    }

    @Test
    public void rowAndTreeNodeSelectorsAddressDragPoints() throws Exception {
        Map<?, ?> row = drag("source=dragTable&row=1&column=Name&dx=8");
        assertEquals("done", row.get("status"));
        Map<?, ?> node = drag("source=dragTree&treeNode=Child&dx=8");
        assertEquals("done", node.get("status"));
        Map<?, ?> list = drag("source=dragTable&row=0&target=dragTable&targetRow=1&dx=4");
        assertEquals("done", list.get("status"));
    }

    @Test
    public void dragEnabledSourceIsRejectedWithoutEvents() throws Exception {
        final JFrame[] holder = new JFrame[1];
        final JTable[] nativeTable = new JTable[1];
        EventQueue.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                JFrame f = new JFrame("Native Drag Test");
                JTable t = new JTable(new DefaultTableModel(
                        new Object[][]{{"a", "1"}, {"b", "2"}}, new Object[]{"Name", "Value"}));
                t.setName("nativeTable");
                t.setDragEnabled(true);
                t.setTransferHandler(new TransferHandler("text"));
                f.getContentPane().add(new JScrollPane(t));
                f.setSize(320, 180);
                f.setVisible(true);
                f.validate();
                holder[0] = f;
                nativeTable[0] = t;
            }
        });
        try {
            RawHttp r = RawHttp.post("/drag", "source=nativeTable&row=0&dx=30&waitMs=0",
                    "X-SwingPilot-Client: test");
            assertTrue(r.toString(), r.hasCode("NATIVE_DRAG"));
            assertTrue(r.toString(), r.body.contains("native") || r.body.contains("NATIVE_DRAG"));
            assertTrue(r.toString(), r.body.contains("\"executed\":false"));
            assertEquals(-1, Edt.query(new Callable<Integer>() {
                @Override
                public Integer call() {
                    return Integer.valueOf(nativeTable[0].getSelectedRow());
                }
            }).intValue());
        } finally {
            dispose(holder[0]);
        }
    }

    @Test
    public void deniedSourceAndTargetAreRejectedBeforeAnyEvent() throws Exception {
        setDeny("dragSlider");
        RawHttp source = RawHttp.post("/drag", "source=dragSlider&dx=100&waitMs=0",
                "X-SwingPilot-Client: test");
        assertTrue(source.toString(), source.hasCode("NODE_DENIED"));
        assertTrue(source.toString(), source.body.contains("dragSlider"));
        assertEquals(20, Edt.query(new Callable<Integer>() {
            @Override
            public Integer call() {
                return Integer.valueOf(slider.getValue());
            }
        }).intValue());

        setDeny("dragSplit");
        RawHttp target = RawHttp.post("/drag", "source=dragSlider&target=dragSplit&waitMs=0",
                "X-SwingPilot-Client: test");
        assertTrue(target.toString(), target.hasCode("NODE_DENIED"));
        assertTrue(target.toString(), target.body.contains("dragSplit"));
        assertEquals(20, Edt.query(new Callable<Integer>() {
            @Override
            public Integer call() {
                return Integer.valueOf(slider.getValue());
            }
        }).intValue());
    }

    @Test
    public void coveredAndOffscreenDragTargetsAreRejected() throws Exception {
        final JFrame[] holder = new JFrame[1];
        final JSlider[] covered = new JSlider[1];
        EventQueue.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                JFrame f = new JFrame("Covered Drag Test");
                JPanel panel = new JPanel(null);
                panel.setName("coveredDragPanel");
                JLabel cover = new JLabel("Covering");
                cover.setName("dragCover");
                cover.setOpaque(true);
                cover.setBounds(10, 10, 300, 80);
                panel.add(cover);
                JSlider s = new JSlider(0, 100, 20);
                s.setName("coveredDragSlider");
                s.setBounds(20, 20, 260, 50);
                panel.add(s);
                JSlider free = new JSlider(0, 100, 20);
                free.setName("coveredDragSource");
                free.setBounds(20, 105, 260, 40);
                panel.add(free);
                f.getContentPane().add(panel);
                f.setSize(360, 220);
                f.setVisible(true);
                f.validate();
                holder[0] = f;
                covered[0] = s;
            }
        });
        try {
            RawHttp r = RawHttp.post("/drag", "source=coveredDragSlider&dx=60&waitMs=0",
                    "X-SwingPilot-Client: test");
            assertTrue(r.toString(), r.hasCode("NODE_COVERED"));
            assertTrue(r.toString(), r.body.contains("dragCover"));
            assertEquals(20, Edt.query(new Callable<Integer>() {
                @Override
                public Integer call() {
                    return Integer.valueOf(covered[0].getValue());
                }
            }).intValue());
            RawHttp target = RawHttp.post("/drag",
                    "source=coveredDragSource&target=coveredDragSlider&waitMs=0",
                    "X-SwingPilot-Client: test");
            assertTrue(target.toString(), target.hasCode("NODE_COVERED"));
            assertTrue(target.toString(), target.body.contains("dragCover"));
            assertEquals(20, Edt.query(new Callable<Integer>() {
                @Override
                public Integer call() {
                    return Integer.valueOf(covered[0].getValue());
                }
            }).intValue());
        } finally {
            dispose(holder[0]);
        }

        final JFrame[] offscreenHolder = new JFrame[1];
        EventQueue.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                JFrame f = new JFrame("Offscreen Drag Test");
                JPanel panel = new JPanel(null);
                panel.setName("offscreenDragPanel");
                JSlider s = new JSlider(0, 100, 20);
                s.setName("offscreenDragSlider");
                s.setBounds(20, 500, 200, 50);
                panel.add(s);
                f.getContentPane().add(panel);
                f.setSize(320, 160);
                f.setVisible(true);
                f.validate();
                offscreenHolder[0] = f;
            }
        });
        try {
            RawHttp r = RawHttp.post("/drag", "source=offscreenDragSlider&dx=30&waitMs=0",
                    "X-SwingPilot-Client: test");
            assertTrue(r.toString(), r.hasCode("NODE_OFFSCREEN"));
        } finally {
            dispose(offscreenHolder[0]);
        }
    }

    @Test
    public void dragNeedsASourceAndADestination() throws Exception {
        RawHttp noSource = RawHttp.post("/drag", "dx=20", "X-SwingPilot-Client: test");
        assertTrue(noSource.toString(), noSource.hasCode("BAD_REQUEST"));
        RawHttp noTarget = RawHttp.post("/drag", "source=dragSlider", "X-SwingPilot-Client: test");
        assertTrue(noTarget.toString(), noTarget.hasCode("BAD_REQUEST"));
        RawHttp badMode = RawHttp.post("/drag", "source=dragSlider&dx=20&mode=fire", "X-SwingPilot-Client: test");
        assertTrue(badMode.toString(), badMode.hasCode("INVALID_VALUE"));
        Map<?, ?> row = drag("source=dragTable&row=0&target=dragTable&targetRow=0&dx=5");
        assertNotNull(row.get("before"));
        assertFalse(row.get("status") == null);
    }
}
