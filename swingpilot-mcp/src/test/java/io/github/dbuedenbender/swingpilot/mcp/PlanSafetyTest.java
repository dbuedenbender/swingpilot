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
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Recordings are not lost and hold no passwords; malformed plans fail before their first step. */
class PlanSafetyTest {

    private static final String DONE = "{\"status\":\"done\"}";
    private static final String PENDING = "{\"status\":\"pending\",\"pendingReason\":\"modal-dialog\"}";

    @TempDir
    Path work;

    @BeforeEach
    @AfterEach
    void defaults() throws Exception {
        ToolCatalog.configure(ToolCatalog.Profile.ALL, true);
        if (Recorder.isRecording()) {
            Recorder.stopRecording(Map.of());
        }
    }

    // ---- recording

    @Test
    void aFailedStopKeepsTheRecording() throws Exception {
        Recorder.startRecording(Map.of());
        Recorder.recordStep("swing_click", Map.of("selector", "okButton"), Results.text(DONE));
        ToolCatalog.configure(ToolCatalog.Profile.ALL, false);
        assertThrows(ToolError.class, () -> Recorder.stopRecording(Map.of("file", work.resolve("plan.json").toString())));
        assertTrue(Recorder.isRecording(), "a forbidden path must not discard the recording");
        ToolCatalog.configure(ToolCatalog.Profile.ALL, true);
        assertThrows(java.io.IOException.class, () -> Recorder.stopRecording(Map.of("file", work.toString())),
                "a directory is no plan file");
        assertTrue(Recorder.isRecording(), "an I/O error must not discard the recording");
        String plan = Results.textOf(Recorder.stopRecording(Map.of()));
        assertTrue(plan.contains("okButton"), plan);
        assertFalse(Recorder.isRecording());
    }

    private static Map<?, ?> record(String tool, Map<String, Object> args, String answer) throws Exception {
        Recorder.startRecording(Map.of());
        Recorder.recordStep(tool, args, Results.text(answer));
        return (Map<?, ?>) Json.parse(Results.textOf(Recorder.stopRecording(Map.of())));
    }

    @Test
    void textOfAPendingActionWithAnUnknownTargetIsNotRecorded() throws Exception {
        for (String tool : List.of("swing_set_text", "swing_type")) {
            Map<?, ?> plan = record(tool, Map.of("selector", "pw", "text", "s3cret"), PENDING);
            assertFalse(Json.write(plan).contains("s3cret"), Json.write(plan));
            assertEquals(List.of("password"), plan.get("secrets"), tool);
        }
        assertFalse(Json.write(record("swing_set_value", Map.of("selector", "pw", "value", "s3cret"), PENDING))
                .contains("s3cret"));
        for (String op : List.of("setText", "type", "value", "textAction")) {
            Map<?, ?> plan = record("swing_exec", Map.of("op", op,
                    "args", Map.of("selector", "pw", "text", "s3cret")), PENDING);
            assertFalse(Json.write(plan).contains("s3cret"), Json.write(plan));
        }
    }

    @Test
    void thePendingAnswerDecidesWhenItNamesTheTarget() throws Exception {
        String field = "{\"status\":\"pending\",\"node\":{\"name\":\"city\",\"ref\":\"r1\",\"redacted\":false}}";
        Map<?, ?> plain = record("swing_set_text", Map.of("selector", "city", "text", "Berlin"), field);
        assertTrue(Json.write(plain).contains("Berlin"), Json.write(plain));
        assertFalse(plain.containsKey("secrets"));

        String password = "{\"status\":\"pending\",\"node\":{\"name\":\"loginPw\",\"ref\":\"r2\",\"redacted\":true}}";
        Map<?, ?> secret = record("swing_set_text", Map.of("selector", "loginPw", "text", "s3cret"), password);
        assertEquals(List.of("loginPw"), secret.get("secrets"));

        Map<?, ?> click = record("swing_click", Map.of("selector", "save"), PENDING);
        assertFalse(click.containsKey("secrets"));
        Map<?, ?> select = record("swing_select", Map.of("selector", "country", "value", "Germany"), PENDING);
        assertTrue(Json.write(select).contains("Germany"), "swing_select cannot write into a password field");
    }

