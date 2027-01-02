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
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** The hotReload write operation, its endpoint validation, structural rejection and audit entries. */
public class HotReloadEndpointTest {

    private static final String CLIENT = "X-SwingPilot-Client: test";

    @Rule
    public TemporaryFolder temp = new TemporaryFolder();

    @Before
    public void reset() {
        SwingPilotServer.stop();
        Policy.setHotReloadAllowed(false);
        Policy.setReadOnly(true);
        HotReload.clear();
        DenyList.setDenyPatterns(Collections.<String>emptyList());
    }

    @After
    public void cleanup() {
        SwingPilotServer.stop();
        Policy.setHotReloadAllowed(false);
        Policy.setReadOnly(true);
        HotReload.clear();
        DenyList.setDenyPatterns(Collections.<String>emptyList());
    }

    private static byte[] valueClass(String className, int value) {
        TestClassFiles.Builder b = TestClassFiles.builder(className);
        TestClassFiles.Code init = b.code();
        init.op(TestClassFiles.ALOAD_0);
        init.invokespecial("java.lang.Object", "<init>", "()V");
        init.op(TestClassFiles.RETURN);
        b.method("<init>", "()V", TestClassFiles.ACC_PUBLIC, init);
        TestClassFiles.Code method = b.code();
        method.iconst(value);
        method.ireturn();
        b.method("value", "()I", TestClassFiles.ACC_PUBLIC, method);
        return b.build();
    }

    private static byte[] structuralClass(String className) {
        TestClassFiles.Builder b = TestClassFiles.builder(className);
        b.field("count", "I", TestClassFiles.ACC_PRIVATE);
        TestClassFiles.Code method = b.code();
        method.iconst(1);
        method.ireturn();
        b.method("value", "()I", TestClassFiles.ACC_PUBLIC, method);
        return b.build();
    }

    private static void writeClass(Path folder, String className, byte[] bytes) throws IOException {
        Path file = folder.resolve(className.replace('.', File.separatorChar) + ".class");
        Files.createDirectories(file.getParent());
        Files.write(file, bytes);
    }

    private void start(Path folder, Path audit, boolean readOnly) {
        Map<String, String> args = new HashMap<String, String>();
        args.put("readonly", String.valueOf(readOnly));
        args.put("hotreload", "true");
        args.put("hotreloadFolders", folder.toString());
        if (audit != null) {
            args.put("auditFile", audit.toString());
        }
        SwingPilotServer.start(0, "none", args);
    }

    private static List<Map<?, ?>> reloadAudit(Path audit) throws IOException {
        List<Map<?, ?>> entries = new ArrayList<Map<?, ?>>();
        if (!Files.exists(audit)) {
            return entries;
        }
        for (String line : Files.readAllLines(audit, StandardCharsets.UTF_8)) {
            Map<?, ?> entry = (Map<?, ?>) Json.parse(line);
            if ("reload".equals(entry.get("event"))) {
                entries.add(entry);
            }
        }
        return entries;
    }

    @Test
    public void hotReloadIsAWriteOperationAndValidatesItsArguments() throws Exception {
        Path folder = temp.newFolder("operations").toPath();
        start(folder, null, false);
        Map<?, ?> operations = (Map<?, ?>) Json.parse(RawHttp.get("/operations").body);
        assertTrue(((List<?>) operations.get("write")).contains("hotReload"));
        assertFalse(((List<?>) operations.get("read")).contains("hotReload"));
        RawHttp get = RawHttp.get("/exec?op=hotReload&classes=example.X");
        assertEquals(405, get.status);
        assertTrue(get.hasCode("METHOD_NOT_ALLOWED"));
        RawHttp missing = RawHttp.post("/exec", "op=hotReload", CLIENT);
        assertEquals(400, missing.status);
        assertTrue(missing.hasCode("INVALID_VALUE"));
        assertTrue(missing.body, missing.body.contains("classes is required"));
        RawHttp invalid = RawHttp.post("/exec", "op=hotReload&classes=example/Bad", CLIENT);
        assertEquals(400, invalid.status);
        assertTrue(invalid.hasCode("INVALID_VALUE"));
    }

