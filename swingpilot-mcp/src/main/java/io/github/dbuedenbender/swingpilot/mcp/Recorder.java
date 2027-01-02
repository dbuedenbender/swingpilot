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

import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

/** Records passing tool calls as a replayable plan and keeps password values out of it. */
final class Recorder {

    /**
     * Recording state. The stdio loop handles one request at a time, so no locking is needed.
     * {@code recording == null} means "not recording".
     */
    private static List<Object> recording;
    private static String recordingName;
    private static String recordingStartedAt;
    private static boolean recordingReturnPlan;
    /** Variable name per JPasswordField and typed text (node ref + NUL + text) that the recording replaced. */
    private static Map<String, String> secrets;

    /** Arguments that carry the text an action puts into its target node. */
    private static final List<String> TEXT_ARGS = List.of("text", "value");

    private Recorder() {
    }

    static boolean isRecording() {
        return recording != null;
    }

    static Map<String, Object> startRecording(Map<String, Object> a) {
        if (recording != null) {
            return Results.toolError("Already recording '" + recordingName + "'. Call swing_record_stop first.");
        }
        Object name = a.get("name");
        recording = new ArrayList<>();
        secrets = new LinkedHashMap<>();
        recordingName = name == null || String.valueOf(name).isBlank() ? "recording" : String.valueOf(name);
        recordingStartedAt = Instant.now().toString();
        recordingReturnPlan = Boolean.TRUE.equals(a.get("returnPlan"));
        return Results.text("Recording '" + recordingName + "' started. Mutating tools and passing swing_assert calls are "
                + "captured; swing_record_stop returns or writes the JSON plan.");
    }

    static Map<String, Object> stopRecording(Map<String, Object> a) throws Exception {
        if (recording == null) {
            return Results.toolError("Not recording. Call swing_record_start first.");
        }
        List<Object> steps = recording;
        boolean returnPlan = recordingReturnPlan || Boolean.TRUE.equals(a.get("returnPlan"));
        recording = null;
        recordingReturnPlan = false;
        Map<String, Object> plan = new LinkedHashMap<>();
        plan.put("swingpilot", SwingPilotMcpServer.VERSION);
        plan.put("planVersion", Plan.VERSION);
        plan.put("name", recordingName);
        plan.put("createdAt", recordingStartedAt);
        if (returnPlan) {
            plan.put(Plan.RETURN_PLAN, Boolean.TRUE);
        }
        List<String> secretNames = new ArrayList<>(new LinkedHashSet<>(secrets.values()));
        secrets = null; // its keys hold the typed passwords
        if (!secretNames.isEmpty()) {
            plan.put("secrets", secretNames);
        }
        plan.put("steps", steps);
        Object override = a.get("name");
        if (override != null && !String.valueOf(override).isBlank()) {
            plan.put("name", String.valueOf(override));
        }
        String json = Json.write(plan);
        Object file = a.get("file");
        if (file == null || String.valueOf(file).isBlank()) {
            return Results.text(json);
        }
        Path path = ToolPolicy.writablePath(String.valueOf(file));
        Plan.write(path, json);
        return Results.text("Recording '" + plan.get("name") + "' stopped: " + steps.size()
                + " step(s) written to " + path.toAbsolutePath() + secretsHint(secretNames));
    }

    private static String secretsHint(List<String> names) {
        if (names.isEmpty()) {
            return "";
        }
        return ". Text typed into password fields is not stored; the plan uses ${" + String.join("}, ${", names)
                + "} instead. Pass the values on replay (swing_replay variables, or on the command line --var-env "
                + names.get(0) + "=ENVIRONMENT_VARIABLE or --var-file " + names.get(0) + "=PATH).";
    }

    static void recordStep(String tool, Map<String, Object> args, Map<String, Object> result) {
        if (recording == null || Boolean.TRUE.equals(result.get("isError")) || !ToolCatalog.isRecorded(tool)) {
            return;
        }
        Map<String, Object> recorded = InputModes.withDefaults(tool, copyArgs(args));
        Map<?, ?> node = resultNode(result);
        Map<?, ?> passwordField = node != null && Boolean.TRUE.equals(node.get("redacted")) ? node : null;
        if (passwordField != null) {
            redact(recorded, "${" + secretName(passwordField, firstText(recorded)) + "}");
        } else if (Boolean.TRUE.equals(recorded.get("sensitive")) && firstText(recorded) != null) {
            // Custom password widgets are not JPasswordField; the caller can mark the value sensitive explicitly.
            redact(recorded, "${" + secretName(null, firstText(recorded)) + "}");
        }
        preferFieldSelector(recorded, node);
        Map<String, Object> step = new LinkedHashMap<>();
        step.put("tool", tool);
        step.put("args", recorded);
        recording.add(step);
    }