    @Test
    void aPasswordCellEditThatOpensADialogIsNotRecordedInClear() throws Exception {
        Map<?, ?> plan = record("swing_table", Map.of("selector", "users", "action", "edit", "row", "0", "column", "PIN",
                "value", "s3cret"), "{\"status\":\"pending\",\"redacted\":true}");
        assertFalse(Json.write(plan).contains("s3cret"), Json.write(plan));
        assertEquals(List.of("password"), plan.get("secrets"));
        Map<?, ?> text = record("swing_text", Map.of("selector", "pw", "action", "append", "value", "s3cret"), PENDING);
        assertFalse(Json.write(text).contains("s3cret"), Json.write(text));
    }

    @Test
    void sensitiveInsideExecArgumentsIsHonoured() throws Exception {
        Map<?, ?> plan = record("swing_exec", Map.of("op", "setText",
                "args", Map.of("selector", "pin", "text", "s3cret", "sensitive", true)), DONE);
        assertFalse(Json.write(plan).contains("s3cret"), Json.write(plan));
        assertEquals(List.of("password"), plan.get("secrets"));
    }

    // ---- replay

    private String plan(String json) throws Exception {
        return Files.writeString(work.resolve("plan.json"), json, StandardCharsets.UTF_8).toString();
    }

    @Test
    void malformedStepsFailBeforeAnythingIsSent() throws Exception {
        try (HttpStub app = new HttpStub(r -> HttpStub.ok(DONE))) {
            String good = "{\"tool\":\"swing_click\",\"args\":{\"selector\":\"a\"}},";
            for (String bad : List.of("1", "{\"args\":{}}", "{\"tool\":\" \"}", "{\"tool\":\"swing_click\",\"args\":\"x\"}")) {
                String file = plan("{\"steps\":[" + good + bad + "]}");
                for (String mode : List.of("stopOnError", "dryRun", "listSteps")) {
                    RpcError e = assertThrows(RpcError.class, () -> Replayer.replay(
                            Map.of("file", file, "port", app.port, "delayMs", 0, mode, true)), bad + " " + mode);
                    assertTrue(e.getMessage().contains("step 2"), e.getMessage());
                }
            }
            assertEquals(List.of(), app.requests);
        }
    }

    @Test
    void replayRejectsStringsForBooleansAndFractionalPlanVersions() throws Exception {
        String empty = plan("{\"steps\":[]}");
        for (String name : List.of("dryRun", "listSteps", "stopOnError", "screenshotOnFailure")) {
            assertThrows(RpcError.class, () -> Replayer.replay(Map.of("file", empty, name, "yes")), name);
        }
        Map<String, Object> r = Replayer.replay(Map.of("file", plan("{\"planVersion\":1.5,\"steps\":[]}")));
        assertTrue(Results.textOf(r).contains("unsupported planVersion 1.5"), Results.textOf(r));
    }

    @Test
    void aVariableWithoutAValueCountsAsMissing() throws Exception {
        Map<String, Object> variables = new LinkedHashMap<>();
        variables.put("password", null);
        String step = "\"steps\":[{\"tool\":\"swing_set_text\",\"args\":{\"selector\":\"pw\",\"text\":\"${password}\"}}]}";
        Map<String, Object> secret = Replayer.replay(Map.of("file", plan("{\"secrets\":[\"password\"]," + step),
                "port", 1, "variables", variables));
        assertTrue(Results.textOf(secret).contains("needs the password variable(s) password"), Results.textOf(secret));
        Map<String, Object> plain = Replayer.replay(Map.of("file", plan("{" + step), "port", 1, "variables", variables));
        assertTrue(Results.textOf(plain).contains("variable(s) without a value: password"), Results.textOf(plain));
    }

