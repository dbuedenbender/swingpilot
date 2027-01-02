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
package io.github.dbuedenbender.swingpilot.contract;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import java.io.ByteArrayOutputStream;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static io.github.dbuedenbender.swingpilot.contract.Target.assertError;
import static io.github.dbuedenbender.swingpilot.contract.Target.q;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Hot reload on the demo running on Java 7, 8 and 21 and on JetBrains Runtime: a changed button listener works
 * without a restart, state is kept, structural changes are rejected before anything is applied on a standard
 * JVM (a mixed batch applies nothing), and JetBrains Runtime with {@code -XX:+AllowEnhancedClassRedefinition}
 * applies a new method, a new field and a new lambda.
 */
class HotReloadContractTest {

    private static final String PKG = "io.github.dbuedenbender.swingpilot.demo";
    private static final String ACTION = PKG + ".HotReloadAction";
    private static final String OTHER = PKG + ".HotReloadOther";

    @TempDir
    Path work;

    @Test
    void changedActionWorksWithoutRestartOnJava7() throws Exception {
        verify("Java 7", "swingpilot.contract.hotReloadUrl7", "swingpilot.contract.hotReloadFolder7");
    }

    @Test
    void changedActionWorksWithoutRestartOnJava8() throws Exception {
        verify("Java 8", "swingpilot.contract.hotReloadUrl8", "swingpilot.contract.hotReloadFolder8");
    }

    @Test
    void changedActionWorksWithoutRestartOnJava21() throws Exception {
        verify("Java 21", "swingpilot.contract.hotReloadUrl21", "swingpilot.contract.hotReloadFolder21");
    }

    @Test
    void structuralChangesAreAppliedOnJetBrainsRuntime() throws Exception {
        String label = "JetBrains Runtime";
        String url = System.getProperty("swingpilot.contract.hotReloadUrlJbr", "");
        String folder = System.getProperty("swingpilot.contract.hotReloadFolderJbr", "");
        assumeTrue(!url.isBlank() && !folder.isBlank(),
                label + " hot reload target is not configured; start the demo with contract-tests/run-jbr-hotreload.sh");
        Target t = Target.fromUrl(url);
        Path classes = Path.of(folder);
        Map<?, ?> health = (Map<?, ?>) t.read("/health");
        assertEquals(true, health.get("hotreload"), label + ": " + health);
        assertEquals(true, health.get("structuralChanges"), label + ": " + health);
        assertTrue(String.valueOf(health.get("java")).startsWith("21."), label + ": " + health);

        t.ok("/setText", "selector=nameField&text=" + q("Ada"));
        t.ok("/click", "selector=hotReloadButton");
        assertEquals("Before", result(t), label);

        compile(ACTION, actionSourceWithNewMethod(), classes, "8");
        Map<?, ?> added = t.ok("/exec", "op=hotReload&classes=" + q(ACTION));
        assertEquals("applied", added.get("outcome"), label + " new method: " + added);
        assertEquals(Boolean.TRUE, added.get("applied"), label + " new method: " + added);
        assertEquals(List.of(ACTION), added.get("changed"), label + " new method: " + added);
        assertStructuralChange(added, "added method helper()Ljava/lang/String;", label + " new method");
        t.ok("/click", "selector=hotReloadButton");
        assertEquals("New method", result(t), label + ": a new method must run without a restart");

        compile(ACTION, actionSourceWithField(), classes, "8");
        added = t.ok("/exec", "op=hotReload&classes=" + q(ACTION));
        assertEquals("applied", added.get("outcome"), label + " new field: " + added);
        assertEquals(Boolean.TRUE, added.get("applied"), label + " new field: " + added);
        assertStructuralChange(added, "added field counter:I", label + " new field");
        t.ok("/click", "selector=hotReloadButton");
        assertEquals("Field1", result(t), label + ": a new field must be usable after hot reload");
        t.ok("/click", "selector=hotReloadButton");
        assertEquals("Field2", result(t), label + ": a new field must keep its value between calls");

        compile(ACTION, actionSourceWithLambda(), classes, "8");
        added = t.ok("/exec", "op=hotReload&classes=" + q(ACTION));
        assertEquals("applied", added.get("outcome"), label + " new lambda: " + added);
        assertEquals(Boolean.TRUE, added.get("applied"), label + " new lambda: " + added);
        assertStructuralChange(added, "added method lambda$message$0()Ljava/lang/String;", label + " new lambda");
        t.ok("/click", "selector=hotReloadButton");
        assertEquals("Lambda", result(t), label + ": a new lambda must run without a restart");
        assertEquals("Ada", ((Map<?, ?>) t.read("/node?selector=nameField")).get("text"),
                label + ": state must be kept across structural hot reload");
        assertTrue(((List<?>) t.read("/windows")).size() >= 1, label + ": window stays open");
    }

