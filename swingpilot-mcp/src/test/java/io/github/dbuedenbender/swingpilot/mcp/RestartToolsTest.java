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

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Restarting applications started by SwingPilot and replaying explicitly marked return plans. */
class RestartToolsTest {

    private static final String STRUCTURAL_BODY = "{\"code\":\"HOTRELOAD_REJECTED\",\"error\":\"Hot reload was "
            + "rejected: structural changes cannot be applied by class redefinition on a standard JVM; no class was "
            + "changed. added method extra()Ljava/lang/String; Restart the application to apply the change and "
            + "replay a return plan to get back to the screen; restarting loses unsaved input.\",\"details\":"
            + "{\"applied\":false,\"executed\":false,\"reason\":\"structuralChange\",\"structuralChanges\":"
            + "[\"added method extra()Ljava/lang/String;\"],\"restartRequired\":true}}";

    @TempDir
    Path temp;

    private final List<Long> launched = new ArrayList<>();

    @BeforeEach
    void setUp() {
        ToolCatalog.configure(ToolCatalog.Profile.ALL, true);
        System.setProperty("swingpilot.tokenDir", temp.resolve("tokens").toString());
    }

    @AfterEach
    void tearDown() {
        for (Long pid : launched) {
            stopQuietly(pid.longValue());
        }
        EndpointClient.clearConnected();
        System.clearProperty("swingpilot.tokenDir");
        ToolCatalog.configure(ToolCatalog.Profile.STANDARD, true);
    }

    private static HttpFailure structuralFailure() {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("applied", Boolean.FALSE);
        details.put("executed", Boolean.FALSE);
        details.put("reason", "structuralChange");
        details.put("structuralChanges", List.of("added method extra()Ljava/lang/String;"));
        details.put("restartRequired", Boolean.TRUE);
        return new HttpFailure(409, "HOTRELOAD_REJECTED",
                "HOTRELOAD_REJECTED: Hot reload was rejected: structural changes cannot be applied by class "
                        + "redefinition on a standard JVM; no class was changed. added method "
                        + "extra()Ljava/lang/String; Restart the application to apply the change and replay a "
                        + "return plan to get back to the screen; restarting loses unsaved input.",
                details);
    }

    private Path plan(String name, String content) throws Exception {
        Path path = temp.resolve(name);
        Files.createDirectories(path.getParent());
        Files.writeString(path, content, StandardCharsets.UTF_8);
        return path;
    }

    private static Map<String, Object> restartArgs(Path plan, boolean confirm) {
        Map<String, Object> args = new LinkedHashMap<>();
        args.put("returnPlan", plan.toString());
        args.put("confirm", Boolean.valueOf(confirm));
        args.put("delayMs", Integer.valueOf(0));
        return args;
    }

    @Test
    void hotReloadStructuralRejectionOffersRestartAndRejectsUnmarkedPlans() throws Exception {
        try (StubEndpoint stub = new StubEndpoint()) {
            stub.action(409, STRUCTURAL_BODY);
            Map<String, Object> offered = ToolCatalog.invoke("swing_hot_reload",
                    Map.of("classes", "a.B"), stub.base());
            assertTrue(Boolean.TRUE.equals(offered.get("isError")), Results.textOf(offered));
            String text = Results.textOf(offered);
            assertTrue(text.contains("Restart is offered"), text);
            assertTrue(text.contains("returnPlan"), text);
            assertTrue(text.contains("unsaved input"), text);
            Map<?, ?> structured = (Map<?, ?>) offered.get("structuredContent");
            Map<?, ?> details = (Map<?, ?>) structured.get("details");
            assertEquals(Boolean.TRUE, details.get("restartOffered"));
            assertEquals(Boolean.FALSE, details.get("restartAvailable"));

            for (String body : new String[]{
                    "{\"steps\":[]}",
                    "{\"returnPlan\":false,\"steps\":[]}",
                    "{\"returnPlan\":\"true\",\"steps\":[]}"}) {
                Path unmarked = plan("unmarked-" + Math.abs(body.hashCode()) + ".json", body);
                Map<String, Object> args = new LinkedHashMap<>(restartArgs(unmarked, true));
                args.put("classes", "a.B");
                Map<String, Object> rejected = ToolCatalog.invoke("swing_hot_reload", args, stub.base());
                assertTrue(Boolean.TRUE.equals(rejected.get("isError")), Results.textOf(rejected));
                String message = Results.textOf(rejected);
                assertTrue(message.contains("is not a return plan"), message);
                assertTrue(message.contains("\"returnPlan\": true"), message);
            }
        }
    }