    @Test
    void listStepsShowsTheSelectors() throws Exception {
        Map<String, Object> r = Replayer.replay(Map.of("listSteps", true, "file", plan("{\"steps\":["
                + "{\"tool\":\"swing_click\",\"args\":{\"selector\":\"save\"}},{\"tool\":\"swing_idle\"}]}")));
        assertEquals("1 swing_click save\n2 swing_idle\n", Results.textOf(r));
    }

    @Test
    void theFailureScreenshotFallsBackToTheWindow() throws Exception {
        byte[] png = {1, 2, 3};
        Path file = Path.of("swingpilot/failure-step-1.png");
        Files.deleteIfExists(file);
        try (HttpStub app = new HttpStub(r -> !"/screenshot".equals(r.path) ? HttpStub.error(404, "NODE_NOT_FOUND")
                : r.args.contains("selector=") ? HttpStub.error(404, "NODE_NOT_FOUND")
                : r.args.contains("window=") ? HttpStub.error(404, "WINDOW_NOT_FOUND")
                : new HttpStub.Answer(200, png))) {
            Replayer.replay(Map.of("port", app.port, "delayMs", 0, "screenshotOnFailure", true, "file", plan(
                    "{\"steps\":[{\"tool\":\"swing_click\",\"args\":{\"selector\":\"gone\",\"window\":\"title:Old\"}}]}")));
            assertTrue(Files.exists(file), "no screenshot: " + app.requests);
            assertArrayEquals(png, Files.readAllBytes(file));
            assertEquals(4, app.requests.size(), app.requests.toString());
        } finally {
            Files.deleteIfExists(file);
        }
    }