    private static void assertStructuralChange(Map<?, ?> applied, String expected, String label) {
        assertTrue(String.valueOf(applied.get("structuralChanges")).contains(expected), label + ": " + applied);
        Map<?, ?> change = (Map<?, ?>) ((List<?>) applied.get("changes")).get(0);
        assertEquals("structureChanged", change.get("status"), label + ": " + applied);
        assertTrue(String.valueOf(change.get("structuralChanges")).contains(expected), label + ": " + applied);
        assertTrue(String.valueOf(((List<?>) applied.get("changedMethods")).toString())
                .contains("message()Ljava/lang/String;"), label + ": " + applied);
    }

    private void verify(String label, String urlProperty, String folderProperty) throws Exception {
        String url = System.getProperty(urlProperty, "");
        String folder = System.getProperty(folderProperty, "");
        assumeTrue(!url.isBlank() && !folder.isBlank(),
                label + " hot reload target is not configured; start the demo with contract-tests/run.ps1 or run.sh");
        Target t = Target.fromUrl(url);
        Path classes = Path.of(folder);
        Map<?, ?> health = (Map<?, ?>) t.read("/health");
        assertEquals(true, health.get("hotreload"), label + ": " + health);
        assertEquals(false, health.get("structuralChanges"), label + ": " + health);

        t.ok("/setText", "selector=nameField&text=" + q("Ada"));
        t.ok("/click", "selector=hotReloadButton");
        assertEquals("Before", result(t), label);

        compile(ACTION, actionSource("After"), classes);
        Map<?, ?> applied = t.ok("/exec", "op=hotReload&classes=" + q(ACTION));
        assertEquals("applied", applied.get("outcome"), label + ": " + applied);
        assertEquals(Boolean.TRUE, applied.get("applied"), label + ": " + applied);
        assertEquals(List.of(ACTION), applied.get("changed"), label + ": " + applied);
        assertTrue(((List<?>) applied.get("changedMethods")).toString().contains("message()Ljava/lang/String;"),
                label + ": " + applied);
        t.ok("/click", "selector=hotReloadButton");
        assertEquals("After", result(t), label + ": changed button action must run without a restart");
        assertEquals("Ada", ((Map<?, ?>) t.read("/node?selector=nameField")).get("text"),
                label + ": state must be kept across hot reload");
        assertTrue(((List<?>) t.read("/windows")).size() >= 1, label + ": window stays open");

        compile(ACTION, actionSourceWithExtra("Rejected"), classes);
        HttpResponse<String> rejected = t.post("/exec", "op=hotReload&classes=" + q(ACTION));
        assertError(rejected, 409, "HOTRELOAD_REJECTED");
        assertTrue(rejected.body().contains("structural"), label + ": " + rejected.body());
        assertTrue(rejected.body().contains("\"applied\":false"), label + ": " + rejected.body());
        assertTrue(rejected.body().contains("\"restartRequired\":true"), label + ": " + rejected.body());
        assertTrue(rejected.body().contains("Restart the application"), label + ": " + rejected.body());
        assertTrue(rejected.body().contains("unsaved input"), label + ": " + rejected.body());
        assertTrue(rejected.body().contains("extra()Ljava/lang/String;"), label + ": " + rejected.body());
        t.ok("/click", "selector=hotReloadButton");
        assertEquals("After", result(t), label + ": a rejected class must stay unchanged");

        compile(ACTION, actionSource("ShouldNotApply"), classes);
        compile(OTHER, otherSourceWithExtraField(), classes);
        HttpResponse<String> mixed = t.post("/exec", "op=hotReload&classes=" + q(ACTION + "," + OTHER));
        assertError(mixed, 409, "HOTRELOAD_REJECTED");
        assertTrue(mixed.body().contains("added field extra:I"), label + ": " + mixed.body());
        t.ok("/click", "selector=hotReloadButton");
        assertEquals("After", result(t), label + ": all-or-nothing when one class has a structural change");
    }

