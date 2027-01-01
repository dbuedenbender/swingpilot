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

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What the MCP server knows about a write whose answer is an error or never arrives, and when it repeats one. */
class WriteOutcomeTest {

    private static final String QUEUED = "{\"code\":\"EDT_TIMEOUT\",\"error\":\"the action never started\","
            + "\"details\":{\"executed\":false}}";

    @TempDir
    Path work;

    private StubEndpoint app;

    @BeforeEach
    void start() throws Exception {
        ToolCatalog.configure(ToolCatalog.Profile.ALL, true);
        app = new StubEndpoint();
    }

    @AfterEach
    void stop() {
        app.close();
        ToolCatalog.configure(ToolCatalog.Profile.STANDARD, true);
    }

    // ---- timeouts

    private long seconds(String path, Map<String, Object> args, boolean post) {
        return EndpointClient.request(path, args, post, app.base()).timeout().orElse(Duration.ZERO).getSeconds();
    }

    private long millis(String path, Map<String, Object> args, boolean post) {
        return EndpointClient.request(path, args, post, app.base()).timeout().orElse(Duration.ZERO).toMillis();
    }

    @Test
    void writesOutlastTheLongestActionAnEndpointAllows() {
        assertTrue(seconds("/exec", Map.of(), true) > 60, "without an announced limit the action may wait 60 s");
        assertTrue(seconds("/exec", Map.of("settleMs", 10_000), true)
                >= seconds("/exec", Map.of(), true) + 10, "settleMs comes on top");
        assertEquals(seconds("/exec", Map.of("settleMs", 10_000), true), seconds("/exec", Map.of("settleMs", "10000"), true));
        assertEquals(30, seconds("/view", Map.of("settleMs", 10_000), false), "reads stay short");
    }

    @Test
    void theTargetWaitLimitIsAddedOnTopOfTheWriteTimeout() {
        long none = millis("/exec", Map.of("waitMs", 0), true);
        long full = millis("/exec", Map.of("waitMs", 10_000), true);
        assertTrue(full - none >= 10_000, "waitMs=10000 adds ten seconds: " + (full - none));
        long byDefault = millis("/exec", Map.of(), true);
        assertTrue(byDefault - none >= 2_000,
                "without waitMs the default 2000 ms is kept: " + (byDefault - none));
        assertTrue(full > 10_000, "the client timeout outlasts the wait limit");
    }

    @Test
    void theLimitAnnouncedByHealthSetsTheWait() throws Exception {
        app.health = "{\"status\":\"ok\",\"actionTimeoutMs\":2000}";
        ToolCatalog.callTool("swing_health", Map.of("port", app.port()));
        long quick = seconds("/exec", Map.of(), true);
        assertTrue(quick > 30 && quick < 60, "2 s limit: " + quick);

        app.health = "{\"status\":\"ok\",\"actionTimeoutMs\":60000}";
        ToolCatalog.callTool("swing_health", Map.of("port", app.port()));
        assertTrue(seconds("/exec", Map.of(), true) > 60);

        app.health = "{\"status\":\"ok\",\"actionTimeoutMs\":2000}";
        ToolCatalog.callTool("swing_health", Map.of("port", app.port()));
        app.health = "{\"status\":\"ok\"}";
        ToolCatalog.callTool("swing_health", Map.of("port", app.port()));
        assertTrue(seconds("/exec", Map.of(), true) > 60, "now an older endpoint uses the port: assume the maximum");
    }

    // ---- unknown results

    @Test
    void aLostAnswerToAWriteIsReportedAsUnknown() throws Exception {
        app.action(StubEndpoint.DROP);
        Map<String, Object> r = ToolCatalog.callTool("swing_click", Map.of("selector", "save", "port", app.port()));
        assertEquals(true, r.get("isError"));
        String text = Results.textOf(r);
        assertTrue(text.startsWith("RESULT_UNKNOWN: "), text);
        assertTrue(text.contains("may have been executed") && text.contains("do not repeat"), text);
        assertEquals("RESULT_UNKNOWN", ((Map<?, ?>) r.get("structuredContent")).get("code"));
        assertEquals(1, app.posts.size());
    }

    @Test
    void aTimeoutIsUnknownButARefusedConnectionIsNot() {
        assertTrue(EndpointClient.maybeSent(new HttpTimeoutException("request timed out")));
        assertTrue(EndpointClient.maybeSent(new java.io.IOException("connection reset")));
        assertFalse(EndpointClient.maybeSent(new java.net.http.HttpConnectTimeoutException("connect timed out")));
        assertFalse(EndpointClient.maybeSent(new java.net.ConnectException("refused")));
    }

