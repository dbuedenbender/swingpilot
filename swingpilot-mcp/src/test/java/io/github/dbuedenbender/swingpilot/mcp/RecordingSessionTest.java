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

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.github.dbuedenbender.swingpilot.internal.Json;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The swing_record_* tools against a stub that speaks the /record wire format with the shared fixtures. */
class RecordingSessionTest {

    private static final String ID = "3f9c0a5be1d24c77";

    @TempDir
    Path work;

    private Stub stub;

    @BeforeEach
    void start() throws Exception {
        ToolCatalog.configure(ToolCatalog.Profile.ALL, true);
        RecordingSession.reset();
        stub = new Stub();
    }

    @AfterEach
    void stop() {
        stub.close();
        RecordingSession.reset();
        ToolCatalog.configure(ToolCatalog.Profile.STANDARD, true);
    }

    private Map<String, Object> call(String tool, Map<String, Object> args) throws Exception {
        Map<String, Object> a = new LinkedHashMap<>(args);
        a.putIfAbsent("port", stub.port());
        return ToolCatalog.callTool(tool, a);
    }

    private String ok(String tool, Map<String, Object> args) throws Exception {
        Map<String, Object> r = call(tool, args);
        assertFalse(Boolean.TRUE.equals(r.get("isError")), Results.textOf(r));
        return Results.textOf(r);
    }

    private String fails(String tool, Map<String, Object> args) throws Exception {
        Map<String, Object> r = call(tool, args);
        assertEquals(true, r.get("isError"), Results.textOf(r));
        return Results.textOf(r);
    }

    private static Map<String, Object> user() {
        return Map.of("source", "user", "name", "checkout");
    }

    // ---- user recording

    @Test
    void stopWritesTheRecordedStepsAsAPlanAndAcknowledges() throws Exception {
        String started = ok("swing_record_start", user());
        assertTrue(started.contains("Tell that person"), started);
        Path file = work.resolve("plans/checkout.json");
        // later calls find the app without the port argument
        Map<String, Object> stopped = ToolCatalog.callTool("swing_record_stop", Map.of("file", file.toString()));
        String text = Results.textOf(stopped);
        assertFalse(Boolean.TRUE.equals(stopped.get("isError")), text);
        assertTrue(text.contains("27 step(s) written to " + file.toAbsolutePath()), text);
        assertTrue(text.contains("${password} ${pin}"), text);
        assertTrue(text.contains("2 not recorded: click deleteButton: NODE_DENIED"), text);
        assertTrue(text.contains("2 warning(s): click chartPanel"), text);
        assertTrue(text.contains("personal data"), text);

        Map<String, Object> plan = Results.asMap(Json.parse(Plan.read(file)));
        Map<String, Object> result = Results.asMap(Json.parse(fixture("record-result.json")));
        assertEquals(SwingPilotMcpServer.VERSION, plan.get("swingpilot"));
        assertEquals(1L, plan.get("planVersion"));
        assertEquals("checkout", plan.get("name"));
        assertEquals("2026-12-26T09:30:00.000Z", plan.get("createdAt"));
        assertEquals("user", plan.get("source"));
        for (String key : new String[] {"secrets", "skipped", "warnings", "steps"}) {
            assertEquals(result.get(key), plan.get(key), key);
        }
        assertNull(plan.get("droppedSteps"));
        assertEquals("idle", stub.state);
        assertEquals(List.of("POST /record/start name=checkout", "POST /record/stop recordingId=" + ID,
                "POST /record/discard recordingId=" + ID), stub.requests);
        assertTrue(fails("swing_record_stop", Map.of()).startsWith("Not recording."));
    }

