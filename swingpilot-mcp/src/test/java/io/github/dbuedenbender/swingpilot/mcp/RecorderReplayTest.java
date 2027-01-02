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
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Replay parsing, failure handling and the CLI argument parser, without a running app. */
class RecorderReplayTest {

    @TempDir
    Path work;

    @BeforeEach
    void allowWrites() {
        ToolCatalog.configure(ToolCatalog.Profile.ALL, true);
    }

    @AfterEach
    void restoreDefaults() {
        ToolCatalog.configure(ToolCatalog.Profile.ALL, true);
    }

    @Test
    void replayRequiresAFileAndReportsUnreadablePlans() throws Exception {
        assertThrows(RpcError.class, () -> Replayer.replay(Map.of()));

        Map<String, Object> missing = Replayer.replay(Map.of("file", work.resolve("missing.json").toString()));
        assertEquals(true, missing.get("isError"));
        assertTrue(Results.textOf(missing).contains("Cannot read plan file"), Results.textOf(missing));
    }

    @Test
    void planWithPasswordVariablesNeedsThemBeforeAnyStepRuns() throws Exception {
        Path path = write("login.json", "{\"secrets\":[\"pw\"],\"steps\":["
                + "{\"tool\":\"swing_set_text\",\"args\":{\"selector\":\"pw\",\"text\":\"${pw}\"}}]}");
        Map<String, Object> result = Replayer.replay(Map.of("file", path.toString(), "port", 1));
        assertEquals(true, result.get("isError"));
        assertTrue(Results.textOf(result).contains("needs the password variable(s) pw"), Results.textOf(result));
        assertFalse(Results.textOf(result).contains("step 1"), "no step ran: " + Results.textOf(result));

        assertEquals(1, ReplayCli.replayMain(new String[] {"--replay", path.toString(), "--port", "1"}), "CLI fails");
        assertEquals(0, ReplayCli.replayMain(new String[] {"--replay", write("none.json",
                "{\"secrets\":[\"pw\"],\"steps\":[]}").toString(), "--var", "pw=x"}), "--var supplies it");
    }

    @Test
    void planWithAnUnknownPlaceholderFailsBeforeAnyStepRuns() throws Exception {
        Path path = write("variables.json", "{\"steps\":["
                + "{\"tool\":\"swing_set_text\",\"args\":{\"selector\":\"name\",\"text\":\"${user}\"}}]}");
        Map<String, Object> result = Replayer.replay(Map.of("file", path.toString(), "port", 1));
        assertEquals(true, result.get("isError"));
        assertTrue(Results.textOf(result).contains("uses variable(s) without a value: user"), Results.textOf(result));
        assertFalse(Results.textOf(result).contains("step 1"), "no step ran: " + Results.textOf(result));
    }

    @Test
    void recorderMarksReturnPlansOnlyWhenRequested() throws Exception {
        Recorder.startRecording(Map.of("name", "return-at-start", "returnPlan", true));
        Recorder.recordStep("swing_click", Map.of("selector", "next"), Results.text("done"));
        String marked = Results.textOf(Recorder.stopRecording(Map.of()));
        assertTrue(marked.contains("\"returnPlan\":true"), marked);

        Recorder.startRecording(Map.of("name", "normal"));
        Recorder.recordStep("swing_click", Map.of("selector", "save"), Results.text("done"));
        String normal = Results.textOf(Recorder.stopRecording(Map.of()));
        assertFalse(normal.contains("returnPlan"), normal);

        Recorder.startRecording(Map.of("name", "return-at-stop"));
        Recorder.recordStep("swing_click", Map.of("selector", "next"), Results.text("done"));
        String markedAtStop = Results.textOf(Recorder.stopRecording(Map.of("returnPlan", true)));
        assertTrue(markedAtStop.contains("\"returnPlan\":true"), markedAtStop);
    }