    private static String result(Target t) throws Exception {
        return String.valueOf(((Map<?, ?>) t.read("/node?selector=hotReloadResult")).get("text"));
    }

    private void compile(String className, String source, Path output) throws Exception {
        compile(className, source, output, "7");
    }

    private void compile(String className, String source, Path output, String release) throws Exception {
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        assertNotNull(compiler, "hot reload contract tests need a JDK with javac");
        Path file = work.resolve("src").resolve(className.replace('.', '/') + ".java");
        Files.createDirectories(file.getParent());
        Files.writeString(file, source, StandardCharsets.UTF_8);
        Files.createDirectories(output);
        ByteArrayOutputStream errors = new ByteArrayOutputStream();
        int code = compiler.run(null, null, errors, "--release", release, "-d", output.toString(), file.toString());
        assertEquals(0, code, new String(errors.toByteArray(), StandardCharsets.UTF_8));
    }

    private static String actionSource(String message) {
        return "package " + PKG + ";\n"
                + "public final class HotReloadAction {\n"
                + "    private HotReloadAction() {\n"
                + "    }\n"
                + "    public static String message() {\n"
                + "        return \"" + message + "\";\n"
                + "    }\n"
                + "}\n";
    }

    private static String actionSourceWithExtra(String message) {
        return "package " + PKG + ";\n"
                + "public final class HotReloadAction {\n"
                + "    private HotReloadAction() {\n"
                + "    }\n"
                + "    public static String message() {\n"
                + "        return \"" + message + "\";\n"
                + "    }\n"
                + "    public static String extra() {\n"
                + "        return \"x\";\n"
                + "    }\n"
                + "}\n";
    }

    private static String otherSourceWithExtraField() {
        return "package " + PKG + ";\n"
                + "public final class HotReloadOther {\n"
                + "    private static int extra;\n"
                + "    private HotReloadOther() {\n"
                + "    }\n"
                + "    public static int value() {\n"
                + "        return 1;\n"
                + "    }\n"
                + "}\n";
    }

    private static String actionSourceWithNewMethod() {
        return "package " + PKG + ";\n"
                + "public final class HotReloadAction {\n"
                + "    private HotReloadAction() {\n"
                + "    }\n"
                + "    private static String helper() {\n"
                + "        return \"New method\";\n"
                + "    }\n"
                + "    public static String message() {\n"
                + "        return helper();\n"
                + "    }\n"
                + "}\n";
    }

    private static String actionSourceWithField() {
        return "package " + PKG + ";\n"
                + "public final class HotReloadAction {\n"
                + "    private static int counter;\n"
                + "    private HotReloadAction() {\n"
                + "    }\n"
                + "    private static String helper() {\n"
                + "        return \"New method\";\n"
                + "    }\n"
                + "    public static String message() {\n"
                + "        counter = counter + 1;\n"
                + "        return \"Field\" + counter;\n"
                + "    }\n"
                + "}\n";
    }

    private static String actionSourceWithLambda() {
        return "package " + PKG + ";\n"
                + "public final class HotReloadAction {\n"
                + "    private static int counter;\n"
                + "    private HotReloadAction() {\n"
                + "    }\n"
                + "    private static String helper() {\n"
                + "        return \"New method\";\n"
                + "    }\n"
                + "    public static String message() {\n"
                + "        java.util.function.Supplier<String> supplier = () -> \"Lambda\";\n"
                + "        return supplier.get();\n"
                + "    }\n"
                + "}\n";
    }
}
