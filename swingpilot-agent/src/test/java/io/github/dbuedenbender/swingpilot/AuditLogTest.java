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
package io.github.dbuedenbender.swingpilot;

import io.github.dbuedenbender.swingpilot.internal.Json;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class AuditLogTest {

    @Rule
    public TemporaryFolder temp = new TemporaryFolder();

    @Test
    public void writesRequestAndErrorWithoutTheRequestBody() throws Exception {
        Path file = temp.newFile("audit.jsonl").toPath();
        AuditLog audit = new AuditLog(file.toString());
        assertTrue(audit.enabled());

        Map<String, String> params = new HashMap<>();
        params.put("op", "click");
        params.put("selector", "saveButton");
        params.put("text", "must-not-be-logged");
        audit.request("POST", "/exec", params);
        audit.error("/exec", Codes.NODE_NOT_FOUND);

        List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        assertEquals(2, lines.size());
        Map<?, ?> request = (Map<?, ?>) Json.parse(lines.get(0));
        assertEquals("request", request.get("event"));
        assertEquals("POST", request.get("method"));
        assertEquals("/exec", request.get("path"));
        assertEquals("click", request.get("op"));
        assertEquals("saveButton", request.get("selector"));
        assertFalse(lines.get(0).contains("must-not-be-logged"));

        Map<?, ?> error = (Map<?, ?>) Json.parse(lines.get(1));
        assertEquals("error", error.get("event"));
        assertEquals(Codes.NODE_NOT_FOUND, error.get("code"));
    }

    @Test
    public void writesDragMetadataWithoutTheTransferredData() throws Exception {
        Path file = temp.newFile("drag-audit.jsonl").toPath();
        AuditLog audit = new AuditLog(file.toString());
        Map<String, String> params = new HashMap<>();
        params.put("source", "dragSource");
        params.put("target", "dragTarget");
        params.put("action", "move");
        params.put("sourceValue", "secret-alpha");
        params.put("targetValue", "secret-beta");
        params.put("text", "secret-text");
        params.put("files", "[\"C:\\\\secret\\\\file.txt\"]");
        audit.request("POST", "/drag", params);

        List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        assertEquals(1, lines.size());
        Map<?, ?> request = (Map<?, ?>) Json.parse(lines.get(0));
        assertEquals("request", request.get("event"));
        assertEquals("/drag", request.get("path"));
        assertEquals("dragSource", request.get("source"));
        assertEquals("dragTarget", request.get("target"));
        assertEquals("move", request.get("action"));
        assertFalse(lines.get(0).contains("secret-alpha"));
        assertFalse(lines.get(0).contains("secret-beta"));
        assertFalse(lines.get(0).contains("secret-text"));
        assertFalse(lines.get(0).contains("secret"));
        assertFalse(lines.get(0).contains("file.txt"));
    }

    @Test
    public void writesReloadEntriesWithClassNamesAndOutcome() throws Exception {
        Path file = temp.newFile("reload-audit.jsonl").toPath();
        AuditLog audit = new AuditLog(file.toString());
        List<String> classes = java.util.Arrays.asList("example.First", "example.Second");
        audit.reload("applied", classes, null);
        audit.reload("rejected", classes, Codes.HOTRELOAD_REJECTED);

        List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        assertEquals(2, lines.size());
        Map<?, ?> applied = (Map<?, ?>) Json.parse(lines.get(0));
        assertEquals("reload", applied.get("event"));
        assertEquals("applied", applied.get("outcome"));
        assertEquals(classes, applied.get("classes"));
        assertFalse(applied.containsKey("code"));
        Map<?, ?> rejected = (Map<?, ?>) Json.parse(lines.get(1));
        assertEquals("rejected", rejected.get("outcome"));
        assertEquals(classes, rejected.get("classes"));
        assertEquals(Codes.HOTRELOAD_REJECTED, rejected.get("code"));
    }

    @Test
    public void blankPathDisablesTheLog() {
        AuditLog audit = new AuditLog("  ");
        assertFalse(audit.enabled());
        audit.request("POST", "/click", new HashMap<String, String>());
        audit.error("/click", Codes.INTERNAL_ERROR);
    }
}