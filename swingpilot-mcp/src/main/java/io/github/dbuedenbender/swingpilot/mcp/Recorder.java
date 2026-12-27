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
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Records passing tool calls as a replayable plan and keeps password values out of it. */
final class Recorder {

    /**
     * Recording state, read by the reader thread while workers record; reads that overlap a start may record in parallel.
     * {@code recording == null} means "not recording".
     */
    private static volatile List<Object> recording;
    private static String recordingName;
    private static String recordingStartedAt;
    /** Variable name per JPasswordField and typed text (node ref + NUL + text) that the recording replaced. */
    private static Map<String, String> secrets;
    /** The keys that are going into a password field right now, or null. */
    private static KeyRun keyRun;
    /** What the plan holds instead of the input ({@code warnings}) and what it does not hold ({@code skipped}). */
    private static List<Object> warnings;
    private static List<Object> skipped;

    /** Arguments that carry the text an action puts into its target node. */
    private static final List<String> TEXT_ARGS = List.of("text", "value");

    /** Keys that enter no character. With an open run, {@link #EDIT_KEYS} only change what the variable stands for. */
    private static final Set<String> EDIT_KEYS = Set.of("BACK_SPACE", "DELETE", "LEFT", "RIGHT", "HOME", "END",
            "KP_LEFT", "KP_RIGHT");
    private static final Set<String> COMMAND_KEYS = Set.of("ENTER", "TAB", "ESCAPE", "UP", "DOWN", "KP_UP", "KP_DOWN",
            "PAGE_UP", "PAGE_DOWN", "INSERT", "SHIFT", "CONTROL", "ALT", "ALT_GRAPH", "META", "WINDOWS", "CONTEXT_MENU",
            "CAPS_LOCK", "NUM_LOCK", "SCROLL_LOCK", "PAUSE", "PRINTSCREEN", "CANCEL", "CLEAR", "HELP", "COPY", "CUT",
            "PASTE", "UNDO", "AGAIN", "FIND", "PROPS", "STOP", "BEGIN");

    /** The aliases of the agent, see InputOps.keyStroke and InputOps.modifiers. */
    private static final Map<String, String> KEY_NAMES = Map.ofEntries(Map.entry("ESC", "ESCAPE"),
            Map.entry("RETURN", "ENTER"), Map.entry("DEL", "DELETE"), Map.entry("INS", "INSERT"),
            Map.entry("BACKSPACE", "BACK_SPACE"), Map.entry("PGUP", "PAGE_UP"), Map.entry("PAGEUP", "PAGE_UP"),
            Map.entry("PGDN", "PAGE_DOWN"), Map.entry("PAGEDOWN", "PAGE_DOWN"), Map.entry("ARROW_UP", "UP"),
            Map.entry("ARROW_DOWN", "DOWN"), Map.entry("ARROW_LEFT", "LEFT"), Map.entry("ARROW_RIGHT", "RIGHT"));
    private static final Map<String, String> MODIFIER_NAMES = Map.of("CONTROL", "ctrl", "CMD", "meta", "COMMAND", "meta",
            "WIN", "meta", "ALTGR", "altGraph", "ALT_GRAPH", "altGraph");

    private Recorder() {
    }

    /** Consecutive keys for one password field; the plan gets one swing_type step with a variable for them. */
    private static final class KeyRun {
        final Map<?, ?> node;
        final Map<String, Object> args;
        final StringBuilder typed = new StringBuilder();
        /** True when a key was meant as a character whose value is not known here, such as SHIFT+1. */
        boolean incomplete;

        KeyRun(Map<?, ?> node, Map<String, Object> args) {
            this.node = node;
            this.args = args;
        }
    }

    static boolean isRecording() {
        return recording != null;
    }

    static Map<String, Object> startRecording(Map<String, Object> a) {
        if (recording != null) {
            return Results.toolError("Already recording '" + recordingName + "'. Call swing_record_stop first.");
        }
        Object name = a.get("name");
        recording = Collections.synchronizedList(new ArrayList<>());
        secrets = new LinkedHashMap<>();
        keyRun = null;
        warnings = new ArrayList<>();
        skipped = new ArrayList<>();
        recordingName = name == null || String.valueOf(name).isBlank() ? "recording" : String.valueOf(name);
        recordingStartedAt = Instant.now().toString();
        return Results.text("Recording '" + recordingName + "' started. Mutating tools and passing swing_assert calls are "
                + "captured; swing_record_stop returns or writes the JSON plan.");
    }

