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

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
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
                || ((Number) rawVersion).doubleValue() != Plan.VERSION)) {
            return planError("Plan " + path.getFileName() + " has unsupported planVersion " + rawVersion
                    + " (this server supports " + Plan.VERSION + ")");
        }
        Object rawSteps = plan.get("steps");
        if (!(rawSteps instanceof List)) {
            return planError("Plan " + path.getFileName() + " has no steps array");
        }
        List<?> steps = (List<?>) rawSteps;
        validateSteps(steps);
        String limits = exceededLimits(steps);
        if (limits != null) {
            return planError("Plan " + path.getFileName() + " cannot run: " + limits);
        }
        boolean stopOnError = boolArg(a, "stopOnError", true);
        boolean screenshotOnFailure = boolArg(a, "screenshotOnFailure", false);
        int retries = a.get("retries") instanceof Number ? ((Number) a.get("retries")).intValue() : 0;
        retries = Math.max(0, Math.min(10, retries));
        Map<String, Object> variables = a.get("variables") instanceof Map
                ? new LinkedHashMap<>(Results.asMap(a.get("variables"))) : new LinkedHashMap<>();
        variables.values().removeIf(java.util.Objects::isNull); // null is no value; it would be typed as "null"
        // without this a replay would type the literal placeholder into the password field
        List<String> missing = new ArrayList<>();
        if (plan.get("secrets") instanceof List) {
            for (Object secret : (List<?>) plan.get("secrets")) {
                if (!variables.containsKey(String.valueOf(secret))) {
                    missing.add(String.valueOf(secret));
                }
            }
        }
        if (!missing.isEmpty()) {
            return planError("Plan " + path.getFileName() + " needs the password variable(s) "
                    + String.join(", ", missing) + ". Pass them with swing_replay variables={\"" + missing.get(0)
                    + "\": \"...\"} or --var " + missing.get(0) + "=...");
        }
        Set<String> unknown = new LinkedHashSet<>();
        for (Object rawStep : steps) {
            Object rawArgs = rawStep instanceof Map ? ((Map<?, ?>) rawStep).get("args") : null;
            collectUnknownPlaceholders(rawArgs, variables.keySet(), unknown);
        }
        if (!unknown.isEmpty()) {
            return planError("Plan " + path.getFileName() + " uses variable(s) without a value: "
                    + String.join(", ", unknown) + ". Pass them with swing_replay variables={\"" + unknown.iterator().next()
                    + "\": \"...\"} or --var " + unknown.iterator().next() + "=...");
        }
        SecretText secrets = SecretText.forOutput(secretValues(plan, steps, variables));
        boolean listSteps = boolArg(a, "listSteps", false);
        boolean dryRun = boolArg(a, "dryRun", false);
        if (listSteps || dryRun) {
            Map<String, Object> structured = new LinkedHashMap<>();
            structured.put("status", "PASS");
            structured.put("steps", steps.size());
            structured.put("dryRun", dryRun);
            if (listSteps) {
                StringBuilder list = new StringBuilder();
                for (int i = 0; i < steps.size(); i++) {
                    Map<?, ?> step = Results.asMap(steps.get(i));
                    list.append(i + 1).append(' ').append(Results.str(step.get("tool")));
                    Object selector = step.get("args") instanceof Map ? ((Map<?, ?>) step.get("args")).get("selector") : null;
                    if (selector != null) {
                        list.append(' ').append(selector);
                    }
                    list.append('\n');
                }
                return Results.text(list.toString(), structured);
            }
            return Results.text("Dry run " + path.getFileName() + ": " + steps.size()
                    + " step(s), variables OK, status=PASS", structured);
        }
        long delayMs = a.get("delayMs") instanceof Number ? ((Number) a.get("delayMs")).longValue() : 300;
        delayMs = Math.max(0, Math.min(10_000, delayMs));
        long started = System.currentTimeMillis();
        StringBuilder failures = new StringBuilder();
        StringBuilder report = new StringBuilder();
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
            if (a.get("port") != null) {
                args.put("port", a.get("port"));
            }
            Map<String, Object> result = null;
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
                if (attempt < retries && BatchTools.changesUi(tool, args)
                        && !BatchTools.notStarted(tool, args, Results.textOf(result))) {
                    result = Results.toolError(Results.textOf(result)
                            + "\nNot retried: this error does not prove that the step did not run.");
                    break;
                }
                if (attempt < retries) {
                    Thread.sleep(200);
                }
            }
            boolean failedStep = result == null || Boolean.TRUE.equals(result.get("isError"));
            if (failedStep) {
                failed++;
                String detail = result == null ? "no result" : secrets.replace(Results.textOf(result));
                failures.append("  step ").append(i + 1).append(' ').append(tool).append(": ").append(detail).append('\n');
                Map<String, Object> failure = new LinkedHashMap<>();
                failure.put("step", i + 1);
                failure.put("tool", tool);
                failure.put("message", detail);
                failureDetails.add(failure);
                report.append("      <testcase name=\"step ").append(i + 1).append(' ').append(xml(tool))
                        .append("\" classname=\"swingpilot\"><failure message=\"").append(xml(detail))
                        .append("\"/></testcase>\n");
                if (screenshotOnFailure) {
                    saveFailureScreenshot(args, "swingpilot/failure-step-" + (i + 1) + ".png", EndpointClient.baseUrl(args.get("port")));
                }
                if (stopOnError) {
                    break;
                }
            } else {
                passed++;
                report.append("      <testcase name=\"step ").append(i + 1).append(' ').append(xml(tool))
                        .append("\" classname=\"swingpilot\"/>\n");
            }
            if (i < steps.size() - 1 && delayMs > 0) {
                Thread.sleep(delayMs);
            }
        }
        long duration = System.currentTimeMillis() - started;
        String junitReport = Results.str(a.get("junitReport"));
        if (junitReport != null && !junitReport.isBlank()) {
            Path reportPath = ToolPolicy.writablePath(junitReport);
            if (reportPath.getParent() != null) {
                Files.createDirectories(reportPath.getParent());
            }
            String reportXml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                    + "<testsuite name=\"swingpilot\" tests=\"" + (passed + failed) + "\" failures=\"" + failed + "\">\n"
                    + report + "</testsuite>\n";
            Files.writeString(reportPath, reportXml, java.nio.charset.StandardCharsets.UTF_8);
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

    private static boolean boolArg(Map<String, Object> a, String name, boolean def) {
        if (a.get(name) == null) {
            return def;
        }
        Boolean value = Results.bool(a.get(name));
        if (value != null) {
            return value;
        }
        throw new RpcError(-32602, name + " must be true or false");
    }

    /** Rejects malformed steps before the first one runs, also for dryRun and listSteps. */
    private static void validateSteps(List<?> steps) {
        for (int i = 0; i < steps.size(); i++) {
            if (!(steps.get(i) instanceof Map)) {
                throw new RpcError(-32602, "Invalid plan: step " + (i + 1) + " must be an object");
            }
            Map<?, ?> step = (Map<?, ?>) steps.get(i);
            if (!(step.get("tool") instanceof String) || ((String) step.get("tool")).isBlank()) {
                throw new RpcError(-32602, "Invalid plan: step " + (i + 1) + " has no tool name");
            }
            if (step.get("args") != null && !(step.get("args") instanceof Map)) {
                throw new RpcError(-32602, "Invalid plan: args of step " + (i + 1) + " must be an object");
            }
        }
    }

    /** Values that agents up to 0.3.0 clamped and newer ones reject; found here, no step has run yet. */
    private static String exceededLimits(List<?> steps) {
        for (int i = 0; i < steps.size(); i++) {
            Map<?, ?> step = (Map<?, ?>) steps.get(i);
            Map<String, Object> args = step.get("args") == null ? Map.of() : Results.asMap(step.get("args"));
            String tool = String.valueOf(step.get("tool"));
            boolean exec = "swing_exec".equals(tool);
            Map<String, Object> values = exec && args.get("args") instanceof Map ? Results.asMap(args.get("args")) : args;
            String op = String.valueOf(args.get(exec ? "op" : "action"));
            boolean clicks = "swing_click".equals(tool) || "swing_table".equals(tool) && "click".equals(op)
                    || exec && List.of("click", "tableClick").contains(op);
            String problem = clicks ? outside(values, "clicks", 1, 3) : null;
            if (problem == null && BatchTools.changesUi(tool, args)) {
                problem = outside(values, "settleMs", Double.NEGATIVE_INFINITY, 10_000);
            }
            if (problem != null) {
                return "step " + (i + 1) + " (" + tool + ") has " + problem + ". Up to version 0.3.0 such a value was "
                        + "silently limited; it is an error now. Correct it in the plan.";
            }
        }
        return null;
    }

    private static String outside(Map<String, Object> args, String name, double min, double max) {
        double value;
        try {
            value = Double.parseDouble(String.valueOf(args.get(name)).trim());
        } catch (NumberFormatException e) {
            return null; // absent, a variable, or malformed, which the endpoint reports
        }
        if (value >= min && value <= max) {
            return null;
        }
        return name + "=" + SecretText.textOf(value) + ", but " + (value > max ? "at most " + (int) max : "at least " + (int) min)
                + " is allowed";
    }

    /** Variable name per value: the secrets of the plan and the variables in steps marked sensitive. */
    private static Map<String, String> secretValues(Map<String, Object> plan, List<?> steps, Map<String, Object> variables) {
        Set<String> names = new LinkedHashSet<>();
        if (plan.get("secrets") instanceof List) {
            for (Object secret : (List<?>) plan.get("secrets")) {
                names.add(String.valueOf(secret));
            }
        }
        collectSensitive(steps, names);
        Map<String, String> values = new LinkedHashMap<>();
        for (String name : names) {
            if (variables.get(name) != null) {
                values.putIfAbsent(String.valueOf(variables.get(name)), name);
            }
        }
        return values;
    }

    private static void collectSensitive(Object value, Set<String> names) {
        if (value instanceof Map) {
            Map<?, ?> map = (Map<?, ?>) value;
            if (Boolean.TRUE.equals(Results.bool(map.get("sensitive")))) {
                collectUnknownPlaceholders(map.get("text"), Set.of(), names);
                collectUnknownPlaceholders(map.get("value"), Set.of(), names);
            }
            for (Object nested : map.values()) {
                collectSensitive(nested, names);
            }
        } else if (value instanceof List) {
            for (Object nested : (List<?>) value) {
                collectSensitive(nested, names);
            }
        }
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
            byte[] png = failureScreenshot(args, base);
            Path path = ToolPolicy.writablePath(file);
            if (path.getParent() != null) {
                Files.createDirectories(path.getParent());
            }
            Files.write(path, png);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt(); // the next sleep ends the cancelled replay
        } catch (Exception ignored) {
            // A failed screenshot must not hide the original replay failure.
        }
    }

    /** The component of the failed step; if it is gone, its window; if that is gone too, the focused window. */
    private static byte[] failureScreenshot(Map<String, Object> args, String base) throws Exception {
        HttpFailure failure = null;
        for (Map<String, Object> target : new LinkedHashSet<>(List.of(ToolHandlers.withSelector(args, "window"),
                ToolHandlers.pick(args, "window"), Map.<String, Object>of()))) {
            try {
                return ImageTools.capture(target, base);
            } catch (HttpFailure e) {
                failure = e;
            }
        }
        throw failure;
    }

    /** Escapes an attribute value; control characters are not allowed in XML 1.0, not even escaped. */
    private static String xml(String value) {
        return value == null ? "" : value.replaceAll("[\\x00-\\x08\\x0B\\x0C\\x0E-\\x1F]", "?").replace("&", "&amp;").replace("<", "&lt;")
                .replace(">", "&gt;").replace("\"", "&quot;");
    }
}
