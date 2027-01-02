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
import io.github.dbuedenbender.swingpilot.internal.TokenFiles;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Offers and performs a restart after hot reload rejects a structural change, then replays an explicitly marked
 * return plan. Only applications started with {@code swing_launch_app} in this MCP session are restarted, only
 * after {@code confirm=true}, and only plans with {@code "returnPlan": true} are accepted.
 */
final class RestartTools {

    static final String WARNING = "Restarting the application loses unsaved input.";
    private static final int MAX_SCREEN_ITEMS = 12;

    private RestartTools() {
    }

    /** The structural rejection answer without a return plan: explains what a restart needs and offers it. */
    static Map<String, Object> offer(HttpFailure failure, String base) {
        Long pid = targetPid(base);
        boolean managed = pid != null && ProcessTools.isLaunched(pid.longValue());
        StringBuilder message = new StringBuilder(failure.getMessage());
        message.append(" Restart is offered");
        if (managed) {
            message.append(" for PID ").append(pid).append(": call swing_hot_reload again with the same classes, "
                    + "returnPlan=<path to a plan with \"returnPlan\": true> and confirm=true");
        } else {
            message.append(": SwingPilot can only restart applications it started itself (swing_launch_app). "
                    + "Restart the application manually and replay a plan marked \"returnPlan\": true");
        }
        message.append(". ").append(WARNING);

        Map<String, Object> details = new LinkedHashMap<>(failure.details);
        details.put("restartOffered", Boolean.TRUE);
        details.put("restartAvailable", Boolean.valueOf(managed));
        details.put("restartWarning", WARNING);
        if (managed) {
            details.put("restartRequires", "returnPlan marked returnPlan=true and confirm=true");
        }
        Map<String, Object> structured = new LinkedHashMap<>();
        structured.put("status", "FAIL");
        structured.put("code", failure.code);
        structured.put("details", details);
        return Results.toolError(message.toString(), structured);
    }