    static Map<String, Object> stopRecording(Map<String, Object> a) throws Exception {
        if (recording == null) {
            return Results.toolError("Not recording. Call swing_record_start first.");
        }
        closeKeyRun();
        List<Object> steps = withoutSecrets(recording);
        Map<String, Object> plan = new LinkedHashMap<>();
        plan.put("swingpilot", SwingPilotMcpServer.VERSION);
        plan.put("planVersion", Plan.VERSION);
        plan.put("name", recordingName);
        plan.put("createdAt", recordingStartedAt);
        List<String> secretNames = new ArrayList<>(new LinkedHashSet<>(secrets.values()));
        if (!secretNames.isEmpty()) {
            plan.put("secrets", secretNames);
        }
        if (!skipped.isEmpty()) {
            plan.put("skipped", skipped);
        }
        if (!warnings.isEmpty()) {
            plan.put("warnings", warnings);
        }
        plan.put("steps", steps);
        Object override = a.get("name");
        if (override != null && !String.valueOf(override).isBlank()) {
            plan.put("name", String.valueOf(override));
        }
        String json = Json.write(plan);
        String notes = notes();
        Object file = a.get("file");
        if (file == null || String.valueOf(file).isBlank()) {
            discard();
            return notes.isEmpty() ? Results.text(json) : Map.of("content", List.of(Map.of("type", "text", "text", json),
                    Map.of("type", "text", "text", "Recording '" + plan.get("name") + "' stopped: " + steps.size()
                            + " step(s)" + secretsHint(secretNames) + notes)));
        }
        // a forbidden path or an I/O error keeps the recording, so the caller can stop again with another file
        Path path = ToolPolicy.writablePath(String.valueOf(file));
        Plan.write(path, json);
        discard();
        return Results.text("Recording '" + plan.get("name") + "' stopped: " + steps.size()
                + " step(s) written to " + path.toAbsolutePath() + secretsHint(secretNames) + notes);
    }

    /** Drops the recording and returns the number of its steps. */
    static int discard() {
        int count = recording == null ? 0 : recording.size();
        recording = null;
        secrets = null;
        keyRun = null;
        warnings = null;
        skipped = null;
        return count;
    }

    /** A value can be in any step, also in one recorded before it was typed as a secret. */
    private static List<Object> withoutSecrets(List<Object> steps) {
        Map<String, String> variables = new LinkedHashMap<>();
        for (Map.Entry<String, String> e : secrets.entrySet()) {
            variables.putIfAbsent(e.getKey().substring(e.getKey().indexOf('\0') + 1), e.getValue());
        }
        SecretText known = SecretText.forPlan(variables);
        List<Object> clean = new ArrayList<>();
        for (Object raw : new ArrayList<>(steps)) {
            Map<String, Object> step = new LinkedHashMap<>(Results.asMap(raw));
            step.put("args", known.replaceArgs(Results.asMap(step.get("args"))));
            clean.add(step);
        }
        return clean;
    }

    private static String notes() {
        StringBuilder sb = new StringBuilder();
        UserRecording.entries(sb, "not recorded", skipped);
        UserRecording.entries(sb, "warning(s)", warnings);
        return sb.toString();
    }

    private static String secretsHint(List<String> names) {
        if (names.isEmpty()) {
            return "";
        }
        return ". Text typed into password fields is not stored; the plan uses ${" + String.join("}, ${", names)
                + "} instead. Pass the values on replay (swing_replay variables or --var " + names.get(0) + "=...).";
    }

    static void recordStep(String tool, Map<String, Object> args, Map<String, Object> result) {
        if (recording == null || RecordingSession.isPaused() || Boolean.TRUE.equals(result.get("isError")) || !ToolCatalog.isRecorded(tool)) {
            return;
        }
        Map<String, Object> recorded = copyArgs(args);
        Map<?, ?> body = bodyOf(result);
        if (recordPasswordKey(tool, recorded, body)) {
            return;
        }
        closeKeyRun();
        Map<?, ?> passwordField = passwordFieldOf(body);
        String text = firstText(recorded);
        if (text == null || text.isEmpty()) {
            // a click on a password field, or clearing it, has nothing to hide
        } else if (passwordField != null) {
            redact(recorded, "${" + secretName(passwordField, text) + "}");
        } else if (sensitive(recorded) || Boolean.TRUE.equals(body.get("redacted"))
                || mayBePassword(tool, recorded, body)) {
            // Custom password widgets are not JPasswordField; the caller can mark the value sensitive explicitly.
            // An edit of a password cell that opened a dialog answers without a node, but with redacted=true.
            redact(recorded, "${" + secretName(null, text) + "}");
        }
        Map<String, Object> step = new LinkedHashMap<>();
        step.put("tool", tool);
        step.put("args", recorded);
        recording.add(step);
    }

