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

import java.awt.Component;
import java.awt.EventQueue;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Map;
import java.util.TreeSet;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.JTable;
import javax.swing.RowSorter;
import javax.swing.event.RowSorterEvent;
import javax.swing.event.RowSorterListener;
import javax.swing.event.TableModelEvent;
import javax.swing.event.TableModelListener;
import javax.swing.table.TableModel;

/**
 * Finds the row of a request by its text without blocking the event thread for long. The action itself starts the
 * search, so on an ordinary table everything happens in one event-thread step. If that takes too long, the action
 * gives up before it has changed anything, the rest is searched in short passes from the HTTP thread, and the action
 * runs again: it then only completes the search, in the same step in which it uses the row. Rows that change or move
 * in the meantime are searched again, so the row and its uniqueness are those of the moment of the action.
 */
final class RowSearch {

    /** Longest pass on the event thread before other events get a turn. */
    static final long PASS_MS = 200;
    /** All passes of one request together. */
    static final long BUDGET_MS = 20000;

    /** As many rows as the error for several matches names. */
    private static final int MAX_RECHECK = 20;

    static final int NO = 0;
    static final int SHOWN = 1;
    static final int VALUE = 2;

    /** What to look for; {@code match} answers {@link #NO}, {@link #SHOWN} or {@link #VALUE} (model value only). */
    abstract static class Query {
        /** Called before the first row and whenever the columns or rows of the table changed as a whole. */
        void prepare(JTable table) {
            // nothing to look up
        }

        abstract int match(JTable table, int row);

        /** True when the first matching row counts and later ones do not matter. */
        boolean firstOnly() {
            return false;
        }
    }

    /** ALONE: the caller was told {@code pending}, or there is none. ENDED: the caller got an error. */
    private enum State { OPEN, GAVE_UP, ALONE, ENDED }

    /** The search of the request whose action is about to run; only used on the event thread. */
    private static RowSearch current;

    private final long deadline;
    /** While it is open, the action can give up and the HTTP thread goes on. */
    private final AtomicReference<State> state = new AtomicReference<>(State.ALONE);
    private long firstPassMs = PASS_MS;

    private JTable table;
    private Query query;
    private TableModel model;
    private RowSorter<?> sorter;
    private int[] columns;
    private int count;
    private final BitSet unchecked = new BitSet();
    /** No unchecked row lies below this one. */
    private int low;
    private final TreeSet<Integer> shown = new TreeSet<>();
    private final TreeSet<Integer> byValue = new TreeSet<>();
    private volatile boolean changed;
    private Watcher watcher;
    /** What to run again when the search goes on without the HTTP thread; null for a search in a single step. */
    private volatile Callable<Map<String, Object>> attempt;
    /** The search goes on in later event-thread steps without the HTTP thread. */
    private boolean parked;
    private boolean editEnded;

    RowSearch() {
        this(System.nanoTime() + BUDGET_MS * 1000000L);
    }

    /** {@code deadline} as {@link System#nanoTime}. */
    RowSearch(long deadline) {
        this.deadline = deadline;
    }

    /** The search of the running request, which can go on in further passes, else one that ends in this step. */
    static RowSearch current() {
        RowSearch s = current;
        current = null;
        return s == null ? new RowSearch() : s;
    }

    /** {@link Edt#action} for an action that may look for a row. */
    Map<String, Object> action(final Map<String, String> p, final boolean requireVisible, final boolean requireEnabled,
            final Edt.Action action) {
        return run(new Callable<Map<String, Object>>() {
            @Override
            public Map<String, Object> call() {
                return Edt.action(p.get("selector"), p.get("within"), p.get("nth"), requireVisible, requireEnabled,
                        using(action));
            }
        });
    }

    /** The action with this search as {@link #current}. */
    Edt.Action using(final Edt.Action action) {
        return new Edt.Action() {
            @Override
            public void run(Component c) throws Exception {
                current = RowSearch.this;
                try {
                    action.run(c);
                } catch (SwingPilotException e) {
                    if (!parked) {
                        throw e;
                    }
                } finally {
                    current = null;
                }
            }
        };
    }

