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

import io.github.dbuedenbender.swingpilot.SwingPilotServer;
import io.github.dbuedenbender.swingpilot.internal.Json;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The MCP tools against the real endpoint in this JVM (headless, so without windows). The endpoint of phase 1
 * serves /health and /windows; the other requests answer UNKNOWN_ENDPOINT, which the tools must report as a
 * tool error with that code.
 */
class McpEndpointTest {

    private static int port;

    @TempDir
    Path work;

    @BeforeAll
    static void startEndpoint() throws Exception {
        try (ServerSocket s = new ServerSocket(0)) {
            port = s.getLocalPort();
        }
        SwingPilotServer.start(port, "none");
        SwingPilotServer.setNotes("The Print button sends jobs to a real printer.");
        assertTrue(SwingPilotServer.isRunning());
    }

    @AfterAll
    static void stopEndpoint() {
        SwingPilotServer.setNotes(null);
        SwingPilotServer.stop();
    }

    @AfterEach
    void restoreDefaults() {
        ToolCatalog.configure(ToolCatalog.Profile.STANDARD, true);
    }

    private static Map<String, Object> call(String tool, Map<String, Object> args) throws Exception {
        Map<String, Object> a = new LinkedHashMap<>(args);
        a.put("port", port);
        return ToolCatalog.callTool(tool, a);
    }

    @Test
    void healthReturnsTheEndpointAnswerAndTheNotes() throws Exception {
        Map<String, Object> r = call("swing_health", Map.of());
        assertFalse(Boolean.TRUE.equals(r.get("isError")), Results.textOf(r));
        Map<?, ?> health = (Map<?, ?>) Json.parse(Results.textOf(r));
        assertEquals("ok", health.get("status"));
        assertEquals("The Print button sends jobs to a real printer.", health.get("notes"));
    }

    @Test
    void listWindowsReturnsAJsonList() throws Exception {
        Map<String, Object> r = call("swing_list_windows", Map.of());
        assertFalse(Boolean.TRUE.equals(r.get("isError")), Results.textOf(r));
        assertTrue(Json.parse(Results.textOf(r)) instanceof List);
    }

    @Test
    void waitForWindowTimesOutWithTheLastAnswer() throws Exception {
        Map<String, Object> r = call("swing_wait_for_window", Map.of("title", "Never", "timeoutMs", 300));
        assertEquals(true, r.get("isError"));
        assertTrue(Results.textOf(r).contains("Timeout after 300 ms waiting for window 'Never'"), Results.textOf(r));
    }

    @Test
    void endpointErrorsKeepTheirCode() throws Exception {
        Map<String, Object> r = ToolCatalog.invoke("swing_health", Map.of(), "http://127.0.0.1:" + port + "/nope");
        assertEquals(true, r.get("isError"));
        assertTrue(Results.textOf(r).startsWith("UNKNOWN_ENDPOINT: "), Results.textOf(r));
        HttpFailure plain = EndpointClient.failure(502, "<html>bad gateway</html>");
        assertEquals("<html>bad gateway</html>", plain.getMessage());
    }

    @Test
    void assertAndWaitForReportTheMissingEndpoint() throws Exception {
        // headless test JVM: no window shows, so nothing matches
        Map<String, Object> asserted = NodeAssert.assertNode(Map.of("selector", "name=saveButton", "port", port));
        assertEquals(true, asserted.get("isError"));
        assertTrue(Results.textOf(asserted).contains("node does not exist"), Results.textOf(asserted));

        Map<String, Object> counted = NodeAssert.assertNode(Map.of("selector", "JButton", "count", 2, "port", port));
        assertEquals(true, counted.get("isError"));
        assertTrue(Results.textOf(counted).contains("count expected 2 but was 0"), Results.textOf(counted));

        Map<String, Object> none = NodeAssert.assertNode(Map.of("selector", "JButton", "count", 0, "port", port));
        assertFalse(Boolean.TRUE.equals(none.get("isError")), Results.textOf(none));
        Map<String, Object> absent = NodeAssert.assertNode(Map.of("selector", "JButton", "exists", false, "port", port));
        assertFalse(Boolean.TRUE.equals(absent.get("isError")), Results.textOf(absent));

        Map<String, Object> invalid = NodeAssert.assertNode(Map.of("selector", "#css", "text", "x", "port", port));
        assertEquals(true, invalid.get("isError"));
        assertTrue(Results.textOf(invalid).contains("INVALID_SELECTOR"), Results.textOf(invalid));

        Map<String, Object> waited = ToolHandlers.waitFor(Map.of("selector", "JButton", "timeoutMs", 0, "port", port),
                "http://127.0.0.1:" + port);
        assertEquals(true, waited.get("isError"));
    }

