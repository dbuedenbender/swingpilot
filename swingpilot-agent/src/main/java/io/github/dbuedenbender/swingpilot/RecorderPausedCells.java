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
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.TimeUnit;
import javax.swing.JTable;
import javax.swing.table.TableModel;

/**
 * Which cell values appeared while the recording was paused. Compares digests of the values per column and not per row,
 * because rows can move.
 */
final class RecorderPausedCells {

    /** As for row conditions: reading more rows could make a lazy table load from its database. */
    private static final int MAX_ROWS = 500;
    private static final long MAX_MS = 300;

    private final UserRecorder recorder;
    private Map<JTable, List<Set<String>>> atPause;
    /** New values by column of the model; null for a table that could not be read completely. */
    private final Map<JTable, List<Set<String>>> entered = new WeakHashMap<>();

    RecorderPausedCells(UserRecorder recorder) {
        this.recorder = recorder;
    }

    void paused(List<Component> all) {
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(MAX_MS);
        atPause = new WeakHashMap<>();
        for (Component c : all) {
            if (c instanceof JTable) {
                atPause.put((JTable) c, read((JTable) c, deadline));
            }
        }
    }

    void resumed(List<Component> all) {
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(MAX_MS);
        for (Component c : all) {
            if (atPause != null && c instanceof JTable) {
                JTable table = (JTable) c;
                List<Set<String>> before = atPause.get(table);
                List<Set<String>> now = read(table, deadline);
                boolean unknown = now == null || before == null && atPause.containsKey(table)
                        || entered.containsKey(table) && entered.get(table) == null;
                entered.put(table, unknown ? null : added(entered.get(table), before, now));
            }
        }
        atPause = null;
    }

    private static List<Set<String>> added(List<Set<String>> earlier, List<Set<String>> before, List<Set<String>> now) {
        for (int column = 0; column < now.size(); column++) {
            if (before != null && column < before.size()) {
                now.get(column).removeAll(before.get(column));
            }
            if (earlier != null && column < earlier.size()) {
                now.get(column).addAll(earlier.get(column));
            }
        }
        return now;
    }

    void forget() {
        atPause = null;
        entered.clear();
    }

    /** Whether the cell can hold what was entered during a pause. Row and column of the view. */
    boolean contains(JTable table, int row, int column) {
        if (!entered.containsKey(table)) {
            return false;
        }
        String value = text(table.getValueAt(row, column));
        List<Set<String>> columns = entered.get(table);
        int c = table.convertColumnIndexToModel(column);
        return !value.isEmpty() && (columns == null || c < columns.size() && columns.get(c).contains(digest(value)));
    }

    /** {@code text} continues such a value, so the cell stays out of the plan from now on too. */
    void add(JTable table, int modelColumn, String text) {
        List<Set<String>> columns = entered.get(table);
        if (columns != null && modelColumn < columns.size()) {
            columns.get(modelColumn).add(digest(text));
        }
    }

    private List<Set<String>> read(JTable table, long deadline) {
        TableModel model = table.getModel();
        List<Set<String>> columns = new ArrayList<>();
        try {
            int rows = model.getRowCount();
            if (rows > MAX_ROWS) {
                return null;
            }
            for (int column = 0; column < model.getColumnCount(); column++) {
                Set<String> values = new HashSet<>();
                for (int row = 0; row < rows; row++) {
                    if (System.nanoTime() > deadline) {
                        return null;
                    }
                    String value = text(model.getValueAt(row, column));
                    if (!value.isEmpty()) {
                        values.add(digest(value));
                    }
                }
                columns.add(values);
            }
        } catch (RuntimeException e) {
            return null; // from the application's model
        }
        return columns;
    }

    private static String text(Object value) {
        String text = value == null ? "" : String.valueOf(value);
        return text == null ? "" : text;
    }

    private String digest(String text) {
        return recorder.secrets().digest(text.toCharArray());
    }
}
