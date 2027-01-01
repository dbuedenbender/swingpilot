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
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/** Implements {@code swing_connect_app}: attach the agent on explicit request and select the endpoint. */
final class AppConnector {

    private static final long REGISTRATION_TIMEOUT_MS = 15_000;
    private static final long HEALTH_TIMEOUT_MS = 15_000;

    private AppConnector() {
    }

    static Map<String, Object> connect(Map<String, Object> a) throws Exception {
        long pid = parsePid(a.get("pid"));
        if (pid == TokenFiles.currentPid()) {
            throw new ToolError(AttachErrors.OWN_PROCESS, "Cannot attach to the MCP server's own process (" + pid + ")");
        }
        TokenFiles.Registration registration = findRegistration(pid);
        boolean attached = false;
        if (registration == null) {
            loadAgent(pid);
            attached = true;
            registration = waitForRegistration(pid);
            if (registration == null) {
                throw new ToolError(AttachErrors.UNSUPPORTED_JVM, "The agent was loaded into PID " + pid
                        + " but no SwingPilot endpoint registered; the application may block dynamic agents "
                        + "(for example through a JNLP security manager). Start it with "
                        + "-javaagent:swingpilot-agent.jar=port=8766.");
            }
        }
        String base = "http://127.0.0.1:" + registration.port;
        verifyReady(base, pid, registration.token);
        EndpointClient.connect(base, pid);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("status", "connected");
        result.put("connected", Boolean.TRUE);
        result.put("pid", Long.valueOf(pid));
        result.put("port", Integer.valueOf(registration.port));
        result.put("mainClass", registration.mainClass == null ? "" : registration.mainClass);
        result.put("javaVersion", registration.javaVersion);
        result.put("agentVersion", registration.agentVersion);
        result.put("attached", Boolean.valueOf(attached));
        return result;
    }

    private static long parsePid(Object raw) {
        if (raw instanceof Number) {
            long pid = ((Number) raw).longValue();
            if (pid > 0 && ((Number) raw).doubleValue() == pid) {
                return pid;
            }
        } else if (raw instanceof String) {
            try {
                long pid = Long.parseLong(((String) raw).trim());
                if (pid > 0) {
                    return pid;
                }
            } catch (NumberFormatException ignored) {
                // fall through to the error below
            }
        }
        throw new ToolError("pid must be a positive integer process ID; use swing_list_apps to find it");
    }

    private static TokenFiles.Registration findRegistration(long pid) {
        for (TokenFiles.Registration registration : TokenFiles.registrations()) {
            if (registration.pid == pid) {
                return registration;
            }
        }
        return null;
    }

    private static void loadAgent(long pid) {
        Path agentJar;
        try {
            agentJar = AgentJar.locate();
        } catch (IOException e) {
            throw new ToolError(AttachErrors.AGENT_JAR_MISSING, "Cannot locate swingpilot-agent.jar: " + e.getMessage());
        }
        Path configFile;
        try {
            configFile = AttachConfig.write();
        } catch (IOException e) {
            throw new ToolError(AttachErrors.FAILED, "Cannot write the attach config file: " + e.getMessage());
        }
        try {
            String args = "port=0,token=auto,config=" + configFile;
            try {
                if (attachApiAvailable()) {
                    try {
                        AttachApi.load(pid, agentJar.toString(), args);
                    } catch (LinkageError e) {
                        loadViaJdk(pid, agentJar, args);
                    }
                } else {
                    loadViaJdk(pid, agentJar, args);
                }
            } catch (ToolError e) {
                throw e;
            } catch (Exception e) {
                throw AttachErrors.classify(e, pid);
            }
        } finally {
            try {
                Files.deleteIfExists(configFile);
            } catch (IOException ignored) {
                // the agent deletes it after reading; a leftover is not an error
            }
        }
    }

    private static boolean attachApiAvailable() {
        try {
            Class.forName("com.sun.tools.attach.VirtualMachine");
            return true;
        } catch (Throwable e) {
            return false;
        }
    }

    /** Runs the Attach API from an installed JDK when the MCP server itself runs on a JRE. */
    private static void loadViaJdk(long pid, Path agentJar, String args) throws Exception {
        Path java = JdkLocator.findJava();
        if (java == null) {
            throw AttachErrors.apiUnavailable(pid);
        }
        Path output = Files.createTempFile("swingpilot-attach-helper-", ".log");
        try {
            List<String> command = new ArrayList<>();
            command.add(java.toString());
            command.add("-cp");
            command.add(System.getProperty("java.class.path", ""));
            command.add(AttachHelper.class.getName());
            command.add(Long.toString(pid));
            command.add(agentJar.toString());
            command.add(args);
            Process helper = new ProcessBuilder(command)
                    .redirectErrorStream(true)
                    .redirectOutput(output.toFile())
                    .start();
            if (!helper.waitFor(20, TimeUnit.SECONDS)) {
                helper.destroyForcibly();
                throw new ToolError(AttachErrors.FAILED, "The JDK attach helper timed out for PID " + pid);
            }
            String text = new String(Files.readAllBytes(output), StandardCharsets.UTF_8).trim();
            if (helper.exitValue() == 0) {
                return;
            }
            String kind = "java.io.IOException";
            String message = text;
            if (text.startsWith("ERROR\t")) {
                String[] parts = text.split("\t", 3);
                if (parts.length >= 2) {
                    kind = parts[1];
                    message = parts.length == 3 ? parts[2] : "";
                }
            }
            throw AttachErrors.classify(new IOException(kind + ": " + message), pid);
        } finally {
            try {
                Files.deleteIfExists(output);
            } catch (IOException ignored) {
                // best effort
            }
        }
    }

    private static TokenFiles.Registration waitForRegistration(long pid) throws InterruptedException {
        long deadline = System.currentTimeMillis() + REGISTRATION_TIMEOUT_MS;
        while (true) {
            TokenFiles.Registration registration = findRegistration(pid);
            if (registration != null) {
                return registration;
            }
            if (System.currentTimeMillis() >= deadline) {
                return null;
            }
            Thread.sleep(100);
        }
    }

    private static void verifyReady(String base, long pid, String token) throws Exception {
        long deadline = System.currentTimeMillis() + HEALTH_TIMEOUT_MS;
        Exception last = null;
        while (true) {
            try {
                String body = EndpointClient.getWithToken("/health", Map.of(), base, token == null ? "" : token);
                Object status = Results.asMap(Json.parse(body)).get("status");
                if ("ok".equals(status)) {
                    return;
                }
                last = new IOException("unexpected /health status " + status);
            } catch (HttpFailure e) {
                if (e.status == 401 || "UNAUTHORIZED".equals(e.code)) {
                    throw new ToolError("The endpoint of PID " + pid + " rejected the registry token");
                }
                last = e;
            } catch (Exception e) {
                last = e;
            }
            if (System.currentTimeMillis() >= deadline) {
                throw new ToolError("The SwingPilot endpoint of PID " + pid + " at " + base
                        + " did not become ready: " + (last == null ? "timeout" : describe(last)));
            }
            Thread.sleep(100);
        }
    }

    private static String describe(Throwable e) {
        String message = e.getMessage();
        String name = e.getClass().getSimpleName();
        return message == null || message.trim().isEmpty() ? name : name + ": " + message.trim();
    }
}
