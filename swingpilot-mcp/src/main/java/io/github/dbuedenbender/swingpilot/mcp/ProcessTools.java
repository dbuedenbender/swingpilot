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

import com.sun.tools.attach.VirtualMachine;
import com.sun.tools.attach.VirtualMachineDescriptor;
import io.github.dbuedenbender.swingpilot.internal.TokenFiles;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.ConcurrentHashMap;

/** Implements swing_launch_app and swing_stop_app and restarts applications launched in this MCP session. */
final class ProcessTools {

    private static final long FIND_JVM_TIMEOUT_MS = 15_000;
    private static final long STOP_GRACE_MS = 3_000;
    private static final long WRAPPER_GRACE_MS = 2_000;

    /** Applications started with swing_launch_app, keyed by the application JVM PID. */
    private static final Map<Long, LaunchRecord> LAUNCHED = new ConcurrentHashMap<>();

    /** What is needed to start a launched application again; never printed, it may contain arguments. */
    static final class LaunchRecord {
        final Object rawCommand;
        final String commandText;
        final Path workingDir;
        final Path javaHome;
        final long wrapperPid;

        LaunchRecord(Object rawCommand, String commandText, Path workingDir, Path javaHome, long wrapperPid) {
            this.rawCommand = rawCommand;
            this.commandText = commandText;
            this.workingDir = workingDir;
            this.javaHome = javaHome;
            this.wrapperPid = wrapperPid;
        }
    }

    private ProcessTools() {
    }

    static Map<String, Object> launch(Map<String, Object> a) throws Exception {
        Object rawCommand = a.get("command");
        String commandText = commandText(rawCommand);
        Path workingDir = workingDir(a);
        Path javaHome = resolveJavaHome(a.get("javaVersion"));
        return startApplication(copyCommand(rawCommand), commandText, workingDir, javaHome);
    }

    private static Object copyCommand(Object rawCommand) {
        if (rawCommand instanceof List) {
            List<String> copy = new ArrayList<>();
            for (Object part : (List<?>) rawCommand) {
                copy.add(String.valueOf(part));
            }
            return copy;
        }
        return rawCommand;
    }

    private static Map<String, Object> startApplication(Object rawCommand, String commandText, Path workingDir,
            Path javaHome) throws Exception {
        OutputCapture output = new OutputCapture();
        ProcessBuilder builder = builder(rawCommand, commandText);
        builder.directory(workingDir.toFile());
        builder.redirectErrorStream(true);
        if (javaHome != null) {
            builder.environment().put("JAVA_HOME", javaHome.toString());
            prependPath(builder.environment(), javaHome.resolve("bin"));
        }
        Process process = builder.start();
        output.start(process.getInputStream());
        long appPid;
        try {
            appPid = findApplicationJvm(process, commandText, output);
        } catch (ToolError e) {
            if (process.isAlive()) {
                process.destroyForcibly();
            }
            throw e;
        }
        try {
            Map<String, Object> result = new LinkedHashMap<>(AppConnector.connect(Map.of("pid", appPid)));
            result.put("status", "started");
            result.put("launchedPid", Long.valueOf(process.pid()));
            LAUNCHED.put(Long.valueOf(appPid), new LaunchRecord(rawCommand, commandText, workingDir, javaHome,
                    process.pid()));
            return result;
        } catch (ToolError e) {
            String tail = output.lastLines();
            throw new ToolError(e.getMessage() + (tail.isEmpty() ? "" : "\nLast output:\n" + tail));
        }
    }

    /** Record of an application started with swing_launch_app in this MCP session, or null. */
    static LaunchRecord launchRecord(long pid) {
        LaunchRecord record = LAUNCHED.get(Long.valueOf(pid));
        if (record != null && !processAlive(pid)) {
            LAUNCHED.remove(Long.valueOf(pid), record);
            return null;
        }
        return record;
    }

    static boolean isLaunched(long pid) {
        return launchRecord(pid) != null;
    }

    private static boolean processAlive(long pid) {
        return pid > 0 && ProcessHandle.of(pid).map(ProcessHandle::isAlive).orElse(false);
    }

