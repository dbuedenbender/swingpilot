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

/**
 * Java agent entry point: {@code -javaagent:swingpilot-agent.jar=port=8766[,token=secret]}.
 * Starts the SwingPilot endpoint without any change to the application code.
 */
public final class SwingPilotAgent {

    /** How long a busy port is retried: an app that restarts itself starts the new JVM before the old one ends. */
    private static final long BIND_RETRY_MS = 10000;

    private SwingPilotAgent() {
    }

    public static void premain(String args, Instrumentation inst) {
        start(args);
    }

    public static void agentmain(String args, Instrumentation inst) {
        start(args);
    }

    private static void start(String args) {
        String port = null;
        String token = null;
        if (args != null) {
            for (String part : args.split(",")) {
                int eq = part.indexOf('=');
                if (eq < 0) {
                    continue;
                }
                String key = part.substring(0, eq).trim();
                String value = part.substring(eq + 1).trim();
                if (key.equals("port")) {
                    port = value;
                } else if (key.equals("token")) {
                    token = value;
                }
            }
        }
        if (port == null) {
            port = Config.get("swingpilot.port", "SWINGPILOT_PORT");
        }
        if (token == null) {
            token = Config.get("swingpilot.token", "SWINGPILOT_TOKEN");
        }
        if (Config.isBlank(port)) {
            System.err.println("[swingpilot] agent loaded without port, use -javaagent:swingpilot-agent.jar=port=8766");
            return;
        }
        try {
            SwingPilotServer.startRetrying(Integer.parseInt(port.trim()), token, BIND_RETRY_MS);
        } catch (NumberFormatException e) {
            System.err.println("[swingpilot] invalid port '" + port + "'");
        } catch (LinkageError e) {
            // e.g. a runtime without com.sun.net.httpserver; an uncaught error in premain would end the JVM
            System.err.println("[swingpilot] could not start, this Java runtime lacks a class: " + e);
        }
    }
}
