/*
 * Copyright 2026 SwingPilot contributors
 * Derived from FxPilot 1.1.1 (https://github.com/dbuedenbender/fxpilot), Copyright 2026 FxPilot contributors.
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
package io.github.dbuedenbender.swingpilot.mcp;

import io.github.dbuedenbender.swingpilot.internal.Json;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Dispatchers for table and selection actions, plus table snapshots and their diff. */
final class TableTools {

    static final String DEFAULT_SNAPSHOT = "default";
    private static final String KEYS_NOT_UNIQUE =
            "key values are not unique; rows with the same key are compared only once";

    /** Rows saved by action=rows with snapshot=..., per endpoint and name; they live as long as the server. */
    private static final Map<String, Snapshot> SNAPSHOTS = new ConcurrentHashMap<>();

    private TableTools() {
    }

    static Map<String, Object> selection(Map<String, Object> a, String base) throws Exception {
        String action = Results.str(a.get("action"));
        if (action == null) {
            throw new RpcError(-32602, "action is required");
        }
        switch (action) {
            case "rows": return ToolHandlers.exec("selectRows", a, base);
            case "all": return ToolHandlers.exec("selectAll", a, base);
            case "clear": return ToolHandlers.exec("clearSelection", a, base);
            default: throw new RpcError(-32602, "Unknown selection action: " + action);
        }
    }

    static Map<String, Object> table(Map<String, Object> a, String base) throws Exception {
        String action = Results.str(a.get("action"));
        if (action == null) {
            throw new RpcError(-32602, "action is required");
        }
        switch (action) {
            case "cell": return ToolHandlers.exec("tableCell", a, base);
            case "rows": return a.get("snapshot") == null ? ToolHandlers.exec("tableRows", a, base) : snapshot(a, base);
            case "diff": return diff(a, base);
            case "edit": return ToolHandlers.exec("tableEdit", a, base);
            case "click": return ToolHandlers.exec("tableClick", a, base);
            case "lookup": return ToolHandlers.exec("tableLookup", a, base);
            case "sort": return ToolHandlers.exec("tableSort", a, base);
            case "select": return ToolHandlers.exec("tableSelect", a, base);
            case "scroll": return ToolHandlers.exec("tableScroll", a, base);
            default: throw new RpcError(-32602, "Unknown table action: " + action);
        }
    }

    /** Rows a snapshot and its diff read when the caller gives no limit; the endpoint's maximum. */
    private static final int SNAPSHOT_LIMIT = 5000;

    static final class Snapshot {
        final List<String> columns;
        final List<List<String>> cells;
        /** Table row of the first entry in {@code cells}. */
        final int from;
        /** The arguments that decide which rows are read and how; diff reads with the same ones. */
        final Map<String, Object> scope;
        /** What the read did not cover, or null. */
        final String warning;

        Snapshot(List<String> columns, List<List<String>> cells) {
            this(columns, cells, 0, Map.of(), null);
        }

        private Snapshot(List<String> columns, List<List<String>> cells, int from, Map<String, Object> scope,
                String warning) {
            this.columns = columns;
            this.cells = cells;
            this.from = from;
            this.scope = scope;
            this.warning = warning;
        }

        static Snapshot of(Map<String, Object> rows, Map<String, Object> scope) {
            return new Snapshot(strings(rows.get("columns")), cellRows(rows.get("cells")), number(rows.get("from"), 0),
                    scope, coverage(rows));
        }
    }

    /** What an answer of tableRows leaves out, plus the endpoint's own warning; null when it is the whole table. */
    private static String coverage(Map<String, Object> rows) {
        List<String> parts = new ArrayList<>();
        int from = number(rows.get("from"), 0);
        int count = number(rows.get("rowCount"), 0);
        int to = number(rows.get("to"), count - 1);
        if (from > 0 || to < count - 1) {
            parts.add("only rows " + from + " to " + to + " of " + count
                    + " were read, so changes in other rows are not found");
        }
        if (Boolean.FALSE.equals(rows.get("complete"))) {
            parts.add("some of these rows could not be read, so rows can be compared with the wrong ones");
        }
        if (rows.get("warning") != null) {
            parts.add(String.valueOf(rows.get("warning")));
        }
        return parts.isEmpty() ? null : String.join("; ", parts);
    }