    /**
     * Stops the application with {@code pid} and starts it again with the command, working directory and Java
     * home it was launched with. The new application is connected like {@link #launch}. Only applications
     * launched by this MCP server can be restarted.
     */
    static Map<String, Object> restart(long pid) throws Exception {
        LaunchRecord record = launchRecord(pid);
        if (record == null) {
            throw new ToolError("Refusing to restart PID " + pid
                    + ": SwingPilot did not start this application");
        }
        Map<String, Object> stopped = stopPid(pid);
        LAUNCHED.remove(Long.valueOf(pid));
        terminateWrapper(record.wrapperPid, pid);
        Map<String, Object> result = startApplication(record.rawCommand, record.commandText, record.workingDir,
                record.javaHome);
        result.put("restartedFromPid", Long.valueOf(pid));
        result.put("stoppedForced", stopped.get("forced"));
        return result;
    }

    private static void terminateWrapper(long wrapperPid, long appPid) throws InterruptedException {
        if (wrapperPid <= 0 || wrapperPid == appPid) {
            return;
        }
        ProcessHandle wrapper = ProcessHandle.of(wrapperPid).orElse(null);
        if (wrapper == null || !wrapper.isAlive()) {
            return;
        }
        long deadline = System.currentTimeMillis() + WRAPPER_GRACE_MS;
        while (wrapper.isAlive() && System.currentTimeMillis() < deadline) {
            Thread.sleep(50);
        }
        if (wrapper.isAlive()) {
            wrapper.destroy();
            long force = System.currentTimeMillis() + 1_000;
            while (wrapper.isAlive() && System.currentTimeMillis() < force) {
                Thread.sleep(50);
            }
            if (wrapper.isAlive()) {
                wrapper.destroyForcibly();
            }
        }
    }

    private static long findApplicationJvm(Process process, String commandText, OutputCapture output)
            throws InterruptedException {
        long deadline = System.currentTimeMillis() + FIND_JVM_TIMEOUT_MS;
        String lastState = "no Java process appeared";
        while (System.currentTimeMillis() < deadline) {
            List<Long> pids = new ArrayList<>();
            pids.add(process.pid());
            process.descendants().forEach(p -> pids.add(p.pid()));
            List<Candidate> candidates = candidates(pids);
            Candidate chosen = null;
            for (Candidate candidate : candidates) {
                if (!candidate.wrapper) {
                    chosen = candidate;
                    break;
                }
            }
            if (chosen == null && candidates.size() == 1 && runsInWrapperJvm(commandText)) {
                chosen = candidates.get(0);
            }
            if (chosen != null) {
                return chosen.pid;
            }
            if (!candidates.isEmpty()) {
                lastState = "only Maven/Gradle/launcher JVMs found";
            }
            if (!process.isAlive() && process.descendants().findAny().isEmpty()) {
                String tail = output.lastLines();
                throw new ToolError("The application exited before a JVM was found (exit code "
                        + process.exitValue() + ")" + (tail.isEmpty() ? "" : "\nLast output:\n" + tail));
            }
            Thread.sleep(150);
        }
        String tail = output.lastLines();
        throw new ToolError("No application JVM was found (" + lastState + ")"
                + (tail.isEmpty() ? "" : "\nLast output:\n" + tail));
    }

    private static boolean runsInWrapperJvm(String command) {
        String lower = command.toLowerCase(Locale.ROOT);
        return lower.contains("exec:java") || lower.contains("exec:exec") || lower.contains(" spring-boot:run");
    }

    private static List<Candidate> candidates(List<Long> pids) {
        List<Candidate> result = new ArrayList<>();
        long own = TokenFiles.currentPid();
        try {
            for (VirtualMachineDescriptor descriptor : VirtualMachine.list()) {
                long pid;
                try {
                    pid = Long.parseLong(descriptor.id().trim());
                } catch (NumberFormatException e) {
                    continue;
                }
                if (pid == own || !pids.contains(pid)) {
                    continue;
                }
                String main = AppDiscovery.mainClass(descriptor.displayName());
                VirtualMachine vm = null;
                try {
                    vm = VirtualMachine.attach(descriptor);
                    Properties props = vm.getSystemProperties();
                    String command = props.getProperty("sun.java.command");
                    if (command != null && !command.trim().isEmpty()) {
                        main = AppDiscovery.mainClass(command);
                    }
                } catch (Exception ignored) {
                    // it may still be starting; retry on the next poll
                    continue;
                } finally {
                    if (vm != null) {
                        try {
                            vm.detach();
                        } catch (Exception ignored) {
                            // already detached
                        }
                    }
                }
                result.add(new Candidate(pid, main));
            }
        } catch (LinkageError | RuntimeException ignored) {
            // Attach API unavailable; the timeout reports the failure
        }
        return result;
    }

