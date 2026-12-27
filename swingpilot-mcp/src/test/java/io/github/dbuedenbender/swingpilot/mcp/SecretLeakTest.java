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

import io.github.dbuedenbender.swingpilot.internal.Json;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Secrets stay out of recorded plans, replay results and reports. */
class SecretLeakTest {

    private static final String DONE = "{\"status\":\"done\"}";
    private static final String FIELD = "{\"status\":\"done\",\"node\":{\"ref\":\"0/1\",\"name\":\"pw\",\"redacted\":true}}";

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

    private static void noSecret(String plan) {
        assertFalse(plan.contains("s3cret"), plan);
    }

    @Test
    void pendingTableEditMarkedAtTheTopLevel() throws Exception {
        Recorder.startRecording(Map.of());
        Recorder.recordStep("swing_table", Map.of("selector", "users", "action", "edit", "row", 0, "column", "PIN", "value", "s3cret"),
                Results.text("{\"status\":\"pending\",\"redacted\":true}"));
        noSecret(Results.textOf(Recorder.stopRecording(Map.of())));
    }

    @Test
    void assertOnAValueTypedAsSensitive() throws Exception {
        Recorder.startRecording(Map.of());
        Recorder.recordStep("swing_set_text", Map.of("selector", "pin", "text", "s3cret", "sensitive", true), Results.text(DONE));
        Recorder.recordAssert(Map.of("selector", "pin", "text", "s3cret"));
        noSecret(Results.textOf(Recorder.stopRecording(Map.of())));
    }

    @Test
    void selectorWithAValueTypedAsSensitive() throws Exception {
        Recorder.startRecording(Map.of());
        Recorder.recordStep("swing_set_text", Map.of("selector", "pin", "text", "s3cret", "sensitive", true), Results.text(DONE));
        Recorder.recordStep("swing_click", Map.of("selector", "text=s3cret"), Results.text(DONE));
        noSecret(Results.textOf(Recorder.stopRecording(Map.of())));
    }

    @Test
    void replayFailureNamesTheSecret() throws Exception {
        String message = Json.write(Map.of("error", "'s3cret' is not valid for this field: Format.parseObject(String) failed",
                "code", "INVALID_VALUE"));
        Path plan = work.resolve("plan.json");
        Files.writeString(plan, "{\"planVersion\":1,\"secrets\":[\"pin\"],\"steps\":[{\"tool\":\"swing_set_text\",\"args\":"
                + "{\"selector\":\"pin\",\"text\":\"${pin}\",\"sensitive\":true}}]}", StandardCharsets.UTF_8);
        Path report = work.resolve("report.xml");
        try (HttpStub app = new HttpStub(r -> new HttpStub.Answer(400, message.getBytes(StandardCharsets.UTF_8)))) {
            Replayer.replay(Map.of("file", plan.toString(), "port", app.port, "variables", Map.of("pin", "s3cret"),
                    "junitReport", report.toString()));
        }
        noSecret(Files.readString(report));
    }

    // ---- plans

    private static Map<?, ?> stop() throws Exception {
        return (Map<?, ?>) Json.parse(Results.textOf(Recorder.stopRecording(Map.of())));
    }

    /** Arguments of a recorded step, 0-based. */
    private static Map<?, ?> args(Map<?, ?> plan, int step) {
        return (Map<?, ?>) ((Map<?, ?>) ((List<?>) plan.get("steps")).get(step)).get("args");
    }

    private static Map<?, ?> afterSecret(String secret, String tool, Map<String, Object> args) throws Exception {
        Recorder.startRecording(Map.of());
        Recorder.recordStep("swing_set_text", Map.of("selector", "x", "text", secret, "sensitive", true), Results.text(DONE));
        Recorder.recordStep(tool, args, Results.text(DONE));
        return args(stop(), 1);
    }

    @Test
    void nestedArgumentsAndEarlierStepsAreCleaned() throws Exception {
        Recorder.startRecording(Map.of());
        Recorder.recordStep("swing_wait_for", Map.of("selector", "label=s3cret:"), Results.text("PASS"));
        Recorder.recordStep("swing_set_text", Map.of("selector", "pin", "text", "s3cret", "sensitive", true), Results.text(DONE));
        Recorder.recordStep("swing_table", Map.of("selector", "t", "action", "select", "row", "PIN=s3cret;Id=1"), Results.text(DONE));
        Recorder.recordStep("swing_exec", Map.of("op", "click", "args", Map.of("within", "text=s3cret", "list", List.of("s3cret"))),
                Results.text(DONE));
        Map<?, ?> plan = stop();
        noSecret(Json.write(plan));
        assertEquals("label=${password}:", args(plan, 0).get("selector"));
        assertEquals("PIN=${password};Id=1", args(plan, 2).get("row"));
        assertEquals(List.of("${password}"), ((Map<?, ?>) args(plan, 3).get("args")).get("list"));
    }

