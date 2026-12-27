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
package io.github.dbuedenbender.swingpilot;

import io.github.dbuedenbender.swingpilot.internal.Json;
import io.github.dbuedenbender.swingpilot.internal.TokenFiles;
import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class SwingPilotServerTest {

    @Rule
    public TemporaryFolder temp = new TemporaryFolder();

    @After
    public void stopServer() {
        SwingPilotServer.stop();
        SwingPilotServer.setNotes(null);
    }

    @Test
    public void bindsToLoopbackOnTheGivenPort() {
        SwingPilotServer.start(0, "none");
        assertTrue(SwingPilotServer.isRunning());
        assertTrue(SwingPilotServer.port() > 0);
    }

    @Test
    public void startIsIdempotent() {
        SwingPilotServer.start(0, "none");
        int port = SwingPilotServer.port();
        SwingPilotServer.start(0, "none");
        assertEquals(port, SwingPilotServer.port());
    }

    @Test
    public void rejectsAnOutOfRangePortWithoutStarting() {
        SwingPilotServer.start(70000, "none");
        assertFalse(SwingPilotServer.isRunning());
        SwingPilotServer.start(-1, "none");
        assertFalse(SwingPilotServer.isRunning());
    }

    @Test
    public void startIfEnabledReadsThePortProperty() {
        SwingPilotServer.startIfEnabled();
        assertFalse("no port configured", SwingPilotServer.isRunning());
        System.setProperty("swingpilot.port", "not-a-number");
        System.setProperty("swingpilot.token", "none");
        try {
            SwingPilotServer.startIfEnabled();
            assertFalse(SwingPilotServer.isRunning());
            System.setProperty("swingpilot.port", "0");
            SwingPilotServer.startIfEnabled();
            assertTrue(SwingPilotServer.isRunning());
        } finally {
            System.clearProperty("swingpilot.port");
            System.clearProperty("swingpilot.token");
        }
    }

    @Test
    public void healthReportsStatusWindowsAndNotes() throws Exception {
        SwingPilotServer.start(0, "none");
        SwingPilotServer.setNotes("Do not click Print.");
        RawHttp r = RawHttp.get("/health");
        assertEquals(r.toString(), 200, r.status);
        Map<?, ?> health = (Map<?, ?>) Json.parse(r.body);
        assertEquals("ok", health.get("status"));
        assertEquals(System.getProperty("java.version"), health.get("java"));
        assertEquals(0L, health.get("windows"));
        assertEquals(Arrays.asList(), health.get("titles"));
        assertEquals("Do not click Print.", health.get("notes"));
        assertTrue(String.valueOf(health.get("version")).length() > 0);
        assertEquals("1", health.get("apiVersion"));
        assertTrue(((Number) health.get("uptimeMs")).longValue() >= 0);
        assertTrue(((Number) health.get("requests")).longValue() >= 1);
        assertEquals(false, health.get("readonly"));
        assertEquals(false, health.get("token"));
        assertEquals(false, health.get("audit"));
        assertEquals(Edt.ACTION_WAIT_MS, health.get("actionTimeoutMs"));
        assertFalse(health.containsKey("dialogs"));
        assertEquals(200, RawHttp.get("/").status);
    }

    @Test
    public void readEndpointsReportMissingWindowsAndComponents() throws Exception {
        // headless: no window is showing, so lookups fail with their codes (EndpointUiTest covers the success path)
        SwingPilotServer.start(0, "none");
        assertTrue(RawHttp.get("/node?selector=saveButton").hasCode("NODE_NOT_FOUND"));
        assertTrue(RawHttp.get("/node").hasCode("INVALID_SELECTOR"));
        assertTrue(RawHttp.get("/tree").hasCode("WINDOW_NOT_FOUND"));
        assertTrue(RawHttp.get("/tree?selector=saveButton").hasCode("NODE_NOT_FOUND"));
        assertTrue(RawHttp.get("/tree?maxDepth=deep").hasCode("INVALID_NUMBER"));
        assertTrue(RawHttp.get("/view").hasCode("WINDOW_NOT_FOUND"));
        assertTrue(RawHttp.get("/view?window=title:x").hasCode("WINDOW_NOT_FOUND"));
        assertTrue(RawHttp.get("/screenshot").hasCode("WINDOW_NOT_FOUND"));
        RawHttp matches = RawHttp.get("/matches?selector=JButton&limit=5");
        assertEquals(matches.toString(), 200, matches.status);
        assertTrue(matches.body, matches.body.startsWith("{\"count\":0,\"truncated\":false"));
        assertTrue(RawHttp.get("/matches?selector=" + "%23css").hasCode("INVALID_SELECTOR"));
        assertTrue(RawHttp.get("/node?selector=saveButton&within=form").hasCode("NODE_NOT_FOUND"));
    }

    @Test
    public void numericParametersAreClampedAndValidated() {
        Map<String, String> p = new HashMap<>();
        p.put("big", "999");
        p.put("small", "-5");
        p.put("blank", " ");
        p.put("nan", "NaN");
        p.put("inf", "Infinity");
        p.put("half", "0.5");
        assertEquals(200, Params.intParam(p, "big", 50, 1, 200));
        assertEquals(1, Params.intParam(p, "small", 50, 1, 200));
        assertEquals(50, Params.intParam(p, "blank", 50, 1, 200));
        assertEquals(50, Params.intParam(p, "missing", 50, 1, 200));
        assertEquals(0.5, Params.doubleParam(p, "half", 0), 1e-9);
        assertEquals(-1, Params.doubleParam(p, "missing", -1), 1e-9);
        for (String bad : new String[]{"nan", "inf"}) {
            try {
                Params.doubleParam(p, bad, 0);
                throw new AssertionError(bad);
            } catch (NumberFormatException expected) {
                // ok
            }
        }
    }

    @Test
    public void invalidNumbersNameTheParameter() throws Exception {
        SwingPilotServer.start(0, "none");
        for (String query : new String[]{"/tree?maxDepth=deep", "/matches?selector=JButton&limit=99999999999"}) {
            RawHttp r = RawHttp.get(query);
            assertEquals(400, r.status);
            assertTrue(r.hasCode("INVALID_NUMBER"));
            String name = query.contains("maxDepth") ? "maxDepth" : "limit";
            assertTrue(r.body, r.body.contains("'" + name + "' must be an integer"));
        }
        Map<String, String> p = new HashMap<>();
        for (String bad : new String[]{"wide", "NaN"}) {
            p.put("width", bad);
            try {
                Params.doubleParam(p, "width", 0);
                throw new AssertionError(bad);
            } catch (NumberFormatException e) {
                assertEquals("'width' must be a finite number, not '" + bad + "'", e.getMessage());
            }
        }
    }

    @Test
    public void auditLogRecordsRejectedRequests() throws Exception {
        Path file = temp.newFile("rejected.jsonl").toPath();
        System.setProperty("swingpilot.auditFile", file.toString());
        try {
            SwingPilotServer.start(0, "secret");
            String token = "X-SwingPilot-Token: secret";
            RawHttp.get("/health", "X-SwingPilot-Token: wrong-token");
            RawHttp.get("/health", token, "Host: evil.example");
            RawHttp.get("/health", token, "Origin: http://evil.example");
            RawHttp.send("PUT", "/health", null, token);
            RawHttp.get("/does-not-exist", token);
            assertTrue(RawHttp.get("/health", token).body.contains("\"lastError\":\"UNKNOWN_ENDPOINT\""));
            SwingPilotServer.stop();
            SwingPilotServer.start(0, "none");
            RawHttp.post("/click", "selector=x");
            assertTrue(RawHttp.get("/health").body.contains("\"lastError\":\"FORBIDDEN\""));
        } finally {
            System.clearProperty("swingpilot.auditFile");
        }
        List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        String[] codes = {"UNAUTHORIZED", "HOST_REJECTED", "ORIGIN_REJECTED", "METHOD_NOT_ALLOWED", "UNKNOWN_ENDPOINT",
                "FORBIDDEN"};
        assertEquals(lines.toString(), codes.length, lines.size());
        for (int i = 0; i < codes.length; i++) {
            assertTrue(lines.get(i), lines.get(i).contains("\"event\":\"error\""));
            assertTrue(lines.get(i), lines.get(i).contains("\"code\":\"" + codes[i] + "\""));
            assertFalse(lines.get(i), lines.get(i).contains("secret") || lines.get(i).contains("wrong-token"));
        }
    }

    @Test
    public void unauthenticatedRequestsCannotFloodTheAuditLog() throws Exception {
        Path file = temp.newFile("flood.jsonl").toPath();
        System.setProperty("swingpilot.auditFile", file.toString());
        long start = System.nanoTime();
        try {
            SwingPilotServer.start(0, "secret");
            for (int i = 0; i < 50; i++) {
                assertEquals(401, RawHttp.get("/health").status);
            }
        } finally {
            System.clearProperty("swingpilot.auditFile");
        }
        long seconds = (System.nanoTime() - start) / 1000000000L;
        int lines = Files.readAllLines(file, StandardCharsets.UTF_8).size();
        assertTrue(lines + " lines in " + seconds + " s", lines >= 1 && lines <= seconds + 2);
    }

    @Test
    public void booleanParametersAreStrict() {
        Map<String, String> p = new HashMap<>();
        p.put("yes", "true");
        p.put("no", " false ");
        p.put("typo", "yes");
        assertTrue(Params.bool(p, "yes", false));
        assertFalse(Params.bool(p, "no", true));
        assertTrue(Params.bool(p, "missing", true));
        for (String bad : new String[]{"typo", "1", "0"}) {
            p.put("value", bad);
            try {
                Params.bool(p, "value", false);
                throw new AssertionError("expected INVALID_VALUE for " + bad);
            } catch (SwingPilotException e) {
                assertEquals(400, e.status);
                assertEquals(Codes.INVALID_VALUE, e.code);
            }
        }
    }

    @Test
    public void operationsEndpointListsReadAndWriteKinds() throws Exception {
        SwingPilotServer.start(0, "none");
        RawHttp r = RawHttp.get("/operations");
        assertEquals(r.toString(), 200, r.status);
        Map<?, ?> body = (Map<?, ?>) Json.parse(r.body);
        assertEquals(new java.util.ArrayList<Object>(Operations.names(Operations.Kind.READ)), body.get("read"));
        assertEquals(new java.util.ArrayList<Object>(Operations.names(Operations.Kind.WRITE)), body.get("write"));
    }

    @Test
    public void auditLogRecordsRequestsAndErrorsWithoutTheBody() throws Exception {
        Path file = temp.newFile("audit.jsonl").toPath();
        System.setProperty("swingpilot.auditFile", file.toString());
        try {
            SwingPilotServer.start(0, "none");
            RawHttp.post("/click", "selector=missing&text=must-not-be-logged", "X-SwingPilot-Client: test");
        } finally {
            System.clearProperty("swingpilot.auditFile");
        }
        List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        assertEquals(2, lines.size());
        assertTrue(lines.get(0).contains("\"event\":\"request\""));
        assertTrue(lines.get(0).contains("\"path\":\"/click\""));
        assertTrue(lines.get(1).contains("\"event\":\"error\""));
        assertFalse(lines.get(1).contains("must-not-be-logged"));
    }

    @Test
    public void notesCanComeFromTheSystemProperty() throws Exception {
        System.setProperty("swingpilot.notes", "from property");
        try {
            SwingPilotServer.start(0, "none");
            assertTrue(RawHttp.get("/health").body.contains("\"notes\":\"from property\""));
        } finally {
            System.clearProperty("swingpilot.notes");
        }
    }

    @Test
    public void windowsIsAnEmptyListWithoutAUi() throws Exception {
        SwingPilotServer.start(0, "none");
        RawHttp r = RawHttp.get("/windows");
        assertEquals(r.toString(), 200, r.status);
        assertTrue(Json.parse(r.body) instanceof List);
    }

    @Test
    public void rejectsRequestsWithoutOrWithWrongToken() throws Exception {
        SwingPilotServer.start(0, "secret");
        RawHttp missing = RawHttp.get("/health");
        assertEquals(401, missing.status);
        assertTrue(missing.hasCode("UNAUTHORIZED"));
        RawHttp wrong = RawHttp.get("/health", "X-SwingPilot-Token: wrong");
        assertEquals(401, wrong.status);
        assertTrue(wrong.hasCode("UNAUTHORIZED"));
    }

    @Test
    public void acceptsRequestsWithCorrectToken() throws Exception {
        SwingPilotServer.start(0, "secret");
        assertEquals(404, RawHttp.get("/does-not-exist", "X-SwingPilot-Token: secret").status);
        assertEquals(200, RawHttp.get("/health", "X-SwingPilot-Token: secret").status);
    }

    @Test
    public void rejectsPostWithoutClientHeaderWhenNoTokenIsSet() throws Exception {
        SwingPilotServer.start(0, "none");
        RawHttp r = RawHttp.post("/health", "selector=okButton");
        assertEquals(403, r.status);
        assertTrue(r.hasCode("FORBIDDEN"));
        assertEquals(200, RawHttp.post("/health", "", "X-SwingPilot-Client: test").status);
    }

    @Test
    public void rejectsOversizedBody() throws Exception {
        SwingPilotServer.start(0, "none");
        StringBuilder big = new StringBuilder("text=");
        for (int i = 0; i < (1 << 20); i++) {
            big.append('x');
        }
        RawHttp r = RawHttp.post("/health", big.toString(), "X-SwingPilot-Client: test");
        assertEquals(413, r.status);
        assertTrue(r.hasCode("BODY_TOO_LARGE"));
    }

    @Test
    public void unknownEndpointReturns404() throws Exception {
        SwingPilotServer.start(0, "none");
        RawHttp r = RawHttp.get("/does-not-exist");
        assertEquals(404, r.status);
        assertTrue(r.hasCode("UNKNOWN_ENDPOINT"));
    }

    @Test
    public void malformedFormEncodingIsABadRequest() throws Exception {
        SwingPilotServer.start(0, "none");
        // in the body: HttpServer itself already rejects a malformed query string
        RawHttp r = RawHttp.post("/health", "x=%zz", "X-SwingPilot-Client: test");
        assertEquals(400, r.status);
        assertTrue(r.hasCode("BAD_REQUEST"));
    }

    @Test
    public void readOnlyModeRejectsPosts() throws Exception {
        System.setProperty("swingpilot.readonly", "true");
        try {
            SwingPilotServer.start(0, "none");
            RawHttp r = RawHttp.post("/health", "selector=okButton", "X-SwingPilot-Client: test");
            assertEquals(403, r.status);
            assertTrue(r.hasCode("READ_ONLY"));
            assertEquals(200, RawHttp.get("/health").status);
        } finally {
            System.clearProperty("swingpilot.readonly");
        }
    }

    @Test
    public void readOnlyIgnoresBlanksAndCaseAndFailsSafe() throws Exception {
        try {
            for (String value : new String[]{"true ", " TRUE", "yes"}) {
                System.setProperty("swingpilot.readonly", value);
                SwingPilotServer.start(0, "none");
                assertTrue("'" + value + "'", RawHttp.post("/health", "", "X-SwingPilot-Client: test").hasCode("READ_ONLY"));
                SwingPilotServer.stop();
            }
            for (String value : new String[]{" ", "false ", "FALSE"}) {
                System.setProperty("swingpilot.readonly", value);
                SwingPilotServer.start(0, "none");
                assertEquals("'" + value + "'", 200, RawHttp.post("/health", "", "X-SwingPilot-Client: test").status);
                SwingPilotServer.stop();
            }
        } finally {
            System.clearProperty("swingpilot.readonly");
        }
    }

    @Test
    public void blanksAroundAStaticTokenAreIgnored() throws Exception {
        SwingPilotServer.start(0, " secret ");
        assertEquals(200, RawHttp.get("/health", "X-SwingPilot-Token: secret").status);
        assertEquals(401, RawHttp.get("/health", "X-SwingPilot-Token: secre").status);
    }

    private static String stderrOfStart(String token) throws Exception {
        java.io.PrintStream saved = System.err;
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        System.setErr(new java.io.PrintStream(out, true, "UTF-8"));
        try {
            SwingPilotServer.start(0, token);
        } finally {
            System.setErr(saved);
        }
        SwingPilotServer.stop();
        return out.toString("UTF-8");
    }

    @Test
    public void startWarningsMatchTheMode() throws Exception {
        assertTrue(stderrOfStart("none").contains("any local process can drive the UI"));
        System.setProperty("swingpilot.readonly", "yes");
        try {
            String log = stderrOfStart("none");
            assertTrue(log, log.contains("any local process can read the UI"));
            assertFalse(log, log.contains("can drive the UI"));
            assertTrue(log, log.contains("swingpilot.readonly must be true or false, not 'yes'"));
        } finally {
            System.clearProperty("swingpilot.readonly");
        }
        System.setProperty("swingpilot.deny", "saveButton,uid=12");
        try {
            String log = stderrOfStart("none");
            assertTrue(log, log.contains("deny pattern 'uid=12': uid= is not allowed"));
            assertFalse(log, log.contains("listening on"));
        } finally {
            System.clearProperty("swingpilot.deny");
        }
    }

    private static int freePort() throws Exception {
        try (java.net.ServerSocket s = new java.net.ServerSocket(0, 1, java.net.InetAddress.getLoopbackAddress())) {
            return s.getLocalPort();
        }
    }

    @Test
    public void aFailedStartLeavesNothingBehind() throws Exception {
        int port = freePort();
        Path notADirectory = temp.newFile("not-a-directory").toPath();
        Path dir = temp.newFolder("failed-start").toPath();
        try {
            System.setProperty("swingpilot.tokenDir", notADirectory.toString());
            SwingPilotServer.start(port, "auto");
            assertFalse("the token file cannot be written", SwingPilotServer.isRunning());

            System.setProperty("swingpilot.tokenDir", dir.toString());
            System.setProperty("swingpilot.deny", "#css");
            SwingPilotServer.start(port, "auto");
            assertFalse("invalid deny pattern", SwingPilotServer.isRunning());
            assertEquals(0, dir.toFile().list().length);

            System.clearProperty("swingpilot.deny");
            SwingPilotServer.start(port, "secret");
            assertTrue("the port is free again", SwingPilotServer.isRunning());
        } finally {
            System.clearProperty("swingpilot.deny");
            System.clearProperty("swingpilot.tokenDir");
        }
    }

    @Test
    public void noRequestIsAnsweredBeforeTheTokenFileExists() throws Exception {
        final int port = freePort();
        Path dir = temp.newFolder("token-order").toPath();
        System.setProperty("swingpilot.tokenDir", dir.toString());
        Thread start = new Thread(new Runnable() {
            @Override
            public void run() {
                SwingPilotServer.start(port, "auto");
            }
        });
        java.nio.channels.FileChannel lock = java.nio.channels.FileChannel.open(dir.resolve("." + port + ".token.lock"),
                java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.WRITE);
        java.net.Socket socket = null;
        try {
            lock.lock(); // the start waits for it before it writes the token file
            start.start();
            long end = System.currentTimeMillis() + 10000;
            while (socket == null) {
                try {
                    socket = new java.net.Socket("127.0.0.1", port);
                } catch (java.net.ConnectException e) {
                    assertTrue("the port is not bound", System.currentTimeMillis() < end);
                    Thread.sleep(20);
                }
            }
            socket.getOutputStream().write(("GET /health HTTP/1.1\r\nHost: 127.0.0.1:" + port + "\r\n\r\n")
                    .getBytes(StandardCharsets.US_ASCII));
            socket.setSoTimeout(500);
            try {
                socket.getInputStream().read();
                throw new AssertionError("answered before the token file was written");
            } catch (java.net.SocketTimeoutException expected) {
                assertFalse(Files.exists(dir.resolve(port + ".token")));
            }
            lock.close();
            socket.setSoTimeout(10000);
            assertEquals('H', socket.getInputStream().read());
            assertTrue(Files.exists(dir.resolve(port + ".token")));
        } finally {
            if (socket != null) {
                socket.close();
            }
            lock.close();
            start.join(10000);
            System.clearProperty("swingpilot.tokenDir");
        }
    }

    @Test
    public void dangerousSwitchFollowsTheProperty() {
        SwingPilotServer.start(0, "none");
        assertFalse("disabled by default", Policy.dangerousAllowed());
        try {
            Policy.requireDangerous("closing windows");
            throw new AssertionError("expected DANGEROUS_DISABLED");
        } catch (SwingPilotException e) {
            assertEquals(403, e.status);
            assertEquals("DANGEROUS_DISABLED", e.code);
        }
        SwingPilotServer.stop();

        System.setProperty("swingpilot.dangerous", "true");
        try {
            SwingPilotServer.start(0, "none");
            assertTrue("explicit opt-in", Policy.dangerousAllowed());
            Policy.requireDangerous("closing windows");
        } finally {
            System.clearProperty("swingpilot.dangerous");
        }
    }

    @Test
    public void rejectsForeignHostHeaderAgainstDnsRebinding() throws Exception {
        SwingPilotServer.start(0, "none");
        RawHttp r = RawHttp.get("/health", "Host: evil.example:" + SwingPilotServer.port());
        assertEquals(403, r.status);
        assertTrue(r.hasCode("HOST_REJECTED"));
    }

    @Test
    public void rejectsForeignHostEvenWithTheRightToken() throws Exception {
        SwingPilotServer.start(0, "secret");
        RawHttp r = RawHttp.get("/health", "Host: evil.example", "X-SwingPilot-Token: secret");
        assertTrue(r.toString(), r.hasCode("HOST_REJECTED"));
    }

    @Test
    public void acceptsLoopbackHostNames() throws Exception {
        SwingPilotServer.start(0, "none");
        for (String host : new String[]{"localhost", "127.0.0.1", "[::1]", "LOCALHOST"}) {
            RawHttp r = RawHttp.get("/does-not-exist", "Host: " + host + ":" + SwingPilotServer.port());
            assertEquals(host + ": " + r, 404, r.status);
        }
        assertFalse(SwingPilotServer.isLoopbackHost(null, 8766));
        assertFalse(SwingPilotServer.isLoopbackHost("127.0.0.1:8767", 8766));
        assertFalse(SwingPilotServer.isLoopbackHost("127.0.0.1.evil.example:8766", 8766));
        assertTrue(SwingPilotServer.isLoopbackHost("localhost", 80));
    }

    @Test
    public void rejectsRequestsWithOriginHeader() throws Exception {
        SwingPilotServer.start(0, "none");
        RawHttp r = RawHttp.get("/health", "Origin: http://evil.example");
        assertEquals(403, r.status);
        assertTrue(r.hasCode("ORIGIN_REJECTED"));
    }

    @Test
    public void rejectsMethodsOtherThanGetAndPost() throws Exception {
        SwingPilotServer.start(0, "none");
        RawHttp r = RawHttp.send("OPTIONS", "/health", null);
        assertEquals(405, r.status);
        assertTrue(r.hasCode("METHOD_NOT_ALLOWED"));
    }

    @Test
    public void autoTokenIsWrittenToTheTokenFileAndRemovedOnStop() throws Exception {
        Path dir = temp.newFolder("tokens").toPath();
        System.setProperty("swingpilot.tokenDir", dir.toString());
        try {
            SwingPilotServer.start(0, "auto");
            Path file = dir.resolve(SwingPilotServer.port() + ".token");
            assertTrue(Files.exists(file));
            String token = new String(Files.readAllBytes(file), StandardCharsets.UTF_8).trim();
            assertTrue(token, token.matches("[0-9a-f]{64}"));
            assertEquals(401, RawHttp.get("/does-not-exist").status);
            assertEquals(401, RawHttp.get("/does-not-exist", "X-SwingPilot-Token: auto").status);
            assertEquals(404, RawHttp.get("/does-not-exist", "X-SwingPilot-Token: " + token).status);
            SwingPilotServer.stop();
            assertFalse(Files.exists(file));
        } finally {
            System.clearProperty("swingpilot.tokenDir");
        }
    }

    @Test
    public void withoutATokenTheEndpointUsesAuto() throws Exception {
        Path dir = temp.newFolder("default-tokens").toPath();
        System.setProperty("swingpilot.tokenDir", dir.toString());
        try {
            for (String unset : new String[]{null, " "}) {
                SwingPilotServer.start(0, unset);
                Path file = dir.resolve(SwingPilotServer.port() + ".token");
                assertTrue("token file for " + unset, Files.exists(file));
                String token = new String(Files.readAllBytes(file), StandardCharsets.UTF_8).trim();
                assertEquals(401, RawHttp.get("/health").status);
                assertEquals(200, RawHttp.get("/health", "X-SwingPilot-Token: " + token).status);
                SwingPilotServer.stop();
            }
        } finally {
            System.clearProperty("swingpilot.tokenDir");
        }
    }

    @Test
    public void tokenNoneTurnsAuthenticationOff() throws Exception {
        Path dir = temp.newFolder("no-tokens").toPath();
        System.setProperty("swingpilot.tokenDir", dir.toString());
        try {
            SwingPilotServer.start(0, "NONE");
            assertEquals(200, RawHttp.get("/health").status);
            assertEquals(0, dir.toFile().list().length);
        } finally {
            System.clearProperty("swingpilot.tokenDir");
        }
    }

    @Test
    public void tokenFileIsReadableByTheCurrentUserOnlyOnWindows() throws Exception {
        Path dir = temp.newFolder("acl-tokens").toPath();
        java.nio.file.attribute.AclFileAttributeView view =
                Files.getFileAttributeView(dir, java.nio.file.attribute.AclFileAttributeView.class);
        org.junit.Assume.assumeTrue("ACL file system (Windows)", view != null
                && !dir.getFileSystem().supportedFileAttributeViews().contains("posix"));
        System.setProperty("swingpilot.tokenDir", dir.toString());
        try {
            Path file = TokenFile.write(4711, TokenFile.generate());
            List<java.nio.file.attribute.AclEntry> acl = Files.getFileAttributeView(file,
                    java.nio.file.attribute.AclFileAttributeView.class).getAcl();
            java.nio.file.attribute.UserPrincipal user = file.getFileSystem().getUserPrincipalLookupService()
                    .lookupPrincipalByName(System.getProperty("user.name"));
            assertEquals(acl.toString(), 1, acl.size());
            assertEquals(user, acl.get(0).principal());
            assertEquals(java.nio.file.attribute.AclEntryType.ALLOW, acl.get(0).type());
            assertTrue(Files.isReadable(file));
        } finally {
            System.clearProperty("swingpilot.tokenDir");
        }
    }

    @Test
    public void generatedTokensDiffer() {
        assertFalse(TokenFile.generate().equals(TokenFile.generate()));
    }

    @Test
    public void tokenFileDirectoryDefaultsPerUser() {
        String saved = System.getProperty("swingpilot.tokenDir");
        System.clearProperty("swingpilot.tokenDir");
        try {
            Path dir = TokenFiles.directory();
            assertTrue(dir.toString(), dir.endsWith(Paths.get("SwingPilot", "ports"))
                    || dir.endsWith(Paths.get(".swingpilot", "ports")));
        } finally {
            if (saved != null) {
                System.setProperty("swingpilot.tokenDir", saved);
            }
        }
    }

    @Test
    public void readAtMostStopsAtTheLimit() throws Exception {
        byte[] data = new byte[20000];
        Arrays.fill(data, (byte) 'a');
        assertEquals(10001, SwingPilotServer.readAtMost(new ByteArrayInputStream(data), 10001).length);
        assertArrayEquals(new byte[]{1, 2}, SwingPilotServer.readAtMost(new ByteArrayInputStream(new byte[]{1, 2}), 10));
    }

    @Test
    public void parsesSimpleQueryString() {
        Map<String, String> p = new HashMap<>();
        SwingPilotServer.parse("a=1&b=hello", p);
        assertEquals("1", p.get("a"));
        assertEquals("hello", p.get("b"));
    }

    @Test
    public void urlDecodesKeysAndValues() {
        Map<String, String> p = new HashMap<>();
        SwingPilotServer.parse("name=Hello%20World&x=a%26b", p);
        assertEquals("Hello World", p.get("name"));
        assertEquals("a&b", p.get("x"));
    }

    @Test
    public void handlesKeyWithoutValue() {
        Map<String, String> p = new HashMap<>();
        SwingPilotServer.parse("flag", p);
        assertEquals("", p.get("flag"));
    }

    @Test
    public void ignoresEmptyPairsAndNullOrEmptyInput() {
        Map<String, String> p = new HashMap<>();
        SwingPilotServer.parse(null, p);
        SwingPilotServer.parse("", p);
        SwingPilotServer.parse("&&a=1&", p);
        assertEquals(1, p.size());
        assertEquals("1", p.get("a"));
    }
}