    @Test
    void recordedPlanReplaysEveryStepWithItsVariables() throws Exception {
        ok("swing_record_start", user());
        Path file = work.resolve("replay.json");
        ok("swing_record_stop", Map.of("file", file.toString()));

        Map<String, Object> replay = new LinkedHashMap<>(Map.of("file", file.toString(), "delayMs", 0));
        assertTrue(fails("swing_replay", replay).contains("needs the password variable(s) password, pin"));
        replay.put("variables", Map.of("password", "pa ss", "pin", "4711"));
        replay.put("dryRun", true);
        ok("swing_replay", replay);
        replay.remove("dryRun");
        stub.requests.clear();
        String text = ok("swing_replay", replay);
        assertTrue(text.contains("27/27 step(s), passed=27, failed=0"), text);
        String sent = String.join("\n", stub.requests);
        assertTrue(sent.contains("text=pa ss"), sent);
        assertTrue(sent.contains("value=4711"), sent);
        assertFalse(sent.contains("${"), sent);
        assertTrue(sent.contains("item=More > Detail&op=contextMenuItem"), sent);
    }

    @Test
    void stopWithoutFileReturnsPlainJsonAndTheHints() throws Exception {
        ok("swing_record_start", user());
        stub.result = resultWith("droppedSteps", 12L);
        Map<String, Object> stopped = call("swing_record_stop", Map.of("name", "renamed"));
        Map<?, ?> plan = (Map<?, ?>) Json.parse(Results.textOf(stopped));
        assertEquals("renamed", plan.get("name"));
        assertEquals(12L, plan.get("droppedSteps"));
        String hints = String.valueOf(((List<?>) stopped.get("content")).get(1));
        assertTrue(hints.contains("incomplete: 12 step(s)"), hints);
    }

    @Test
    void aForbiddenOrBadPathKeepsThePlan() throws Exception {
        ok("swing_record_start", user());
        ToolCatalog.configure(ToolCatalog.Profile.ALL, false);
        String forbidden = fails("swing_record_stop", Map.of("file", work.resolve("x.json").toString()));
        assertTrue(forbidden.contains("is not allowed") && forbidden.contains("recording is kept"), forbidden);
        ToolCatalog.configure(ToolCatalog.Profile.ALL, true);
        assertTrue(fails("swing_record_stop", Map.of("file", work.toString())).contains("recording is kept"));
        assertTrue(fails("swing_record_stop", Map.of("file", "a\u0000b")).contains("recording is kept"));
        assertTrue(fails("swing_record_pause", Map.of()).contains("already stopped"));
        assertTrue(fails("swing_record_start", Map.of()).contains("Already recording 'checkout'"));
        assertEquals("stopped", stub.state, "not acknowledged before the plan is written");

        Path file = work.resolve("ok.json");
        assertTrue(ok("swing_record_stop", Map.of("file", file.toString())).contains("27 step(s)"));
        assertTrue(Files.exists(file));
        assertEquals(1, stub.count("POST /record/stop"), "the fetched plan is reused");
    }

    @Test
    void aFailedStopCanBeRepeated() throws Exception {
        ok("swing_record_start", user());
        for (String failure : new String[] {"drop", "cut", "504"}) {
            stub.failStop = failure;
            String text = fails("swing_record_stop", Map.of());
            assertTrue(text.contains("recording is kept"), failure + ": " + text);
        }
        stub.failStop = null;
        Map<?, ?> plan = (Map<?, ?>) Json.parse(ok("swing_record_stop", Map.of()));
        assertEquals(27, ((List<?>) plan.get("steps")).size());
    }

    @Test
    void anUnreachableAppKeepsTheRecordingUntilItIsDiscarded() throws Exception {
        ok("swing_record_start", user());
        int port = stub.port();
        stub.close();
        assertTrue(fails("swing_record_stop", Map.of("port", port)).contains("recording is kept"));
        assertTrue(fails("swing_record_pause", Map.of("port", port)).contains("stays active"));
        assertTrue(ok("swing_record_discard", Map.of("port", port)).contains("cannot be reached"));
        String gone = fails("swing_record_stop", Map.of("port", port));
        assertTrue(gone.startsWith("Not recording.") && gone.contains("ConnectException"), gone);
    }

    @Test
    void aRestartedAppEndsTheRecordingWithAClearError() throws Exception {
        ok("swing_record_start", user());
        stub.state = "idle";
        String text = fails("swing_record_stop", Map.of());
        assertTrue(text.contains("no longer has the recording 'checkout'"), text);
        ok("swing_record_start", user());
    }

