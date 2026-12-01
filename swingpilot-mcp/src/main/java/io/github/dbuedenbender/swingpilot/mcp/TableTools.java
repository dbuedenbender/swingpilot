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

    static final class Snapshot {
        final List<String> columns;
        final List<List<String>> cells;

        Snapshot(List<String> columns, List<List<String>> cells) {
            this.columns = columns;
            this.cells = cells;
        }
    }

    /** action=rows with snapshot=<name>: reads the rows like rows, keeps their cells and answers as usual. */
    private static Map<String, Object> snapshot(Map<String, Object> a, String base) throws Exception {
        Map<String, Object> result = readCells(a, base);
        if (Boolean.TRUE.equals(result.get("isError"))) {
            return result;
        }
        Map<String, Object> rows = parse(result);
        SNAPSHOTS.put(key(a, base), new Snapshot(strings(rows.get("columns")), cellRows(rows.get("cells"))));
        if (!Boolean.TRUE.equals(a.get("cells"))) {
            rows.remove("cells");
        }
        rows.put("snapshot", snapshotName(a));
        return Results.text(Json.write(rows));
    }

    /**
     * action=diff: reads the rows again and compares them with the snapshot. With {@code key} (a column header)
     * rows are matched by that column, so rows the application moved count as unchanged; without it, by index.
     */
    private static Map<String, Object> diff(Map<String, Object> a, String base) throws Exception {
        Snapshot before = SNAPSHOTS.get(key(a, base));
        if (before == null) {
            throw new ToolError("no snapshot '" + snapshotName(a) + "'; call swing_table action=rows snapshot="
                    + snapshotName(a) + " first");
        }
        Map<String, Object> result = readCells(a, base);
        if (Boolean.TRUE.equals(result.get("isError"))) {
            return result;
        }
        Map<String, Object> rows = parse(result);
        Snapshot after = new Snapshot(strings(rows.get("columns")), cellRows(rows.get("cells")));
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
                    added.add(row("index", i, is, after.columns));
                } else if (is == null) {
                    removed.add(row("index", i, was, before.columns));
                } else if (!was.equals(is)) {
                    changed.add(change("index", i, was, is, after.columns));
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
        for (List<String> r : cells) {
            String k = column < r.size() ? r.get(column) : "";
            if (m.put(k, r) != null) {
                out.put("warning", "key values are not unique; rows with the same key are compared only once");
            }
        }
        return m;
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