    @Test
    public void structuralChangeIsRejectedBeforeApplyWithReasonAndAudited() throws Exception {
        Path folder = temp.newFolder("structural").toPath();
        Path audit = temp.newFile("structural-audit.jsonl").toPath();
        byte[] baseline = valueClass("example.Structural", 1);
        writeClass(folder, "example.Structural", structuralClass("example.Structural"));
        ClassSnapshots.record("example.Structural", baseline);
        start(folder, audit, false);
        RawHttp r = RawHttp.post("/exec", "op=hotReload&classes=example.Structural", CLIENT);
        assertEquals(409, r.status);
        assertTrue(r.body, r.hasCode("HOTRELOAD_REJECTED"));
        assertTrue(r.body, r.body.contains("structural changes cannot be applied"));
        assertTrue(r.body, r.body.contains("no class was changed"));
        assertTrue(r.body, r.body.contains("added field count:I"));
        assertTrue(r.body, r.body.contains("\"applied\":false"));
        assertTrue(r.body, r.body.contains("\"executed\":false"));
        assertTrue(r.body, r.body.contains("\"reason\":\"structuralChange\""));
        assertTrue(r.body, r.body.contains("\"restartRequired\":true"));
        assertTrue(r.body, r.body.contains("Restart the application"));
        assertTrue(r.body, r.body.contains("unsaved input"));
        assertTrue(r.body, r.body.contains("\"changedMethods\""));
        assertArrayEquals(baseline, ClassSnapshots.recorded("example.Structural"));
        List<Map<?, ?>> entries = reloadAudit(audit);
        assertEquals(1, entries.size());
        assertEquals("rejected", entries.get(0).get("outcome"));
        assertEquals(Codes.HOTRELOAD_REJECTED, entries.get(0).get("code"));
        assertEquals(Collections.singletonList("example.Structural"), entries.get(0).get("classes"));
    }

    @Test
    public void screenRebuildModeValidatesAcceptsAliasesAndAppearsInTheAnswer() throws Exception {
        Path folder = temp.newFolder("modes").toPath();
        byte[] baseline = valueClass("example.Mode", 1);
        writeClass(folder, "example.Mode", baseline);
        ClassSnapshots.record("example.Mode", baseline);
        start(folder, null, false);

        RawHttp alias = RawHttp.post("/exec", "op=hotReload&classes=example.Mode&rebuild=never", CLIENT);
        assertEquals(alias.body, 200, alias.status);
        Map<?, ?> aliasBody = (Map<?, ?>) Json.parse(alias.body);
        assertEquals("unchanged", aliasBody.get("outcome"));
        assertEquals("never", aliasBody.get("mode"));
        assertTrue(aliasBody.containsKey("rebuilt"));
        assertTrue(aliasBody.containsKey("unrebuildable"));

        RawHttp all = RawHttp.post("/exec", "op=hotReload&classes=example.Mode&mode=all", CLIENT);
        assertEquals(all.body, 200, all.status);
        assertEquals("all", ((Map<?, ?>) Json.parse(all.body)).get("mode"));

        RawHttp invalid = RawHttp.post("/exec", "op=hotReload&classes=example.Mode&mode=sometimes", CLIENT);
        assertEquals(400, invalid.status);
        assertTrue(invalid.body, invalid.hasCode("INVALID_VALUE"));
        assertTrue(invalid.body, invalid.body.contains("automatic, never or all"));
    }