    private static int number(Object o, int def) {
        return o instanceof Number ? ((Number) o).intValue() : def;
    }

    /** action=rows with snapshot=<name>: reads the rows like rows, keeps their cells and answers as usual. */
    private static Map<String, Object> snapshot(Map<String, Object> a, String base) throws Exception {
        Map<String, Object> args = new LinkedHashMap<>(a);
        args.putIfAbsent("limit", SNAPSHOT_LIMIT);
        Map<String, Object> result = readCells(args, base);
        if (Boolean.TRUE.equals(result.get("isError"))) {
            return result;
        }
        Map<String, Object> rows = parse(result);
        Snapshot taken = Snapshot.of(rows, ToolHandlers.pick(args, "from", "to", "limit", "settleMs", "raw"));
        SNAPSHOTS.put(key(a, base), taken);
        if (taken.warning != null) {
            rows.put("warning", "the snapshot is incomplete: " + taken.warning);
        }
        if (!Boolean.TRUE.equals(a.get("cells"))) {
            rows.remove("cells");
        }
        rows.put("snapshot", snapshotName(a));
        return Results.text(Json.write(rows));
    }

    /**
     * action=diff: reads the rows again and compares them with the snapshot. With {@code key} (a column header)
     * rows are matched by that column, so rows the application moved count as unchanged; without it, by index.
     * Range, limit, settleMs and raw are those of the snapshot: other rows would be compared with the wrong ones.
     */
    private static Map<String, Object> diff(Map<String, Object> a, String base) throws Exception {
        Snapshot before = SNAPSHOTS.get(key(a, base));
        if (before == null) {
            throw new ToolError("no snapshot '" + snapshotName(a) + "'; call swing_table action=rows snapshot="
                    + snapshotName(a) + " first");
        }
        Map<String, Object> args = ToolHandlers.pick(a, "selector", "within", "nth", "port");
        args.putAll(before.scope);
        Map<String, Object> result = readCells(args, base);
        if (Boolean.TRUE.equals(result.get("isError"))) {
            return result;
        }
        Snapshot after = Snapshot.of(parse(result), before.scope);
        return Results.text(Json.write(compare(before, after, Results.str(a.get("key")), snapshotName(a))));
    }

