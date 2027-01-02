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

import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Replays a recorded plan, including variables, retries and the optional JUnit report. */
final class Replayer {

    private static final Pattern PLACEHOLDER = Pattern.compile("\\$\\{([^}]+)\\}");

    /** Internal argument of {@link ReplayCli}: names of variables whose values came from a secret source. */
    static final String SECRET_NAMES = "secretNames";

    /** Replays in progress; a plan that replays a plan would recurse without end. */
    private static int replayDepth;

    /** Set only by {@link ReplayCli}, which runs in its own process. */
    static volatile boolean cliMode;

    private Replayer() {
    }

    static Map<String, Object> replay(Map<String, Object> a) throws Exception {
        if (replayDepth > 0) {
            return Results.toolError("swing_replay cannot run inside a replayed plan");
        }
        replayDepth++;
        try {
            return replayPlan(a);
        } finally {
            replayDepth--;
        }
    }

    private static Map<String, Object> replayPlan(Map<String, Object> a) throws Exception {
        Object file = a.get("file");
        if (file == null || String.valueOf(file).isBlank()) {
            throw new RpcError(-32602, "file is required (path to a recorded plan)");
        }
        // the CLI user picks the plan; an MCP client is held to the working directory like for writes
        Path path = cliMode ? Path.of(String.valueOf(file)) : ToolPolicy.readablePath(String.valueOf(file));
        if (!Files.isReadable(path)) {
            return Results.toolError("Cannot read plan file " + path.toAbsolutePath());
        }
        Map<String, Object> plan = Results.asMap(Json.parse(Plan.read(path)));
        Object rawVersion = plan.get("planVersion");
        if (rawVersion != null && (!(rawVersion instanceof Number)
                || ((Number) rawVersion).intValue() != Plan.VERSION)) {
            return planError("Plan " + path.getFileName() + " has unsupported planVersion " + rawVersion
                    + " (this server supports " + Plan.VERSION + ")");
        }
        Object rawSteps = plan.get("steps");
        if (!(rawSteps instanceof List)) {
            return planError("Plan " + path.getFileName() + " has no steps array");
        }
        List<?> steps = (List<?>) rawSteps;
        boolean stopOnError = !Boolean.FALSE.equals(a.get("stopOnError"));
        boolean screenshotOnFailure = Boolean.TRUE.equals(a.get("screenshotOnFailure"));
        int retries = a.get("retries") instanceof Number ? ((Number) a.get("retries")).intValue() : 0;
        retries = Math.max(0, Math.min(10, retries));
        Map<String, Object> variables = a.get("variables") instanceof Map
                ? new LinkedHashMap<>(Results.asMap(a.get("variables"))) : new LinkedHashMap<>();
        // without this a replay would type the literal placeholder into the password field
        List<String> missing = new ArrayList<>();
        Set<String> secrets = new LinkedHashSet<>();
        if (plan.get("secrets") instanceof List) {
            for (Object secret : (List<?>) plan.get("secrets")) {
                secrets.add(String.valueOf(secret));
                if (!variables.containsKey(String.valueOf(secret))) {
                    missing.add(String.valueOf(secret));
                }
            }
        }
        if (!missing.isEmpty()) {
            return planError("Plan " + path.getFileName() + " needs the password variable(s) "
                    + String.join(", ", missing) + ". Pass them with swing_replay variables={\"" + missing.get(0)
                    + "\": \"...\"} or --var-env " + missing.get(0) + "=ENVIRONMENT_VARIABLE");
        }
        Set<String> unknown = new LinkedHashSet<>();
        for (Object rawStep : steps) {
            Object rawArgs = rawStep instanceof Map ? ((Map<?, ?>) rawStep).get("args") : null;
            collectUnknownPlaceholders(rawArgs, variables.keySet(), unknown);
            if (rawArgs instanceof Map && Boolean.TRUE.equals(((Map<?, ?>) rawArgs).get("sensitive"))) {
                collectUnknownPlaceholders(rawArgs, Set.of(), secrets);
            }
        }
        if (!unknown.isEmpty()) {
            return planError("Plan " + path.getFileName() + " uses variable(s) without a value: "
                    + String.join(", ", unknown) + ". Pass them with swing_replay variables={\"" + unknown.iterator().next()
                    + "\": \"...\"} or --var " + unknown.iterator().next() + "=...");
        }
        if (a.get(SECRET_NAMES) instanceof Collection) {
            for (Object secret : (Collection<?>) a.get(SECRET_NAMES)) {
                secrets.add(String.valueOf(secret));
            }
        }
        ValueMask mask = new ValueMask(variables, secrets);
        boolean listSteps = Boolean.TRUE.equals(a.get("listSteps"));
        boolean dryRun = Boolean.TRUE.equals(a.get("dryRun"));
        if (listSteps || dryRun) {
            Map<String, Object> structured = new LinkedHashMap<>();
            structured.put("status", "PASS");
            structured.put("steps", steps.size());
            structured.put("dryRun", dryRun);
            if (listSteps) {
                StringBuilder list = new StringBuilder();
                for (int i = 0; i < steps.size(); i++) {
                    Map<?, ?> step = Results.asMap(steps.get(i));
                    list.append(i + 1).append(' ').append(Results.str(step.get("tool"))).append('\n');
                }
                return Results.text(list.toString(), structured);
            }
            return Results.text("Dry run " + path.getFileName() + ": " + steps.size()
                    + " step(s), variables OK, status=PASS", structured);
        }
        long delayMs = a.get("delayMs") instanceof Number ? ((Number) a.get("delayMs")).longValue() : 300;
        delayMs = Math.max(0, Math.min(10_000, delayMs));
        long started = System.currentTimeMillis();
        String screenshotDir = Results.str(a.get("screenshotDir"));
        if (screenshotDir == null || screenshotDir.isBlank()) {
            screenshotDir = "swingpilot";
        }
        StringBuilder failures = new StringBuilder();
        JUnitReport report = new JUnitReport();
        List<Map<String, Object>> failureDetails = new ArrayList<>();
        int passed = 0;
        int failed = 0;
        for (int i = 0; i < steps.size(); i++) {
            Map<String, Object> step = Results.asMap(steps.get(i));
            String tool = Results.str(step.get("tool"));
            Map<String, Object> args = step.get("args") instanceof Map
                    ? new LinkedHashMap<>(Results.asMap(step.get("args")))
                    : new LinkedHashMap<>();
            args = resolveArgs(args, variables);
            InputModes.applyLegacyModes(tool, args);
            if (a.get("port") != null) {
                args.put("port", a.get("port"));
            }
            Map<String, Object> result = null;
            long stepStarted = System.currentTimeMillis();
            long writesBefore = EndpointClient.possibleWrites();
            boolean mayHaveRun = false;
            for (int attempt = 0; attempt <= retries; attempt++) {
                try {
                    String blocked = ToolPolicy.dangerousBlocked(tool, args);
                    if (blocked == null && "swing_exec".equals(tool) && !ToolCatalog.execAllowed()) {
                        blocked = "swing_exec is disabled; set SWINGPILOT_EXEC=true to allow raw endpoint operations";
                    }
                    result = blocked != null ? Results.toolError(blocked)
                            : "swing_assert".equals(tool) ? NodeAssert.assertNode(args, false)
                            : ToolCatalog.invoke(tool == null ? "" : tool, args, EndpointClient.baseUrl(args.get("port")));
                } catch (InterruptedException e) {
                    throw e; // the client cancelled the replay
                } catch (Exception e) {
                    result = Results.toolError(tool + " failed: " + e);
                }
                if (!Boolean.TRUE.equals(result.get("isError"))) {
                    break;
                }
                // repeating a step that may already have booked something is worse than failing
                mayHaveRun = EndpointClient.possibleWrites() != writesBefore;
                if (mayHaveRun) {
                    break;
                }
                if (attempt < retries) {
                    Thread.sleep(200);
                }
            }
            long stepMs = System.currentTimeMillis() - stepStarted;
            boolean failedStep = result == null || Boolean.TRUE.equals(result.get("isError"));
            if (failedStep) {
                failed++;
                String detail = result == null ? "no result" : mask.apply(Results.textOf(result));
                if (mayHaveRun && retries > 0) {
                    detail += " (not retried: the action may have been executed; check the state of the app first)";
                }
                failures.append("  step ").append(i + 1).append(' ').append(tool).append(": ").append(detail).append('\n');
                Map<String, Object> failure = new LinkedHashMap<>();
                failure.put("step", i + 1);
                failure.put("tool", tool);
                failure.put("message", detail);
                failureDetails.add(failure);
                report.failed(i + 1, tool, stepMs, detail);
                if (screenshotOnFailure) {
                    saveFailureScreenshot(args, Path.of(screenshotDir).resolve("failure-step-" + (i + 1) + ".png")
                            .toString(), EndpointClient.baseUrl(args.get("port")));
                }
                if (stopOnError) {
                    for (int rest = i + 1; rest < steps.size(); rest++) {
                        report.skipped(rest + 1, toolOf(steps.get(rest)), "not run, because step " + (i + 1) + " failed");
                    }
                    break;
                }
            } else {
                passed++;
                report.passed(i + 1, tool, stepMs);
            }
            if (i < steps.size() - 1 && delayMs > 0) {
                Thread.sleep(delayMs);
            }
        }
        long duration = System.currentTimeMillis() - started;
        String junitReport = Results.str(a.get("junitReport"));
        if (junitReport != null && !junitReport.isBlank()) {
            report.write(cliMode ? Path.of(junitReport) : ToolPolicy.writablePath(junitReport), duration);
        }
        String summary = "Replay " + path.getFileName() + ": " + (passed + failed) + "/" + steps.size()
                + " step(s), passed=" + passed + ", failed=" + failed + ", durationMs=" + duration
                + ", status=" + (failed == 0 ? "PASS" : "FAIL");
        Map<String, Object> structured = new LinkedHashMap<>();
        structured.put("status", failed == 0 ? "PASS" : "FAIL");
        structured.put("passed", passed);
        structured.put("failed", failed);
        structured.put("steps", steps.size());
        structured.put("durationMs", duration);
        structured.put("failures", failureDetails);
        return failed == 0 ? Results.text(summary, structured) : Results.toolError(summary + "\n" + failures, structured);
    }