    @Test
    void screenshotReportsTheMissingEndpoint() throws Exception {
        String base = "http://127.0.0.1:" + port;
        try {
            ToolHandlers.screenshot(Map.of(), base);
            throw new AssertionError("expected an HttpFailure");
        } catch (HttpFailure e) {
            assertEquals(404, e.status);
            assertEquals("WINDOW_NOT_FOUND", e.code);
        }
        ToolCatalog.configure(ToolCatalog.Profile.ALL, true);
        try {
            ToolHandlers.screenshotDiff(Map.of("baseline", work.resolve("base.png").toString()), base);
            throw new AssertionError("expected an HttpFailure");
        } catch (HttpFailure e) {
            assertEquals("WINDOW_NOT_FOUND", e.code);
        }
        Map<String, Object> viaTool = call("swing_screenshot", Map.of());
        assertEquals(true, viaTool.get("isError"));
        assertTrue(Results.textOf(viaTool).startsWith("WINDOW_NOT_FOUND"), Results.textOf(viaTool));
    }

    @Test
    void actionToolsReachTheEndpointAndReportItsCodes() throws Exception {
        ToolCatalog.configure(ToolCatalog.Profile.ALL, true);
        Map<String, Object> click = call("swing_click", Map.of("selector", "saveButton"));
        assertTrue(Results.textOf(click).startsWith("NODE_NOT_FOUND"), Results.textOf(click));
        Map<String, Object> idle = call("swing_idle", Map.of());
        assertFalse(Boolean.TRUE.equals(idle.get("isError")), Results.textOf(idle));
        Map<String, Object> unknown = call("swing_exec", Map.of("op", "teleport"));
        assertTrue(Results.textOf(unknown).startsWith("INVALID_OPERATION"), Results.textOf(unknown));
        Map<String, Object> cell = call("swing_table", Map.of("selector", "orders", "action", "cell", "row", 0, "column", 0));
        assertTrue(Results.textOf(cell).startsWith("NODE_NOT_FOUND"), "a read goes through GET: " + Results.textOf(cell));
        Map<String, Object> menu = call("swing_click_menu", Map.of("path", "File > Save"));
        assertTrue(Results.textOf(menu).startsWith("WINDOW_NOT_FOUND"), Results.textOf(menu));
        Map<String, Object> context = call("swing_context_menu", Map.of("selector", "orders", "item", "Copy"));
        assertTrue(Results.textOf(context).startsWith("NODE_NOT_FOUND"), Results.textOf(context));
        for (String tool : new String[]{"swing_set_text", "swing_type"}) {
            Map<String, Object> r = call(tool, Map.of("selector", "nameField", "text", "x"));
            assertTrue(Results.textOf(r).startsWith("NODE_NOT_FOUND"), tool + ": " + Results.textOf(r));
        }
        Map<String, Map<String, Object>> more = Map.of(
                "swing_scroll", Map.of(), "swing_scroll_to", Map.of("index", 1), "swing_wheel", Map.of("amount", 1),
                "swing_drag", Map.of("dx", 5), "swing_popup", Map.of(), "swing_step", Map.of("amount", -1),
                "swing_text", Map.of("action", "clear"));
        for (Map.Entry<String, Map<String, Object>> e : more.entrySet()) {
            Map<String, Object> args = new LinkedHashMap<>(e.getValue());
            args.put("selector", "nameField");
            Map<String, Object> r = call(e.getKey(), args);
            assertTrue(Results.textOf(r).startsWith("NODE_NOT_FOUND"), e.getKey() + ": " + Results.textOf(r));
        }
        Map<String, Object> robot = call("swing_robot_click", Map.of("x", 1, "y", 1));
        assertEquals(true, robot.get("isError"));
    }

