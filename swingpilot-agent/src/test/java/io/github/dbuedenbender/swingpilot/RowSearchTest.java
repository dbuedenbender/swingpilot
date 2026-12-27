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
import org.junit.Test;

import java.awt.Component;
import java.awt.EventQueue;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicLong;
import javax.swing.JTable;
import javax.swing.Timer;
import javax.swing.table.AbstractTableModel;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** Finding rows by text in tables that take seconds to read, and in tables that change during the search. */
public class RowSearchTest {

    /** Rows R0, R1 ... that take {@code nanosPerCell} per read; {@code reversed} turns their order around. */
    private static final class SlowModel extends AbstractTableModel {
        private static final long serialVersionUID = 1L;
        final int rows;
        final int columns;
        final long nanosPerCell;
        boolean reversed;
        int twin = -1;

        SlowModel(int rows, int columns, long nanosPerCell) {
            this.rows = rows;
            this.columns = columns;
            this.nanosPerCell = nanosPerCell;
        }

        @Override
        public int getRowCount() {
            return rows;
        }

        @Override
        public int getColumnCount() {
            return columns;
        }

        @Override
        public Object getValueAt(int row, int column) {
            long begin = System.nanoTime();
            while (System.nanoTime() - begin < nanosPerCell) {
                // a slow model
            }
            return "R" + (row == twin ? 5 : reversed ? rows - 1 - row : row) + "/" + column;
        }
    }

    private static JTable table(final SlowModel model) {
        return Edt.query(new Callable<JTable>() {
            @Override
            public JTable call() {
                return new JTable(model);
            }
        });
    }

    private static Map<String, Object> select(JTable table, final String row, final String text) {
        return act(new RowSearch(), table, new Edt.Action() {
            @Override
            public void run(Component c) {
                if (row != null) {
                    TableOps.select(c, Collections.singletonMap("row", row));
                } else {
                    Actions.select(c, text, null);
                }
            }
        });
    }

    /** Like {@link RowSearch#action}, without the selector, which needs a window. */
    private static Map<String, Object> act(final RowSearch search, final JTable table, final Edt.Action action) {
        return search.run(new Callable<Map<String, Object>>() {
            @Override
            public Map<String, Object> call() {
                return Edt.interact(new Callable<Map<String, Object>>() {
                    @Override
                    public Map<String, Object> call() throws Exception {
                        search.using(action).run(table);
                        Map<String, Object> done = new HashMap<>();
                        done.put("status", "done");
                        return done;
                    }
                });
            }
        });
    }

    private static int selected(final JTable table) {
        return Edt.query(new Callable<Integer>() {
            @Override
            public Integer call() {
                return table.getSelectedRowCount() > 1 ? -2 : table.getSelectedRow();
            }
        });
    }