    private static Map<String, Object> planError(String message) {
        Map<String, Object> structured = new LinkedHashMap<>();
        structured.put("status", "FAIL");
        structured.put("passed", 0);
        structured.put("failed", 0);
        structured.put("error", message);
        return Results.toolError(message, structured);
    }

    private static void collectUnknownPlaceholders(Object value, Set<String> variables, Set<String> unknown) {
        if (value instanceof String) {
            Matcher m = PLACEHOLDER.matcher((String) value);
            while (m.find()) {
                if (!variables.contains(m.group(1))) {
                    unknown.add(m.group(1));
                }
            }
        } else if (value instanceof Map) {
            for (Object nested : ((Map<?, ?>) value).values()) {
                collectUnknownPlaceholders(nested, variables, unknown);
            }
        } else if (value instanceof List) {
            for (Object nested : (List<?>) value) {
                collectUnknownPlaceholders(nested, variables, unknown);
            }
        }
    }

    private static Map<String, Object> resolveArgs(Map<String, Object> args, Map<String, Object> variables) {
        Map<String, Object> resolved = new LinkedHashMap<>();
        for (Map.Entry<String, Object> entry : args.entrySet()) {
            resolved.put(entry.getKey(), resolveValue(entry.getValue(), variables));
        }
        return resolved;
    }

