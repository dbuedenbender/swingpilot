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

import java.io.IOException;
import java.net.ConnectException;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Client side of a recording that the application makes of its user ({@code /record/*}). The application keeps the
 * steps until it gets {@code /record/discard}, and this object keeps the fetched plan until it was delivered, so a
 * lost answer or a path that cannot be written does not lose the recording.
 */
final class UserRecording {

    private static final Pattern VARIABLE = Pattern.compile("\\$\\{[^}]+\\}");
    private static final int SHOWN_ENTRIES = 3;

    /** A delivered recording whose /record/discard failed; it would block the next start with a conflict. */
    private static UserRecording unacknowledged;

    private final String base;
    private final String id;
    private final String name;
    private Map<String, Object> plan;
    private boolean over;

    private UserRecording(String base, Map<String, Object> status) throws IOException {
        this.base = base;
        this.id = Results.str(status.get("recordingId"));
        this.name = status.get("name") == null ? "recording" : String.valueOf(status.get("name"));
        if (id == null || id.isBlank()) {
            throw new IOException("unexpected /record answer without a recordingId");
        }
    }

    static UserRecording start(Object name, String base) throws Exception {
        UserRecording leftover = unacknowledged;
        if (leftover != null && leftover.base.equals(base)) {
            leftover.acknowledge();
        }
        Map<String, Object> args = new LinkedHashMap<>();
        if (name != null && !String.valueOf(name).isBlank()) {
            args.put("name", name);
        }
        return new UserRecording(base, parse(EndpointClient.post("/record/start", args, base)));
    }

    /** The recording the application has now, or null when it has none. */
    static UserRecording adopt(String base) throws Exception {
        Map<String, Object> status = parse(EndpointClient.get("/record/status", Map.of(), base));
        return "idle".equals(status.get("status")) ? null : new UserRecording(base, status);
    }

    static String startProblem(HttpFailure e, String base) {
        if (isUnknownEndpoint(e)) {
            return "The SwingPilot agent in the application at " + base + " is too old for source=user. Update "
                    + "swingpilot-agent.jar there, or record your own tool calls with source=agent. (" + e.getMessage() + ")";
        }
        switch (String.valueOf(e.code)) {
            case "READ_ONLY":
                return e.getMessage() + ". Recording user input is not possible while the endpoint is read-only.";
            case "FORBIDDEN":
                return e.getMessage() + ". The application does not allow recording user input (an operator can switch "
                        + "it off with swingpilot.recorder=false).";
            case "CONFLICT":
                return e.getMessage() + ". The application already has a recording: swing_record_stop fetches it, "
                        + "swing_record_discard drops it.";
            case "EDT_TIMEOUT":
                return e.getMessage() + ". The recording may start later; swing_record_stop or swing_record_discard "
                        + "takes it over.";
            default:
                return e.getMessage();
        }
    }

    String base() {
        return base;
    }

    String name() {
        return name;
    }

    /** True when there is nothing left to stop: the plan was delivered or the application lost the recording. */
    boolean isOver() {
        return over;
    }

    /** {@code pause} or {@code resume}. */
    void change(String action) throws Exception {
        if (plan != null) {
            throw new ToolError("The recording has already stopped. Call swing_record_stop to get its plan or "
                    + "swing_record_discard to drop it.");
        }
        post(action);
    }

    Map<String, Object> stop(Map<String, Object> a, String note) throws Exception {
        if (plan == null) {
            try {
                plan = toPlan(parse(post("stop")));
            } catch (HttpFailure e) {
                if ("CONFLICT".equals(e.code)) {
                    over = true;
                    return Results.toolError(e.getMessage() + ". The app at " + base + " no longer has the recording '"
                            + name + "'; it was restarted, or another client ended the recording.");
                }
                return kept(e.getMessage());
            } catch (ConnectException e) {
                return kept("Cannot reach the app at " + base);
            } catch (IOException e) {
                return kept("I/O error talking to " + base + ": " + e);
            }
        }
        if (a.get("name") != null && !String.valueOf(a.get("name")).isBlank()) {
            plan.put("name", String.valueOf(a.get("name")));
        }
        String json = Json.write(plan);
        String file = Results.str(a.get("file"));
        boolean toFile = file != null && !file.isBlank();
        String target = "";
        if (toFile) {
            try {
                Path path = ToolPolicy.writablePath(file);
                Plan.write(path, json);
                target = " written to " + path.toAbsolutePath();
            } catch (ToolError e) {
                return kept(e.getMessage());
            } catch (IOException | RuntimeException e) {
                return kept("Cannot write '" + file + "': " + e);
            }
        }
        try {
            acknowledge();
        } catch (InterruptedException e) {
            if (!toFile) {
                throw e; // cancelled: nobody gets this answer, so the plan stays for the next call
            }
            Thread.currentThread().interrupt();
        }
        over = true;
        String summary = note + "Recording '" + plan.get("name") + "' stopped: " + list(plan.get("steps")).size()
                + " step(s)" + target + hints();
        if (toFile) {
            return Results.text(summary);
        }
        return Map.of("content", List.of(Map.of("type", "text", "text", json), Map.of("type", "text", "text", summary)));
    }

    /** Drops the recording; throws when the application may still be recording. */
    String discard() throws Exception {
        if (plan != null) {
            acknowledge();
            return "Recording '" + name + "' discarded: " + list(plan.get("steps")).size() + " captured step(s) dropped.";
        }
        try {
            Object count = parse(post("discard")).get("discardedSteps");
            return "Recording '" + name + "' discarded: " + (count == null ? 0 : count) + " captured step(s) dropped.";
        } catch (HttpFailure e) {
            if (!"CONFLICT".equals(e.code) && !isUnknownEndpoint(e)) {
                throw e;
            }
            return "The app at " + base + " no longer has the recording '" + name + "' (" + e.getMessage() + ").";
        } catch (ConnectException e) {
            return "Recording '" + name + "' dropped here, but the app at " + base + " cannot be reached. If it is still "
                    + "running, it still records: call swing_record_discard again once it answers.";
        }
    }

    private String post(String action) throws Exception {
        return EndpointClient.post("/record/" + action, Map.of("recordingId", id), base);
    }

    /** Tells the application that the plan has arrived. A failure is remembered and repeated before the next start. */
    private void acknowledge() throws InterruptedException {
        unacknowledged = this;
        try {
            post("discard");
            unacknowledged = null;
        } catch (InterruptedException e) {
            throw e;
        } catch (HttpFailure e) {
            if ("CONFLICT".equals(e.code)) {
                unacknowledged = null;
            }
        } catch (Exception ignored) {
            // the plan is safe; the application only keeps its copy longer
        }
    }

    private static Map<String, Object> kept(String problem) {
        return Results.toolError(problem + ". The recording is kept: call swing_record_stop again (with another file if "
                + "the path was the problem), or swing_record_discard to drop it.");
    }

    private Map<String, Object> toPlan(Map<String, Object> result) throws IOException {
        if (!(result.get("steps") instanceof List)) {
            throw new IOException("unexpected /record/stop answer without steps");
        }
        List<Object> steps = new ArrayList<>();
        List<Object> skipped = new ArrayList<>(list(result.get("skipped")));
        /* New 1-based position of each received step, 0 for one that was left out. */
        List<Integer> positions = new ArrayList<>();
        for (Object raw : list(result.get("steps"))) {
            String problem = problem(raw);
            if (problem == null) {
                steps.add(raw);
            } else {
                Map<String, Object> entry = new LinkedHashMap<>();
                entry.put("action", "internal");
                entry.put("reason", problem);
                skipped.add(entry);
            }
            positions.add(problem == null ? steps.size() : 0);
        }
        List<Object> warnings = new ArrayList<>();
        for (Object raw : list(result.get("warnings"))) {
            Object step = raw instanceof Map ? ((Map<?, ?>) raw).get("step") : null;
            if (step instanceof Number) {
                int received = ((Number) step).intValue();
                int position = received >= 1 && received <= positions.size() ? positions.get(received - 1) : 0;
                Map<String, Object> warning = new LinkedHashMap<>(Results.asMap(raw));
                if (position > 0) {
                    warning.put("step", position);
                } else {
                    warning.remove("step");
                }
                warnings.add(warning);
            } else {
                warnings.add(raw);
            }
        }
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("swingpilot", SwingPilotMcpServer.VERSION);
        p.put("planVersion", Plan.VERSION);
        p.put("name", name);
        p.put("createdAt", result.get("startedAt") == null ? Instant.now().toString() : result.get("startedAt"));
        p.put("source", "user");
        putIfFilled(p, "secrets", list(result.get("secrets")));
        putIfFilled(p, "skipped", skipped);
        putIfFilled(p, "warnings", warnings);
        if (result.get("droppedSteps") instanceof Number && ((Number) result.get("droppedSteps")).longValue() > 0) {
            p.put("droppedSteps", result.get("droppedSteps"));
        }
        p.put("steps", steps);
        return p;
    }

    /** Why a received step cannot be part of a plan, or null. Never quotes argument values. */
    private static String problem(Object raw) {
        Map<?, ?> step = raw instanceof Map ? (Map<?, ?>) raw : Map.of();
        Object tool = step.get("tool");
        if (!(tool instanceof String) || !ToolCatalog.isRecorded((String) tool)) {
            return "step with the unknown tool " + tool;
        }
        if (!(step.get("args") instanceof Map)) {
            return tool + " step without arguments";
        }
        Map<?, ?> args = (Map<?, ?>) step.get("args");
        if (Boolean.TRUE.equals(args.get("sensitive"))) {
            for (String key : new String[] {"text", "value"}) {
                String text = Results.str(args.get(key));
                if (text != null && !text.isEmpty() && !VARIABLE.matcher(text).matches()) {
                    return tool + " step with a secret that is not a variable";
                }
            }
        }
        return null;
    }

    private String hints() {
        StringBuilder sb = new StringBuilder(".");
        List<?> secrets = list(plan.get("secrets"));
        if (!secrets.isEmpty()) {
            sb.append(" Secrets are not stored; the plan uses variables instead:");
            for (Object secret : secrets) {
                sb.append(" ${").append(secret).append('}');
            }
            sb.append(". Pass the values on replay (swing_replay variables or --var ").append(secrets.get(0)).append("=...).");
        }
        if (plan.get("droppedSteps") != null) {
            sb.append(" The plan is incomplete: ").append(plan.get("droppedSteps"))
                    .append(" step(s) after the recording limit were dropped.");
        }
        entries(sb, "not recorded", list(plan.get("skipped")));
        entries(sb, "warning(s)", list(plan.get("warnings")));
        return sb.append(" The plan contains ordinary text as typed and table values, which can be personal data.").toString();
    }

    static void entries(StringBuilder sb, String label, List<?> entries) {
        if (entries.isEmpty()) {
            return;
        }
        sb.append(' ').append(entries.size()).append(' ').append(label).append(": ");
        for (int i = 0; i < Math.min(SHOWN_ENTRIES, entries.size()); i++) {
            Map<?, ?> entry = entries.get(i) instanceof Map ? (Map<?, ?>) entries.get(i) : Map.of();
            sb.append(i == 0 ? "" : "; ").append(entry.get("action"));
            if (entry.get("target") != null) {
                sb.append(' ').append(entry.get("target"));
            }
            sb.append(": ").append(entry.get("reason"));
        }
        sb.append(entries.size() > SHOWN_ENTRIES ? "; ... (all are in the plan)." : ".");
    }

    private static void putIfFilled(Map<String, Object> target, String key, List<?> values) {
        if (!values.isEmpty()) {
            target.put(key, values);
        }
    }

    private static List<?> list(Object value) {
        return value instanceof List ? (List<?>) value : List.of();
    }

    private static boolean isUnknownEndpoint(HttpFailure e) {
        return e.status == 404 && (e.code == null || "UNKNOWN_ENDPOINT".equals(e.code));
    }

    /** An IOException for anything but a JSON object: the caller treats it like a lost answer. */
    private static Map<String, Object> parse(String body) throws IOException {
        Object parsed;
        try {
            parsed = Json.parse(body);
        } catch (Json.ParseException e) {
            throw new IOException("unexpected /record answer, not valid JSON", e);
        }
        if (!(parsed instanceof Map)) {
            throw new IOException("unexpected /record answer, not a JSON object");
        }
        return Results.asMap(parsed);
    }
}