    @Test
    void ordinaryTextIsNotReplaced() throws Exception {
        assertEquals("text=latest tester", afterSecret("test", "swing_click", Map.of("selector", "text=latest tester")).get("selector"));
        assertEquals("text=a ${password}", afterSecret("test", "swing_click", Map.of("selector", "text=a test")).get("selector"));
        assertEquals("text=12", afterSecret("12", "swing_click", Map.of("selector", "text=12")).get("selector"));
        assertEquals("text=${password}", afterSecret("abc", "swing_click", Map.of("selector", "text=abc")).get("selector"));
        assertEquals("text=abc def", afterSecret("abc", "swing_click", Map.of("selector", "text=abc def")).get("selector"));
        assertEquals("xx${password}yy", afterSecret("a1-b2c", "swing_type", Map.of("selector", "f", "text", "xxa1-b2cyy")).get("text"));
        Map<?, ?> table = afterSecret("4711", "swing_table", Map.of("selector", "t", "action", "click", "row", "4711", "value", 4711,
                "settleMs", 4711));
        assertEquals("4711", table.get("row"), "a row index");
        assertEquals("${password}", table.get("value"));
        assertEquals(4711L, table.get("settleMs"));
        assertEquals("click", afterSecret("click", "swing_table", Map.of("selector", "t", "action", "click")).get("action"));
        assertEquals("${password} ${password}", afterSecret("password", "swing_type",
                Map.of("selector", "f", "text", "${password} password")).get("text"));
    }

    @Test
    void aFieldNamedLikeItsPasswordDoesNotNameTheVariable() throws Exception {
        Recorder.startRecording(Map.of());
        Recorder.recordStep("swing_set_text", Map.of("selector", "ref=0/1", "text", "geheim"),
                Results.text("{\"status\":\"done\",\"node\":{\"ref\":\"0/1\",\"name\":\"geheim\",\"redacted\":true}}"));
        assertFalse(Json.write(stop()).contains("geheim"));
    }

    @Test
    void actionsWithoutTextOnAPasswordFieldAddNoVariable() throws Exception {
        Recorder.startRecording(Map.of());
        Recorder.recordStep("swing_click", Map.of("selector", "pw"), Results.text(FIELD));
        Recorder.recordStep("swing_text", Map.of("selector", "pw", "action", "selectAll"), Results.text(FIELD));
        Recorder.recordStep("swing_set_text", Map.of("selector", "pw", "text", ""), Results.text(FIELD));
        Recorder.recordStep("swing_set_text", Map.of("selector", "pw", "text", "s3cret"), Results.text(FIELD));
        assertEquals(List.of("pw"), stop().get("secrets"));
    }

    @Test
    void aPendingTableEditIsRedactedUnlessTheAnswerExcludesAPassword() throws Exception {
        Map<String, Object> cell = Map.of("selector", "t", "action", "edit", "row", 0, "column", "Password", "value", "s3cret");
        for (String tool : List.of("swing_table", "swing_exec")) {
            for (String rest : List.of("", ",\"node\":{\"type\":\"JTable\"}", ",\"node\":{\"type\":\"JTable\"},\"redacted\":false")) {
                Recorder.startRecording(Map.of());
                Recorder.recordStep(tool, "swing_table".equals(tool) ? cell : Map.of("op", "tableEdit", "args", cell),
                        Results.text("{\"status\":\"pending\"" + rest + "}"));
                assertEquals(rest.contains("false"), Json.write(stop()).contains("s3cret"), tool + rest);
            }
        }
    }

    // ---- keys

    private static void press(String stroke, String mark) {
        Recorder.recordStep("swing_press_key", Map.of("selector", "pw", "key", stroke.substring(stroke.lastIndexOf(' ') + 1)),
                Results.text("{\"status\":\"done\",\"key\":\"" + stroke + "\"" + mark + "}"));
    }

    private static final String KEY_IN_FIELD = ",\"target\":\"JFrame[0]/JPasswordField[1]\",\"redacted\":true,"
            + "\"node\":{\"ref\":\"JFrame[0]/JPasswordField[1]\",\"name\":\"pw\",\"redacted\":true}";

