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
package io.github.dbuedenbender.swingpilot.mcp;

import com.sun.net.httpserver.HttpServer;
import io.github.dbuedenbender.swingpilot.internal.Json;
import org.junit.jupiter.api.Test;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The table diff: by key, rows the application re-sorted stay unchanged; by index, every move is a change. */
class TableToolsTest {

    private static final List<String> COLUMNS = List.of("Code", "Group", "Description");

    private static TableTools.Snapshot snap(List<String> columns, List<List<String>> rows) {
        return new TableTools.Snapshot(columns, rows);
    }

    @Test
    void diffByKeyIgnoresMovedRowsAndNamesTheChangedCells() {
        TableTools.Snapshot before = snap(COLUMNS, List.of(
                List.of("A", "G1", "a"), List.of("B", "G2", "b"), List.of("C", "G1", "c")));
        TableTools.Snapshot after = snap(COLUMNS, List.of(
                List.of("C", "G1", "c"), List.of("A", "G1", "a2"), List.of("D", "G3", "d")));
        Map<String, Object> diff = TableTools.compare(before, after, "Code", "default");
        assertEquals("Code", diff.get("key"));
        assertEquals(1, diff.get("unchanged"));
        List<?> changed = (List<?>) diff.get("changed");
        assertEquals(1, changed.size());
        Map<?, ?> change = (Map<?, ?>) changed.get(0);
        assertEquals("A", change.get("key"));
        assertEquals(Map.of("Description", Map.of("before", "a", "after", "a2")), change.get("cells"));
        assertEquals("D", ((Map<?, ?>) ((List<?>) diff.get("added")).get(0)).get("key"));
        Map<?, ?> removed = (Map<?, ?>) ((List<?>) diff.get("removed")).get(0);
        assertEquals("B", removed.get("key"));
        assertEquals("G2", ((Map<?, ?>) removed.get("cells")).get("Group"));
        assertNull(diff.get("columnsChanged"));
    }

    @Test
    void diffByIndexReportsEveryDifferentRow() {
        TableTools.Snapshot before = snap(COLUMNS, List.of(List.of("A", "G1", "a"), List.of("B", "G2", "b")));
        TableTools.Snapshot after = snap(List.of("Code", "Group", "Desc."), List.of(List.of("B", "G2", "b")));
        Map<String, Object> diff = TableTools.compare(before, after, null, "s1");
        assertEquals(0, diff.get("unchanged"));
        assertEquals(1, ((List<?>) diff.get("changed")).size());
        assertEquals(1, ((Map<?, ?>) ((List<?>) diff.get("removed")).get(0)).get("index"));
        assertEquals(true, diff.get("columnsChanged"), "headers that change mid-session are reported");
    }

    @Test
    void duplicateKeysWarnAndUnknownKeysFail() {
        TableTools.Snapshot rows = snap(COLUMNS, List.of(List.of("A", "G1", "a"), List.of("A", "G2", "b")));
        assertTrue(String.valueOf(TableTools.compare(rows, rows, "Code", "x").get("warning")).contains("not unique"));
        assertThrows(ToolError.class, () -> TableTools.compare(rows, rows, "Nope", "x"));
    }

    @Test
    void diffWithoutSnapshotIsAToolError() throws Exception {
        Map<String, Object> r = ToolCatalog.invoke("swing_table",
                Map.of("selector", "table", "action", "diff", "snapshot", "never-taken"), "http://127.0.0.1:1");
        assertEquals(true, r.get("isError"));
        assertTrue(Results.textOf(r).contains("no snapshot 'never-taken'"), Results.textOf(r));
    }

    @Test
    void newTableActionsAndParametersAreInTheSchema() {
        Map<?, ?> props = (Map<?, ?>) ((Map<?, ?>) ToolCatalog.entry("swing_table").definition.get("inputSchema"))
                .get("properties");
        for (String p : List.of("where", "cells", "snapshot", "key", "clicks", "buttonIndex", "settleMs")) {
            assertTrue(props.containsKey(p), p);
        }
        assertEquals(List.of("integer", "string"), ((Map<?, ?>) props.get("row")).get("type"));
        Map<?, ?> setText = (Map<?, ?>) ((Map<?, ?>) ToolCatalog.entry("swing_set_text").definition.get("inputSchema"))
                .get("properties");
        assertEquals(List.of("boolean", "string"), ((Map<?, ?>) setText.get("commit")).get("type"));
        assertTrue(setText.containsKey("typed"));
        assertTrue(setText.containsKey("settleMs"));
    }