    @Test
    void currentScreenReportsShowingWindowsAndComponents() throws Exception {
        try (StubEndpoint stub = new StubEndpoint()) {
            stub.node(200, "[{\"index\":0,\"title\":\"Customer\",\"type\":\"JDialog\"}]");
            stub.node(200, "{\"count\":2,\"nodes\":[{\"type\":\"JTextField\",\"name\":\"nameField\",\"text\":\"Ada\"},"
                    + "{\"type\":\"JButton\",\"text\":\"Save\"}]}");
            Map<String, Object> screen = RestartTools.currentScreen(stub.base());
            String text = String.valueOf(screen.get("text"));
            assertTrue(text.contains("Customer"), text);
            assertTrue(text.contains("JDialog"), text);
            assertTrue(text.contains("JTextField name=nameField text=\"Ada\""), text);
            assertTrue(text.contains("JButton text=\"Save\""), text);
            assertNotNull(screen.get("windows"));
            assertNotNull(screen.get("view"));
        }
    }

    @Test
    void restartRefusesApplicationsNotStartedBySwingPilot() throws Exception {
        try (StubEndpoint stub = new StubEndpoint()) {
            EndpointClient.connect(stub.base(), 424242L);
            Path plan = plan("return.json", "{\"returnPlan\":true,\"steps\":[{\"tool\":\"swing_health\",\"args\":{}}]}");
            Map<String, Object> result = RestartTools.restart(structuralFailure(), restartArgs(plan, true),
                    stub.base());
            assertTrue(Boolean.TRUE.equals(result.get("isError")), Results.textOf(result));
            String text = Results.textOf(result);
            assertTrue(text.contains("did not start"), text);
            assertTrue(text.contains("swing_launch_app"), text);
            assertTrue(text.contains("unsaved input"), text);
            assertTrue(stub.posts.isEmpty(), "no action may run for a refused restart: " + stub.posts);
        }
    }