    /**
     * Validates the return plan and the target before touching the application, then restarts it and replays the
     * plan with {@code stopOnError=true}. A failed replay reports the current screen and stops at the first failed
     * step.
     */
    static Map<String, Object> restart(HttpFailure failure, Map<String, Object> a, String base) throws Exception {
        String planArg = a.get("returnPlan") == null ? null : String.valueOf(a.get("returnPlan")).trim();
        if (planArg == null || planArg.isEmpty()) {
            return offer(failure, base);
        }
        Path planPath;
        try {
            planPath = ToolPolicy.readablePath(planArg);
        } catch (ToolError e) {
            return error(e.getMessage(), failure, null, planArg);
        }
        if (!Files.isReadable(planPath)) {
            return error("Cannot read return plan file " + planPath.toAbsolutePath(), failure, planPath, planArg);
        }
        Map<String, Object> plan;
        try {
            plan = Results.asMap(Json.parse(Plan.read(planPath)));
        } catch (Json.ParseException e) {
            return error("Return plan " + planPath.getFileName() + " is not valid JSON: " + e.getMessage(),
                    failure, planPath, planArg);
        } catch (IOException | RuntimeException e) {
            return error("Cannot read return plan " + planPath.getFileName() + ": " + e.getMessage(),
                    failure, planPath, planArg);
        }
        if (!Plan.isReturnPlan(plan)) {
            return error("Plan " + planPath.getFileName() + " is not a return plan: add \"returnPlan\": true to "
                    + "the plan file. A replay repeats real actions such as saving, so only explicitly marked "
                    + "return plans may run after a restart.", failure, planPath, planArg);
        }

        // Validate plan version, steps, secrets and variables before the running application is stopped.
        Map<String, Object> check = new LinkedHashMap<>();
        check.put("file", planPath.toString());
        check.put("dryRun", Boolean.TRUE);
        if (a.get("variables") instanceof Map) {
            check.put("variables", a.get("variables"));
        }
        Map<String, Object> preflight = Replayer.replay(check);
        if (Boolean.TRUE.equals(preflight.get("isError"))) {
            return error(Results.textOf(preflight), failure, planPath, planArg);
        }

        Long pid = targetPid(base);
        if (pid == null) {
            return error("Cannot restart: the running application could not be identified", failure, planPath, planArg);
        }
        ProcessTools.LaunchRecord record = ProcessTools.launchRecord(pid.longValue());
        if (record == null) {
            return error("Refusing to restart PID " + pid + ": SwingPilot did not start this application. Only "
                    + "applications started with swing_launch_app can be restarted; restart it manually and replay "
                    + "the return plan. " + WARNING, failure, planPath, planArg);
        }
        if (!Boolean.TRUE.equals(a.get("confirm"))) {
            Map<String, Object> structured = baseStructured(failure, planPath, pid, planArg);
            structured.put("status", "FAIL");
            structured.put("confirmationRequired", Boolean.TRUE);
            structured.put("restartOffered", Boolean.TRUE);
            structured.put("restartAvailable", Boolean.TRUE);
            structured.put("warning", WARNING);
            String message = "Restart PID " + pid + " and replay return plan " + planPath.getFileName()
                    + "? " + WARNING + " Ask the user, then call swing_hot_reload again with confirm=true and "
                    + "returnPlan=" + planArg + ".";
            return Results.toolError(message, structured);
        }

        Map<String, Object> launched;
        try {
            launched = ProcessTools.restart(pid.longValue());
        } catch (Exception e) {
            return error("Restart of PID " + pid + " failed: " + e.getMessage() + ". " + WARNING,
                    failure, planPath, planArg);
        }
        long newPid = number(launched.get("pid"), -1L);
        int newPort = (int) number(launched.get("port"), -1L);
        String newBase = "http://127.0.0.1:" + newPort;

        Map<String, Object> replayArgs = new LinkedHashMap<>();
        replayArgs.put("file", planPath.toString());
        replayArgs.put("port", Integer.valueOf(newPort));
        replayArgs.put("stopOnError", Boolean.TRUE);
        if (a.get("delayMs") != null) {
            replayArgs.put("delayMs", a.get("delayMs"));
        }
        if (a.get("variables") instanceof Map) {
            replayArgs.put("variables", a.get("variables"));
        }
        Map<String, Object> replay = Replayer.replay(replayArgs);
        boolean failed = Boolean.TRUE.equals(replay.get("isError"));
        String prefix = "Hot reload rejected a structural change; restarted PID " + pid + " as PID " + newPid
                + " (port " + newPort + ") and replayed return plan " + planPath.getFileName() + ".";
        Map<String, Object> structured = baseStructured(failure, planPath, Long.valueOf(newPid), planArg);
        structured.put("restarted", Boolean.TRUE);
        structured.put("oldPid", pid);
        structured.put("port", Integer.valueOf(newPort));
        structured.put("status", failed ? "FAIL" : "PASS");
        structured.put("stopOnError", Boolean.TRUE);
        Object replayStructured = replay.get("structuredContent");
        if (replayStructured instanceof Map) {
            structured.put("replay", replayStructured);
        }
        if (!failed) {
            return Results.text(prefix + " " + Results.textOf(replay), structured);
        }
        Map<String, Object> screen = currentScreen(newBase);
        structured.put("currentScreen", screen);
        String text = prefix + "\n" + Results.textOf(replay) + "\nCurrent screen: " + screen.get("text");
        return Results.toolError(text, structured);
    }

    private static Map<String, Object> baseStructured(HttpFailure failure, Path plan, Long pid, String planArg) {
        Map<String, Object> structured = new LinkedHashMap<>();
        structured.put("code", failure.code);
        structured.put("reason", "structuralChange");
        structured.put("pid", pid);
        structured.put("plan", plan == null ? planArg : plan.getFileName().toString());
        structured.put("returnPlan", Boolean.TRUE);
        Object structural = failure.details.get("structuralChanges");
        if (structural != null) {
            structured.put("structuralChanges", structural);
        }
        return structured;
    }

    private static Map<String, Object> error(String message, HttpFailure failure, Path plan, String planArg) {
        Long pid = null;
        Map<String, Object> structured = baseStructured(failure, plan, pid, planArg);
        structured.put("status", "FAIL");
        structured.put("error", message);
        return Results.toolError(message, structured);
    }

    private static long number(Object value, long fallback) {
        return value instanceof Number ? ((Number) value).longValue() : fallback;
    }