    /** Runs {@code body} against a stub endpoint that answers /exec with {@code answer} and records the queries. */
    private static List<String> withStub(AtomicReference<String> answer, Body body) throws Exception {
        List<String> queries = new CopyOnWriteArrayList<>();
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            boolean exec = exchange.getRequestURI().getPath().equals("/exec");
            if (exec) {
                String form = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                queries.add("&" + (form.isEmpty() ? exchange.getRequestURI().getQuery() : form) + "&");
            }
            byte[] out = (exec ? answer.get() : "{}").getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, out.length);
            exchange.getResponseBody().write(out);
            exchange.close();
        });
        server.start();
        try {
            body.run("http://127.0.0.1:" + server.getAddress().getPort());
        } finally {
            server.stop(0);
        }
        return queries;
    }

    private interface Body {
        void run(String base) throws Exception;
    }

    private static Map<?, ?> table(String base, Map<String, Object> args) throws Exception {
        return (Map<?, ?>) Json.parse(Results.textOf(TableTools.table(args, base)));
    }

    private static String rows(int from, int to, int count, String cells) {
        return "{\"columns\":[\"Code\"],\"rowCount\":" + count + ",\"from\":" + from + ",\"to\":" + to
                + ",\"complete\":true,\"rows\":[],\"cells\":" + cells + "}";
    }

    @Test
    void snapshotReadsTheMaximumAndWarnsWhenRowsAreLeftOut() throws Exception {
        AtomicReference<String> answer = new AtomicReference<>(rows(0, 1, 2, "[[\"A\"],[\"B\"]]"));
        List<String> queries = withStub(answer, base -> {
            assertNull(table(base, Map.of("action", "rows", "snapshot", "s", "selector", "t")).get("warning"));
            assertNull(table(base, Map.of("action", "diff", "snapshot", "s", "selector", "t")).get("warning"));
            answer.set(rows(0, 1, 6000, "[[\"A\"],[\"B\"]]"));
            String after = String.valueOf(table(base, Map.of("action", "diff", "snapshot", "s", "selector", "t")).get("warning"));
            assertTrue(after.contains("read now are incomplete") && after.contains("0 to 1 of 6000"), after);
            String taken = String.valueOf(table(base, Map.of("action", "rows", "snapshot", "s", "selector", "t")).get("warning"));
            assertTrue(taken.contains("snapshot is incomplete"), taken);
            answer.set(rows(0, 1, 2, "[[\"A\"],[\"B\"]]"));
            String before = String.valueOf(table(base, Map.of("action", "diff", "snapshot", "s", "selector", "t")).get("warning"));
            assertTrue(before.contains("snapshot is incomplete"), before);
            answer.set(answer.get().replace("\"complete\":true", "\"complete\":false"));
            assertTrue(String.valueOf(table(base, Map.of("action", "rows", "snapshot", "s", "selector", "t"))
                    .get("warning")).contains("could not be read"));
        });
        for (String q : queries) {
            assertTrue(q.contains("&limit=5000&"), q);
        }
    }

    @Test
    void diffReadsTheRowsOfTheSnapshot() throws Exception {
        AtomicReference<String> answer = new AtomicReference<>(rows(10, 11, 50, "[[\"A\"],[\"B\"]]"));
        List<String> queries = withStub(answer, base -> {
            table(base, Map.of("action", "rows", "snapshot", "s", "selector", "t", "from", 10, "to", 11, "raw", true,
                    "where", "Code=A", "settleMs", 50));
            answer.set(rows(10, 11, 50, "[[\"A\"],[\"C\"]]"));
            Map<?, ?> diff = table(base, Map.of("action", "diff", "snapshot", "s", "selector", "t", "from", 0, "limit", 5,
                    "where", "Code=A"));
            Map<?, ?> changed = (Map<?, ?>) ((List<?>) diff.get("changed")).get(0);
            assertEquals(11L, ((Number) changed.get("index")).longValue(), "the index is the row in the table");
        });
        assertTrue(queries.get(0).contains("&where=Code"), queries.get(0));
        String diff = queries.get(1);
        for (String part : List.of("&from=10&", "&to=11&", "&raw=true&", "&settleMs=50&", "&limit=5000&", "&cells=true&")) {
            assertTrue(diff.contains(part), part + " in " + diff);
        }
        assertFalse(diff.contains("&where="), diff);
    }

    @Test
    void selectionAllCallsSelectAll() throws Exception {
        List<String> queries = withStub(new AtomicReference<>("{\"status\":\"done\"}"),
                base -> TableTools.selection(Map.of("action", "all", "selector", "t"), base));
        assertTrue(queries.get(0).contains("&op=selectAll&"), queries.get(0));
    }
}
