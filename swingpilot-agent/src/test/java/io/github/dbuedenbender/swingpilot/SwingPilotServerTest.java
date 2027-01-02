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
    public void aDenyPatternThatCannotLockPreventsTheStart() {
        try {
            for (String bad : new String[]{"saveButton,uid=c1", "saveButton,text=", "bean=", "class=  "}) {
                System.setProperty("swingpilot.deny", bad);
                SwingPilotServer.start(0, "none");
                assertFalse(bad, SwingPilotServer.isRunning());
            }
        } finally {
            System.clearProperty("swingpilot.deny");
        }
        SwingPilotServer.start(0, "none");
        assertTrue(SwingPilotServer.isRunning());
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
        assertEquals(false, health.get("strictSelectors"));
        assertEquals(false, health.get("hotreload"));
        assertEquals(Arrays.asList(), health.get("hotreloadFolders"));
        assertEquals(false, health.get("structuralChanges"));
        assertEquals(200, RawHttp.get("/").status);
    }

    @Test
    public void hotReloadStateIsReportedAndFollowsThePolicy() throws Exception {
        Path folder = temp.newFolder("classes").toPath();
        System.setProperty("swingpilot.hotreload", "true");
        System.setProperty("swingpilot.hotreloadFolders", folder.toString());
        try {
            SwingPilotServer.start(0, "none");
            Map<?, ?> health = (Map<?, ?>) Json.parse(RawHttp.get("/health").body);
            assertEquals(true, health.get("hotreload"));
            assertEquals(Arrays.asList(folder.toAbsolutePath().normalize().toString()),
                    health.get("hotreloadFolders"));
            assertEquals(true, HotReload.enabled());
            SwingPilotServer.stop();

            System.setProperty("swingpilot.readonly", "true");
            SwingPilotServer.start(0, "none");
            health = (Map<?, ?>) Json.parse(RawHttp.get("/health").body);
            assertEquals(true, health.get("readonly"));
            assertEquals(false, health.get("hotreload"));
            try {
                HotReload.readClass("example.Allowed");
                throw new AssertionError("read-only must reject hot reload");
            } catch (SwingPilotException e) {
                assertEquals(Codes.READ_ONLY, e.code);
            }
        } finally {
            System.clearProperty("swingpilot.hotreload");
            System.clearProperty("swingpilot.hotreloadFolders");
            System.clearProperty("swingpilot.readonly");
        }
    }

    @Test
    public void healthReportsTheEffectiveActionTimeout() throws Exception {
        SwingPilotServer.start(0, "none");
        assertEquals(2000L, ((Map<?, ?>) Json.parse(RawHttp.get("/health").body)).get("actionTimeoutMs"));
        System.setProperty("swingpilot.actionTimeoutMs", "999999");
        try {
            assertEquals("clamped", 60000L, ((Map<?, ?>) Json.parse(RawHttp.get("/health").body)).get("actionTimeoutMs"));
        } finally {
            System.clearProperty("swingpilot.actionTimeoutMs");
        }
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
        assertTrue(RawHttp.get("/view?format=text").hasCode("WINDOW_NOT_FOUND"));
        assertTrue(RawHttp.get("/view?format=html").hasCode("INVALID_VALUE"));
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
    public void auditLogRecordsDragSourceTargetAndActionWithoutTransferredData() throws Exception {
        Path file = temp.newFile("drag-audit.jsonl").toPath();
        System.setProperty("swingpilot.auditFile", file.toString());
        try {
            SwingPilotServer.start(0, "none");
            RawHttp.post("/drag",
                    "source=dragSource&target=dragTarget&action=move&sourceValue=secret-alpha"
                            + "&targetValue=secret-beta&text=secret-text&waitMs=0",
                    "X-SwingPilot-Client: test");
        } finally {
            System.clearProperty("swingpilot.auditFile");
        }
        List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        assertTrue(lines.toString(), lines.size() >= 2);
        Map<?, ?> request = (Map<?, ?>) Json.parse(lines.get(0));
        assertEquals("request", request.get("event"));
        assertEquals("/drag", request.get("path"));
        assertEquals("dragSource", request.get("source"));
        assertEquals("dragTarget", request.get("target"));
        assertEquals("move", request.get("action"));
        for (String line : lines) {
            assertFalse(line, line.contains("secret-alpha"));
            assertFalse(line, line.contains("secret-beta"));
            assertFalse(line, line.contains("secret-text"));
        }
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
    public void readonlyIgnoresCaseAndWhitespace() throws Exception {
        System.setProperty("swingpilot.readonly", " True ");
        try {
            SwingPilotServer.start(0, "none");
            assertTrue(RawHttp.get("/health").body.contains("\"readonly\":true"));
        } finally {
            System.clearProperty("swingpilot.readonly");
        }
    }

    @Test
    public void invalidSwitchesPreventTheStartAndLeaveNothingBehind() throws Exception {
        java.net.ServerSocket probe = new java.net.ServerSocket(0);
        int port = probe.getLocalPort();
        probe.close();
        for (String name : new String[]{"readonly", "dangerous", "strictSelectors"}) {
            System.setProperty("swingpilot." + name, "yes");
            try {
                SwingPilotServer.start(port, "none");
                assertFalse(name, SwingPilotServer.isRunning());
                System.setProperty("swingpilot.port", String.valueOf(port));
                SwingPilotServer.startIfEnabled();
                assertFalse(name, SwingPilotServer.isRunning());
            } finally {
                System.clearProperty("swingpilot." + name);
                System.clearProperty("swingpilot.port");
            }
            // the port was never taken
            new java.net.ServerSocket(port, 1, java.net.InetAddress.getLoopbackAddress()).close();
        }
        SwingPilotServer.start(0, "none");
        assertTrue("a later start with a valid configuration works", SwingPilotServer.isRunning());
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
            String[] files = dir.toFile().list();
            assertEquals("only the registry, no token file", 1, files.length);
            assertEquals(TokenFiles.currentPid() + ".json", files[0]);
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
