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

import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Requests to the endpoint: tokens, timeouts, error details, waiting for a starting application and retries. */
class EndpointRequestTest {

    private static final String WINDOWS = "[{\"index\":0,\"type\":\"JFrame\",\"title\":\"Main window\"}]";

    @TempDir
    Path tokenDir;
    private String previousTokenDir;

    @BeforeEach
    void useOwnTokenDirectory() {
        previousTokenDir = System.getProperty("swingpilot.tokenDir");
        System.setProperty("swingpilot.tokenDir", tokenDir.toString());
        ToolCatalog.configure(ToolCatalog.Profile.STANDARD, true);
    }

    @AfterEach
    void restore() {
        if (previousTokenDir == null) {
            System.clearProperty("swingpilot.tokenDir");
        } else {
            System.setProperty("swingpilot.tokenDir", previousTokenDir);
        }
        ToolCatalog.configure(ToolCatalog.Profile.STANDARD, true);
    }

    private void token(int port, String token) {
        try {
            Files.writeString(tokenDir.resolve(port + ".token"), token, StandardCharsets.UTF_8);
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    // ---- error details

    @Test
    void endpointErrorDetailsReachTheAgent() {
        HttpFailure f = EndpointClient.failure(409, "{\"error\":\"2 components match\",\"code\":\"NODE_AMBIGUOUS\","
                + "\"details\":{\"candidates\":[{\"uid\":\"c1\"}]}}");
        assertEquals("NODE_AMBIGUOUS", f.code);
        assertTrue(f.getMessage().startsWith("NODE_AMBIGUOUS: 2 components match\ndetails: "), f.getMessage());
        assertTrue(f.getMessage().contains("\"uid\":\"c1\""), f.getMessage());
        assertEquals("NODE_NOT_FOUND: x", EndpointClient.failure(404,
                "{\"error\":\"x\",\"code\":\"NODE_NOT_FOUND\",\"details\":{}}").getMessage());
        assertEquals("NODE_NOT_FOUND: x", EndpointClient.failure(404,
                "{\"error\":\"x\",\"code\":\"NODE_NOT_FOUND\"}").getMessage());
        assertEquals("no json", EndpointClient.failure(502, "no json").getMessage());
    }

    // ---- token

    @Test
    void tokenFilesAreReadOnlyForLoopbackEndpoints() {
        token(18766, "generated-token");
        assertEquals("generated-token", EndpointClient.token("http://127.0.0.1:18766"));
        assertEquals("generated-token", EndpointClient.token("http://localhost:18766"));
        assertEquals("generated-token", EndpointClient.token("http://[::1]:18766"));
        assertEquals("", EndpointClient.token("http://example.com:18766"));
        assertEquals("", EndpointClient.token("https://192.168.1.5:18766"));
        assertEquals("", EndpointClient.token("http://127.0.0.1"));
        assertEquals("", EndpointClient.token("not a url"));
    }

    /** Rejects the first request and writes the new token while it is in flight, like a starting application. */
    private HttpStub startingApp(String answer) throws Exception {
        AtomicReference<HttpStub> self = new AtomicReference<>();
        HttpStub app = new HttpStub(r -> {
            token(self.get().port, "fresh-token");
            return "fresh-token".equals(r.token) ? HttpStub.ok(answer) : HttpStub.error(401, "UNAUTHORIZED");
        });
        self.set(app);
        return app;
    }

    @Test
    void anActionRejectedWithAStaleTokenIsRepeatedOnceWithTheNewOne() throws Exception {
        try (HttpStub app = startingApp("{\"status\":\"done\"}")) {
            token(app.port, "stale-token");
            Map<String, Object> r = ToolCatalog.invoke("swing_click", Map.of("selector", "save"), app.base);
            assertFalse(Boolean.TRUE.equals(r.get("isError")), Results.textOf(r));
            assertEquals(2, app.requests.size(), app.requests.toString());
            assertEquals("stale-token", app.requests.get(0).token);
            assertEquals("fresh-token", app.requests.get(1).token);
            assertEquals(app.requests.get(0).toString(), app.requests.get(1).toString());
        }
    }

    @Test
    void assertsAndScreenshotsAreRepeatedWithTheNewTokenToo() throws Exception {
        try (HttpStub app = startingApp("{\"type\":\"JButton\"}")) {
            Map<String, Object> r = NodeAssert.assertNode(Map.of("selector", "save", "port", app.port));
            assertFalse(Boolean.TRUE.equals(r.get("isError")), Results.textOf(r));
            assertNull(app.requests.get(0).token, "there was no token file yet");
            assertEquals(2, app.requests.size());
        }
        try (HttpStub app = startingApp("png-bytes")) {
            assertEquals("png-bytes", new String(ImageTools.capture(Map.of(), app.base), StandardCharsets.UTF_8));
            assertEquals(2, app.requests.size());
        }
    }

    @Test
    void aRequestRejectedWithTheCurrentTokenIsNotRepeated() throws Exception {
        try (HttpStub app = new HttpStub(r -> HttpStub.error(401, "UNAUTHORIZED"))) {
            token(app.port, "current-token");
            Map<String, Object> r = ToolCatalog.invoke("swing_click", Map.of("selector", "save"), app.base);
            assertTrue(Results.textOf(r).startsWith("UNAUTHORIZED"), Results.textOf(r));
            assertEquals(1, app.requests.size(), app.requests.toString());
        }
    }

    // ---- timeouts

    @Test
    void theRequestTimeoutCoversTheSearchForARow() {
        assertEquals(95, EndpointClient.requestTimeout("/exec", Map.of("op", "tableEdit", "row", "Code=A")).toSeconds());
        assertEquals(95, EndpointClient.requestTimeout("/exec", Map.of("op", "scrollTo", "index", "Code=A")).toSeconds());
        assertEquals(95, EndpointClient.requestTimeout("/exec", Map.of("op", "select", "value", "A | B")).toSeconds());
        assertEquals(75, EndpointClient.requestTimeout("/exec", Map.of("op", "tableEdit", "row", 3, "value", "a=b")).toSeconds());
    }

    @Test
    void theRequestTimeoutCoversWhatTheEndpointMayTake() {
        assertEquals(30, seconds("/health", Map.of()));
        assertEquals(75, seconds("/exec", Map.of("op", "click")), "60 s action wait and the dialog query");
        assertEquals(115, seconds("/exec", Map.of("op", "click", "settleMs", 10_000)));
        assertEquals(115, seconds("/exec", Map.of("op", "click", "settleMs", "999999")), "bounded");
        assertEquals(75, seconds("/exec", Map.of("op", "click", "settleMs", "soon")), "the endpoint reports it");
        assertEquals(425, seconds("/exec", Map.of("op", "tableRows")), "1000 rows, 300 ms each at worst");
        assertEquals(78, seconds("/exec", Map.of("op", "tableRows", "from", 10, "to", 19)));
        assertEquals(600, seconds("/exec", Map.of("op", "tableRows", "limit", 5000, "settleMs", 5000)), "bounded");
        assertEquals(600, seconds("/exec", Map.of("op", "tableRows", "limit", Long.MAX_VALUE)));
    }

    private static long seconds(String path, Map<String, Object> args) {
        return EndpointClient.request(path, args, true, "http://127.0.0.1:1").timeout().orElseThrow().getSeconds();
    }

    // ---- swing_wait_for_window

    @Test
    void waitForWindowKeepsWaitingWhileTheEventThreadIsBusy() throws Exception {
        try (HttpStub app = new HttpStub(HttpStub.inOrder(HttpStub.error(504, "EDT_TIMEOUT"),
                HttpStub.error(504, "EDT_TIMEOUT"), HttpStub.ok("[]"), HttpStub.ok(WINDOWS)))) {
            Map<String, Object> r = ToolHandlers.waitForWindow(Map.of("title", "main", "timeoutMs", 10_000), app.base);
            assertFalse(Boolean.TRUE.equals(r.get("isError")), Results.textOf(r));
            assertTrue(Results.textOf(r).contains("Main window"), Results.textOf(r));
            assertEquals(4, app.requests.size());
        }
    }

    @Test
    void waitForWindowReportsTheReasonAfterItsTimeout() throws Exception {
        try (HttpStub app = new HttpStub(r -> HttpStub.error(504, "EDT_TIMEOUT"))) {
            Map<String, Object> r = ToolHandlers.waitForWindow(Map.of("title", "main", "timeoutMs", 0), app.base);
            assertEquals(true, r.get("isError"));
            assertTrue(Results.textOf(r).contains("Timeout after 0 ms"), Results.textOf(r));
            assertTrue(Results.textOf(r).contains("EDT_TIMEOUT"), Results.textOf(r));
        }
        Map<String, Object> r = ToolHandlers.waitForWindow(Map.of("title", "main", "timeoutMs", 0), "http://127.0.0.1:1");
        assertTrue(Results.textOf(r).contains("not reachable at http://127.0.0.1:1"), Results.textOf(r));
    }

    @Test
    void waitForWindowWaitsUntilTheEndpointIsThere() throws Exception {
        int port;
        try (ServerSocket s = new ServerSocket(0)) {
            port = s.getLocalPort();
        }
        AtomicReference<HttpStub> app = new AtomicReference<>();
        Thread starting = new Thread(() -> {
            try {
                Thread.sleep(500);
                app.set(new HttpStub(port, r -> HttpStub.ok(WINDOWS)));
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
        starting.start();
        try {
            Map<String, Object> r = ToolHandlers.waitForWindow(Map.of("title", "main", "timeoutMs", 20_000),
                    "http://127.0.0.1:" + port);
            assertFalse(Boolean.TRUE.equals(r.get("isError")), Results.textOf(r));
        } finally {
            starting.join();
            app.get().close();
        }
    }

    @Test
    void waitForWindowFailsAtOnceOnOtherErrors() throws Exception {
        try (HttpStub app = new HttpStub(r -> HttpStub.error(401, "UNAUTHORIZED"))) {
            assertThrows(HttpFailure.class, () -> ToolHandlers.waitForWindow(
                    Map.of("title", "main", "timeoutMs", 10_000), app.base));
            assertEquals(1, app.requests.size());
        }
    }

    // ---- swing_retry

    private static Map<String, Object> retry(HttpStub app, String tool, Map<String, Object> args, boolean force)
            throws Exception {
        return ToolHandlers.retryTool(Map.of("tool", tool, "args", args, "port", app.port, "attempts", 3,
                "delayMs", 0, "force", force));
    }

    @Test
    void retryRepeatsAnActionThatDidNotStartOnThePortOfTheRetry() throws Exception {
        try (HttpStub app = new HttpStub(HttpStub.inOrder(HttpStub.error(404, "NODE_NOT_FOUND"),
                HttpStub.error(409, "NODE_DISABLED"), HttpStub.ok("{\"status\":\"done\"}")))) {
            Map<String, Object> r = retry(app, "swing_click", Map.of("selector", "save"), false);
            assertFalse(Boolean.TRUE.equals(r.get("isError")), Results.textOf(r));
            assertEquals(3, app.requests.size());
        }
    }

    @Test
    void retryStopsAnActionThatMayHaveRun() throws Exception {
        try (HttpStub app = new HttpStub(r -> HttpStub.error(500, "ACTION_FAILED"))) {
            Map<String, Object> r = retry(app, "swing_click", Map.of("selector", "save"), false);
            assertTrue(Results.textOf(r).startsWith("ACTION_FAILED"), Results.textOf(r));
            assertTrue(Results.textOf(r).contains("stopped after attempt 1"), Results.textOf(r));
            assertEquals(1, app.requests.size());
            retry(app, "swing_click", Map.of("selector", "save"), true);
            assertEquals(4, app.requests.size(), "force=true retries after every error");
            retry(app, "swing_get_node", Map.of("selector", "save"), false);
            assertEquals(7, app.requests.size(), "reading tools are always retried");
        }
    }

    @Test
    void retryKnowsWhichErrorsProveThatNothingHappened() {
        Map<String, Object> none = Map.of();
        assertTrue(BatchTools.notStarted("swing_click", none, "NODE_NOT_FOUND: no component"));
        assertTrue(BatchTools.notStarted("swing_click", none, "Cannot reach the app at http://127.0.0.1:1"));
        assertTrue(BatchTools.notStarted("swing_select", none, "ITEM_NOT_FOUND: no item"));
        assertTrue(BatchTools.notStarted("swing_table", Map.of("row", "Code=1"), "ROW_NOT_FOUND: no row"));
        assertFalse(BatchTools.notStarted("swing_click", none, "EDT_TIMEOUT: no answer"));
        assertFalse(BatchTools.notStarted("swing_click", none, "I/O error talking to x: timeout"));
        assertFalse(BatchTools.notStarted("swing_click", none, "no code at all"));
        // these report the error after they have already changed something
        assertFalse(BatchTools.notStarted("swing_table", none, "ITEM_NOT_FOUND: no item in the cell editor"));
        assertFalse(BatchTools.notStarted("swing_exec", Map.of("op", "tableLookup"), "NODE_DISABLED: lookup button"));
        assertFalse(BatchTools.notStarted("swing_exec", Map.of("op", "tableSelect", "args", Map.of("rows", "1,99")),
                "ROW_NOT_FOUND: index 99"));
        assertFalse(BatchTools.notStarted("swing_selection", none, "ROW_NOT_FOUND: index 99"));
        assertFalse(BatchTools.notStarted("swing_context_menu", Map.of("item", "Copy"), "MENU_NOT_FOUND: no item"));
        assertTrue(BatchTools.notStarted("swing_context_menu", Map.of("item", "Copy"), "NODE_NOT_FOUND: no component"));
    }

    // ---- swing_assert

    @Test
    void assertsRejectLooseTypesAndMissingProgress() throws Exception {
        try (HttpStub app = new HttpStub(r -> HttpStub.ok("{\"type\":\"JLabel\",\"visible\":true,\"rowCount\":2}"))) {
            Map<String, Object> progress = check(app, "progress", 0.5);
            assertEquals(true, progress.get("isError"), "a component without progress must not pass");
            assertTrue(Results.textOf(progress).contains("progress expected 0.5"), Results.textOf(progress));
            assertFalse(Boolean.TRUE.equals(check(app, "rowCount", "2").get("isError")));
            for (Map.Entry<String, Object> bad : Map.<String, Object>of("progress", "NaN", "rowCount", "many",
                    "selectedIndex", "x", "count", "x", "visible", "yes", "exists", "no").entrySet()) {
                RpcError e = assertThrows(RpcError.class, () -> check(app, bad.getKey(), bad.getValue()), bad.getKey());
                assertEquals(-32602, e.code);
                assertTrue(e.getMessage().startsWith(bad.getKey()), e.getMessage());
            }
        }
    }

    private static Map<String, Object> check(HttpStub app, String name, Object value) throws Exception {
        return NodeAssert.assertNode(Map.of("selector", "x", "port", app.port, name, value));
    }

    @Test
    void toolsRejectOtherTextsForBooleans() throws Exception {
        try (HttpStub app = new HttpStub(r -> HttpStub.ok("{\"status\":\"done\"}"))) {
            for (Map.Entry<String, Map<String, Object>> bad : Map.<String, Map<String, Object>>of(
                    "swing_set_text", Map.of("selector", "pin", "text", "secret", "sensitive", "yes"),
                    "swing_replay", Map.of("file", "plan.json", "dryRun", "1"),
                    "swing_assert", Map.of("selector", "x", "exists", "")).entrySet()) {
                Map<String, Object> r = ToolCatalog.invoke(bad.getKey(), bad.getValue(), app.base);
                assertEquals(true, r.get("isError"));
                assertTrue(Results.textOf(r).startsWith("INVALID_VALUE: "), Results.textOf(r));
            }
            assertEquals(List.of(), app.requests);
            for (Object commit : new Object[]{true, "enter"}) {
                Map<String, Object> r = ToolCatalog.invoke("swing_set_text",
                        Map.of("selector", "pin", "text", "1", "commit", commit), app.base);
                assertFalse(Boolean.TRUE.equals(r.get("isError")), Results.textOf(r));
            }
        }
    }
}
