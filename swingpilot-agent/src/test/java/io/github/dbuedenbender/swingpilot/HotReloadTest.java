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
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class HotReloadTest {

    @Rule
    public TemporaryFolder temp = new TemporaryFolder();

    @Before
    public void reset() {
        Policy.setHotReloadAllowed(false);
        Policy.setReadOnly(true);
        HotReload.clear();
        DenyList.setDenyPatterns(Collections.<String>emptyList());
    }

    @After
    public void cleanup() {
        Policy.setHotReloadAllowed(false);
        Policy.setReadOnly(true);
        HotReload.clear();
        DenyList.setDenyPatterns(Collections.<String>emptyList());
    }

    private static Path classFile(Path folder, String className) throws IOException {
        Path file = folder.resolve(className.replace('.', File.separatorChar) + ".class");
        Files.createDirectories(file.getParent());
        Files.write(file, new byte[]{1, 2, 3});
        return file;
    }

    private void allow(Path folder) {
        Policy.setHotReloadAllowed(true);
        Policy.setReadOnly(false);
        HotReload.setClassFolders(Collections.singletonList(folder));
    }

    private static List<String> classes(String... names) {
        return Arrays.asList(names);
    }

    @Test
    public void disabledByDefaultAndNoClassIsLoadedOrChanged() throws Exception {
        Path folder = temp.newFolder("classes").toPath();
        classFile(folder, "example.Allowed");
        HotReload.setClassFolders(Collections.singletonList(folder));
        Policy.setReadOnly(false);
        final boolean[] called = {false};
        Path auditFile = temp.newFile("audit.jsonl").toPath();
        AuditLog audit = new AuditLog(auditFile.toString());
        assertFalse(HotReload.enabled());
        try {
            HotReload.reload(classes("example.Allowed"), audit, new HotReload.Redefiner() {
                @Override
                public void redefine(Map<String, byte[]> bytes) {
                    called[0] = true;
                }
            });
            fail("hot reload must be disabled without the switch");
        } catch (SwingPilotException e) {
            assertEquals(403, e.status);
            assertEquals(Codes.HOTRELOAD_DISABLED, e.code);
            assertTrue(e.getMessage().contains("swingpilot.hotreload=false"));
        }
        assertFalse("no class may be changed", called[0]);
        List<String> lines = Files.readAllLines(auditFile, StandardCharsets.UTF_8);
        assertEquals(1, lines.size());
        Map<?, ?> entry = (Map<?, ?>) Json.parse(lines.get(0));
        assertEquals("reload", entry.get("event"));
        assertEquals("rejected", entry.get("outcome"));
        assertEquals(Codes.HOTRELOAD_DISABLED, entry.get("code"));
        assertEquals(classes("example.Allowed"), entry.get("classes"));
    }

    @Test
    public void readOnlyRejectsHotReloadEvenWhenTheSwitchIsOn() throws Exception {
        Path folder = temp.newFolder("classes").toPath();
        classFile(folder, "example.Allowed");
        Policy.setHotReloadAllowed(true);
        Policy.setReadOnly(true);
        HotReload.setClassFolders(Collections.singletonList(folder));
        final boolean[] called = {false};
        assertFalse(HotReload.enabled());
        try {
            HotReload.reload(classes("example.Allowed"), new AuditLog(""), new HotReload.Redefiner() {
                @Override
                public void redefine(Map<String, byte[]> bytes) {
                    called[0] = true;
                }
            });
            fail("read-only mode must reject hot reload");
        } catch (SwingPilotException e) {
            assertEquals(403, e.status);
            assertEquals(Codes.READ_ONLY, e.code);
            assertTrue(e.getMessage().contains("read-only"));
        }
        assertFalse(called[0]);
    }

    @Test
    public void classOutsideTheConfiguredFoldersIsRejected() throws Exception {
        Path folder = temp.newFolder("classes").toPath();
        classFile(folder, "example.Allowed");
        classFile(temp.newFolder("outside").toPath(), "example.Outside");
        allow(folder);
        final boolean[] called = {false};
        try {
            HotReload.reload(classes("example.Outside"), new AuditLog(""), new HotReload.Redefiner() {
                @Override
                public void redefine(Map<String, byte[]> bytes) {
                    called[0] = true;
                }
            });
            fail("a class outside the configured folders must be rejected");
        } catch (SwingPilotException e) {
            assertEquals(403, e.status);
            assertEquals(Codes.HOTRELOAD_REJECTED, e.code);
            assertTrue(e.getMessage().contains("not in a configured class folder"));
        }
        assertFalse(called[0]);
        try {
            HotReload.readClass("../outside/example/Outside");
            fail("path traversal must be rejected");
        } catch (SwingPilotException e) {
            assertEquals(400, e.status);
            assertEquals(Codes.INVALID_VALUE, e.code);
        }
    }

    @Test
    public void noConfiguredFoldersRejectsEveryClass() throws Exception {
        Policy.setHotReloadAllowed(true);
        Policy.setReadOnly(false);
        try {
            HotReload.readClass("example.Allowed");
            fail("without configured folders no class may be loaded");
        } catch (SwingPilotException e) {
            assertEquals(403, e.status);
            assertEquals(Codes.HOTRELOAD_REJECTED, e.code);
            assertTrue(e.getMessage().contains("no class folders are configured"));
        }
    }

    @Test
    public void denyListPatternsAlsoBlockHotReload() throws Exception {
        Path folder = temp.newFolder("classes").toPath();
        classFile(folder, "example.Allowed");
        allow(folder);
        DenyList.setDenyPatterns(Collections.singletonList("class=example.Allowed"));
        try {
            HotReload.readClass("example.Allowed");
            fail("a denied class must not be reloaded");
        } catch (SwingPilotException e) {
            assertEquals(403, e.status);
            assertEquals(Codes.NODE_DENIED, e.code);
            assertTrue(e.getMessage().contains("class=example.Allowed"));
        }
    }

    @Test
    public void reloadsAllQueriedClassesInOneStepAndAuditsTheirNames() throws Exception {
        Path folder = temp.newFolder("classes").toPath();
        classFile(folder, "example.Allowed");
        classFile(folder, "example.Second");
        allow(folder);
        Path auditFile = temp.newFile("reload-audit.jsonl").toPath();
        AuditLog audit = new AuditLog(auditFile.toString());
        final AtomicReference<Map<String, byte[]>> seen = new AtomicReference<Map<String, byte[]>>();
        Map<String, Object> result = HotReload.reload(classes("example.Allowed", "example.Second"), audit,
                new HotReload.Redefiner() {
                    @Override
                    public void redefine(Map<String, byte[]> bytes) {
                        seen.set(bytes);
                    }
                });
        assertEquals("applied", result.get("outcome"));
        assertEquals(2, result.get("count"));
        assertEquals(classes("example.Allowed", "example.Second"), result.get("classes"));
        assertNotNull(seen.get());
        assertEquals(2, seen.get().size());
        assertArrayEquals(new byte[]{1, 2, 3}, seen.get().get("example.Allowed"));
        List<String> lines = Files.readAllLines(auditFile, StandardCharsets.UTF_8);
        assertEquals(1, lines.size());
        Map<?, ?> entry = (Map<?, ?>) Json.parse(lines.get(0));
        assertEquals("reload", entry.get("event"));
        assertEquals("applied", entry.get("outcome"));
        assertEquals(classes("example.Allowed", "example.Second"), entry.get("classes"));
        assertFalse(entry.containsKey("code"));
    }

    @Test
    public void allOrNothingWhenOneClassIsMissing() throws Exception {
        Path folder = temp.newFolder("classes").toPath();
        classFile(folder, "example.Allowed");
        allow(folder);
        final boolean[] called = {false};
        try {
            HotReload.reload(classes("example.Allowed", "example.Missing"), new AuditLog(""),
                    new HotReload.Redefiner() {
                        @Override
                        public void redefine(Map<String, byte[]> bytes) {
                            called[0] = true;
                        }
                    });
            fail("a missing class must reject the whole batch");
        } catch (SwingPilotException e) {
            assertEquals(Codes.HOTRELOAD_REJECTED, e.code);
        }
        assertFalse(called[0]);
    }

    @Test
    public void rejectedRedefinitionIsAuditedWithTheClassNames() throws Exception {
        Path folder = temp.newFolder("classes").toPath();
        classFile(folder, "example.Allowed");
        allow(folder);
        Path auditFile = temp.newFile("failed-audit.jsonl").toPath();
        AuditLog audit = new AuditLog(auditFile.toString());
        try {
            HotReload.reload(classes("example.Allowed"), audit, new HotReload.Redefiner() {
                @Override
                public void redefine(Map<String, byte[]> bytes) {
                    throw new IllegalStateException("structural change");
                }
            });
            fail("the failure must be reported");
        } catch (SwingPilotException e) {
            assertEquals(409, e.status);
            assertEquals(Codes.HOTRELOAD_REJECTED, e.code);
            assertTrue(e.getMessage().contains("structural change"));
            assertEquals(Boolean.FALSE, e.details.get("applied"));
        }
        List<String> lines = Files.readAllLines(auditFile, StandardCharsets.UTF_8);
        assertEquals(1, lines.size());
        Map<?, ?> entry = (Map<?, ?>) Json.parse(lines.get(0));
        assertEquals("rejected", entry.get("outcome"));
        assertEquals(Codes.HOTRELOAD_REJECTED, entry.get("code"));
        assertEquals(classes("example.Allowed"), entry.get("classes"));
    }

    @Test
    public void withoutTheAgentRedefinitionIsRejected() throws Exception {
        Path folder = temp.newFolder("classes").toPath();
        classFile(folder, "example.Allowed");
        allow(folder);
        try {
            HotReload.reload(classes("example.Allowed"), new AuditLog(""));
            fail("without Instrumentation no class can be changed");
        } catch (SwingPilotException e) {
            assertEquals(Codes.HOTRELOAD_REJECTED, e.code);
            assertTrue(e.getMessage().contains("Java agent") || e.getMessage().contains("manifest"));
        }
    }

    @Test
    public void emptyOrInvalidRequestsAreRejected() throws Exception {
        allow(temp.newFolder("classes").toPath());
        for (String bad : new String[]{"", " ", "example..Bad", "example/Bad", "..\\Bad"}) {
            try {
                HotReload.readClass(bad);
                fail("must reject class name '" + bad + "'");
            } catch (SwingPilotException e) {
                assertEquals(400, e.status);
                assertEquals(Codes.INVALID_VALUE, e.code);
            }
        }
        try {
            HotReload.reload(Collections.<String>emptyList(), new AuditLog(""));
            fail("empty list must be rejected");
        } catch (SwingPilotException e) {
            assertEquals(400, e.status);
            assertEquals(Codes.INVALID_VALUE, e.code);
        }
    }

    @Test
    public void parsesCommaAndPathSeparatorFolders() throws Exception {
        Path first = temp.newFolder("first").toPath();
        Path second = temp.newFolder("second").toPath();
        List<Path> folders = HotReload.parseClassFolders(" " + first + " , " + second + File.pathSeparator + first);
        assertEquals(Arrays.asList(first.toAbsolutePath().normalize(), second.toAbsolutePath().normalize()), folders);
        assertTrue(HotReload.parseClassFolders("  ").isEmpty());
        try {
            HotReload.parseClassFolders("bad\u0000path");
            fail("invalid path must be rejected");
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage().contains("invalid hotreloadFolders"));
        }
    }
}