    @Test
    void sensitiveFlagRedactsCustomPasswordWidgets() throws Exception {
        Recorder.startRecording(Map.of("name", "custom-password"));
        Recorder.recordStep("swing_set_text", Map.of("selector", "customPw", "text", "s3cret", "sensitive", true),
                Results.text("done"));
        String plan = Results.textOf(Recorder.stopRecording(Map.of()));
        assertFalse(plan.contains("s3cret"), plan);
        assertTrue(plan.contains("${password}"), plan);
        assertTrue(plan.contains("\"secrets\""), plan);
    }

    @Test
    void recordedActionUsesTheJavaFieldWhenTheComponentHasNoName() throws Exception {
        Recorder.startRecording(Map.of("name", "field-selector"));
        Map<String, Object> result = Results.text(Json.write(Map.of("status", "done",
                "node", Map.of("type", "JTextField", "field", "txtPhone", "fieldClass", "CustomerPanel"))));
        Recorder.recordStep("swing_set_text", Map.of("selector", "label=Phone", "text", "123"), result);
        Recorder.recordStep("swing_exec", Map.of("op", "click", "args", Map.of("selector", "uid=c7")), result);
        Map<String, Object> named = Results.text(Json.write(Map.of("status", "done",
                "node", Map.of("type", "JTextField", "name", "nameField", "field", "txtName",
                        "fieldClass", "CustomerPanel"))));
        Recorder.recordStep("swing_set_text", Map.of("selector", "label=Name", "text", "Ada"), named);
        String plan = Results.textOf(Recorder.stopRecording(Map.of()));
        assertTrue(plan.contains("\"selector\":\"field=CustomerPanel.txtPhone\""), plan);
        assertTrue(plan.contains("\"args\":{\"selector\":\"field=CustomerPanel.txtPhone\"}"), plan);
        assertTrue(plan.contains("\"selector\":\"label=Name\""), plan);
        assertFalse(plan.contains("label=Phone"), plan);
    }

    @Test
    void replayAcceptsFieldSelectors() throws Exception {
        try (StubEndpoint app = new StubEndpoint()) {
            Path path = write("field.json", "{\"steps\":["
                    + "{\"tool\":\"swing_set_text\",\"args\":{\"selector\":\"field=CustomerPanel.txtPhone\","
                    + "\"text\":\"123\"}}]}");
            Map<String, Object> result = Replayer.replay(Map.of(
                    "file", path.toString(), "port", app.port(), "delayMs", 0));
            assertFalse(Boolean.TRUE.equals(result.get("isError")), Results.textOf(result));
            assertEquals(1, app.posts.size());
            assertTrue(app.posts.get(0).contains("selector=field=CustomerPanel.txtPhone"),
                    app.posts.get(0));
        }
    }

    @Test
    void recordedClickKeepsTheUserMode() throws Exception {
        Recorder.startRecording(Map.of("name", "user-mode"));
        Recorder.recordStep("swing_click", Map.of("selector", "save", "mode", "user"), Results.text("done"));
        String plan = Results.textOf(Recorder.stopRecording(Map.of()));
        assertTrue(plan.contains("\"mode\":\"user\""), plan);
    }

    @Test
    void recordedClickAndHoverWithoutModeStoreTheDefaultMode() throws Exception {
        Recorder.startRecording(Map.of("name", "default-mode"));
        Recorder.recordStep("swing_click", Map.of("selector", "save"), Results.text("done"));
        Recorder.recordStep("swing_hover", Map.of("selector", "help"), Results.text("done"));
        String plan = Results.textOf(Recorder.stopRecording(Map.of()));
        assertTrue(plan.contains("\"tool\":\"swing_click\",\"args\":{\"selector\":\"save\",\"mode\":\"user\"}"), plan);
        assertTrue(plan.contains("\"tool\":\"swing_hover\",\"args\":{\"selector\":\"help\",\"mode\":\"user\"}"), plan);
    }

