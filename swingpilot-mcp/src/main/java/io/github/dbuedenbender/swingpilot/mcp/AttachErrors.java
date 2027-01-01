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

import java.io.IOException;
import java.util.Locale;

/** Stable attach error codes and next-step messages. */
final class AttachErrors {

    static final String API_UNAVAILABLE = "ATTACH_API_UNAVAILABLE";
    static final String PERMISSION_DENIED = "ATTACH_PERMISSION_DENIED";
    static final String PROCESS_NOT_FOUND = "ATTACH_PROCESS_NOT_FOUND";
    static final String DYNAMIC_AGENT_DISABLED = "ATTACH_DYNAMIC_AGENT_DISABLED";
    static final String UNSUPPORTED_JVM = "ATTACH_UNSUPPORTED_JVM";
    static final String OWN_PROCESS = "ATTACH_OWN_PROCESS";
    static final String AGENT_JAR_MISSING = "ATTACH_AGENT_JAR_MISSING";
    static final String FAILED = "ATTACH_FAILED";

    private AttachErrors() {
    }

    static ToolError apiUnavailable(long pid) {
        return new ToolError(API_UNAVAILABLE, "This MCP server runs on a Java runtime without the Attach API "
                + "(JRE) and no suitable JDK was found for PID " + pid + ". Install a JDK 11+ and point JAVA_HOME at "
                + "it, or start the application with -javaagent:swingpilot-agent.jar=port=8766.");
    }

    static ToolError classify(Throwable error, long pid) {
        if (error instanceof ToolError) {
            return (ToolError) error;
        }
        String className = error.getClass().getName();
        String raw = error.getMessage() == null ? "" : error.getMessage();
        String lower = raw.toLowerCase(Locale.ROOT);
        String detail = raw.trim().isEmpty() ? error.getClass().getSimpleName() : raw.trim();

        if (className.contains("NoClassDefFoundError") || className.contains("ClassNotFoundException")
                || lower.contains("com.sun.tools.attach")) {
            return apiUnavailable(pid);
        }
        if (raw.matches("(?:Failed to load agent library: )?0")) {
            return new ToolError(FAILED, "The attach response for PID " + pid + " could not be interpreted");
        }
        if (lower.contains("dynamic") && (lower.contains("disabled") || lower.contains("disabl")
                || lower.contains("not enabled") || lower.contains("disallowed") || lower.contains("enable"))) {
            return new ToolError(DYNAMIC_AGENT_DISABLED, "PID " + pid + " refuses dynamic agent loading (JEP 451). "
                    + "Start it with -XX:+EnableDynamicAgentLoading or with -javaagent:swingpilot-agent.jar=port=8766.");
        }
        if (lower.contains("access is denied") || lower.contains("access denied")
                || lower.contains("permission denied") || lower.contains("operation not permitted")
                || lower.contains("permission") || lower.contains("not permitted")) {
            return new ToolError(PERMISSION_DENIED, "Cannot attach to PID " + pid + ": permission denied. Run the "
                    + "MCP server as the same user as the application, or start the application with "
                    + "-javaagent:swingpilot-agent.jar=port=8766.");
        }
        if (lower.contains("no such process") || lower.contains("not found")
                || lower.contains("does not exist") || lower.contains("terminated")
                || lower.contains("process has ended") || lower.contains("no such file")) {
            return new ToolError(PROCESS_NOT_FOUND, "PID " + pid + " is not running (the process has ended). "
                    + "Call swing_list_apps to choose a running application.");
        }
        if (lower.contains("current vm") || lower.contains("own process")) {
            return new ToolError(OWN_PROCESS, "Cannot attach to the MCP server's own process (" + pid + ")");
        }
        if (error instanceof UnsupportedClassVersionError || lower.contains("unsupported class")) {
            return new ToolError(UNSUPPORTED_JVM, "PID " + pid + " is not a supported JVM (" + detail + "). Start it "
                    + "with -javaagent:swingpilot-agent.jar=port=8766.");
        }
        if (className.contains("AgentInitializationException") || className.contains("AgentLoadException")) {
            return new ToolError(UNSUPPORTED_JVM, "The SwingPilot agent could not initialize in PID " + pid + " ("
                    + detail + "); the application may block dynamic agents (for example a JNLP security manager). "
                    + "Start it with -javaagent:swingpilot-agent.jar=port=8766.");
        }
        if (className.contains("AttachNotSupportedException")) {
            return new ToolError(UNSUPPORTED_JVM, "PID " + pid + " does not support the Attach API (" + detail
                    + "). Start it with -javaagent:swingpilot-agent.jar=port=8766.");
        }
        if (error instanceof IOException && lower.contains("attach")) {
            return new ToolError(UNSUPPORTED_JVM, "Cannot attach to PID " + pid + " (" + detail + "). Start it with "
                    + "-javaagent:swingpilot-agent.jar=port=8766.");
        }
        return new ToolError(FAILED, "Cannot attach to PID " + pid + ": " + detail);
    }
}