    @Test
    void aFailedAcknowledgementDoesNotBlockTheNextRecording() throws Exception {
        ok("swing_record_start", user());
        stub.failDiscard = true;
        ok("swing_record_stop", Map.of());
        assertEquals("stopped", stub.state);
        stub.failDiscard = false;
        ok("swing_record_start", user());
        assertEquals("recording", stub.state);
    }

    @Test
    void pauseResumeAndDiscardReachTheApp() throws Exception {
        ok("swing_record_start", user());
        ok("swing_record_pause", Map.of());
        assertEquals("paused", stub.state);
        assertTrue(fails("swing_record_pause", Map.of()).startsWith("CONFLICT"));
        ok("swing_record_resume", Map.of());
        assertEquals("recording", stub.state);
        assertTrue(ok("swing_record_discard", Map.of()).contains("4 captured step(s) dropped"));
        assertEquals("idle", stub.state);
        assertTrue(fails("swing_record_discard", Map.of()).startsWith("Not recording."));
    }

    @Test
    void aFetchedPlanCanBeDiscarded() throws Exception {
        ok("swing_record_start", user());
        fails("swing_record_stop", Map.of("file", work.toString()));
        assertTrue(ok("swing_record_discard", Map.of()).contains("27 captured step(s) dropped"));
        assertEquals("idle", stub.state);
    }

    @Test
    void aRestartedMcpServerTakesTheRecordingOver() throws Exception {
        ok("swing_record_start", user());
        RecordingSession.reset();
        assertTrue(fails("swing_record_start", user()).contains("swing_record_stop fetches it"));
        assertTrue(ok("swing_record_pause", Map.of()).startsWith("Took over the recording 'checkout'"));
        Path file = work.resolve("adopted.json");
        assertTrue(ok("swing_record_stop", Map.of("file", file.toString())).contains("27 step(s)"));
        assertTrue(Files.exists(file));
    }

    @Test
    void refusalsOfTheAppAreExplained() throws Exception {
        stub.refuseStart = new String[] {"403", "READ_ONLY", "Endpoint is read-only (swingpilot.readonly=true)"};
        String text = fails("swing_record_start", user());
        assertTrue(text.startsWith("READ_ONLY") && text.contains("while the endpoint is read-only"), text);
        stub.refuseStart = new String[] {"403", "FORBIDDEN", "disabled"};
        assertTrue(fails("swing_record_start", user()).contains("swingpilot.recorder=false"));
        stub.refuseStart = new String[] {"504", "EDT_TIMEOUT", "blocked"};
        assertTrue(fails("swing_record_start", user()).contains("takes it over"));
        stub.refuseStart = null;
        ok("swing_record_start", user());
    }

    @Test
    void anOldAgentIsNamedAsTheCause() throws Exception {
        stub.old = true;
        assertTrue(fails("swing_record_start", user()).contains("too old for source=user"));
        String text = fails("swing_record_stop", Map.of());
        assertTrue(text.startsWith("Not recording.") && text.contains("UNKNOWN_ENDPOINT"), text);
    }

    @Test
    void anotherPortDoesNotTouchTheActiveRecording() throws Exception {
        ok("swing_record_start", user());
        String text = fails("swing_record_discard", Map.of("port", 1));
        assertTrue(text.contains("not at http://127.0.0.1:1"), text);
        ok("swing_record_stop", Map.of());
    }

    @Test
    void unusableStepsAreSkippedAndWarningsKeepPointingAtTheirStep() throws Exception {
        ok("swing_record_start", user());
        stub.result = "{\"status\":\"stopped\",\"recordingId\":\"" + ID + "\",\"steps\":["
                + "{\"tool\":\"swing_future\",\"args\":{}},"
                + "{\"tool\":\"swing_click\"},"
                + "{\"tool\":\"swing_set_text\",\"args\":{\"selector\":\"pw\",\"text\":\"hunter2\",\"sensitive\":true}},"
                + "{\"tool\":\"swing_click\",\"args\":{\"selector\":\"ok\"}}],"
                + "\"warnings\":[{\"action\":\"click\",\"reason\":\"a\",\"step\":1},{\"action\":\"click\",\"reason\":\"b\",\"step\":4}]}";
        String json = ok("swing_record_stop", Map.of());
        Map<?, ?> plan = (Map<?, ?>) Json.parse(json);
        assertEquals(1, ((List<?>) plan.get("steps")).size());
        assertEquals(3, ((List<?>) plan.get("skipped")).size());
        assertFalse(json.contains("hunter2"), json);
        List<?> warnings = (List<?>) plan.get("warnings");
        assertNull(((Map<?, ?>) warnings.get(0)).get("step"));
        assertEquals(1L, ((Map<?, ?>) warnings.get(1)).get("step"));
    }