    @Test
    void restartRequiresConfirmationThenReplaysReturnPlanAndReportsFailedScreen() throws Exception {
        Map<String, Object> launch = launchConnectTarget();
        long firstPid = ((Number) launch.get("pid")).longValue();
        int firstPort = ((Number) launch.get("port")).intValue();
        String firstBase = "http://127.0.0.1:" + firstPort;

        Map<String, Object> offer = RestartTools.offer(structuralFailure(), firstBase);
        assertTrue(Boolean.TRUE.equals(offer.get("isError")));
        assertTrue(Results.textOf(offer).contains("Restart is offered for PID " + firstPid), Results.textOf(offer));
        assertEquals(Boolean.TRUE, ((Map<?, ?>) ((Map<?, ?>) offer.get("structuredContent")).get("details"))
                .get("restartAvailable"));

        Path passing = plan("return.json",
                "{\"returnPlan\":true,\"steps\":[{\"tool\":\"swing_health\",\"args\":{}}]}");
        Map<String, Object> unconfirmed = RestartTools.restart(structuralFailure(),
                restartArgs(passing, false), firstBase);
        assertTrue(Boolean.TRUE.equals(unconfirmed.get("isError")), Results.textOf(unconfirmed));
        String confirmation = Results.textOf(unconfirmed);
        assertTrue(confirmation.contains("unsaved input"), confirmation);
        assertTrue(confirmation.contains("confirm=true"), confirmation);
        assertEquals(Boolean.TRUE, ((Map<?, ?>) unconfirmed.get("structuredContent")).get("confirmationRequired"));
        assertTrue(processAlive(firstPid), "an unconfirmed restart must not stop the app");
        assertEquals(firstPort, TokenFiles.portForPid(firstPid));

        Map<String, Object> restarted = RestartTools.restart(structuralFailure(),
                restartArgs(passing, true), firstBase);
        assertFalse(Boolean.TRUE.equals(restarted.get("isError")), Results.textOf(restarted));
        Map<?, ?> success = (Map<?, ?>) restarted.get("structuredContent");
        assertEquals("PASS", success.get("status"));
        assertEquals(Boolean.TRUE, success.get("restarted"));
        assertEquals(Boolean.TRUE, success.get("returnPlan"));
        assertEquals(firstPid, ((Number) success.get("oldPid")).longValue());
        long secondPid = ((Number) success.get("pid")).longValue();
        int secondPort = ((Number) success.get("port")).intValue();
        launched.add(Long.valueOf(secondPid));
        assertNotEquals(firstPid, secondPid);
        assertFalse(processAlive(firstPid), "the old application process must be stopped");
        assertTrue(processAlive(secondPid), "the new application process must be running");
        assertTrue(Results.textOf(restarted).contains("restarted PID " + firstPid + " as PID " + secondPid),
                Results.textOf(restarted));

        Path failing = plan("return-fail.json", "{\"returnPlan\":true,\"steps\":["
                + "{\"tool\":\"swing_assert\",\"args\":{\"selector\":\"missingField\"}},"
                + "{\"tool\":\"swing_health\",\"args\":{}}]}");
        String secondBase = "http://127.0.0.1:" + secondPort;
        Map<String, Object> failed = RestartTools.restart(structuralFailure(),
                restartArgs(failing, true), secondBase);
        assertTrue(Boolean.TRUE.equals(failed.get("isError")), Results.textOf(failed));
        Map<?, ?> failure = (Map<?, ?>) failed.get("structuredContent");
        assertEquals("FAIL", failure.get("status"));
        assertEquals(Boolean.TRUE, failure.get("stopOnError"));
        Map<?, ?> replay = (Map<?, ?>) failure.get("replay");
        assertNotNull(replay, "replay result details: " + failed);
        assertEquals(Integer.valueOf(0), replay.get("passed"));
        assertEquals(Integer.valueOf(1), replay.get("failed"));
        assertEquals(Integer.valueOf(2), replay.get("steps"));
        assertTrue(failure.get("currentScreen") instanceof Map);
        String text = Results.textOf(failed);
        assertTrue(text.contains("Current screen:"), text);
        assertTrue(text.contains("step 1 swing_assert"), text);
        long thirdPid = ((Number) failure.get("pid")).longValue();
        launched.add(Long.valueOf(thirdPid));
        assertFalse(processAlive(secondPid), "the old application process must be stopped");
        assertTrue(processAlive(thirdPid), "the new application process must be running");
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> launchConnectTarget() throws Exception {
        Map<String, Object> result = ToolCatalog.callTool("swing_launch_app", Map.of(
                "command", javaCommand(), "workingDir", Path.of("").toAbsolutePath().toString()));
        assertFalse(Boolean.TRUE.equals(result.get("isError")), Results.textOf(result));
        Map<String, Object> launchedInfo = (Map<String, Object>) Json.parse(Results.textOf(result));
        launched.add(Long.valueOf(((Number) launchedInfo.get("pid")).longValue()));
        launched.add(Long.valueOf(((Number) launchedInfo.get("launchedPid")).longValue()));
        return new LinkedHashMap<>(launchedInfo);
    }

    private static String javaCommand() {
        String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        String classpath = System.getProperty("surefire.test.class.path", System.getProperty("java.class.path"));
        return "\"" + java + "\" -Djava.awt.headless=true -Dswingpilot.tokenDir=\""
                + System.getProperty("swingpilot.tokenDir") + "\" -cp \"" + classpath + "\" "
                + ConnectTarget.class.getName();
    }

    private static boolean processAlive(long pid) {
        return pid > 0 && ProcessHandle.of(pid).map(ProcessHandle::isAlive).orElse(false);
    }

    private static void stopQuietly(long pid) {
        if (!processAlive(pid)) {
            return;
        }
        Map<String, Object> stopped = null;
        try {
            stopped = ToolCatalog.callTool("swing_stop_app", Map.of("pid", pid));
        } catch (Exception ignored) {
            // fall back to a forced stop below
        }
        if (stopped == null || Boolean.TRUE.equals(stopped.get("isError"))) {
            ProcessHandle.of(pid).ifPresent(ProcessHandle::destroyForcibly);
        }
        long deadline = System.currentTimeMillis() + 10_000;
        while (processAlive(pid) && System.currentTimeMillis() < deadline) {
            try {
                Thread.sleep(100);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
    }

    /** Helper without importing TokenFiles just to assert the registration port did not change. */
    private static final class TokenFiles {
        static int portForPid(long pid) {
            for (io.github.dbuedenbender.swingpilot.internal.TokenFiles.Registration registration
                    : io.github.dbuedenbender.swingpilot.internal.TokenFiles.registrations()) {
                if (registration.pid == pid) {
                    return registration.port;
                }
            }
            return -1;
        }
    }
}