    private static boolean isWrapper(String mainClass) {
        String lower = mainClass.toLowerCase(Locale.ROOT);
        return lower.contains("plexus.classworlds.launcher")
                || lower.contains("mavencli")
                || lower.startsWith("org.apache.maven.")
                || lower.contains("gradle.launcher")
                || lower.contains("gradle.wrapper")
                || lower.contains("gradledaemon")
                || lower.contains("gradlemain")
                || lower.contains("groovystarter");
    }

    private static final class Candidate {
        final long pid;
        final String mainClass;
        final boolean wrapper;

        Candidate(long pid, String mainClass) {
            this.pid = pid;
            this.mainClass = mainClass;
            this.wrapper = isWrapper(mainClass);
        }
    }

    static Map<String, Object> stop(Map<String, Object> a) throws Exception {
        long pid;
        Object raw = a.get("pid");
        if (raw == null) {
            pid = EndpointClient.connectedPid();
            if (pid <= 0) {
                throw new ToolError("pid is required when no application is connected");
            }
        } else {
            pid = parsePid(raw);
        }
        if (pid == TokenFiles.currentPid()) {
            throw new ToolError("Refusing to stop the MCP server's own process (" + pid + ")");
        }
        Map<String, Object> result = stopPid(pid);
        LaunchRecord record = LAUNCHED.remove(Long.valueOf(pid));
        if (record != null) {
            terminateWrapper(record.wrapperPid, pid);
        }
        return result;
    }