    static Map<String, Object> compare(Snapshot before, Snapshot after, String keyColumn, String name) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("snapshot", name);
        out.put("rowsBefore", before.cells.size());
        out.put("rowsAfter", after.cells.size());
        if (!before.columns.equals(after.columns)) {
            out.put("columnsBefore", before.columns);
            out.put("columnsChanged", true);
        }
        warn(out, before.warning == null ? null : "the snapshot is incomplete: " + before.warning);
        warn(out, after.warning == null ? null : "the rows read now are incomplete: " + after.warning);
        List<Object> added = new ArrayList<>();
        List<Object> removed = new ArrayList<>();
        List<Object> changed = new ArrayList<>();
        int unchanged = 0;
        if (keyColumn != null && !keyColumn.isBlank()) {
            int k = after.columns.indexOf(keyColumn);
            int kBefore = before.columns.indexOf(keyColumn);
            if (k < 0 || kBefore < 0) {
                throw new ToolError("no column '" + keyColumn + "' (key must be a header text). Columns: " + after.columns);
            }
            out.put("key", keyColumn);
            Map<String, List<String>> old = byKey(before.cells, kBefore, out);
            Map<String, List<String>> now = byKey(after.cells, k, out);
            for (Map.Entry<String, List<String>> e : now.entrySet()) {
                List<String> was = old.get(e.getKey());
                if (was == null) {
                    added.add(row("key", e.getKey(), e.getValue(), after.columns));
                } else if (!was.equals(e.getValue())) {
                    changed.add(change("key", e.getKey(), was, e.getValue(), after.columns));
                } else {
                    unchanged++;
                }
            }
            for (Map.Entry<String, List<String>> e : old.entrySet()) {
                if (!now.containsKey(e.getKey())) {
                    removed.add(row("key", e.getKey(), e.getValue(), before.columns));
                }
            }
        } else {
            int n = Math.max(before.cells.size(), after.cells.size());
            for (int i = 0; i < n; i++) {
                List<String> was = i < before.cells.size() ? before.cells.get(i) : null;
                List<String> is = i < after.cells.size() ? after.cells.get(i) : null;
                if (was == null) {
                    added.add(row("index", after.from + i, is, after.columns));
                } else if (is == null) {
                    removed.add(row("index", after.from + i, was, before.columns));
                } else if (!was.equals(is)) {
                    changed.add(change("index", after.from + i, was, is, after.columns));
                } else {
                    unchanged++;
                }
            }
        }
        out.put("added", added);
        out.put("removed", removed);
        out.put("changed", changed);
        out.put("unchanged", unchanged);
        return out;
    }

    private static Map<String, List<String>> byKey(List<List<String>> cells, int column, Map<String, Object> out) {
        Map<String, List<String>> m = new LinkedHashMap<>();
        boolean unique = true;
        for (List<String> r : cells) {
            String k = column < r.size() ? r.get(column) : "";
            if (m.put(k, r) != null) {
                unique = false;
            }
        }
        if (!unique) {
            warn(out, KEYS_NOT_UNIQUE);
        }
        return m;
    }

    private static void warn(Map<String, Object> out, String warning) {
        String present = Results.str(out.get("warning"));
        if (warning != null && (present == null || !present.contains(warning))) {
            out.put("warning", present == null ? warning : present + ". " + warning);
        }
    }

    private static Map<String, Object> row(String idName, Object id, List<String> cells, List<String> columns) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put(idName, id);
        m.put("cells", label(cells, columns));
        return m;
    }

    private static Map<String, Object> change(String idName, Object id, List<String> was, List<String> is,
            List<String> columns) {
        Map<String, Object> cells = new LinkedHashMap<>();
        for (int c = 0; c < Math.max(was.size(), is.size()); c++) {
            String before = c < was.size() ? was.get(c) : null;
            String after = c < is.size() ? is.get(c) : null;
            if (before == null ? after != null : !before.equals(after)) {
                Map<String, Object> pair = new LinkedHashMap<>();
                pair.put("before", before);
                pair.put("after", after);
                cells.put(c < columns.size() ? columns.get(c) : String.valueOf(c), pair);
            }
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put(idName, id);
        m.put("cells", cells);
        return m;
    }

    private static Map<String, Object> label(List<String> cells, List<String> columns) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int c = 0; c < cells.size(); c++) {
            m.put(c < columns.size() ? columns.get(c) : String.valueOf(c), cells.get(c));
        }
        return m;
    }

    private static Map<String, Object> readCells(Map<String, Object> a, String base) throws Exception {
        Map<String, Object> args = new LinkedHashMap<>(a);
        args.remove("snapshot");
        args.remove("key");
        args.put("cells", true);
        return ToolHandlers.exec("tableRows", args, base);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> parse(Map<String, Object> result) {
        Object parsed = Json.parse(Results.textOf(result));
        if (!(parsed instanceof Map)) {
            throw new ToolError("unexpected answer from the endpoint: " + Results.textOf(result));
        }
        return new LinkedHashMap<>((Map<String, Object>) parsed);
    }

    private static List<String> strings(Object o) {
        List<String> out = new ArrayList<>();
        if (o instanceof List) {
            for (Object v : (List<?>) o) {
                out.add(v == null ? "" : String.valueOf(v));
            }
        }
        return out;
    }

    private static List<List<String>> cellRows(Object o) {
        if (!(o instanceof List)) {
            throw new ToolError("the endpoint returned no cells; update the SwingPilot agent in the application");
        }
        List<List<String>> out = new ArrayList<>();
        for (Object r : (List<?>) o) {
            out.add(strings(r));
        }
        return out;
    }

    private static String snapshotName(Map<String, Object> a) {
        String name = Results.str(a.get("snapshot"));
        return name == null || name.isBlank() ? DEFAULT_SNAPSHOT : name.trim();
    }

    private static String key(Map<String, Object> a, String base) {
        return base + "|" + snapshotName(a);
    }
}