    @Test
    void aLostAnswerToAReadIsAnOrdinaryError() throws Exception {
        app.node(StubEndpoint.DROP);
        Map<String, Object> r = ToolCatalog.callTool("swing_get_node", Map.of("selector", "save", "port", app.port()));
        assertEquals(true, r.get("isError"));
        assertFalse(Results.textOf(r).contains("RESULT_UNKNOWN"), Results.textOf(r));
    }

    // ---- error details

    @Test
    void errorDetailsReachTheClient() throws Exception {
        assertEquals(Boolean.FALSE, EndpointClient.failure(504, QUEUED).details.get("executed"));
        assertTrue(EndpointClient.failure(404, StubEndpoint.error("NODE_NOT_FOUND", "x")).details.isEmpty());
        assertTrue(EndpointClient.failure(502, "<html>").details.isEmpty());

        app.action(504, QUEUED);
        Map<String, Object> r = ToolCatalog.callTool("swing_click", Map.of("selector", "save", "port", app.port()));
        Map<?, ?> structured = (Map<?, ?>) r.get("structuredContent");
        assertEquals("EDT_TIMEOUT", structured.get("code"));
        assertEquals(Map.of("executed", false), structured.get("details"));

        String uncaught = "{\"code\":\"NODE_NOT_FOUND\",\"error\":\"x\",\"details\":{\"executed\":false},"
                + "\"uncaughtExceptions\":[{\"type\":\"java.lang.IllegalStateException\",\"message\":\"boom\"}]}";
        Map<String, Object> withUncaught = EndpointClient.failure(409, uncaught).details;
        assertEquals(false, withUncaught.get("executed"));
        assertEquals("boom", ((Map<?, ?>) ((List<?>) withUncaught.get("uncaughtExceptions")).get(0)).get("message"));
    }

    @Test
    void onlyErrorsRaisedBeforeTheActionProveThatNothingRan() {
        assertTrue(EndpointClient.failure(504, QUEUED).notExecuted("click"));
        assertFalse(notExecuted("EDT_TIMEOUT", "click"), "an endpoint without details.executed does not say");
        for (String code : new String[]{"NODE_NOT_FOUND", "NODE_AMBIGUOUS", "STALE_UID", "WINDOW_NOT_FOUND", "NODE_HIDDEN",
                "NODE_OFFSCREEN", "NODE_COVERED", "FOCUS_REJECTED", "NATIVE_DRAG", "INVALID_SELECTOR", "MENU_NOT_FOUND", "TAB_NOT_FOUND",
                "TREE_ITEM_NOT_FOUND", "UNAUTHORIZED", "READ_ONLY"}) {
            assertTrue(notExecuted(code, "click"), code);
        }
        for (String code : new String[]{"ACTION_FAILED", "INTERNAL_ERROR", "INTERRUPTED", "INVALID_VALUE", "INVALID_NUMBER",
                "WINDOW_ACTION_FAILED", "NODE_DENIED", "SOMETHING_NEW"}) {
            assertFalse(notExecuted(code, "click"), code);
        }
        assertFalse(EndpointClient.failure(502, "<html>bad gateway</html>").notExecuted("click"));
    }

    @Test
    void someCodesProveItOnlyForOperationsThatCheckFirst() {
        assertTrue(notExecuted("NODE_DISABLED", "click"));
        assertFalse(notExecuted("NODE_DISABLED", "tableLookup"), "raised after the cell editor was opened");
        assertTrue(notExecuted("ITEM_NOT_FOUND", "select"));
        assertFalse(notExecuted("ITEM_NOT_FOUND", "tableEdit"), "raised after the click into the cell");
        assertTrue(notExecuted("ROW_NOT_FOUND", "tableClick"));
        assertFalse(notExecuted("ROW_NOT_FOUND", "selectRows"), "raised after the old selection was cleared");
        assertFalse(notExecuted("ROW_NOT_FOUND", null));
        String contradicts = "{\"code\":\"NODE_NOT_FOUND\",\"error\":\"x\",\"details\":{\"executed\":true}}";
        assertFalse(EndpointClient.failure(404, contradicts).notExecuted("click"), "the endpoint's word counts");
    }

    private static boolean notExecuted(String code, String op) {
        return EndpointClient.failure(400, StubEndpoint.error(code, "x")).notExecuted(op);
    }

    // ---- replay

    private Map<String, Object> replay(int retries, String... steps) throws Exception {
        Path plan = work.resolve("plan.json");
        Files.writeString(plan, "{\"steps\":[" + String.join(",", steps) + "]}", StandardCharsets.UTF_8);
        Map<String, Object> a = new LinkedHashMap<>();
        a.put("file", plan.toString());
        a.put("port", app.port());
        a.put("delayMs", 0);
        a.put("retries", retries);
        return Replayer.replay(a);
    }

