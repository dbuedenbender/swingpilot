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

import java.util.Locale;
import java.util.Map;

/**
 * The swing_record_* tools. An agent recording lives in {@link Recorder} and captures tool calls in this process;
 * a user recording runs in the application and is handled by {@link UserRecording}. Only one is active at a time.
 */
final class RecordingSession {

    private static final String NOT_RECORDING = "Not recording. Call swing_record_start first.";

    /** The user recording this process started or took over, until its plan is delivered or discarded. */
    private static UserRecording user;
    private static volatile boolean paused;

    private RecordingSession() {
    }

    /** True while an agent recording must ignore tool calls. */
    static boolean isPaused() {
        return paused;
    }

    static synchronized Map<String, Object> start(Map<String, Object> a, String base) throws Exception {
        String source = a.get("source") == null || String.valueOf(a.get("source")).isBlank()
                ? "agent" : String.valueOf(a.get("source")).trim().toLowerCase(Locale.ROOT);
        if (!"agent".equals(source) && !"user".equals(source)) {
            throw new RpcError(-32602, "source must be 'agent' or 'user', not '" + a.get("source") + "'");
        }
        if (user != null) {
            return Results.toolError("Already recording '" + user.name() + "' (source=user). Call swing_record_stop or "
                    + "swing_record_discard first.");
        }
        if (Recorder.isRecording() || "agent".equals(source)) {
            if (!Recorder.isRecording()) {
                paused = false;
            }
            return Recorder.startRecording(a);
        }
        try {
            user = UserRecording.start(a.get("name"), base);
        } catch (HttpFailure e) {
            return Results.toolError(UserRecording.startProblem(e, base));
        } catch (java.net.ConnectException e) {
            throw e; // nothing was started; ToolCatalog explains how to enable the endpoint
        } catch (java.io.IOException e) {
            return Results.toolError("I/O error talking to " + base + ": " + e + ". The recording may have started; "
                    + "swing_record_stop or swing_record_discard takes it over.");
        }
        return Results.text("Recording '" + user.name() + "' started: the actions of the person at the application are "
                + "captured, not your own tool calls. Tell that person that their input is recorded, including typed text "
                + "(password fields become variables). Then use swing_record_stop, _pause, _resume or _discard.");
    }

    static synchronized Map<String, Object> stop(Map<String, Object> a, String base) throws Exception {
        if (Recorder.isRecording()) {
            return Recorder.stopRecording(a);
        }
        return withUser(a, base, (recording, note) -> {
            Map<String, Object> result = recording.stop(a, note);
            if (recording.isOver()) {
                user = null;
            }
            return result;
        });
    }

    static synchronized Map<String, Object> pause(Map<String, Object> a, String base) throws Exception {
        if (Recorder.isRecording()) {
            if (paused) {
                return Results.toolError("The recording is already paused.");
            }
            paused = true;
            return Results.text("Recording paused. Tool calls are not captured until swing_record_resume.");
        }
        return withUser(a, base, (recording, note) -> {
            recording.change("pause");
            return Results.text(note + "Recording '" + recording.name() + "' paused. Input is ignored until swing_record_resume.");
        });
    }

    static synchronized Map<String, Object> resume(Map<String, Object> a, String base) throws Exception {
        if (Recorder.isRecording()) {
            if (!paused) {
                return Results.toolError("The recording is not paused.");
            }
            paused = false;
            return Results.text("Recording resumed.");
        }
        return withUser(a, base, (recording, note) -> {
            recording.change("resume");
            return Results.text(note + "Recording '" + recording.name() + "' resumed.");
        });
    }

    static synchronized Map<String, Object> discard(Map<String, Object> a, String base) throws Exception {
        if (Recorder.isRecording()) {
            return Results.text("Recording discarded: " + Recorder.discard() + " captured step(s) dropped.");
        }
        return withUser(a, base, (recording, note) -> {
            String text = recording.discard();
            user = null;
            return Results.text(note + text);
        });
    }

    private interface UserCall {
        Map<String, Object> run(UserRecording recording, String note) throws Exception;
    }

    /**
     * Runs a call on the active user recording. Without one the application is asked, because it may still record
     * for an MCP server that was restarted in the meantime.
     */
    private static Map<String, Object> withUser(Map<String, Object> a, String base, UserCall call) throws Exception {
        String note = "";
        if (user == null) {
            try {
                user = UserRecording.adopt(base);
            } catch (HttpFailure | java.io.IOException e) {
                return Results.toolError(NOT_RECORDING + " The app at " + base
                        + " could not be asked for a recording of its own: " + e);
            }
            if (user == null) {
                return Results.toolError(NOT_RECORDING);
            }
            note = "Took over the recording '" + user.name() + "' that the app already had. ";
        } else if (a.get("port") != null && !EndpointClient.sameEndpoint(base, user.base())) {
            return Results.toolError("The active recording '" + user.name() + "' runs in the app at " + user.base()
                    + ", not at " + base + ". Leave out port.");
        }
        UserRecording active = user;
        try {
            return call.run(active, note);
        } catch (java.io.IOException e) {
            return Results.toolError("No answer from the app at " + active.base() + ": " + e + ". The recording '"
                    + active.name() + "' stays active here; repeat the call.");
        }
    }

    /** For tests: forgets the state of this process, as a restart would. */
    static synchronized void reset() {
        user = null;
        paused = false;
        Recorder.discard();
    }
}