    @Test
    void replayWithoutModeUsesTheOldClickAndHoverDefaults() throws Exception {
        try (StubEndpoint app = new StubEndpoint()) {
            Path path = write("legacy-modes.json", "{\"steps\":["
                    + "{\"tool\":\"swing_click\",\"args\":{\"selector\":\"save\"}},"
                    + "{\"tool\":\"swing_hover\",\"args\":{\"selector\":\"help\"}},"
                    + "{\"tool\":\"swing_click\",\"args\":{\"selector\":\"send\",\"mode\":\"user\"}},"
                    + "{\"tool\":\"swing_exec\",\"args\":{\"op\":\"click\",\"args\":{\"selector\":\"menu\"}}}]}");
            Map<String, Object> result = Replayer.replay(Map.of(
                    "file", path.toString(), "port", app.port(), "delayMs", 0));
            assertFalse(Boolean.TRUE.equals(result.get("isError")), Results.textOf(result));
            assertEquals(4, app.posts.size());
            assertTrue(app.posts.get(0).contains("mode=fire"), app.posts.get(0));
            assertTrue(app.posts.get(1).contains("mode=mouse"), app.posts.get(1));
            assertTrue(app.posts.get(2).contains("mode=user"), app.posts.get(2));
            assertTrue(app.posts.get(3).contains("mode=fire"), app.posts.get(3));
        }
    }

    @Test
    void recordedDragKeepsSelectorsAndOffsets() throws Exception {
        Recorder.startRecording(Map.of("name", "drag"));
        Recorder.recordStep("swing_drag", Map.of("source", "slider", "target", "slider", "dx", 80),
                Results.text("done"));
        String plan = Results.textOf(Recorder.stopRecording(Map.of()));
        assertTrue(plan.contains("\"tool\":\"swing_drag\""), plan);
        assertTrue(plan.contains("\"source\":\"slider\""), plan);
        assertTrue(plan.contains("\"dx\":80"), plan);
    }

    @Test
    void recordedDragKeepsSelectorsRowOrNodeAndMode() throws Exception {
        Recorder.startRecording(Map.of("name", "drag-selectors"));
        Map<String, Object> rowDrag = new LinkedHashMap<>();
        rowDrag.put("source", "dropSource");
        rowDrag.put("sourceValue", "Alpha");
        rowDrag.put("target", "dropTableTarget");
        rowDrag.put("targetRow", "Key=B");
        rowDrag.put("targetColumn", "Value");
        rowDrag.put("targetPosition", "on");
        rowDrag.put("action", "copy");
        rowDrag.put("mode", "user");
        Recorder.recordStep("swing_drag", rowDrag, Results.text("done"));
        Map<String, Object> nodeDrag = new LinkedHashMap<>();
        nodeDrag.put("source", "dropSource");
        nodeDrag.put("sourceValue", "Alpha");
        nodeDrag.put("target", "dropTreeTarget");
        nodeDrag.put("targetNode", "Root > Folder");
        nodeDrag.put("targetPosition", "before");
        nodeDrag.put("action", "move");
        nodeDrag.put("mode", "window");
        Recorder.recordStep("swing_drag", nodeDrag, Results.text("done"));
        String plan = Results.textOf(Recorder.stopRecording(Map.of()));
        assertTrue(plan.contains("\"source\":\"dropSource\""), plan);
        assertTrue(plan.contains("\"sourceValue\":\"Alpha\""), plan);
        assertTrue(plan.contains("\"target\":\"dropTableTarget\""), plan);
        assertTrue(plan.contains("\"targetRow\":\"Key=B\""), plan);
        assertTrue(plan.contains("\"targetNode\":\"Root > Folder\""), plan);
        assertTrue(plan.contains("\"targetPosition\":\"before\""), plan);
        assertTrue(plan.contains("\"action\":\"move\""), plan);
        assertTrue(plan.contains("\"mode\":\"user\""), plan);
        assertTrue(plan.contains("\"mode\":\"window\""), plan);
    }