    @Test
    void ownToolCallsAreNotPartOfAUserRecording() throws Exception {
        ok("swing_record_start", user());
        ok("swing_click", Map.of("selector", "agentButton"));
        assertFalse(ok("swing_record_stop", Map.of()).contains("agentButton"));
    }

    @Test
    void sourceIsChecked() {
        assertThrows(RpcError.class, () -> call("swing_record_start", Map.of("source", "robot")));
    }

    // ---- agent recording

    @Test
    void pausedToolCallsAndAssertsAreNotCaptured() throws Exception {
        ok("swing_record_start", Map.of());
        assertTrue(fails("swing_record_resume", Map.of()).contains("not paused"));
        ok("swing_click", Map.of("selector", "first"));
        ok("swing_record_pause", Map.of());
        assertTrue(fails("swing_record_pause", Map.of()).contains("already paused"));
        ok("swing_click", Map.of("selector", "hidden"));
        ok("swing_assert", Map.of("selector", "hidden"));
        ok("swing_record_resume", Map.of());
        ok("swing_assert", Map.of("selector", "last"));
        String plan = ok("swing_record_stop", Map.of());
        assertTrue(plan.contains("first") && plan.contains("last"), plan);
        assertFalse(plan.contains("hidden"), plan);
        assertEquals(0, stub.count("POST /record"), "an agent recording stays in this process");
    }

    @Test
    void discardDropsStepsPauseAndSecrets() throws Exception {
        ok("swing_record_start", Map.of());
        ok("swing_set_text", Map.of("selector", "pw", "text", "s3cret", "sensitive", true));
        ok("swing_record_pause", Map.of());
        assertTrue(ok("swing_record_discard", Map.of()).contains("1 captured step(s) dropped"));
        ok("swing_record_start", Map.of());
        ok("swing_click", Map.of("selector", "next"));
        String plan = ok("swing_record_stop", Map.of());
        assertTrue(plan.contains("next"), "the pause ended with the recording: " + plan);
        assertFalse(plan.contains("secrets"), plan);
    }

    // ---- swing_context_menu

    @Test
    void contextMenuItemWithoutSelectorUsesTheOpenPopup() throws Exception {
        ok("swing_context_menu", Map.of("item", "Copy"));
        assertEquals(1, stub.count("POST /exec"));
        assertTrue(stub.requests.contains("POST /exec item=Copy&op=contextMenuItem&port=" + stub.port()),
                stub.requests.toString());
        RpcError e = assertThrows(RpcError.class, () -> call("swing_context_menu", Map.of()));
        assertEquals(-32602, e.code);
        assertFalse(((Map<?, ?>) ToolCatalog.entry("swing_context_menu").definition.get("inputSchema"))
                .containsKey("required"));
    }

    private static String resultWith(String key, Object value) throws IOException {
        Map<String, Object> result = new LinkedHashMap<>(Results.asMap(Json.parse(fixture("record-result.json"))));
        result.put(key, value);
        return Json.write(result);
    }

