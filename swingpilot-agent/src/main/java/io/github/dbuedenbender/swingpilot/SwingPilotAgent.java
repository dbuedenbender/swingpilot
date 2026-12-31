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

import java.lang.instrument.Instrumentation;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Java agent entry point: {@code -javaagent:swingpilot-agent.jar=port=8766[,token=secret][,readonly=true]
 * [,dangerous=true][,strictSelectors=true]}. Starts the SwingPilot endpoint without any change to the
 * application code. With an invalid argument the endpoint stays off and the application runs on.
 */
public final class SwingPilotAgent {

    private static final List<String> KEYS = Arrays.asList("port", "token", "readonly", "dangerous", "strictSelectors");

    private SwingPilotAgent() {
    }

    public static void premain(String args, Instrumentation inst) {
        start(args);
    }

    public static void agentmain(String args, Instrumentation inst) {
        start(args);
    }

    private static void start(String args) {
        Map<String, String> given;
        try {
            given = parse(args);
        } catch (IllegalArgumentException e) {
            System.err.println("[swingpilot] endpoint not started: " + e.getMessage());
            return;
        }
        String port = given.containsKey("port") ? given.get("port") : Config.get("swingpilot.port", "SWINGPILOT_PORT");
        String token = given.containsKey("token") ? given.get("token") : Config.get("swingpilot.token", "SWINGPILOT_TOKEN");
        if (Config.isBlank(port)) {
            System.err.println("[swingpilot] agent loaded without port, use -javaagent:swingpilot-agent.jar=port=8766");
            return;
        }
        try {
            SwingPilotServer.start(Integer.parseInt(port.trim()), token, given);
        } catch (NumberFormatException e) {
            System.err.println("[swingpilot] invalid port '" + port + "'");
        }
    }

    /**
     * Rejects everything it does not know, because a mistyped {@code readonly} must not start an endpoint that
     * accepts actions. The messages name a part by its position only: it may be the rest of a token with a comma.
     */
    private static Map<String, String> parse(String args) {
        Map<String, String> given = new HashMap<>();
        if (Config.isBlank(args)) {
            return given;
        }
        String[] parts = args.split(",", -1);
        for (int i = 0; i < parts.length; i++) {
            int eq = parts[i].indexOf('=');
            String key = eq < 0 ? "" : parts[i].substring(0, eq).trim();
            if (key.equals("deny") || key.equals("notes")) {
                throw new IllegalArgumentException(key + " is no agent argument, because its value may contain commas; use "
                        + "-Dswingpilot." + key + "=...");
            }
            if (!KEYS.contains(key)) {
                throw new IllegalArgumentException("agent argument " + (i + 1) + " is not <key>=<value> with one of the keys "
                        + "port, token, readonly, dangerous, strictSelectors. A token with a comma has to be set with "
                        + "-Dswingpilot.token or SWINGPILOT_TOKEN.");
            }
            if (given.put(key, parts[i].substring(eq + 1).trim()) != null) {
                throw new IllegalArgumentException("agent argument " + key + " is given more than once");
            }
        }
        return given;
    }
}