    @Test
    void replayResolvesDragVariablesForSourceTargetAndFiles() throws Exception {
        try (StubEndpoint app = new StubEndpoint()) {
            Path path = write("drag-variables.json", "{\"steps\":["
                    + "{\"tool\":\"swing_drag\",\"args\":{\"source\":\"${source}\",\"sourceValue\":\"Alpha\","
                    + "\"target\":\"${target}\",\"action\":\"copy\",\"mode\":\"user\"}},"
                    + "{\"tool\":\"swing_drag\",\"args\":{\"files\":[\"${file}\"],\"target\":\"fileDropTarget\"}}]}");
            Map<String, Object> result = Replayer.replay(Map.of(
                    "file", path.toString(),
                    "port", app.port(),
                    "delayMs", 0,
                    "variables", Map.of("source", "dropSource", "target", "dropListTarget",
                            "file", "examples/plans/README.md")));
            assertFalse(Boolean.TRUE.equals(result.get("isError")), Results.textOf(result));
            assertEquals(2, app.posts.size());
            assertTrue(app.posts.get(0).contains("op=drag"), app.posts.get(0));
            assertTrue(app.posts.get(0).contains("source=dropSource"), app.posts.get(0));
            assertTrue(app.posts.get(0).contains("target=dropListTarget"), app.posts.get(0));
            assertTrue(app.posts.get(0).contains("mode=user"), app.posts.get(0));
            assertTrue(app.posts.get(1).contains("files=[\"examples/plans/README.md\"]"), app.posts.get(1));
        }
    }

    @Test
    void dragPlanWithAnUnknownFileVariableFailsBeforeAnyStepRuns() throws Exception {
        try (StubEndpoint app = new StubEndpoint()) {
            Path path = write("drag-variable-missing.json", "{\"steps\":["
                    + "{\"tool\":\"swing_drag\",\"args\":{\"files\":[\"${dropFile}\"],\"target\":\"fileDropTarget\"}}]}");
            Map<String, Object> result = Replayer.replay(Map.of(
                    "file", path.toString(), "port", app.port(), "delayMs", 0));
            assertEquals(true, result.get("isError"));
            assertTrue(Results.textOf(result).contains("uses variable(s) without a value: dropFile"),
                    Results.textOf(result));
            assertEquals(0, app.posts.size(), "no step ran");
        }
    }

    @Test
    void replayCliWritesFailureScreenshotsToTheConfiguredDirectory() throws Exception {
        Path plan = write("screenshot.json", "{\"steps\":[{\"tool\":\"swing_unknown\",\"args\":{}}]}");
        Path shots = work.resolve("failures/plan one");
        Path report = work.resolve("reports/screenshot.xml");
        try (StubEndpoint app = new StubEndpoint()) {
            int code = ReplayCli.replayMain(new String[] {
                    "--replay", plan.toString(), "--port", String.valueOf(app.port()), "--delay", "0",
                    "--report", report.toString(), "--screenshot-on-failure",
                    "--screenshot-dir", shots.toString()});
            assertEquals(1, code);
        }
        assertTrue(Files.isRegularFile(shots.resolve("failure-step-1.png")), String.valueOf(shots));
        assertTrue(Files.readString(report, StandardCharsets.UTF_8).contains("<failure "), report.toString());
    }

    @Test
    void replayCliCanListAndDryRunWithoutAnApplication() throws Exception {
        Path path = write("preview.json", "{\"steps\":["
                + "{\"tool\":\"swing_click\",\"args\":{\"selector\":\"save\"}},"
                + "{\"tool\":\"swing_assert\",\"args\":{\"selector\":\"status\"}}]}");
        assertEquals(0, ReplayCli.replayMain(new String[] {"--replay", path.toString(), "--list-steps"}));
        assertEquals(0, ReplayCli.replayMain(new String[] {"--replay", path.toString(), "--dry-run", "--port", "1"}));
    }

    @Test
    void planMustContainAStepsArray() throws Exception {
        Map<String, Object> result = Replayer.replay(Map.of("file", write("no-steps.json", "{\"name\":\"x\"}").toString()));
        assertEquals(true, result.get("isError"));
        assertTrue(Results.textOf(result).contains("has no steps array"), Results.textOf(result));
    }