    private static String fixture(String name) throws IOException {
        try (java.io.InputStream in = RecordingSessionTest.class.getResourceAsStream("/record/" + name)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    /** The /record state machine of the endpoint; /exec and /node always succeed. */
    private static final class Stub {
        final List<String> requests = Collections.synchronizedList(new ArrayList<>());
        private final HttpServer server;
        private final ExecutorService threads = Executors.newCachedThreadPool();
        volatile String state = "idle";
        volatile String result;
        /** drop: no answer, cut: half an answer, 504: EDT_TIMEOUT. The recording has stopped in the first two cases. */
        volatile String failStop;
        volatile boolean failDiscard;
        volatile boolean old;
        volatile String[] refuseStart;

        Stub() throws IOException {
            result = fixture("record-result.json");
            server = HttpServer.create(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0);
            server.setExecutor(threads);
            server.createContext("/", this::handle);
            server.start();
        }

        int port() {
            return server.getAddress().getPort();
        }

        void close() {
            server.stop(0);
            threads.shutdownNow();
        }

        long count(String prefix) {
            synchronized (requests) {
                return requests.stream().filter(r -> r.startsWith(prefix)).count();
            }
        }

        private void handle(HttpExchange ex) throws IOException {
            String path = ex.getRequestURI().getPath();
            String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            String[] pairs = URLDecoder.decode(body, StandardCharsets.UTF_8).split("&");
            java.util.Arrays.sort(pairs);
            String form = String.join("&", pairs);
            if ("POST".equals(ex.getRequestMethod())) {
                requests.add("POST " + path + " " + form);
            }
            if (path.startsWith("/record/") && !old) {
                record(ex, path.substring("/record/".length()), form);
            } else if ("/exec".equals(path)) {
                send(ex, 200, "{\"status\":\"done\"}");
            } else if ("/node".equals(path)) {
                send(ex, 200, "{\"type\":\"JButton\",\"visible\":true,\"showing\":true,\"enabled\":true}");
            } else {
                error(ex, 404, "UNKNOWN_ENDPOINT", "unknown endpoint " + path);
            }
        }

        private synchronized void record(HttpExchange ex, String action, String form) throws IOException {
            if ("status".equals(action)) {
                send(ex, 200, status());
                return;
            }
            if (!"POST".equals(ex.getRequestMethod())) {
                error(ex, 405, "METHOD_NOT_ALLOWED", "use POST");
                return;
            }
            boolean idle = "idle".equals(state);
            if ("start".equals(action)) {
                if (refuseStart != null) {
                    error(ex, Integer.parseInt(refuseStart[0]), refuseStart[1], refuseStart[2]);
                } else if (!idle) {
                    error(ex, 409, "CONFLICT", "a recording exists");
                } else {
                    state = "recording";
                    send(ex, 200, status());
                }
                return;
            }
            boolean allowed = !idle && ("pause".equals(action) ? "recording".equals(state)
                    : !"resume".equals(action) || "paused".equals(state));
            if (!form.contains("recordingId=")) {
                error(ex, 400, "BAD_REQUEST", "recordingId is required");
            } else if (!allowed || !form.contains(ID)) {
                error(ex, 409, "CONFLICT", "the recording is " + state);
            } else if ("pause".equals(action) || "resume".equals(action)) {
                state = "pause".equals(action) ? "paused" : "recording";
                send(ex, 200, status());
            } else if ("discard".equals(action)) {
                if (failDiscard) {
                    ex.close();
                    return;
                }
                state = "idle";
                send(ex, 200, "{\"status\":\"discarded\",\"recordingId\":\"" + ID + "\",\"discardedSteps\":4}");
            } else if ("504".equals(failStop)) {
                error(ex, 504, "EDT_TIMEOUT", "event dispatch thread blocked");
            } else {
                state = "stopped";
                if ("drop".equals(failStop)) {
                    ex.close();
                } else {
                    send(ex, 200, "cut".equals(failStop) ? result.substring(0, result.length() / 2) : result);
                }
            }
        }

        private String status() throws IOException {
            if ("idle".equals(state)) {
                return "{\"status\":\"idle\"}";
            }
            return fixture("record-status.json").replace("\"status\":\"recording\"", "\"status\":\"" + state + "\"");
        }

        private static void error(HttpExchange ex, int status, String code, String message) throws IOException {
            send(ex, status, "{\"error\":\"" + message + "\",\"code\":\"" + code + "\"}");
        }

        private static void send(HttpExchange ex, int status, String body) throws IOException {
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(status, bytes.length);
            ex.getResponseBody().write(bytes);
            ex.close();
        }
    }
}