    /** {@link Edt#query} for a read that may look for a row. */
    Map<String, Object> query(final Callable<Map<String, Object>> read) {
        return run(new Callable<Map<String, Object>>() {
            @Override
            public Map<String, Object> call() {
                return Edt.query(new Callable<Map<String, Object>>() {
                    @Override
                    public Map<String, Object> call() throws Exception {
                        current = RowSearch.this;
                        try {
                            return read.call();
                        } finally {
                            current = null;
                        }
                    }
                });
            }
        });
    }

    /** Repeats {@code attempt} until its search is complete; it must run its event-thread step before it returns. */
    Map<String, Object> run(Callable<Map<String, Object>> attempt) {
        // an action that is still searching when its timeout ends would be answered "pending"
        firstPassMs = Math.min(PASS_MS, Edt.actionTimeoutMs() / 2);
        this.attempt = attempt;
        try {
            while (true) {
                state.set(State.OPEN);
                try {
                    Map<String, Object> answer = attempt.call();
                    // "pending": the action goes on alone, unless it gave up just before
                    if (!"pending".equals(answer.get("status")) || state.compareAndSet(State.OPEN, State.ALONE)) {
                        return answer;
                    }
                } catch (SwingPilotException e) {
                    if (state.get() != State.GAVE_UP) {
                        throw e;
                    }
                }
                boolean done = false;
                while (!done) {
                    done = Edt.query(new Callable<Boolean>() {
                        @Override
                        public Boolean call() {
                            checkDeadline();
                            return pass(PASS_MS);
                        }
                    });
                }
            }
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException(e);
        } finally {
            if (state.get() != State.ALONE) {
                state.set(State.ENDED);
            }
            // after a step that is still waiting for the event thread
            EventQueue.invokeLater(new Runnable() {
                @Override
                public void run() {
                    if (!parked) {
                        unwatch();
                    }
                }
            });
        }
    }

    /** Goes on with a search whose caller was told {@code pending}, one pass per event-thread step. */
    private void park() {
        parked = true;
        if (watcher == null) {
            watcher = new Watcher();
        }
        EventQueue.invokeLater(new Runnable() {
            @Override
            public void run() {
                try {
                    checkDeadline();
                    if (!pass(PASS_MS)) {
                        EventQueue.invokeLater(this);
                        return;
                    }
                    parked = false;
                    attempt.call();
                } catch (Throwable t) {
                    parked = false;
                    // without the message, which can quote the typed text
                    System.err.println("[swingpilot] pending action failed later: " + (t instanceof SwingPilotException
                            ? ((SwingPilotException) t).code : t.getClass().getName()));
                }
                if (!parked) {
                    unwatch();
                }
            }
        });
    }

    /** Call it before an open cell edit is ended, so that a following {@link #find} knows which rows changed. */
    void watch() {
        if (watcher == null) {
            watcher = new Watcher();
        }
        editEnded = true;
    }

    /** Ends {@link #watch} unless the search still goes on. */
    void unwatchIfDone() {
        if (!parked && state.get() != State.GAVE_UP) {
            unwatch();
        }
    }

    private void unwatch() {
        if (watcher != null) {
            watcher.remove();
            watcher = null;
        }
    }

    /** Completes the search or gives up; the caller must not have changed anything yet but the end of an open edit. */
    void find(JTable table, Query query) {
        if (this.table != table) {
            this.table = table;
            this.query = query;
            this.changed = true;
        }
        if (state.get() == State.ENDED) {
            throw tooSlow();
        }
        checkDeadline();
        boolean done = pass(state.get() == State.OPEN ? firstPassMs : PASS_MS);
        while (!done) {
            if (state.compareAndSet(State.OPEN, State.GAVE_UP)) {
                if (watcher == null) {
                    watcher = new Watcher();
                }
                throw tooSlow();
            }
            if (state.get() == State.ENDED) {
                throw tooSlow();
            }
            if (attempt != null) {
                park();
                throw tooSlow();
            }
            checkDeadline();
            done = pass(PASS_MS);
        }
    }

    /** Rows whose shown text matches, or with a raw query whose model value matches. */
    TreeSet<Integer> shown() {
        return shown;
    }

