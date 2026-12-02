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

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
}