    /** PID of the endpoint at {@code base}, through the process registry or the connected application. */
    static Long targetPid(String base) {
        if (base != null) {
            try {
                URI uri = URI.create(base);
                int port = uri.getPort();
                if (port > 0) {
                    TokenFiles.Registration registration = TokenFiles.registrationForPort(port);
                    if (registration != null) {
                        return Long.valueOf(registration.pid);
                    }
                }
            } catch (IllegalArgumentException ignored) {
                // fall back to the connected application below
            }
        }
        long connected = EndpointClient.connectedPid();
        if (connected > 0 && base != null && EndpointClient.sameEndpoint(base, EndpointClient.baseUrl(null))) {
            return Long.valueOf(connected);
        }
        return null;
    }

    /**
     * Reads the showing windows and the compact view of the current screen for a failure report. Errors are kept
     * in the result instead of hiding the replay failure.
     */
    static Map<String, Object> currentScreen(String base) {
        Map<String, Object> info = new LinkedHashMap<>();
        Object windows = null;
        Object view = null;
        String windowsError = null;
        String viewError = null;
        try {
            windows = Json.parse(EndpointClient.get("/windows", Map.of(), base));
        } catch (Exception e) {
            windowsError = e.getMessage();
        }
        try {
            view = Json.parse(EndpointClient.get("/view", Map.of("limit", Integer.valueOf(50)), base));
        } catch (Exception e) {
            viewError = e.getMessage();
        }
        if (windows != null) {
            info.put("windows", windows);
        }
        if (windowsError != null) {
            info.put("windowsError", windowsError);
        }
        if (view != null) {
            info.put("view", view);
        }
        if (viewError != null) {
            info.put("viewError", viewError);
        }
        info.put("text", describeScreen(windows, view, windowsError, viewError));
        return info;
    }

    private static String describeScreen(Object windows, Object view, String windowsError, String viewError) {
        StringBuilder out = new StringBuilder();
        if (windows instanceof List) {
            List<?> list = (List<?>) windows;
            if (list.isEmpty()) {
                out.append("no window is showing");
            } else {
                out.append(list.size()).append(list.size() == 1 ? " window: " : " windows: ");
                for (int i = 0; i < list.size() && i < MAX_SCREEN_ITEMS; i++) {
                    if (i > 0) {
                        out.append("; ");
                    }
                    if (list.get(i) instanceof Map) {
                        Map<?, ?> w = (Map<?, ?>) list.get(i);
                        out.append('#').append(w.get("index") == null ? i : w.get("index"));
                        String title = Results.str(w.get("title"));
                        if (title != null && !title.isBlank()) {
                            out.append(" \"").append(title).append('"');
                        }
                        String type = Results.str(w.get("type"));
                        if (type != null && !type.isBlank()) {
                            out.append(" (").append(type).append(')');
                        }
                    } else {
                        out.append(String.valueOf(list.get(i)));
                    }
                }
            }
        } else if (windowsError != null) {
            out.append("could not read windows: ").append(windowsError);
        }
        if (view instanceof Map) {
            Object nodes = ((Map<?, ?>) view).get("nodes");
            if (nodes instanceof List && !((List<?>) nodes).isEmpty()) {
                out.append("; components: ");
                List<?> list = (List<?>) nodes;
                for (int i = 0; i < list.size() && i < MAX_SCREEN_ITEMS; i++) {
                    if (i > 0) {
                        out.append(", ");
                    }
                    if (list.get(i) instanceof Map) {
                        Map<?, ?> node = (Map<?, ?>) list.get(i);
                        String type = Results.str(node.get("type"));
                        out.append(type == null ? "?" : type);
                        String name = Results.str(node.get("name"));
                        if (name != null && !name.isBlank()) {
                            out.append(" name=").append(name);
                        }
                        String text = Results.str(node.get("text"));
                        if (text == null || text.isBlank()) {
                            text = Results.str(node.get("value"));
                        }
                        if (text != null && !text.isBlank()) {
                            out.append(" text=\"").append(text).append('"');
                        }
                    }
                }
                if (list.size() > MAX_SCREEN_ITEMS) {
                    out.append(", ...");
                }
            }
        } else if (viewError != null && out.length() > 0 && !out.toString().startsWith("no window")) {
            out.append("; could not read components: ").append(viewError);
        }
        return out.toString();
    }
}