    @Test
    void retrySucceedsOnTheFirstAttempt() throws Exception {
        Map<String, Object> r = ToolHandlers.retryTool(Map.of("tool", "swing_health", "args", Map.of("port", port)));
        assertFalse(Boolean.TRUE.equals(r.get("isError")), Results.textOf(r));
    }

    @Test
    void batchRunsEveryCallAgainstThePortOfTheBatch() throws Exception {
        Map<String, Object> r = call("swing_batch", Map.of("calls", List.of(
                Map.of("tool", "swing_health"), Map.of("tool", "swing_list_windows", "args", Map.of()))));
        assertFalse(Boolean.TRUE.equals(r.get("isError")), Results.textOf(r));
        assertTrue(Results.textOf(r).contains("2 call(s), failed=0"), Results.textOf(r));
    }

    @Test
    void recordingKeepsNoReadOnlyStepsAndWritesThePlan() throws Exception {
        ToolCatalog.configure(ToolCatalog.Profile.ALL, true);
        assertFalse(Boolean.TRUE.equals(call("swing_record_start", Map.of("name", "smoke")).get("isError")));
        assertEquals(true, call("swing_record_start", Map.of()).get("isError"), "already recording");
        call("swing_health", Map.of());
        call("swing_list_windows", Map.of());
        Path plan = work.resolve("plans/smoke.json");
        Map<String, Object> stopped = call("swing_record_stop", Map.of("file", plan.toString()));
        assertFalse(Boolean.TRUE.equals(stopped.get("isError")), Results.textOf(stopped));
        assertTrue(Results.textOf(stopped).contains("0 step(s) written"), Results.textOf(stopped));
        Map<?, ?> written = (Map<?, ?>) Json.parse(Files.readString(plan, StandardCharsets.UTF_8));
        assertEquals("smoke", written.get("name"));
        assertEquals(SwingPilotMcpServer.VERSION, written.get("swingpilot"));
        assertEquals(List.of(), written.get("steps"));
        assertEquals(true, call("swing_record_stop", Map.of()).get("isError"), "not recording any more");

        Map<String, Object> replayed = call("swing_replay", Map.of("file", plan.toString(), "delayMs", 0));
        assertFalse(Boolean.TRUE.equals(replayed.get("isError")), Results.textOf(replayed));
    }

    @Test
    void recordStopWithoutFileReturnsThePlan() throws Exception {
        call("swing_record_start", Map.of());
        Map<String, Object> stopped = call("swing_record_stop", Map.of("name", "renamed"));
        Map<?, ?> plan = (Map<?, ?>) Json.parse(Results.textOf(stopped));
        assertEquals("renamed", plan.get("name"));
    }

    @Test
    void replayOfAFailingStepSavesNoScreenshotWithoutTheEndpoint() throws Exception {
        ToolCatalog.configure(ToolCatalog.Profile.ALL, true);
        Path plan = work.resolve("assert.json");
        Files.writeString(plan, "{\"steps\":[{\"tool\":\"swing_assert\",\"args\":{\"selector\":\"x\"}}]}",
                StandardCharsets.UTF_8);
        Map<String, Object> r = call("swing_replay", Map.of("file", plan.toString(), "delayMs", 0,
                "screenshotOnFailure", true));
        assertEquals(true, r.get("isError"));
        assertTrue(Results.textOf(r).contains("step 1 swing_assert"), Results.textOf(r));
    }

    @Test
    void aUidThatIsNoLongerShownCountsAsZero() throws Exception {
        Map<String, Object> none = NodeAssert.assertNode(Map.of("selector", "uid=c999999", "count", 0, "port", port));
        assertFalse(Boolean.TRUE.equals(none.get("isError")), Results.textOf(none));
        Map<String, Object> one = NodeAssert.assertNode(Map.of("selector", "uid=c999999", "count", 1, "port", port));
        assertTrue(Results.textOf(one).contains("count expected 1 but was 0"), Results.textOf(one));
    }
}
