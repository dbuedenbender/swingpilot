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
import java.io.FileOutputStream;
import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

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
        assertArrayEquals(new byte[]{1, 2, 3}, ClassSnapshots.recorded("example.Allowed"));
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
    public void reportsAClassThatExistsInMoreThanOneFolder() throws Exception {
        Path first = temp.newFolder("first-copy").toPath();
        Path second = temp.newFolder("second-copy").toPath();
        writeClass(first, "example.Duplicate", new byte[]{1, 2, 3});
        writeClass(second, "example.Duplicate", new byte[]{4, 5, 6});
        Policy.setHotReloadAllowed(true);
        Policy.setReadOnly(false);
        HotReload.setClassFolders(Arrays.asList(first, second));
        java.io.ByteArrayOutputStream err = new java.io.ByteArrayOutputStream();
        java.io.PrintStream previous = System.err;
        System.setErr(new java.io.PrintStream(err, true, "UTF-8"));
        try {
            assertArrayEquals(new byte[]{1, 2, 3}, HotReload.readClass("example.Duplicate"));
        } finally {
            System.setErr(previous);
        }
        String warning = err.toString("UTF-8");
        assertTrue(warning, warning.contains("WARNING"));
        assertTrue(warning, warning.contains("example.Duplicate"));
        assertTrue(warning, warning.contains(first.toAbsolutePath().normalize().toString()));
        assertTrue(warning, warning.contains(second.toAbsolutePath().normalize().toString()));
        assertTrue(warning, warning.contains("using " + first.toAbsolutePath().normalize()));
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

    private static void writeClass(Path folder, String className, byte[] bytes) throws IOException {
        Path file = folder.resolve(className.replace('.', File.separatorChar) + ".class");
        Files.createDirectories(file.getParent());
        Files.write(file, bytes);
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

    @Test
    public void applyChangesAppliesOnlyChangedMethodBodiesAndReturnsClassesAndMethods() throws Exception {
        Path folder = temp.newFolder("apply").toPath();
        byte[] baseline = valueClass("example.Apply", 1);
        writeClass(folder, "example.Apply", valueClass("example.Apply", 2));
        writeClass(folder, "example.Unchanged", valueClass("example.Unchanged", 1));
        ClassSnapshots.record("example.Apply", baseline);
        ClassSnapshots.record("example.Unchanged", valueClass("example.Unchanged", 1));
        allow(folder);
        final AtomicReference<Map<String, byte[]>> seen = new AtomicReference<Map<String, byte[]>>();
        Map<String, Object> result = HotReload.applyChanges(
                classes("example.Apply", "example.Unchanged"), new HotReload.Redefiner() {
                    @Override
                    public void redefine(Map<String, byte[]> bytes) {
                        seen.set(bytes);
                    }
                });
        assertEquals("applied", result.get("outcome"));
        assertEquals(Boolean.TRUE, result.get("applied"));
        assertEquals(classes("example.Apply", "example.Unchanged"), result.get("classes"));
        assertEquals(classes("example.Apply"), result.get("changed"));
        assertEquals(classes("example.Unchanged"), result.get("unchanged"));
        assertEquals(1, ((Number) result.get("changedCount")).intValue());
        assertEquals(2, ((Number) result.get("checkedCount")).intValue());
        assertEquals(Boolean.TRUE, result.get("anyChanged"));
        List<?> methods = (List<?>) result.get("changedMethods");
        assertEquals(1, methods.size());
        Map<?, ?> method = (Map<?, ?>) methods.get(0);
        assertEquals("example.Apply", method.get("className"));
        assertEquals("value", method.get("name"));
        assertEquals("()I", method.get("descriptor"));
        assertEquals("value()I", method.get("display"));
        Map<?, ?> change = (Map<?, ?>) ((List<?>) result.get("changes")).get(0);
        assertEquals("example.Apply", change.get("className"));
        assertEquals("methodBodyChanged", change.get("status"));
        assertNotNull(seen.get());
        assertEquals(1, seen.get().size());
        assertArrayEquals(valueClass("example.Apply", 2), seen.get().get("example.Apply"));
        assertArrayEquals(valueClass("example.Apply", 2), ClassSnapshots.recorded("example.Apply"));
        assertArrayEquals(valueClass("example.Unchanged", 1), ClassSnapshots.recorded("example.Unchanged"));
    }

    @Test
    public void applyChangesRejectsStructuralChangesBeforeAnythingIsApplied() throws Exception {
        Path folder = temp.newFolder("apply-structural").toPath();
        byte[] baseline = valueClass("example.Structural", 1);
        TestClassFiles.Builder changed = TestClassFiles.builder("example.Structural");
        changed.field("count", "I", TestClassFiles.ACC_PRIVATE);
        TestClassFiles.Code method = changed.code();
        method.iconst(2);
        method.ireturn();
        changed.method("value", "()I", TestClassFiles.ACC_PUBLIC, method);
        byte[] structural = changed.build();
        writeClass(folder, "example.Structural", structural);
        byte[] otherBaseline = valueClass("example.Other", 1);
        writeClass(folder, "example.Other", valueClass("example.Other", 2));
        ClassSnapshots.record("example.Structural", baseline);
        ClassSnapshots.record("example.Other", otherBaseline);
        allow(folder);
        final boolean[] called = {false};
        try {
            HotReload.applyChanges(classes("example.Structural", "example.Other"), new HotReload.Redefiner() {
                @Override
                public void redefine(Map<String, byte[]> bytes) {
                    called[0] = true;
                }
            });
            fail("structural changes must reject the whole batch");
        } catch (SwingPilotException e) {
            assertEquals(409, e.status);
            assertEquals(Codes.HOTRELOAD_REJECTED, e.code);
            assertTrue(e.getMessage(), e.getMessage().contains("structural"));
            assertTrue(e.getMessage(), e.getMessage().contains("added field count:I"));
            assertTrue(e.getMessage(), e.getMessage().contains("no class was changed"));
            assertTrue(e.getMessage(), e.getMessage().contains("Restart the application"));
            assertTrue(e.getMessage(), e.getMessage().contains("restarting loses unsaved input"));
            assertNotNull(e.details);
            assertEquals(Boolean.FALSE, e.details.get("applied"));
            assertEquals(Boolean.FALSE, e.details.get("executed"));
            assertEquals("structuralChange", e.details.get("reason"));
            assertEquals(Boolean.TRUE, e.details.get("restartRequired"));
            assertTrue(String.valueOf(e.details.get("restartWarning")).contains("unsaved input"));
            assertEquals(classes("example.Structural", "example.Other"), e.details.get("classes"));
            assertEquals(classes("example.Structural", "example.Other"), e.details.get("changed"));
            assertTrue(((List<?>) e.details.get("changedMethods")).size() == 2);
            assertTrue(((List<?>) e.details.get("structuralChanges")).size() == 1);
        }
        assertFalse("no redefinition may run when one class has a structural change", called[0]);
        assertArrayEquals(baseline, ClassSnapshots.recorded("example.Structural"));
        assertArrayEquals(otherBaseline, ClassSnapshots.recorded("example.Other"));
    }

    @Test
    public void detectsStructuralChangeSupportOnlyOnJetBrainsRuntimeWithTheFlag() {
        assertTrue(HotReload.supportsStructuralChanges("JetBrains s.r.o.",
                Collections.singletonList("-XX:+AllowEnhancedClassRedefinition")));
        assertTrue(HotReload.supportsStructuralChanges("jetbrains s.r.o.",
                Arrays.asList("-Xmx512m", "-XX:+AllowEnhancedClassRedefinition", "-Dfoo=bar")));
        assertFalse(HotReload.supportsStructuralChanges("JetBrains s.r.o.",
                Collections.<String>emptyList()));
        assertFalse(HotReload.supportsStructuralChanges("Eclipse Adoptium",
                Collections.singletonList("-XX:+AllowEnhancedClassRedefinition")));
        assertFalse(HotReload.supportsStructuralChanges("Oracle Corporation", null));
        assertFalse(HotReload.supportsStructuralChanges(null,
                Collections.singletonList("-XX:+AllowEnhancedClassRedefinition")));
        assertFalse(HotReload.supportsStructuralChanges("JetBrains s.r.o.",
                Arrays.asList("-XX:+AllowEnhancedClassRedefinition", "-XX:-AllowEnhancedClassRedefinition")));
        assertFalse("standard JVMs in this build do not support structural changes",
                HotReload.structuralChangesSupported());
    }

    @Test
    public void applyChangesAppliesStructuralChangesWhenTheJvmSupportsThem() throws Exception {
        Path folder = temp.newFolder("apply-structural-supported").toPath();
        byte[] baseline = valueClass("example.StructuralSupported", 1);
        TestClassFiles.Builder changed = TestClassFiles.builder("example.StructuralSupported");
        changed.field("count", "I", TestClassFiles.ACC_PRIVATE);
        TestClassFiles.Code method = changed.code();
        method.iconst(2);
        method.ireturn();
        changed.method("value", "()I", TestClassFiles.ACC_PUBLIC, method);
        byte[] structural = changed.build();
        writeClass(folder, "example.StructuralSupported", structural);
        ClassSnapshots.record("example.StructuralSupported", baseline);
        allow(folder);
        final AtomicReference<Map<String, byte[]>> seen = new AtomicReference<Map<String, byte[]>>();
        Map<String, Object> result = HotReload.applyChanges(
                classes("example.StructuralSupported"), new HotReload.Redefiner() {
                    @Override
                    public void redefine(Map<String, byte[]> bytes) {
                        seen.set(bytes);
                    }
                }, (String) null, true);
        assertEquals("applied", result.get("outcome"));
        assertEquals(Boolean.TRUE, result.get("applied"));
        assertEquals(classes("example.StructuralSupported"), result.get("changed"));
        assertTrue(String.valueOf(result.get("structuralChanges")).contains("added field count:I"));
        assertTrue(String.valueOf(result.get("message")), String.valueOf(result.get("message"))
                .contains("Applied structural changes"));
        assertTrue(String.valueOf(result.get("message")).contains("example.StructuralSupported"));
        Map<?, ?> change = (Map<?, ?>) ((List<?>) result.get("changes")).get(0);
        assertEquals("structureChanged", change.get("status"));
        assertTrue(((List<?>) change.get("structuralChanges")).contains("added field count:I"));
        assertNotNull(seen.get());
        assertArrayEquals(structural, seen.get().get("example.StructuralSupported"));
        assertArrayEquals(structural, ClassSnapshots.recorded("example.StructuralSupported"));
    }

    @Test
    public void applyChangesReportsNoChangesWithoutCallingTheRedefiner() throws Exception {
        Path folder = temp.newFolder("apply-unchanged").toPath();
        byte[] baseline = valueClass("example.Same", 1);
        writeClass(folder, "example.Same", baseline);
        ClassSnapshots.record("example.Same", baseline);
        allow(folder);
        final boolean[] called = {false};
        Map<String, Object> result = HotReload.applyChanges(classes("example.Same"), new HotReload.Redefiner() {
            @Override
            public void redefine(Map<String, byte[]> bytes) {
                called[0] = true;
            }
        });
        assertEquals("unchanged", result.get("outcome"));
        assertEquals(Boolean.FALSE, result.get("applied"));
        assertEquals(Boolean.FALSE, result.get("anyChanged"));
        assertEquals(classes("example.Same"), result.get("unchanged"));
        assertTrue(((List<?>) result.get("changed")).isEmpty());
        assertTrue(((List<?>) result.get("changedMethods")).isEmpty());
        assertFalse(called[0]);
    }

    @Test
    public void applyChangesRejectsMissingOriginalMalformedFilesPermissionAndDenyList() throws Exception {
        Path folder = temp.newFolder("apply-errors").toPath();
        byte[] baseline = valueClass("example.ApplyError", 1);
        writeClass(folder, "example.ApplyError", baseline);
        try {
            HotReload.applyChanges(classes("example.ApplyError"));
            fail("permission is required");
        } catch (SwingPilotException e) {
            assertEquals(Codes.HOTRELOAD_DISABLED, e.code);
        }
        allow(folder);
        try {
            HotReload.applyChanges(classes("example.ApplyError"));
            fail("missing original state must be rejected");
        } catch (SwingPilotException e) {
            assertEquals(Codes.HOTRELOAD_REJECTED, e.code);
            assertTrue(e.getMessage(), e.getMessage().contains("no recorded state"));
            assertEquals(Boolean.FALSE, e.details.get("applied"));
            assertEquals(Boolean.FALSE, e.details.get("executed"));
            assertEquals("noOriginalState", e.details.get("reason"));
        }
        ClassSnapshots.record("example.ApplyError", baseline);
        writeClass(folder, "example.ApplyError", new byte[]{1, 2, 3});
        try {
            HotReload.applyChanges(classes("example.ApplyError"));
            fail("malformed class file must be rejected");
        } catch (SwingPilotException e) {
            assertEquals(Codes.HOTRELOAD_REJECTED, e.code);
            assertTrue(e.getMessage(), e.getMessage().contains("could not be compared"));
            assertEquals(Boolean.FALSE, e.details.get("applied"));
            assertEquals("invalidClassFile", e.details.get("reason"));
        }
        writeClass(folder, "example.ApplyError", valueClass("example.ApplyError", 2));
        DenyList.setDenyPatterns(Collections.singletonList("class=example.ApplyError"));
        try {
            HotReload.applyChanges(classes("example.ApplyError"));
            fail("denied class must be rejected");
        } catch (SwingPilotException e) {
            assertEquals(Codes.NODE_DENIED, e.code);
        }
        DenyList.setDenyPatterns(Collections.<String>emptyList());
        Policy.setReadOnly(true);
        try {
            HotReload.applyChanges(classes("example.ApplyError"));
            fail("read-only mode must reject the apply");
        } catch (SwingPilotException e) {
            assertEquals(Codes.READ_ONLY, e.code);
        }
        Policy.setReadOnly(false);
        try {
            HotReload.applyChanges(Collections.<String>emptyList());
            fail("empty class list must be rejected");
        } catch (SwingPilotException e) {
            assertEquals(Codes.INVALID_VALUE, e.code);
        }
    }

    @Test
    public void applyChangesWithoutInstrumentationRejectsWithoutUpdatingTheSnapshot() throws Exception {
        Path folder = temp.newFolder("apply-no-agent").toPath();
        byte[] baseline = valueClass("example.NoAgent", 1);
        writeClass(folder, "example.NoAgent", valueClass("example.NoAgent", 2));
        ClassSnapshots.record("example.NoAgent", baseline);
        allow(folder);
        try {
            HotReload.applyChanges(classes("example.NoAgent"));
            fail("without Instrumentation the class cannot be redefined");
        } catch (SwingPilotException e) {
            assertEquals(409, e.status);
            assertEquals(Codes.HOTRELOAD_REJECTED, e.code);
            assertTrue(e.getMessage(), e.getMessage().contains("Java agent") || e.getMessage().contains("manifest"));
            assertEquals(Boolean.FALSE, e.details.get("applied"));
            assertEquals(Boolean.FALSE, e.details.get("executed"));
        }
        assertArrayEquals(baseline, ClassSnapshots.recorded("example.NoAgent"));
        assertEquals(classes("example.A", "example.B"), HotReload.parseClassList(" example.A , example.B, "));
    }

    @Test
    public void detectChangesDistinguishesUnchangedMethodBodyAndStructure() throws Exception {
        Path folder = temp.newFolder("detect").toPath();
        TestClassFiles.Builder baseline = TestClassFiles.builder("example.Detect");
        TestClassFiles.Code run = baseline.code();
        run.iconst(1);
        run.ireturn();
        baseline.method("run", "()I", TestClassFiles.ACC_PUBLIC, run);
        byte[] baselineBytes = baseline.build();
        writeClass(folder, "example.Detect", baselineBytes);
        ClassSnapshots.record("example.Detect", baselineBytes);
        allow(folder);

        Map<String, Object> result = HotReload.detectChanges(classes("example.Detect"));
        assertEquals(Boolean.FALSE, result.get("anyChanged"));
        assertEquals(0, ((Number) result.get("changedCount")).intValue());
        assertEquals(1, ((Number) result.get("checkedCount")).intValue());
        assertEquals(Collections.singletonList("example.Detect"), result.get("unchanged"));
        assertEquals(Collections.<String>emptyList(), result.get("changed"));
        Map<?, ?> detail = (Map<?, ?>) ((List<?>) result.get("classes")).get(0);
        assertEquals("example.Detect", detail.get("className"));
        assertEquals("unchanged", detail.get("status"));
        assertEquals("No changes in class 'example.Detect'.", detail.get("message"));
        assertTrue(((List<?>) detail.get("changedMethods")).isEmpty());
        assertTrue(((List<?>) detail.get("structuralChanges")).isEmpty());

        TestClassFiles.Builder bodyChanged = TestClassFiles.builder("example.Detect");
        TestClassFiles.Code changedRun = bodyChanged.code();
        changedRun.iconst(2);
        changedRun.ireturn();
        bodyChanged.method("run", "()I", TestClassFiles.ACC_PUBLIC, changedRun);
        writeClass(folder, "example.Detect", bodyChanged.build());
        result = HotReload.detectChanges(classes("example.Detect"));
        assertEquals(Boolean.TRUE, result.get("anyChanged"));
        assertEquals(Collections.singletonList("example.Detect"), result.get("changed"));
        detail = (Map<?, ?>) ((List<?>) result.get("classes")).get(0);
        assertEquals("methodBodyChanged", detail.get("status"));
        Map<?, ?> changed = (Map<?, ?>) ((List<?>) detail.get("changedMethods")).get(0);
        assertEquals("run", changed.get("name"));
        assertEquals("()I", changed.get("descriptor"));
        assertEquals("run()I", changed.get("display"));
        assertTrue(((String) detail.get("message")).contains("run()I"));
        assertTrue(((List<?>) detail.get("structuralChanges")).isEmpty());

        TestClassFiles.Builder structural = TestClassFiles.builder("example.Detect");
        structural.field("count", "I", TestClassFiles.ACC_PRIVATE);
        TestClassFiles.Code structuralRun = structural.code();
        structuralRun.iconst(1);
        structuralRun.ireturn();
        structural.method("run", "()I", TestClassFiles.ACC_PUBLIC, structuralRun);
        writeClass(folder, "example.Detect", structural.build());
        result = HotReload.detectChanges(classes("example.Detect"));
        assertEquals(Boolean.TRUE, result.get("anyChanged"));
        detail = (Map<?, ?>) ((List<?>) result.get("classes")).get(0);
        assertEquals("structureChanged", detail.get("status"));
        assertTrue(((List<?>) detail.get("structuralChanges")).contains("added field count:I"));
        assertTrue(((String) detail.get("message")).contains("Structure changed"));
        assertTrue(((String) detail.get("message")).contains("added field count:I"));
    }

    @Test
    public void rebuildWithoutCodeChangesReportsNoChangedClass() throws Exception {
        Path folder = temp.newFolder("rebuild").toPath();
        TestClassFiles.Builder baseline = TestClassFiles.builder("example.Rebuilt");
        TestClassFiles.Code run = baseline.code();
        run.getstatic("java.lang.System", "out", "Ljava/io/PrintStream;");
        run.ldcString("same");
        run.invokevirtual("java.io.PrintStream", "println", "(Ljava/lang/String;)V");
        run.op(TestClassFiles.RETURN);
        run.lineNumber(10);
        baseline.method("run", "()V", TestClassFiles.ACC_PUBLIC, run);
        byte[] baselineBytes = baseline.build();
        ClassSnapshots.record("example.Rebuilt", baselineBytes);
        allow(folder);

        TestClassFiles.Builder rebuilt = TestClassFiles.builder("example.Rebuilt");
        rebuilt.preloadMethod("java.io.PrintStream", "println", "(Ljava/lang/String;)V");
        rebuilt.preloadField("java.lang.System", "out", "Ljava/io/PrintStream;");
        rebuilt.preloadString("same");
        rebuilt.wideLdc(true);
        TestClassFiles.Code newRun = rebuilt.code();
        newRun.getstatic("java.lang.System", "out", "Ljava/io/PrintStream;");
        newRun.ldcString("same");
        newRun.invokevirtual("java.io.PrintStream", "println", "(Ljava/lang/String;)V");
        newRun.op(TestClassFiles.RETURN);
        newRun.lineNumber(250);
        rebuilt.method("run", "()V", TestClassFiles.ACC_PUBLIC, newRun);
        writeClass(folder, "example.Rebuilt", rebuilt.build());

        Map<String, Object> result = HotReload.detectChanges(classes("example.Rebuilt"));
        assertEquals(Boolean.FALSE, result.get("anyChanged"));
        assertEquals(Collections.singletonList("example.Rebuilt"), result.get("unchanged"));
        assertTrue(((List<?>) result.get("changed")).isEmpty());
    }

    @Test
    public void detectChangesReadsOriginalFromJarWhenNothingWasRecorded() throws Exception {
        byte[] original = valueClass("example.JarDetect", 1);
        Path jar = temp.newFile("jar-detect.jar").toPath();
        JarOutputStream out = new JarOutputStream(new FileOutputStream(jar.toFile()));
        try {
            out.putNextEntry(new JarEntry("example/JarDetect.class"));
            out.write(original);
            out.closeEntry();
        } finally {
            out.close();
        }
        URLClassLoader loader = new URLClassLoader(new URL[]{jar.toUri().toURL()}, null);
        ClassLoader previous = Thread.currentThread().getContextClassLoader();
        try {
            Thread.currentThread().setContextClassLoader(loader);
            assertNotNull(loader.loadClass("example.JarDetect"));
            Path folder = temp.newFolder("jar-detect-classes").toPath();
            writeClass(folder, "example.JarDetect", valueClass("example.JarDetect", 2));
            allow(folder);
            Map<String, Object> result = HotReload.detectChanges(classes("example.JarDetect"));
            assertEquals(Boolean.TRUE, result.get("anyChanged"));
            Map<?, ?> detail = (Map<?, ?>) ((List<?>) result.get("classes")).get(0);
            assertEquals("methodBodyChanged", detail.get("status"));
            assertEquals(Collections.singletonList("example.JarDetect"), result.get("changed"));
        } finally {
            Thread.currentThread().setContextClassLoader(previous);
            loader.close();
        }
    }

    @Test
    public void detectChangesRequiresPermissionOriginalAndValidClassFiles() throws Exception {
        Path folder = temp.newFolder("detect-errors").toPath();
        byte[] baseline = valueClass("example.DetectError", 1);
        writeClass(folder, "example.DetectError", baseline);
        try {
            HotReload.detectChanges(classes("example.DetectError"));
            fail("detection must respect the hot reload switch");
        } catch (SwingPilotException e) {
            assertEquals(403, e.status);
            assertEquals(Codes.HOTRELOAD_DISABLED, e.code);
        }
        allow(folder);
        try {
            HotReload.detectChanges(classes("example.DetectError"));
            fail("without recorded state and original class an error is required");
        } catch (SwingPilotException e) {
            assertEquals(409, e.status);
            assertEquals(Codes.HOTRELOAD_REJECTED, e.code);
            assertTrue(e.getMessage().contains("no recorded state"));
        }
        ClassSnapshots.record("example.DetectError", baseline);
        writeClass(folder, "example.DetectError", new byte[]{1, 2, 3});
        try {
            HotReload.detectChanges(classes("example.DetectError"));
            fail("malformed class files must be rejected");
        } catch (SwingPilotException e) {
            assertEquals(409, e.status);
            assertEquals(Codes.HOTRELOAD_REJECTED, e.code);
            assertTrue(e.getMessage().contains("could not be compared"));
        }
        writeClass(folder, "example.DetectError", baseline);
        DenyList.setDenyPatterns(Collections.singletonList("class=example.DetectError"));
        try {
            HotReload.detectChanges(classes("example.DetectError"));
            fail("denied classes must not be compared");
        } catch (SwingPilotException e) {
            assertEquals(Codes.NODE_DENIED, e.code);
        }
        DenyList.setDenyPatterns(Collections.<String>emptyList());
        Policy.setReadOnly(true);
        try {
            HotReload.detectChanges(classes("example.DetectError"));
            fail("read-only mode must reject detection");
        } catch (SwingPilotException e) {
            assertEquals(Codes.READ_ONLY, e.code);
        }
        Policy.setReadOnly(false);
        try {
            HotReload.detectChanges(Collections.<String>emptyList());
            fail("empty list must be rejected");
        } catch (SwingPilotException e) {
            assertEquals(Codes.INVALID_VALUE, e.code);
        }
        try {
            HotReload.detectChanges(classes("example/Bad"));
            fail("invalid class name must be rejected");
        } catch (SwingPilotException e) {
            assertEquals(Codes.INVALID_VALUE, e.code);
        }
    }
}