    /** Handles a key that belongs to a password; false when the call can be recorded as it is. */
    private static boolean recordPasswordKey(String tool, Map<String, Object> args, Map<?, ?> body) {
        boolean exec = "swing_exec".equals(tool);
        if (!"swing_press_key".equals(tool) && !"swing_hotkey".equals(tool)
                && !(exec && List.of("pressKey", "hotkey").contains(String.valueOf(args.get("op"))))) {
            return false;
        }
        String target = Results.str(body.get("target"));
        Map<?, ?> field = passwordFieldOf(body);
        if (field == null && target != null && target.matches(".*JPasswordField\\[\\d+\\]")) {
            field = Map.of("ref", target); // agents up to 0.3.0 do not mark the answer
        }
        // a key that still waits: agents up to 0.3.0 leave out redacted, newer ones say true
        boolean unknown = field == null && target == null && "pending".equals(body.get("status"))
                && !Boolean.FALSE.equals(body.get("redacted"));
        if (field == null && !unknown && !Boolean.TRUE.equals(body.get("redacted"))) {
            return false;
        }
        String stroke = body.get("key") != null ? String.valueOf(body.get("key"))
                : stroke(exec && args.get("args") instanceof Map ? Results.asMap(args.get("args")) : args);
        String key = stroke.substring(stroke.lastIndexOf(' ') + 1);
        List<String> modifiers = List.of(stroke.split(" "));
        boolean ctrl = modifiers.contains("ctrl");
        boolean alt = modifiers.contains("alt");
        // CTRL+ALT is AltGr on Windows
        boolean altGraph = modifiers.contains("altGraph") || ctrl && alt;
        boolean command = !altGraph && (ctrl || alt || modifiers.contains("meta"));
        boolean edits = EDIT_KEYS.contains(key) || ctrl && !alt && key.equals("A");
        if (edits) {
            return field != null && editKeyRun(field, key);
        }
        if (command || COMMAND_KEYS.contains(key) || key.matches("F\\d+")) {
            return false;
        }
        if (field == null) {
            closeKeyRun();
            if (unknown) {
                skipKey(tool, Results.str(args.get("selector")), "the application was busy, so it is not known whether the "
                        + "characters went into a password field; they are left out of the plan. Record the input again with "
                        + "swing_type, with sensitive=true for a secret");
            } else {
                skipKey(tool, target, "characters typed into a password cell are left out of the plan; use swing_table "
                        + "action=edit to record the value as a variable");
            }
            return true;
        }
        if (!continuesKeyRun(field)) {
            closeKeyRun();
            Map<String, Object> source = exec && args.get("args") instanceof Map ? Results.asMap(args.get("args")) : args;
            Map<String, Object> typeArgs = ToolHandlers.withSelector(source);
            if (typeArgs.get("selector") == null) {
                typeArgs.clear();
                typeArgs.put("selector", "ref=" + field.get("ref"));
            }
            Map<String, Object> step = new LinkedHashMap<>();
            step.put("tool", "swing_type");
            step.put("args", typeArgs);
            recording.add(step);
            keyRun = new KeyRun(field, typeArgs);
        }
        String typed = ctrl ? "" : character(key, modifiers.contains("shift"));
        keyRun.typed.append(typed);
        keyRun.incomplete |= typed.isEmpty();
        return true;
    }