    private static Object resolveValue(Object value, Map<String, Object> variables) {
        if (value instanceof String) {
            String text = (String) value;
            for (Map.Entry<String, Object> var : variables.entrySet()) {
                text = text.replace("${" + var.getKey() + "}", String.valueOf(var.getValue()));
            }
            return text;
        }
        if (value instanceof Map) {
            return resolveArgs(Results.asMap(value), variables);
        }
        if (value instanceof List) {
            List<Object> list = new ArrayList<>();
            for (Object item : (List<?>) value) {
                list.add(resolveValue(item, variables));
            }
            return list;
        }
        return value;
    }

    private static void saveFailureScreenshot(Map<String, Object> args, String file, String base) {
        try {
            HttpResponse<byte[]> response = EndpointClient.http().send(
                    EndpointClient.request("/screenshot", ToolHandlers.withSelector(args, "window"), false, base),
                    HttpResponse.BodyHandlers.ofByteArray());
            if (response.statusCode() == 200) {
                Path path = cliMode ? Path.of(file) : ToolPolicy.writablePath(file);
                if (path.getParent() != null) {
                    Files.createDirectories(path.getParent());
                }
                Files.write(path, response.body());
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt(); // the next sleep ends the cancelled replay
        } catch (Exception ignored) {
            // A failed screenshot must not hide the original replay failure.
        }
    }

    /** For steps that are only listed; a malformed one must not break the report. */
    private static String toolOf(Object step) {
        return step instanceof Map ? Results.str(((Map<?, ?>) step).get("tool")) : null;
    }
}
