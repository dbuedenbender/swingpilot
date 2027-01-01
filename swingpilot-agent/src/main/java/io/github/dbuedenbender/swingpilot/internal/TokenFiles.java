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
package io.github.dbuedenbender.swingpilot.internal;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Location and read access of the token and process registry files shared by the endpoint (writes them) and
 * the MCP server (reads them). Not part of the SwingPilot API; may change in any release.
 *
 * <p>Token files keep their historical name {@code <port>.token}. Registries are one JSON file per process:
 * {@code <pid>.json} with {@code pid}, {@code port}, {@code mainClass}, {@code javaVersion},
 * {@code agentVersion}, {@code startedAt}, {@code startTime} and the token (when the endpoint requires one).
 */
public final class TokenFiles {

    /** Suffix of the per-process registry files in {@link #directory()}. */
    public static final String REGISTRY_SUFFIX = ".json";

    /** One live endpoint registration from a {@code <pid>.json} file. */
    public static final class Registration {
        public final long pid;
        public final int port;
        public final String mainClass;
        public final String javaVersion;
        public final String agentVersion;
        public final String startedAt;
        public final long startTime;
        public final String token;

        Registration(long pid, int port, String mainClass, String javaVersion, String agentVersion,
                     String startedAt, long startTime, String token) {
            this.pid = pid;
            this.port = port;
            this.mainClass = mainClass;
            this.javaVersion = javaVersion;
            this.agentVersion = agentVersion;
            this.startedAt = startedAt;
            this.startTime = startTime;
            this.token = token;
        }
    }

    private TokenFiles() {
    }

    /**
     * {@code swingpilot.tokenDir} / {@code SWINGPILOT_TOKEN_DIR} if set, otherwise
     * {@code %LOCALAPPDATA%\SwingPilot\ports} on Windows and {@code ~/.swingpilot/ports} elsewhere.
     */
    public static Path directory() {
        String dir = System.getProperty("swingpilot.tokenDir", System.getenv("SWINGPILOT_TOKEN_DIR"));
        if (dir != null && !dir.trim().isEmpty()) {
            return Paths.get(dir);
        }
        String localAppData = System.getenv("LOCALAPPDATA");
        if (System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("windows")
                && localAppData != null && !localAppData.trim().isEmpty()) {
            return Paths.get(localAppData, "SwingPilot", "ports");
        }
        return Paths.get(System.getProperty("user.home"), ".swingpilot", "ports");
    }

    /** Token file of the endpoint on {@code port}. */
    public static Path file(int port) {
        return directory().resolve(port + ".token");
    }

    /** Registry file of the process with {@code pid}. */
    public static Path registryFile(long pid) {
        return directory().resolve(pid + REGISTRY_SUFFIX);
    }

    /** PID of the current JVM, or -1 when it cannot be determined. */
    public static long currentPid() {
        try {
            String name = ManagementFactory.getRuntimeMXBean().getName();
            int at = name.indexOf('@');
            if (at > 0) {
                return Long.parseLong(name.substring(0, at));
            }
        } catch (RuntimeException ignored) {
            // fall through to ProcessHandle when running on Java 9+
        }
        try {
            Class<?> processHandle = Class.forName("java.lang.ProcessHandle");
            Object current = processHandle.getMethod("current").invoke(null);
            return ((Number) processHandle.getMethod("pid").invoke(current)).longValue();
        } catch (Exception | LinkageError ignored) {
            return -1L;
        }
    }

    /**
     * Whether the process with {@code pid} exists. Uses {@code ProcessHandle} (Java 9+, via reflection so the
     * shared class stays Java 7 compatible) and {@code /proc} on Linux; when neither is available it assumes
     * the process exists and leaves cleanup to a newer runtime.
     */
    public static boolean processExists(long pid) {
        if (pid <= 0) {
            return false;
        }
        try {
            Class<?> processHandle = Class.forName("java.lang.ProcessHandle");
            Object optional = processHandle.getMethod("of", long.class).invoke(null, Long.valueOf(pid));
            Class<?> optionalClass = optional.getClass();
            if (!Boolean.TRUE.equals(optionalClass.getMethod("isPresent").invoke(optional))) {
                return false;
            }
            Object handle = optionalClass.getMethod("get").invoke(optional);
            return Boolean.TRUE.equals(processHandle.getMethod("isAlive").invoke(handle));
        } catch (Exception | LinkageError ignored) {
            // Java 8 or older: use /proc when available
        }
        if (Files.isDirectory(Paths.get("/proc"))) {
            return Files.exists(Paths.get("/proc", Long.toString(pid)));
        }
        return true;
    }