    @Test
    public void unchangedClassesReportNoChangesAndAreAudited() throws Exception {
        Path folder = temp.newFolder("unchanged").toPath();
        Path audit = temp.newFile("unchanged-audit.jsonl").toPath();
        byte[] baseline = valueClass("example.Unchanged", 1);
        writeClass(folder, "example.Unchanged", baseline);
        ClassSnapshots.record("example.Unchanged", baseline);
        start(folder, audit, false);
        RawHttp r = RawHttp.post("/exec", "op=hotReload&classes=example.Unchanged", CLIENT);
        assertEquals(r.body, 200, r.status);
        Map<?, ?> body = (Map<?, ?>) Json.parse(r.body);
        assertEquals("unchanged", body.get("outcome"));
        assertEquals(Boolean.FALSE, body.get("applied"));
        assertTrue(((List<?>) body.get("changed")).isEmpty());
        assertTrue(((List<?>) body.get("changedMethods")).isEmpty());
        assertTrue(String.valueOf(body.get("message")).contains("No changed classes"));
        List<Map<?, ?>> entries = reloadAudit(audit);
        assertEquals(1, entries.size());
        assertEquals("unchanged", entries.get(0).get("outcome"));
        assertEquals(Collections.singletonList("example.Unchanged"), entries.get(0).get("classes"));
    }

    @Test
    public void methodChangeWithoutAgentIsRejectedAndLeavesTheSnapshotAndDenyListIntact() throws Exception {
        Path folder = temp.newFolder("no-agent").toPath();
        Path audit = temp.newFile("no-agent-audit.jsonl").toPath();
        byte[] baseline = valueClass("example.NoAgent", 1);
        writeClass(folder, "example.NoAgent", valueClass("example.NoAgent", 2));
        ClassSnapshots.record("example.NoAgent", baseline);
        start(folder, audit, false);
        RawHttp r = RawHttp.post("/exec", "op=hotReload&classes=example.NoAgent", CLIENT);
        assertEquals(409, r.status);
        assertTrue(r.body, r.hasCode("HOTRELOAD_REJECTED"));
        assertTrue(r.body, r.body.contains("Java agent") || r.body.contains("manifest"));
        assertTrue(r.body, r.body.contains("\"applied\":false"));
        assertTrue(r.body, r.body.contains("\"executed\":false"));
        assertArrayEquals(baseline, ClassSnapshots.recorded("example.NoAgent"));
        List<Map<?, ?>> entries = reloadAudit(audit);
        assertEquals(1, entries.size());
        assertEquals("rejected", entries.get(0).get("outcome"));
        assertEquals(Codes.HOTRELOAD_REJECTED, entries.get(0).get("code"));

        DenyList.setDenyPatterns(Collections.singletonList("class=example.NoAgent"));
        RawHttp denied = RawHttp.post("/exec", "op=hotReload&classes=example.NoAgent", CLIENT);
        assertEquals(403, denied.status);
        assertTrue(denied.body, denied.hasCode("NODE_DENIED"));
        entries = reloadAudit(audit);
        assertEquals(2, entries.size());
        assertEquals(Codes.NODE_DENIED, entries.get(1).get("code"));
    }

    @Test
    public void readOnlyModeAndDisabledPermissionRejectTheOperation() throws Exception {
        Path folder = temp.newFolder("read-only").toPath();
        start(folder, null, true);
        RawHttp readOnly = RawHttp.post("/exec", "op=hotReload&classes=example.X", CLIENT);
        assertEquals(403, readOnly.status);
        assertTrue(readOnly.body, readOnly.hasCode("READ_ONLY"));
        SwingPilotServer.stop();

        Map<String, String> args = new HashMap<String, String>();
        args.put("readonly", "false");
        args.put("hotreloadFolders", folder.toString());
        SwingPilotServer.start(0, "none", args);
        RawHttp disabled = RawHttp.post("/exec", "op=hotReload&classes=example.X", CLIENT);
        assertEquals(403, disabled.status);
        assertTrue(disabled.body, disabled.hasCode("HOTRELOAD_DISABLED"));
    }
}