    /**
     * The target node of an action result. The endpoint marks password fields as {@code redacted} and never
     * returns their text; actions also carry the Java field and class of the target when there is one.
     */
    private static Map<?, ?> resultNode(Map<String, Object> result) {
        Object body;
        try {
            body = Json.parse(Results.textOf(result));
        } catch (RuntimeException e) {
            return null; // not every tool answers with JSON
        }
        Object node = body instanceof Map ? ((Map<?, ?>) body).get("node") : null;
        return node instanceof Map ? (Map<?, ?>) node : null;
    }

    /**
     * Plans prefer the Java field of an unnamed component over a positional ref or a label that may change.
     * Components with a name keep the selector the caller used.
     */
    @SuppressWarnings("unchecked")
    private static void preferFieldSelector(Map<String, Object> args, Map<?, ?> node) {
        if (node != null) {
            Object name = node.get("name");
            boolean unnamed = name == null || String.valueOf(name).trim().isEmpty();
            if (unnamed) {
                Object current = args.get("selector");
                if (current instanceof String && !String.valueOf(current).trim().startsWith("field=")) {
                    String fieldSelector = fieldSelector(node);
                    if (fieldSelector != null) {
                        args.put("selector", fieldSelector);
                    }
                }
            }
        }
        if (args.get("args") instanceof Map) {
            Map<String, Object> nested = new LinkedHashMap<>((Map<String, Object>) args.get("args"));
            preferFieldSelector(nested, node);
            args.put("args", nested);
        }
    }

    private static String fieldSelector(Map<?, ?> node) {
        Object field = node.get("field");
        if (field == null || String.valueOf(field).trim().isEmpty()) {
            return null;
        }
        String name = String.valueOf(field).trim();
        Object type = node.get("fieldClass");
        if (type != null && !String.valueOf(type).trim().isEmpty()) {
            return "field=" + String.valueOf(type).trim() + "." + name;
        }
        return "field=" + name;
    }

    /** swing_exec carries the operation arguments in a nested {@code args} object. */
    @SuppressWarnings("unchecked")
    private static void redact(Map<String, Object> args, String placeholder) {
        for (String key : TEXT_ARGS) {
            if (args.get(key) != null) {
                args.put(key, placeholder);
            }
        }
        if (args.get("args") instanceof Map) {
            Map<String, Object> nested = new LinkedHashMap<>((Map<String, Object>) args.get("args"));
            redact(nested, placeholder);
            args.put("args", nested);
        }
    }

    private static String firstText(Map<String, Object> args) {
        for (String key : TEXT_ARGS) {
            if (args.get(key) != null) {
                return String.valueOf(args.get(key));
            }
        }
        return args.get("args") instanceof Map ? firstText(Results.asMap(args.get("args"))) : null;
    }

    /**
     * One variable per field and text: the field's component name ({@code getName()}) where that is a usable
     * name, otherwise password; a second, different text gets password2 and so on, so a replay types what was
     * typed.
     */
    private static String secretName(Map<?, ?> node, String text) {
        String key = (node == null ? "sensitive" : node.get("ref")) + "\u0000" + text;
        String known = secrets.get(key);
        if (known != null) {
            return known;
        }
        Object id = node == null ? null : node.get("name");
        String base = id != null && String.valueOf(id).matches("[A-Za-z0-9_.-]+") ? String.valueOf(id) : "password";
        String name = base;
        for (int n = 2; secrets.containsValue(name); n++) {
            name = base + n;
        }
        secrets.put(key, name);
        return name;
    }

    static void recordAssert(Map<String, Object> args) {
        if (recording == null) {
            return;
        }
        Map<String, Object> step = new LinkedHashMap<>();
        step.put("tool", "swing_assert");
        step.put("args", copyArgs(args));
        recording.add(step);
    }

    /** Recorded plans must be portable, so the target port is not part of the plan. */
    private static Map<String, Object> copyArgs(Map<String, Object> args) {
        Map<String, Object> copy = new LinkedHashMap<>(args);
        copy.remove("port");
        return copy;
    }
}