    @Test
    void keysOfAPasswordBecomeOneTypeStep() throws Exception {
        Recorder.startRecording(Map.of());
        for (String key : List.of("shift pressed S", "pressed 3", "pressed X", "pressed BACK_SPACE", "pressed C", "pressed NUMPAD7",
                "pressed ENTER")) {
            press(key, KEY_IN_FIELD);
        }
        Recorder.recordAssert(Map.of("selector", "shown", "text", "S3c7"));
        Map<String, Object> answer = Recorder.stopRecording(Map.of());
        Map<?, ?> plan = (Map<?, ?>) Json.parse(Results.textOf(answer));
        assertEquals(3, ((List<?>) plan.get("steps")).size(), Json.write(plan));
        assertEquals("swing_type", ((Map<?, ?>) ((List<?>) plan.get("steps")).get(0)).get("tool"));
        assertEquals(Map.of("selector", "pw", "text", "${pw}"), args(plan, 0));
        assertEquals("ENTER", args(plan, 1).get("key"));
        assertEquals("${pw}", args(plan, 2).get("text"), "the typed value is known");
        assertEquals(List.of("pw"), plan.get("secrets"));
        assertEquals(1, ((List<?>) plan.get("warnings")).size());
        String summary = String.valueOf(((List<?>) answer.get("content")).get(1));
        assertTrue(summary.contains("1 warning(s)") && summary.contains("${pw}"), summary);
    }

    @Test
    void keysWithoutASelectorAreReplayedThroughTheRef() throws Exception {
        Recorder.startRecording(Map.of());
        Recorder.recordStep("swing_exec", Map.of("op", "pressKey", "args", Map.of("key", "S")),
                Results.text("{\"status\":\"done\",\"key\":\"pressed S\",\"target\":\"JFrame[0]/JPasswordField[1]\"}"));
        Path file = work.resolve("keys.json");
        String answer = Results.textOf(Recorder.stopRecording(Map.of("file", file.toString())));
        assertTrue(answer.contains("not stored"), answer);
        Map<?, ?> plan = (Map<?, ?>) Json.parse(Files.readString(file));
        assertEquals(Map.of("selector", "ref=JFrame[0]/JPasswordField[1]", "text", "${password}"), args(plan, 0));
    }

    @Test
    void commandsInAPasswordFieldAndKeysElsewhereStay() throws Exception {
        Recorder.startRecording(Map.of());
        press("ctrl pressed S", KEY_IN_FIELD);
        press("pressed BACK_SPACE", KEY_IN_FIELD);
        press("pressed TAB", KEY_IN_FIELD);
        press("pressed A", ",\"target\":\"JFrame[0]/JTextField[0]\"");
        press("pressed Q", KEY_IN_FIELD);
        press("pressed BACK_SPACE", KEY_IN_FIELD);
        Map<?, ?> plan = stop();
        assertEquals(4, ((List<?>) plan.get("steps")).size(), Json.write(plan));
        assertNull(plan.get("secrets"));
        assertNull(plan.get("warnings"));
    }

    @Test
    void keysInAPasswordCellAreLeftOutAndReported() throws Exception {
        Recorder.startRecording(Map.of());
        press("pressed S", ",\"target\":\"JFrame[0]/JTable[0]\",\"redacted\":true");
        press("altGraph pressed Q", ",\"target\":\"JFrame[0]/JTable[0]\",\"redacted\":true");
        Map<?, ?> plan = stop();
        assertEquals(List.of(), plan.get("steps"));
        assertEquals(1, ((List<?>) plan.get("skipped")).size());
    }

    // ---- replay output

    @Test
    void replayMasksSecretsInEveryOutput() throws Exception {
        String secret = "pa\"ss wörd";
        String body = Json.write(Map.of("error", "no item '" + secret + "'", "code", "ITEM_NOT_FOUND",
                "details", Map.of("similar", secret)));
        Path plan = Files.writeString(work.resolve("plan.json"), "{\"secrets\":[\"pin\"],\"steps\":["
                + "{\"tool\":\"swing_set_text\",\"args\":{\"selector\":\"a\",\"text\":\"${pin}\"}},"
                + "{\"tool\":\"swing_set_text\",\"args\":{\"selector\":\"a\",\"text\":\"${other}\",\"sensitive\":true}},"
                + "{\"tool\":\"swing_assert\",\"args\":{\"selector\":\"text=${pin}\"}}]}");
        Path report = work.resolve("report.xml");
        PrintStream console = System.out;
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (HttpStub app = new HttpStub(r -> new HttpStub.Answer(400, body.getBytes(StandardCharsets.UTF_8)))) {
            Map<String, Object> result = Replayer.replay(Map.of("file", plan.toString(), "port", app.port, "delayMs", 0,
                    "stopOnError", false, "variables", Map.of("pin", secret, "other", "no item"), "junitReport", report.toString()));
            System.setOut(new PrintStream(out, true, StandardCharsets.UTF_8));
            ReplayCli.replayMain(new String[] {"--replay", plan.toString(), "--port", String.valueOf(app.port), "--delay", "0",
                "--continue-on-error", "--var", "pin=" + secret, "--var", "other=no item"});
            for (String text : List.of(Json.write(result), Files.readString(report), out.toString(StandardCharsets.UTF_8))) {
                assertFalse(text.contains("ss w") || text.contains("no item"), text);
                assertTrue(text.contains("${other} '${pin}'"), text);
            }
        } finally {
            System.setOut(console);
        }
    }