    /** The key of a call in the form of the agent's answers, such as {@code ctrl pressed S}. */
    private static String stroke(Map<String, Object> args) {
        String keys = args.get("keys") != null ? String.valueOf(args.get("keys"))
                : (args.get("modifiers") == null ? "" : args.get("modifiers") + "+") + args.get("key");
        String[] parts = keys.trim().toUpperCase(Locale.ROOT).split("[,+\\s]+");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < parts.length - 1; i++) {
            sb.append(MODIFIER_NAMES.getOrDefault(parts[i], parts[i].toLowerCase(Locale.ROOT))).append(' ');
        }
        String key = parts[parts.length - 1].replaceFirst("^VK_", "");
        return sb.append("pressed ").append(KEY_NAMES.getOrDefault(key, key)).toString();
    }

    private static boolean continuesKeyRun(Map<?, ?> field) {
        return keyRun != null && String.valueOf(keyRun.node.get("ref")).equals(String.valueOf(field.get("ref")));
    }

    /** The variable holds the final password, so replaying a correction as well would damage it. */
    private static boolean editKeyRun(Map<?, ?> field, String key) {
        if (!continuesKeyRun(field) || keyRun.typed.length() == 0 && !keyRun.incomplete) {
            return false;
        }
        if (key.equals("BACK_SPACE") && keyRun.typed.length() > 0) {
            keyRun.typed.setLength(keyRun.typed.length() - 1);
        }
        return true;
    }

    /** What the agent types for a key, see InputOps.typedChar; empty when that is not known here. */
    private static String character(String key, boolean shift) {
        if (key.matches("[A-Z]")) {
            return shift ? key : key.toLowerCase(java.util.Locale.ROOT);
        }
        if (key.matches("[0-9]")) {
            return shift ? "" : key;
        }
        if (key.matches("NUMPAD[0-9]")) {
            return key.substring(6);
        }
        switch (key) {
            case "SPACE": return " ";
            case "ADD": return "+";
            case "SUBTRACT": return "-";
            case "MULTIPLY": return "*";
            case "DIVIDE": return "/";
            default: return "";
        }
    }

    private static void closeKeyRun() {
        KeyRun run = keyRun;
        keyRun = null;
        if (run == null) {
            return;
        }
        if (run.typed.length() == 0 && !run.incomplete) {
            recording.remove(recording.size() - 1); // everything was deleted again
            return;
        }
        String variable = SecretText.placeholder(secretName(run.node, run.typed.toString()));
        run.args.put("text", variable);
        Map<String, Object> warning = new LinkedHashMap<>();
        warning.put("step", recording.size());
        warning.put("action", "swing_press_key");
        warning.put("target", run.args.get("selector"));
        warning.put("reason", "keys pressed in a password field are not stored; the plan types " + variable
                + " with swing_type instead, so pass what these keys entered. Corrections, and moves of the caret between the "
                + "keys, are not replayed");
        warnings.add(warning);
    }

    private static void skipKey(String tool, String target, String reason) {
        Map<String, Object> entry = new LinkedHashMap<>();
        entry.put("action", tool);
        if (target != null) {
            entry.put("target", target);
        }
        entry.put("reason", reason);
        if (!skipped.contains(entry)) {
            skipped.add(entry);
        }
    }

    private static Map<?, ?> bodyOf(Map<String, Object> result) {
        try {
            Object body = Json.parse(Results.textOf(result));
            return body instanceof Map ? (Map<?, ?>) body : Map.of();
        } catch (RuntimeException e) {
            return Map.of(); // not every tool answers with JSON
        }
    }

    /**
     * The target node from an action result when it is a JPasswordField; the endpoint marks those as
     * {@code redacted} and never returns their text.
     */
    private static Map<?, ?> passwordFieldOf(Map<?, ?> body) {
        Object node = body.get("node");
        return node instanceof Map && Boolean.TRUE.equals(((Map<?, ?>) node).get("redacted")) ? (Map<?, ?>) node : null;
    }

    /**
     * A {@code pending} answer without {@code node} does not tell what the text went into (older agents, or the
     * event dispatch thread had not started the action), so the text must not reach the plan.
     */
    private static boolean mayBePassword(String tool, Map<String, Object> args, Map<?, ?> body) {
        if (!"pending".equals(body.get("status"))) {
            return false;
        }
        if ("swing_table".equals(tool) && "edit".equalsIgnoreCase(String.valueOf(args.get("action")).trim())
                || "swing_exec".equals(tool) && "tableEdit".equals(String.valueOf(args.get("op")))) {
            // the node is the table; only redacted=false says that the cell is no password cell
            return !Boolean.FALSE.equals(body.get("redacted"));
        }
        if (body.get("node") instanceof Map) {
            return false;
        }
        return "swing_exec".equals(tool) ? List.of("setText", "type", "value", "textAction").contains(String.valueOf(args.get("op")))
                : List.of("swing_set_text", "swing_type", "swing_set_value", "swing_text").contains(tool);
    }

    private static boolean sensitive(Map<String, Object> args) {
        return "true".equalsIgnoreCase(String.valueOf(args.get("sensitive")).trim())
                || args.get("args") instanceof Map && sensitive(Results.asMap(args.get("args")));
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
                return SecretText.textOf(args.get(key));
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
        String base = id != null && String.valueOf(id).matches("[A-Za-z0-9_.-]+")
                && !id.equals(text) ? String.valueOf(id) : "password";
        String name = base;
        for (int n = 2; secrets.containsValue(name); n++) {
            name = base + n;
        }
        secrets.put(key, name);
        return name;
    }

    static void recordAssert(Map<String, Object> args) {
        if (recording == null || RecordingSession.isPaused()) {
            return;
        }
        closeKeyRun();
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