    @Test
    void aCancellationDuringTheFailureScreenshotEndsTheReplay() throws Exception {
        Thread replay = Thread.currentThread();
        try (HttpStub app = new HttpStub(r -> {
            if ("/screenshot".equals(r.path)) {
                replay.interrupt();
                try {
                    Thread.sleep(1000);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            return HttpStub.error(404, "NODE_NOT_FOUND");
        })) {
            String step = "{\"tool\":\"swing_click\",\"args\":{\"selector\":\"gone\"}}";
            String file = plan("{\"steps\":[" + step + "," + step + "]}");
            assertThrows(InterruptedException.class, () -> Replayer.replay(Map.of("port", app.port, "delayMs", 1,
                    "stopOnError", false, "screenshotOnFailure", true, "file", file)));
            assertEquals(2, app.requests.size(), "nothing follows the cancellation: " + app.requests);
        } finally {
            Thread.interrupted();
        }
    }

    @Test
    void theJUnitReportCountsTheStepsThatRanAndIsWellFormed() throws Exception {
        Path report = work.resolve("report.xml");
        String step = "{\"tool\":\"swing_click\",\"args\":{\"selector\":\"gone\"}}";
        try (HttpStub app = new HttpStub(r -> HttpStub.ok("{}")) ;
             HttpStub broken = new HttpStub(r -> new HttpStub.Answer(500, "bad \u0001 <text>".getBytes(StandardCharsets.UTF_8)))) {
            Replayer.replay(Map.of("port", broken.port, "delayMs", 0, "junitReport", report.toString(),
                    "file", plan("{\"steps\":[" + step + "," + step + "]}")));
            org.w3c.dom.Element suite = javax.xml.parsers.DocumentBuilderFactory.newInstance().newDocumentBuilder()
                    .parse(report.toFile()).getDocumentElement();
            assertEquals("1", suite.getAttribute("tests"), "the second step did not run");
            assertEquals("1", suite.getAttribute("failures"));
            assertEquals(1, suite.getElementsByTagName("testcase").getLength());
            Replayer.replay(Map.of("port", app.port, "delayMs", 0, "junitReport", report.toString(),
                    "file", plan("{\"steps\":[" + step + "," + step + "]}")));
            assertTrue(Files.readString(report).contains("tests=\"2\" failures=\"0\""));
        }
    }

    @Test
    void booleansStoredAsTextStillReplay() throws Exception {
        try (HttpStub app = new HttpStub(r -> HttpStub.ok("/node".equals(r.path) ? "{\"visible\":true}" : DONE))) {
            Map<String, Object> r = Replayer.replay(Map.of("port", app.port, "delayMs", 0, "dryRun", "false", "file", plan("{\"steps\":["
                    + "{\"tool\":\"swing_set_checked\",\"args\":{\"selector\":\"c\",\"checked\":\" True \"}},"
                    + "{\"tool\":\"swing_assert\",\"args\":{\"selector\":\"c\",\"visible\":\"true\"}}]}")));
            assertFalse(Boolean.TRUE.equals(r.get("isError")), Results.textOf(r));
            assertTrue(app.requests.get(0).args.contains("checked=true"), app.requests.toString());
        }
    }

    @Test
    void retriesRepeatAnActionOnlyWhenItDidNotStart() throws Exception {
        String click = "{\"tool\":\"swing_click\",\"args\":{\"selector\":\"b\"}}";
        String read = "{\"tool\":\"swing_table\",\"args\":{\"selector\":\"t\",\"action\":\"cell\",\"row\":0,\"column\":0}}";
        assertEquals(1, requestsWithTwoRetries(click, "ACTION_FAILED"));
        assertEquals(3, requestsWithTwoRetries(click, "NODE_NOT_FOUND"));
        assertEquals(3, requestsWithTwoRetries(read, "ACTION_FAILED"));
        assertEquals(3, requestsWithTwoRetries("{\"tool\":\"swing_assert\",\"args\":{\"selector\":\"b\"}}", "ACTION_FAILED"));
    }

    private int requestsWithTwoRetries(String step, String code) throws Exception {
        try (HttpStub app = new HttpStub(r -> HttpStub.error(500, code))) {
            Replayer.replay(Map.of("port", app.port, "delayMs", 0, "retries", 2, "file", plan("{\"steps\":[" + step + "]}")));
            return app.requests.size();
        }
    }

    @Test
    void valuesThatOlderVersionsLimitedAreReportedBeforeTheFirstStep() throws Exception {
        String ok = "{\"tool\":\"swing_table\",\"args\":{\"selector\":\"t\",\"action\":\"rows\",\"settleMs\":20000}},"
                + "{\"tool\":\"swing_click\",\"args\":{\"selector\":\"a\",\"clicks\":\"3\",\"settleMs\":-1}},";
        try (HttpStub app = new HttpStub(r -> HttpStub.ok(DONE))) {
            for (String[] bad : new String[][] {
                {"{\"tool\":\"swing_click\",\"args\":{\"selector\":\"a\",\"clicks\":5}}", "clicks=5, but at most 3"},
                {"{\"tool\":\"swing_exec\",\"args\":{\"op\":\"tableClick\",\"args\":{\"clicks\":0}}}", "clicks=0, but at least 1"},
                {"{\"tool\":\"swing_type\",\"args\":{\"selector\":\"a\",\"settleMs\":\"15000\"}}", "settleMs=15000, but at most 10000"}}) {
                String text = Results.textOf(Replayer.replay(Map.of("port", app.port, "file", plan("{\"steps\":[" + ok + bad[0] + "]}"))));
                assertTrue(text.contains("step 3") && text.contains(bad[1]), text);
            }
            assertEquals(List.of(), app.requests);
            Map<String, Object> r = Replayer.replay(Map.of("dryRun", true, "file",
                    plan("{\"steps\":[" + ok + "{\"tool\":\"swing_idle\"}]}")));
            assertFalse(Boolean.TRUE.equals(r.get("isError")), Results.textOf(r));
        }
    }
}