    @Test
    void malformedPlanIsAParseError() throws Exception {
        Path path = write("broken.json", "{not json");
        assertThrows(Json.ParseException.class, () -> Replayer.replay(Map.of("file", path.toString())));
    }

    @Test
    void planWithUtf8BomIsRead() throws Exception {
        Path path = work.resolve("bom.json");
        byte[] bom = {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF};
        byte[] json = "{\"steps\":[]}".getBytes(StandardCharsets.UTF_8);
        byte[] bytes = new byte[bom.length + json.length];
        System.arraycopy(bom, 0, bytes, 0, bom.length);
        System.arraycopy(json, 0, bytes, bom.length, json.length);
        Files.write(path, bytes);

        Map<String, Object> result = Replayer.replay(Map.of("file", path.toString(), "port", 1));
        assertFalse(Boolean.TRUE.equals(result.get("isError")), Results.textOf(result));
        assertTrue(Results.textOf(result).contains("0/0 step(s)"), Results.textOf(result));
    }

    @Test
    void unknownPlanVersionFailsBeforeAnyStep() throws Exception {
        Map<String, Object> result = Replayer.replay(Map.of("file",
                write("future.json", "{\"planVersion\":99,\"steps\":[]}").toString()));
        assertEquals(true, result.get("isError"));
        assertTrue(Results.textOf(result).contains("unsupported planVersion"), Results.textOf(result));
        assertEquals("FAIL", ((Map<?, ?>) result.get("structuredContent")).get("status"));
    }

    @Test
    void replayReturnsStructuredContent() throws Exception {
        Map<String, Object> result = Replayer.replay(Map.of("file", write("structured.json", "{\"steps\":[]}").toString()));
        Map<?, ?> structured = (Map<?, ?>) result.get("structuredContent");
        assertEquals("PASS", structured.get("status"));
        assertEquals(0, structured.get("steps"));
    }

    @Test
    void emptyPlanPasses() throws Exception {
        Map<String, Object> result = Replayer.replay(Map.of("file", write("empty.json", "{\"steps\":[]}").toString()));
        assertFalse(Boolean.TRUE.equals(result.get("isError")), Results.textOf(result));
        assertTrue(Results.textOf(result).contains("status=PASS"), Results.textOf(result));
    }

    @Test
    void failingStepStopsByDefaultAndWritesTheJUnitReport() throws Exception {
        Path report = work.resolve("reports/failure.xml");
        Map<String, Object> args = new LinkedHashMap<>();
        args.put("file", write("fail.json",
                "{\"steps\":[{\"tool\":\"swing_unknown\",\"args\":{}},{\"tool\":\"swing_unknown\",\"args\":{}}]}").toString());
        args.put("port", 1);
        args.put("delayMs", 0);
        args.put("screenshotOnFailure", true);
        args.put("junitReport", report.toString());

        Map<String, Object> result = Replayer.replay(args);

        assertEquals(true, result.get("isError"));
        assertTrue(Results.textOf(result).contains("passed=0, failed=1"), Results.textOf(result));
        assertTrue(Files.exists(report));
        String xml = Files.readString(report, StandardCharsets.UTF_8);
        assertTrue(xml.contains("<failure "), xml);
        assertTrue(xml.contains("swing_unknown"), xml);
    }

    @Test
    void continueOnErrorRunsEveryStep() throws Exception {
        Map<String, Object> result = Replayer.replay(Map.of(
                "file", write("continue.json",
                        "{\"steps\":[{\"tool\":\"swing_unknown\",\"args\":{}},{\"tool\":\"swing_also_unknown\",\"args\":{}}]}").toString(),
                "port", 1,
                "delayMs", 0,
                "stopOnError", false));

        assertEquals(true, result.get("isError"));
        assertTrue(Results.textOf(result).contains("failed=2"), Results.textOf(result));
        assertTrue(Results.textOf(result).contains("step 2 swing_also_unknown"), Results.textOf(result));
    }