    private static void later(final int ms, final Runnable change) {
        Timer timer = new Timer(ms, new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                change.run();
            }
        });
        timer.setRepeats(false);
        timer.start();
    }

    @After
    public void reset() {
        System.clearProperty("swingpilot.actionTimeoutMs");
    }

    @Test
    public void aSearchOfSeveralSecondsSelectsTheRowAndLeavesTheEventThreadUsable() {
        JTable table = table(new SlowModel(8000, 5, 200000));
        final AtomicLong last = new AtomicLong(System.nanoTime());
        final AtomicLong longest = new AtomicLong();
        Timer ticks = new Timer(20, new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                long now = System.nanoTime();
                longest.set(Math.max(longest.get(), now - last.getAndSet(now)));
            }
        });
        ticks.start();
        try {
            assertEquals("done", select(table, "A=R7999/0", null).get("status"));
        } finally {
            ticks.stop();
        }
        assertEquals(7999, selected(table));
        assertTrue("the event thread was blocked for " + longest.get() / 1000000 + " ms", longest.get() < 1500 * 1000000L);
    }

    @Test
    public void theWholeRowTextIsFoundToo() {
        JTable table = table(new SlowModel(3000, 2, 200000));
        assertEquals("done", select(table, null, "R2999/0 | R2999/1").get("status"));
        assertEquals(2999, selected(table));
        try {
            select(table, null, "nope");
            fail("expected ROW_NOT_FOUND");
        } catch (SwingPilotException e) {
            assertEquals("ROW_NOT_FOUND", e.code);
            assertTrue(e.getMessage(), e.getMessage().contains("R19/0") && !e.getMessage().contains("R20/0"));
        }
        assertEquals(2999, selected(table));
    }

    /** The search has its own time limit; the action timeout in either direction does not shorten it. */
    @Test
    public void aRaisedActionTimeoutIsHonoured() {
        System.setProperty("swingpilot.actionTimeoutMs", "20000");
        JTable table = table(new SlowModel(35000, 5, 200000));
        assertEquals("done", select(table, "A=R34999/0", null).get("status"));
        assertEquals(34999, selected(table));
    }

    @Test
    public void aLowActionTimeoutDoesNotBreakTheSearch() {
        System.setProperty("swingpilot.actionTimeoutMs", "200");
        JTable table = table(new SlowModel(2000, 5, 200000));
        select(table, "A=R1999/0", null);
        assertEquals(1999, selected(table));
    }

    @Test
    public void aReSortDuringTheSearchDoesNotSelectAnotherRow() {
        final SlowModel model = new SlowModel(3000, 1, 200000);
        JTable table = table(model);
        later(500, new Runnable() {
            @Override
            public void run() {
                model.reversed = true;
                model.fireTableDataChanged();
            }
        });
        // found in the first pass, before the rows move
        assertEquals("done", select(table, "A=R10/0", null).get("status"));
        assertTrue("the test needs the rows to move during the search", model.reversed);
        assertEquals(2989, selected(table));
    }

    @Test
    public void aModelThatChangesSilentlyDoesNotMisleadTheAction() {
        final SlowModel model = new SlowModel(3000, 1, 200000);
        JTable table = table(model);
        later(500, new Runnable() {
            @Override
            public void run() {
                model.reversed = true;
            }
        });
        assertEquals("done", select(table, "A=R10/0", null).get("status"));
        assertTrue(model.reversed);
        assertEquals(2989, selected(table));
    }

    @Test
    public void aRowThatBecomesASecondMatchDuringTheSearchIsNoticed() {
        final SlowModel model = new SlowModel(3000, 1, 200000);
        JTable table = table(model);
        later(500, new Runnable() {
            @Override
            public void run() {
                model.twin = 0;
                model.fireTableRowsUpdated(0, 0);
            }
        });
        try {
            select(table, "A=R5/0", null);
            fail("expected NODE_AMBIGUOUS");
        } catch (SwingPilotException e) {
            assertEquals("NODE_AMBIGUOUS", e.code);
            assertEquals("[0, 5]", String.valueOf(e.details.get("matches")));
        }
        assertEquals(-1, selected(table));
        // the search leaves no listener behind: only the table itself listens
        Edt.idle();
        assertEquals(1, model.getTableModelListeners().length);
    }

    @Test
    public void aSearchThatExceedsItsTimeChangesNothing() {
        final JTable table = table(new SlowModel(5000, 1, 200000));
        try {
            act(new RowSearch(System.nanoTime() + 600 * 1000000L), table, new Edt.Action() {
                @Override
                public void run(Component c) {
                    TableOps.select(c, Collections.singletonMap("row", "A=R4999/0"));
                }
            });
            fail("expected TABLE_TOO_SLOW");
        } catch (SwingPilotException e) {
            assertEquals("TABLE_TOO_SLOW", e.code);
        }
        assertEquals(-1, selected(table));
    }

    @Test
    public void anOrdinaryTableIsSearchedInTheStepOfTheAction() {
        final SlowModel model = new SlowModel(1000, 5, 0);
        final JTable table = table(model);
        final int[] steps = new int[1];
        act(new RowSearch(), table, new Edt.Action() {
            @Override
            public void run(Component c) {
                steps[0]++;
                TableOps.select(c, Collections.singletonMap("row", "A=R999/0"));
            }
        });
        assertEquals(1, steps[0]);
        assertEquals(999, selected(table));
    }

    @Test
    public void readingACellBySlowRowTextWorksToo() {
        final JTable table = table(new SlowModel(3000, 2, 200000));
        final Map<String, String> p = new HashMap<>();
        p.put("row", "A=R2999/0");
        p.put("column", "B");
        assertEquals("R2999/1", new RowSearch().query(new Callable<Map<String, Object>>() {
            @Override
            public Map<String, Object> call() {
                return TableOps.cellInfo(table, p);
            }
        }).get("text"));
    }

    private static void block(final long ms) {
        EventQueue.invokeLater(new Runnable() {
            @Override
            public void run() {
                try {
                    Thread.sleep(ms);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
        });
    }

    @Test
    public void aReadThatTimedOutLeavesNoListener() throws Exception {
        final SlowModel model = new SlowModel(1000, 1, 1500000);
        final JTable table = table(model);
        final Map<String, String> p = new HashMap<>();
        p.put("row", "A=R900/0");
        p.put("column", "0");
        block(Edt.QUERY_TIMEOUT_MS + 500);
        try {
            new RowSearch().query(new Callable<Map<String, Object>>() {
                @Override
                public Map<String, Object> call() {
                    return TableOps.cellInfo(table, p);
                }
            });
            fail("expected EDT_TIMEOUT");
        } catch (SwingPilotException e) {
            assertEquals("EDT_TIMEOUT", e.code);
        }
        // the read runs once the event thread is free
        Edt.idle();
        Edt.idle();
        assertEquals("only the table itself listens", 1, model.getTableModelListeners().length);
    }

    @Test
    public void aSearchThatStartsLateNoticesChangedRows() throws Exception {
        final SlowModel model = new SlowModel(1000, 1, 1500000);
        JTable table = table(model);
        block(Edt.ACTION_WAIT_MS + 1500);
        later((int) Edt.ACTION_WAIT_MS + 2000, new Runnable() {
            @Override
            public void run() {
                model.reversed = true;
                model.fireTableDataChanged();
            }
        });
        assertEquals("pending", select(table, "A=R990/0", null).get("status"));
        long end = System.nanoTime() + 15000 * 1000000L;
        while (selected(table) < 0 && System.nanoTime() < end) {
            Thread.sleep(50);
        }
        assertEquals(9, selected(table));
    }

    /** The caller was told "pending" before the action could start, so the HTTP thread no longer drives the search. */
    @Test
    public void aSearchThatStartsLateLeavesTheEventThreadUsable() throws Exception {
        final SlowModel model = new SlowModel(1000, 1, 1500000);
        JTable table = table(model);
        block(Edt.ACTION_WAIT_MS + 1500);
        assertEquals("pending", select(table, "A=R900/0", null).get("status"));
        long longest = 0;
        long end = System.nanoTime() + 15000 * 1000000L;
        while (selected(table) != 900 && System.nanoTime() < end) {
            long begin = System.nanoTime();
            Edt.idle();
            longest = Math.max(longest, (System.nanoTime() - begin) / 1000000);
            Thread.sleep(20);
        }
        assertEquals("the action still happens", 900, selected(table));
        assertTrue("the event thread was blocked for " + longest + " ms", longest < 1500);
        Edt.idle();
        Edt.idle();
        assertEquals(1, model.getTableModelListeners().length);
    }
}