    /** Rows that match by model value only. */
    TreeSet<Integer> byValue() {
        return byValue;
    }

    /** Checks rows for about {@code ms}; true when none is left. */
    private boolean pass(long ms) {
        restartIfChanged();
        long end = System.nanoTime() + ms * 1000000L;
        boolean resumed = unchecked.cardinality() < count;
        boolean any = false;
        while (true) {
            int row = unchecked.nextSetBit(low);
            low = row < 0 ? count : row;
            if (row < 0 || query.firstOnly() && !shown.isEmpty() && shown.first() < row) {
                break;
            }
            if (any && end - System.nanoTime() <= 0) {
                return false;
            }
            any = true;
            check(row);
        }
        if (resumed && !stillMatch(shown.isEmpty() ? byValue : shown, shown.isEmpty() ? VALUE : SHOWN)) {
            changed = true;
            return false;
        }
        return true;
    }

    /** Checks found rows again, for models that change without telling their listeners. */
    private boolean stillMatch(TreeSet<Integer> found, int kind) {
        int checked = 0;
        for (int row : found) {
            if (query.match(table, row) != kind) {
                return false;
            }
            if (query.firstOnly() || ++checked == MAX_RECHECK) {
                break;
            }
        }
        return true;
    }

    private void check(int row) {
        unchecked.clear(row);
        if (!shown.isEmpty()) {
            shown.remove(row);
        }
        if (!byValue.isEmpty()) {
            byValue.remove(row);
        }
        int match = query.match(table, row);
        if (match == SHOWN) {
            shown.add(row);
        } else if (match == VALUE) {
            byValue.add(row);
        }
    }

    private void restartIfChanged() {
        int[] now = new int[table.getColumnCount()];
        for (int i = 0; i < now.length; i++) {
            now[i] = table.convertColumnIndexToModel(i);
        }
        if (!changed && model == table.getModel() && sorter == table.getRowSorter() && count == table.getRowCount()
                && Arrays.equals(columns, now)) {
            return;
        }
        changed = false;
        model = table.getModel();
        sorter = table.getRowSorter();
        columns = now;
        count = table.getRowCount();
        low = 0;
        unchecked.clear();
        unchecked.set(0, count);
        shown.clear();
        byValue.clear();
        if (watcher != null) {
            watcher.remove();
            watcher = new Watcher();
        }
        query.prepare(table);
    }

    private void checkDeadline() {
        if (deadline - System.nanoTime() <= 0) {
            throw tooSlow();
        }
    }

    private SwingPilotException tooSlow() {
        return new SwingPilotException(422, Codes.TABLE_TOO_SLOW, "the search stopped after "
                + (count - unchecked.cardinality()) + " of " + count + " rows because reading them takes too long or the "
                + "table keeps changing; nothing was changed" + (editEnded ? " except that the open cell edit was ended" : "")
                + ". Use the row index, or filter the table in the application");
    }

    /** Notices rows that change between two passes. */
    private final class Watcher implements TableModelListener, RowSorterListener {
        private final TableModel watchedModel = model;
        private final RowSorter<?> watchedSorter = sorter;

        Watcher() {
            watchedModel.addTableModelListener(this);
            if (watchedSorter != null) {
                watchedSorter.addRowSorterListener(this);
            }
        }

        void remove() {
            watchedModel.removeTableModelListener(this);
            if (watchedSorter != null) {
                watchedSorter.removeRowSorterListener(this);
            }
        }

        @Override
        public void sorterChanged(RowSorterEvent e) {
            changed = true;
        }

        @Override
        public void tableChanged(TableModelEvent e) {
            if (!EventQueue.isDispatchThread() || e.getType() != TableModelEvent.UPDATE || e.getFirstRow() < 0
                    || e.getLastRow() >= watchedModel.getRowCount()) {
                changed = true;
                return;
            }
            for (int row = e.getFirstRow(); row <= e.getLastRow() && !changed; row++) {
                try {
                    int view = table.convertRowIndexToView(row);
                    if (view >= 0 && view < count) {
                        unchecked.set(view);
                        low = Math.min(low, view);
                    }
                } catch (IndexOutOfBoundsException ex) {
                    changed = true;
                }
            }
        }
    }
}