    // ---- answers of a cell editor and of keys that still wait

    private static Map<?, ?> recorded(String tool, Map<String, Object> args, String answer) throws Exception {
        Recorder.startRecording(Map.of());
        Recorder.recordStep(tool, args, Results.text(answer));
        return stop();
    }

    @Test
    void textForThePlainEditorOfAPasswordCellBecomesAVariable() throws Exception {
        Map<String, Object> args = Map.of("selector", "uid=c9", "text", "s3cret", "commit", "enter");
        for (String answer : List.of(
                "{\"status\":\"done\",\"node\":{\"type\":\"JTextField\",\"ref\":\"JTextField[0]\",\"text\":\"***\",\"redacted\":true}}",
                "{\"status\":\"pending\",\"node\":{\"type\":\"JTextField\",\"ref\":\"x/JTable[0]/JTextField[1]\",\"redacted\":true}}")) {
            Map<?, ?> plan = recorded("swing_set_text", args, answer);
            assertEquals("${password}", args(plan, 0).get("text"));
            assertEquals(List.of("password"), plan.get("secrets"));
        }
    }

    @Test
    void aBatchRecordsAPasswordCellAsAVariable() throws Exception {
        try (HttpStub app = new HttpStub(r -> HttpStub.ok("{\"status\":\"pending\",\"node\":{\"ref\":\"a\",\"redacted\":true}}"))) {
            Recorder.startRecording(Map.of());
            Map<String, Object> answer = BatchTools.batch(Map.of("port", app.port, "calls", List.of(
                    Map.of("tool", "swing_set_text", "args", Map.of("selector", "cell", "text", "s3cret")),
                    Map.of("tool", "swing_type", "args", Map.of("selector", "cell", "text", "s3cret")),
                    Map.of("tool", "swing_text", "args", Map.of("selector", "cell", "action", "append", "value", "s3cret")))));
            noSecret(Results.textOf(answer));
            Map<?, ?> plan = stop();
            assertEquals(3, ((List<?>) plan.get("steps")).size());
            noSecret(Json.write(plan));
        }
    }

    @Test
    void aKeyThatStillWaitsIsLeftOutAndReported() throws Exception {
        for (String mark : List.of("", ",\"redacted\":true,\"key\":\"shift pressed Q\"")) {
            for (Map<String, Object> args : List.<Map<String, Object>>of(Map.of("selector", "pw", "key", "vk_q", "modifiers", "shift"),
                    Map.of("selector", "pw", "key", "Q"))) {
                Map<?, ?> plan = recorded("swing_press_key", args, "{\"status\":\"pending\"" + mark + "}");
                assertEquals(List.of(), plan.get("steps"), mark);
                String skipped = Json.write(plan.get("skipped"));
                assertTrue(skipped.contains("busy") && skipped.contains("pw") && !skipped.contains("Q"), skipped);
            }
        }
        Map<?, ?> checked = recorded("swing_press_key", Map.of("selector", "city", "key", "Q"),
                "{\"status\":\"pending\",\"redacted\":false,\"key\":\"pressed Q\"}");
        assertEquals("Q", args(checked, 0).get("key"));
    }

    @Test
    void commandsThatStillWaitAreRecorded() throws Exception {
        for (Map<String, Object> args : List.<Map<String, Object>>of(Map.of("key", "return"), Map.of("key", "S", "modifiers", "CTRL"),
                Map.of("key", "F2"))) {
            assertEquals(args, args(recorded("swing_press_key", args, "{\"status\":\"pending\"}"), 0));
        }
        assertEquals("ALT+F", args(recorded("swing_hotkey", Map.of("keys", "ALT+F"), "{\"status\":\"pending\"}"), 0).get("keys"));
        assertEquals(List.of(), recorded("swing_exec", Map.of("op", "hotkey", "args", Map.of("keys", "CTRL+ALT+Q")),
                "{\"status\":\"pending\"}").get("steps"));
    }
}