    /**
     * All live registrations, sorted by PID. Removes corrupt files and registrations of processes that no
     * longer exist. Missing directories simply yield an empty list.
     */
    public static List<Registration> registrations() {
        List<Registration> result = new ArrayList<>();
        Path dir = directory();
        if (!Files.isDirectory(dir)) {
            return result;
        }
        try {
            DirectoryStream<Path> stream = Files.newDirectoryStream(dir);
            try {
                for (Path file : stream) {
                    long pid = pidFromRegistryName(file.getFileName().toString());
                    if (pid < 0) {
                        continue;
                    }
                    Registration registration = readRegistration(file, pid);
                    if (registration == null || !processExists(pid)) {
                        deleteQuietly(file);
                    } else {
                        result.add(registration);
                    }
                }
            } finally {
                stream.close();
            }
        } catch (IOException ignored) {
            // no directory permissions: report what was read before the error
        }
        Collections.sort(result, new Comparator<Registration>() {
            @Override
            public int compare(Registration a, Registration b) {
                return a.pid < b.pid ? -1 : a.pid == b.pid ? 0 : 1;
            }
        });
        return result;
    }

    /** Registration of the live endpoint listening on {@code port}, or null. */
    public static Registration registrationForPort(int port) {
        for (Registration registration : registrations()) {
            if (registration.port == port) {
                return registration;
            }
        }
        return null;
    }

    /**
     * Removes corrupt registry files and entries of processes that no longer exist. With a positive
     * {@code ownPid} also removes a leftover file for this process (PID reuse before the first registration).
     *
     * @return number of removed files
     */
    public static int cleanupStaleRegistries(long ownPid) {
        int removed = 0;
        Path dir = directory();
        if (!Files.isDirectory(dir)) {
            return 0;
        }
        try {
            DirectoryStream<Path> stream = Files.newDirectoryStream(dir);
            try {
                for (Path file : stream) {
                    long pid = pidFromRegistryName(file.getFileName().toString());
                    if (pid < 0) {
                        continue;
                    }
                    boolean stale = ownPid > 0 && pid == ownPid;
                    if (!stale) {
                        Registration registration = readRegistration(file, pid);
                        stale = registration == null || !processExists(pid);
                    }
                    if (stale && deleteQuietly(file)) {
                        removed++;
                    }
                }
            } finally {
                stream.close();
            }
        } catch (IOException ignored) {
            // no directory permissions: nothing to clean
        }
        return removed;
    }

    private static long pidFromRegistryName(String name) {
        if (!name.endsWith(REGISTRY_SUFFIX)) {
            return -1L;
        }
        String base = name.substring(0, name.length() - REGISTRY_SUFFIX.length());
        if (base.isEmpty()) {
            return -1L;
        }
        for (int i = 0; i < base.length(); i++) {
            if (!Character.isDigit(base.charAt(i))) {
                return -1L;
            }
        }
        try {
            long pid = Long.parseLong(base);
            return pid > 0 ? pid : -1L;
        } catch (NumberFormatException e) {
            return -1L;
        }
    }

    private static Registration readRegistration(Path file, long filePid) {
        try {
            Object parsed = Json.parse(new String(Files.readAllBytes(file), StandardCharsets.UTF_8));
            if (!(parsed instanceof Map)) {
                return null;
            }
            Map<?, ?> m = (Map<?, ?>) parsed;
            Long pid = asLong(m.get("pid"));
            if (pid != null && pid.longValue() != filePid) {
                return null;
            }
            Long port = asLong(m.get("port"));
            if (port == null || port.longValue() < 1 || port.longValue() > 65535) {
                return null;
            }
            Long startTime = asLong(m.get("startTime"));
            if (startTime == null) {
                startTime = asLong(m.get("startTimeMs"));
            }
            return new Registration(filePid, port.intValue(), asString(m.get("mainClass")),
                    asString(m.get("javaVersion")), asString(m.get("agentVersion")),
                    asString(m.get("startedAt")), startTime == null ? 0L : startTime.longValue(),
                    asString(m.get("token")));
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    private static Long asLong(Object value) {
        if (value instanceof Number) {
            return Long.valueOf(((Number) value).longValue());
        }
        if (value instanceof String) {
            try {
                return Long.valueOf(Long.parseLong(((String) value).trim()));
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private static String asString(Object value) {
        return value instanceof String ? (String) value : null;
    }

    private static boolean deleteQuietly(Path file) {
        try {
            return Files.deleteIfExists(file);
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }
}