    @Test
    void retriesTheFailingStep() throws Exception {
        Map<String, Object> result = Replayer.replay(Map.of(
                "file", write("retry.json", "{\"steps\":[{\"tool\":\"swing_unknown\",\"args\":{}}]}").toString(),
                "port", 1,
                "delayMs", 0,
                "retries", 1));

        assertEquals(true, result.get("isError"));
        assertTrue(Results.textOf(result).contains("failed=1"), Results.textOf(result));
    }

    @Test
    void aPlanCannotReplayAPlan() throws Exception {
        Map<String, Object> result = Replayer.replay(Map.of(
                "file", write("nested.json", "{\"steps\":[{\"tool\":\"swing_replay\",\"args\":{\"file\":\"other.json\"}}]}").toString(),
                "port", 1,
                "delayMs", 0));

        assertEquals(true, result.get("isError"));
        assertTrue(Results.textOf(result).contains("cannot run inside a replayed plan"), Results.textOf(result));
    }

    @Test
    void variablesAreResolvedInStringsMapsAndLists() throws Exception {
        Path path = write("variables.json",
                "{\"steps\":[{\"tool\":\"swing_unknown\",\"args\":{\"selector\":\"${selector}\","
                        + "\"nested\":{\"value\":\"${value}\"},\"list\":[\"${value}\"]}}]}");
        Map<String, Object> result = Replayer.replay(Map.of(
                "file", path.toString(),
                "port", 1,
                "delayMs", 0,
                "variables", Map.of("selector", "#save", "value", "v")));

        assertEquals(true, result.get("isError"));
        assertTrue(Results.textOf(result).contains("swing_unknown failed"), Results.textOf(result));
    }

    @Test
    void replayMainParsesEveryOption() throws Exception {
        Path report = work.resolve("reports/cli.xml");
        int code = ReplayCli.replayMain(new String[]{
                "--replay", write("cli.json", "{\"steps\":[]}").toString(),
                "--port", "1", "--delay", "0", "--retry", "1", "--continue-on-error",
                "--screenshot-on-failure", "--report", report.toString(), "--var", "key=value"});

        assertEquals(0, code);
        assertTrue(Files.exists(report), "the JUnit report is written even for an empty plan");
    }

    @Test
    void replayMainRejectsUnknownOptions() throws Exception {
        assertEquals(2, ReplayCli.replayMain(new String[]{
                "--replay", write("typo.json", "{\"steps\":[]}").toString(), "--prot", "9000"}));
    }

    @Test
    void replayMainRejectsMalformedPlansWithACleanExitCode() throws Exception {
        assertEquals(2, ReplayCli.replayMain(new String[]{
                "--replay", write("bad-shape.json", "{\"steps\":[1]}").toString()}));
        assertEquals(2, ReplayCli.replayMain(new String[]{
                "--replay", write("bad-json.json", "{not json").toString()}));
    }

    @Test
    void replayMainRejectsBadArguments() throws Exception {
        assertEquals(2, ReplayCli.replayMain(new String[]{"--replay"}));
        assertEquals(2, ReplayCli.replayMain(new String[]{"--replay", "plan.json", "--var", "invalid"}));
        assertEquals(2, ReplayCli.replayMain(new String[]{"--replay", "plan.json", "--port"}));
        assertEquals(2, ReplayCli.replayMain(new String[]{"--replay", "plan.json", "--port", "x"}));
    }

    @Test
    void replayMainReturnsOneForAnUnreadablePlan() throws Exception {
        assertEquals(1, ReplayCli.replayMain(new String[]{"--replay", work.resolve("missing.json").toString()}));
    }

    private Path write(String name, String content) throws Exception {
        Path path = work.resolve(name);
        Files.createDirectories(path.getParent() == null ? work : path.getParent());
        Files.writeString(path, content, StandardCharsets.UTF_8);
        return path;
    }
}
