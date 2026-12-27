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

import java.awt.EventQueue;
import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import javax.swing.JFrame;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.Timer;
import javax.swing.event.ChangeEvent;
import javax.swing.event.ChangeListener;
import javax.swing.table.AbstractTableModel;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeFalse;

/**
 * A table that, like a legacy app with BC4J range paging, holds values only for a window of rows around the visible
 * area and loads a new window shortly after the view moves. tableRows must still return every row.
 */
@Category(UiTest.class)
public class LazyTableUiTest {

    private static final int ROWS = 300;
    private static JFrame frame;
    private static JTable table;
    private static JScrollPane scroll;

    /** Values only for rows in [loadedFrom, loadedTo]; everything else reads as null. */
    static final class LazyModel extends AbstractTableModel {
        private static final long serialVersionUID = 1L;
        int loadedFrom = 0;
        int loadedTo = 19;

        @Override
        public int getRowCount() {
            return ROWS;
        }

        @Override
        public int getColumnCount() {
            return 2;
        }

        @Override
        public String getColumnName(int column) {
            return column == 0 ? "Code" : "Number";
        }

        @Override
        public Object getValueAt(int row, int column) {
            if (row < loadedFrom || row > loadedTo) {
                return null;
            }
            return column == 0 ? "R" + row : String.valueOf(row);
        }
    }

    @BeforeClass
    public static void showWindow() throws Exception {
        assumeFalse("needs a display; run with -Dtest.headless=false", GraphicsEnvironment.isHeadless());
        EventQueue.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                final LazyModel model = new LazyModel();
                table = new JTable(model);
                table.setName("lazy");
                scroll = new JScrollPane(table);
                // load the visible window 100 ms after the view moved, asynchronously like a database fetch
                final Timer loader = new Timer(100, null);
                loader.setRepeats(false);
                loader.addActionListener(new java.awt.event.ActionListener() {
                    @Override
                    public void actionPerformed(java.awt.event.ActionEvent e) {
                        java.awt.Rectangle visible = scroll.getViewport().getViewRect();
                        int top = Math.max(0, table.rowAtPoint(new Point(0, visible.y)));
                        model.loadedFrom = Math.max(0, top - 2);
                        model.loadedTo = Math.min(ROWS - 1, top + 22);
                        model.fireTableRowsUpdated(0, ROWS - 1);
                    }
                });
                scroll.getViewport().addChangeListener(new ChangeListener() {
                    @Override
                    public void stateChanged(ChangeEvent e) {
                        loader.restart();
                    }
                });
                frame = new JFrame("Lazy Table Test");
                frame.getContentPane().add(scroll);
                frame.setSize(400, 300);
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
    public void nodeShowsEmptyRowsButTableRowsReadsThemAll() throws Exception {
        Map<?, ?> node = (Map<?, ?>) Json.parse(RawHttp.get("/node?selector=lazy").body);
        assertEquals("rows outside the loaded window read empty", " | ", ((List<?>) node.get("items")).get(80));

        Point before = Edt.query(new Callable<Point>() {
            @Override
            public Point call() {
                return scroll.getViewport().getViewPosition();
            }
        });
        RawHttp r = RawHttp.get("/exec?op=tableRows&selector=lazy");
        assertEquals(r.toString(), 200, r.status);
        Map<?, ?> rows = (Map<?, ?>) Json.parse(r.body);
        List<?> list = (List<?>) rows.get("rows");
        assertEquals(true, rows.get("complete"));
        assertEquals((long) ROWS, rows.get("rowCount"));
        assertEquals(ROWS, list.size());
        for (int i = 0; i < ROWS; i++) {
            assertEquals("row " + i, "R" + i + " | " + i, list.get(i));
        }
        assertEquals("[\"Code\",\"Number\"]", Json.write(rows.get("columns")));
        Point after = Edt.query(new Callable<Point>() {
            @Override
            public Point call() {
                return scroll.getViewport().getViewPosition();
            }
        });
        assertEquals("the scroll position is restored", before, after);
    }

    @Test
    public void aRangeAndALimitReadPartOfTheTable() throws Exception {
        Map<?, ?> range = (Map<?, ?>) Json.parse(RawHttp.get("/exec?op=tableRows&selector=lazy&from=250&to=259&settleMs=300").body);
        assertEquals(true, range.get("complete"));
        List<?> list = (List<?>) range.get("rows");
        assertEquals(10, list.size());
        assertEquals("R250 | 250", list.get(0));
        Map<?, ?> limited = (Map<?, ?>) Json.parse(RawHttp.get("/exec?op=tableRows&selector=lazy&limit=5").body);
        assertEquals(4L, limited.get("to"));
        assertEquals(5, ((List<?>) limited.get("rows")).size());
        assertTrue(RawHttp.get("/exec?op=tableRows&selector=lazy&settleMs=x").hasCode("INVALID_NUMBER"));
        assertTrue(RawHttp.get("/exec?op=tableRows&selector=JFrame").hasCode("UNSUPPORTED_NODE"));
    }

    @Test
    public void whereSearchesRowsOutsideThePageAndRestoresThePosition() throws Exception {
        moveTo(700);
        Map<?, ?> r = (Map<?, ?>) Json.parse(RawHttp.get("/exec?op=tableRows&selector=lazy&limit=5&where=Code%3DR250").body);
        assertEquals("[250]", Json.write(r.get("matches")));
        assertEquals(true, r.get("matchesComplete"));
        assertEquals("R0 | 0", ((List<?>) r.get("rows")).get(0));
        assertEquals(5, ((List<?>) r.get("rows")).size());
        assertEquals(700, position());
        moveTo(0);
    }

    @Test
    public void aSearchCutShortIsNeverReportedAsNoMatch() throws Exception {
        Map<String, String> p = new HashMap<>();
        p.put("where", "Code=R290");
        p.put("limit", "5");
        moveTo(700);
        Map<String, Object> r = TableOps.tableRows(table, p, 1500, 200);
        assertEquals("[]", Json.write(r.get("matches")));
        assertEquals(false, r.get("matchesComplete"));
        assertEquals(0, ((Map<?, ?>) ((List<?>) r.get("searchedRows")).get(0)).get("from"));
        assertEquals("the position is restored after a cut search too", 700, position());
        moveTo(0);
    }

    @Test
    public void rowsReadBeforeTheyWereLoadedAreReported() throws Exception {
        Map<?, ?> r = (Map<?, ?>) Json.parse(RawHttp.get("/exec?op=tableRows&selector=lazy&settleMs=0").body);
        assertTrue(r.toString(), ((Long) r.get("emptyRows")) > 0);
        assertTrue(r.toString(), String.valueOf(r.get("warning")).contains("larger settleMs"));
    }

    private static void moveTo(final int y) throws Exception {
        EventQueue.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                scroll.getViewport().setViewPosition(new Point(0, y));
            }
        });
    }

    private static int position() {
        return Edt.query(new Callable<Integer>() {
            @Override
            public Integer call() {
                return scroll.getViewport().getViewPosition().y;
            }
        });
    }
}