    private static String step(String tool, String args) {
        return "{\"tool\":\"" + tool + "\",\"args\":" + args + "}";
    }

    private static final String CLICK = step("swing_click", "{\"selector\":\"post\"}");
    private static final String DRAG = step("swing_drag",
            "{\"source\":\"dropSource\",\"target\":\"dropTarget\",\"action\":\"copy\",\"mode\":\"user\"}");

    @Test
    void replayRepeatsAnActionThatNeverStarted() throws Exception {
        app.action(504, QUEUED).action(404, StubEndpoint.error("NODE_NOT_FOUND", "x")).action(200, StubEndpoint.DONE);
        Map<String, Object> r = replay(3, CLICK);
        assertFalse(Boolean.TRUE.equals(r.get("isError")), Results.textOf(r));
        assertEquals(3, app.posts.size());
    }

    @Test
    void replayNeverRepeatsAnActionThatMayHaveRun() throws Exception {
        app.action(500, StubEndpoint.error("ACTION_FAILED", "listener threw")).action(200, StubEndpoint.DONE);
        Map<String, Object> r = replay(3, CLICK);
        assertEquals(1, app.posts.size(), "clicked once: " + app.posts);
        assertEquals(true, r.get("isError"));
        assertTrue(Results.textOf(r).contains("not retried"), Results.textOf(r));
    }

    @Test
    void replayNeverRepeatsAfterALostAnswer() throws Exception {
        app.action(StubEndpoint.DROP).action(200, StubEndpoint.DONE);
        Map<String, Object> r = replay(3, CLICK);
        assertEquals(1, app.posts.size(), "clicked once: " + app.posts);
        assertTrue(Results.textOf(r).contains("RESULT_UNKNOWN"), Results.textOf(r));
    }

    @Test
    void replayNeverRepeatsADragAfterALostAnswer() throws Exception {
        app.action(StubEndpoint.DROP).action(200, StubEndpoint.DONE);
        Map<String, Object> r = replay(3, DRAG);
        assertEquals(1, app.posts.size(), "dragged once: " + app.posts);
        assertTrue(app.posts.get(0).contains("op=drag"), app.posts.get(0));
        assertEquals(true, r.get("isError"));
        assertTrue(Results.textOf(r).contains("RESULT_UNKNOWN"), Results.textOf(r));
    }

    @Test
    void replayNeverRepeatsADragThatMayHaveRun() throws Exception {
        app.action(500, StubEndpoint.error("ACTION_FAILED", "listener threw")).action(200, StubEndpoint.DONE);
        Map<String, Object> r = replay(3, DRAG);
        assertEquals(1, app.posts.size(), "dragged once: " + app.posts);
        assertEquals(true, r.get("isError"));
        assertTrue(Results.textOf(r).contains("not retried"), Results.textOf(r));
    }

    @Test
    void replayRepeatsADragThatNeverStarted() throws Exception {
        app.action(504, QUEUED).action(200, StubEndpoint.DONE);
        Map<String, Object> r = replay(3, DRAG);
        assertFalse(Boolean.TRUE.equals(r.get("isError")), Results.textOf(r));
        assertEquals(2, app.posts.size(), "the drag that never started was retried once: " + app.posts);
    }

    @Test
    void replayNeverRepeatsACompositeStepOfWhichAPartRan() throws Exception {
        app.action(200, StubEndpoint.DONE).action(404, StubEndpoint.error("MENU_NOT_FOUND", "no item"));
        replay(3, step("swing_context_menu", "{\"selector\":\"t\",\"item\":\"Post\"}"));
        assertEquals(2, app.posts.size(), "opened once, tried once: " + app.posts);
    }

    @Test
    void replayStillRepeatsReads() throws Exception {
        app.node(500, StubEndpoint.error("INTERNAL_ERROR", "x")).node(200, "{\"text\":\"ok\"}");
        Map<String, Object> r = replay(3, CLICK, step("swing_assert", "{\"selector\":\"out\",\"text\":\"ok\"}"));
        assertFalse(Boolean.TRUE.equals(r.get("isError")), Results.textOf(r));
        assertEquals(1, app.posts.size(), "the click before the assert is not repeated");
    }

    @Test
    void aPendingStepPassesSoTheNextStepCanAnswerTheDialog() throws Exception {
        app.action(200, "{\"status\":\"pending\",\"pendingReason\":\"modal-dialog\",\"actionId\":\"a1\"}")
                .action(200, StubEndpoint.DONE);
        Map<String, Object> r = replay(3, CLICK, step("swing_window", "{\"action\":\"accept\"}"));
        assertFalse(Boolean.TRUE.equals(r.get("isError")), Results.textOf(r));
        assertEquals(2, app.posts.size());
        assertTrue(app.posts.get(1).contains("action=accept"), app.posts.get(1));
    }
}