    private static Map<String, Object> stopPid(long pid) throws Exception {
        if (pid == TokenFiles.currentPid()) {
            throw new ToolError("Refusing to stop the MCP server's own process (" + pid + ")");
        }
        boolean registered = false;
        for (TokenFiles.Registration registration : TokenFiles.registrations()) {
            if (registration.pid == pid) {
                registered = true;
                break;
            }
        }
        if (!registered) {
            throw new ToolError("Refusing to stop PID " + pid + ": no running SwingPilot agent was found");
        }
        ProcessHandle handle = ProcessHandle.of(pid).orElse(null);
        if (handle == null || !handle.isAlive()) {
            throw new ToolError("PID " + pid + " is no longer running");
        }
        boolean forced = false;
        handle.destroy();
        long deadline = System.currentTimeMillis() + STOP_GRACE_MS;
        while (handle.isAlive() && System.currentTimeMillis() < deadline) {
            Thread.sleep(100);
        }
        if (handle.isAlive()) {
            handle.destroyForcibly();
            forced = true;
            long forcedDeadline = System.currentTimeMillis() + 5_000;
            while (handle.isAlive() && System.currentTimeMillis() < forcedDeadline) {
                Thread.sleep(100);
            }
        }
        if (handle.isAlive()) {
            throw new ToolError("PID " + pid + " did not stop");
        }
        if (EndpointClient.isConnectedPid(pid)) {
            EndpointClient.clearConnected();
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("status", "stopped");
        result.put("pid", Long.valueOf(pid));
        result.put("forced", Boolean.valueOf(forced));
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
        throw new ToolError("pid must be a positive integer process ID");
    }

    private static String commandText(Object raw) {
        if (raw instanceof String) {
            String command = ((String) raw).trim();
            if (!command.isEmpty()) {
                return command;
            }
        } else if (raw instanceof List) {
            StringBuilder joined = new StringBuilder();
            for (Object part : (List<?>) raw) {
                if (joined.length() > 0) {
                    joined.append(' ');
                }
                joined.append(part);
            }
            if (joined.length() > 0) {
                return joined.toString();
            }
        }
        throw new ToolError("command is required");
    }

    private static ProcessBuilder builder(Object rawCommand, String commandText) {
        if (rawCommand instanceof List) {
            List<String> command = new ArrayList<>();
            for (Object part : (List<?>) rawCommand) {
                command.add(String.valueOf(part));
            }
            return new ProcessBuilder(command);
        }
        if (System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("windows")) {
            return new ProcessBuilder("cmd.exe", "/d", "/s", "/c", commandText);
        }
        return new ProcessBuilder("/bin/sh", "-c", commandText);
    }

    private static Path workingDir(Map<String, Object> a) {
        Object raw = a.get("workingDir") != null ? a.get("workingDir") : a.get("workingDirectory");
        if (raw == null || String.valueOf(raw).trim().isEmpty()) {
            return Path.of("").toAbsolutePath();
        }
        Path dir = Path.of(String.valueOf(raw)).toAbsolutePath().normalize();
        if (!Files.isDirectory(dir)) {
            throw new ToolError("workingDir does not exist: " + dir);
        }
        return dir;
    }

    private static Path resolveJavaHome(Object raw) {
        if (raw == null || String.valueOf(raw).trim().isEmpty()) {
            return null;
        }
        String text = String.valueOf(raw).trim();
        Path direct = Path.of(text).toAbsolutePath().normalize();
        if (Files.isRegularFile(direct)) {
            return direct.getParent() != null && direct.getParent().getParent() != null
                    ? direct.getParent().getParent() : null;
        }
        if (Files.isDirectory(direct) && isJavaHome(direct)) {
            return direct;
        }
        if (text.matches("\\d+")) {
            for (String prefix : new String[]{"JAVA_HOME_", "JDK", "JAVA"}) {
                String suffix = "JAVA_HOME_".equals(prefix) ? "_X64" : "_HOME";
                String value = System.getenv(prefix + text + suffix);
                if (value == null) {
                    value = System.getenv(prefix + text + (prefix.equals("JAVA_HOME_") ? "" : "_X64"));
                }
                if (value != null && isJavaHome(Path.of(value))) {
                    return Path.of(value);
                }
            }
            String current = System.getProperty("java.home");
            String version = System.getProperty("java.version", "");
            if (current != null && (version.equals(text) || version.startsWith(text + "."))
                    && isJavaHome(Path.of(current))) {
                return Path.of(current);
            }
            String javac = System.getProperty("java.home");
            if (javac != null && version.startsWith(text + "-") && isJavaHome(Path.of(javac))) {
                return Path.of(javac);
            }
        }
        throw new ToolError("javaVersion '" + text + "' was not found; pass a Java home, a java executable or a "
                + "version with JAVA_HOME_<version>_X64 / JDK<version>_HOME set");
    }

    private static boolean isJavaHome(Path home) {
        Path bin = home.resolve("bin");
        return Files.isRegularFile(bin.resolve("java.exe")) || Files.isRegularFile(bin.resolve("java"));
    }

    private static void prependPath(Map<String, String> environment, Path bin) {
        String key = "PATH";
        for (String existing : environment.keySet()) {
            if (existing.equalsIgnoreCase("PATH")) {
                key = existing;
                break;
            }
        }
        String old = environment.get(key);
        environment.put(key, old == null || old.isEmpty() ? bin.toString()
                : bin + File.pathSeparator + old);
    }

    private static final class OutputCapture {
        private static final int MAX_LINES = 20;
        private static final int MAX_LINE_LENGTH = 500;
        private final Deque<String> lines = new ArrayDeque<>();

        void start(InputStream in) {
            Thread thread = new Thread(() -> {
                try (BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = reader.readLine()) != null) {
                        String clipped = line.length() > MAX_LINE_LENGTH
                                ? line.substring(0, MAX_LINE_LENGTH) : line;
                        synchronized (this) {
                            lines.addLast(clipped);
                            while (lines.size() > MAX_LINES) {
                                lines.removeFirst();
                            }
                        }
                    }
                } catch (IOException ignored) {
                    // process ended
                }
            }, "swingpilot-launch-output");
            thread.setDaemon(true);
            thread.start();
        }

        synchronized String lastLines() {
            return String.join("\n", lines);
        }
    }
}
