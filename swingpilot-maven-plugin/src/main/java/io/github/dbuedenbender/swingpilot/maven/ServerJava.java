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
package io.github.dbuedenbender.swingpilot.maven;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Finds the Java 11+ executable that runs the SwingPilot MCP server. An explicit parameter wins; otherwise
 * {@code JAVA_HOME}, {@code JDK_HOME}, Maven's JVM, versioned JDK variables, {@code PATH} and the usual install
 * folders are checked in that order.
 */
final class ServerJava {

    static final int MINIMUM_VERSION = 11;
    static final String SOURCE_PARAMETER = "parameter javaHome";
    static final String SOURCE_JAVA_HOME = "JAVA_HOME";
    static final String SOURCE_JDK_HOME = "JDK_HOME";
    static final String SOURCE_MAVEN_JVM = "Maven JVM";
    static final String SOURCE_PATH = "PATH";
    static final String SOURCE_COMMON = "common install folders";
    private static final long VERSION_TIMEOUT_SECONDS = 10;
    private static final Pattern VERSION_QUOTED = Pattern.compile("version\\s+\"([^\"]+)\"");
    private static final Pattern VERSION_BARE = Pattern.compile("\\b(?:openjdk|java)\\s+([0-9][^\\s]*)");

    /** Returns the Java major version of an executable, or a negative number when it cannot be read. */
    interface VersionProbe {
        int majorVersion(File executable) throws IOException;
    }

    static final class Selection {
        private final File executable;
        private final int majorVersion;
        private final String source;

        Selection(File executable, int majorVersion, String source) {
            this.executable = executable.getAbsoluteFile();
            this.majorVersion = majorVersion;
            this.source = source;
        }

        File executable() {
            return executable;
        }

        int majorVersion() {
            return majorVersion;
        }

        String source() {
            return source;
        }
    }

    private ServerJava() {
    }

    /**
     * Validates an explicitly configured Java home or executable, or finds one when {@code configured} is
     * {@code null}. Returns {@code null} when discovery finds no Java 11+.
     *
     * @throws IllegalArgumentException when an explicit path is invalid or older than Java 11
     */
    static Selection select(File configured, Map<String, String> env, String mavenJavaHome, Path userHome,
                            boolean windows, VersionProbe probe) {
        if (configured != null && !configured.getPath().trim().isEmpty()) {
            return validate(configured, SOURCE_PARAMETER, windows, probe);
        }
        for (Candidate candidate : candidates(env, mavenJavaHome, userHome, windows)) {
            int major;
            try {
                major = probe.majorVersion(candidate.executable);
            } catch (IOException | RuntimeException ignored) {
                continue;
            }
            if (major >= MINIMUM_VERSION) {
                return new Selection(candidate.executable, major, candidate.source);
            }
        }
        return null;
    }

    /** Validates one Java home or java executable and requires Java 11 or newer. */
    static Selection validate(File configured, String source, boolean windows, VersionProbe probe) {
        String raw = configured == null ? "" : configured.getPath().trim();
        if (raw.isEmpty()) {
            throw new IllegalArgumentException("Invalid Java for " + source + ": no path configured");
        }
        File file = new File(raw).getAbsoluteFile();
        if (!file.exists()) {
            throw new IllegalArgumentException("Invalid Java for " + source + ": " + file + " does not exist");
        }
        File executable;
        if (file.isDirectory()) {
            executable = javaExecutable(file, windows);
            if (executable == null) {
                throw new IllegalArgumentException("Invalid Java for " + source + ": " + file
                        + " does not contain bin/java or bin/java.exe");
            }
        } else if (file.isFile()) {
            executable = file;
        } else {
            throw new IllegalArgumentException("Invalid Java for " + source + ": " + file
                    + " is not a file or directory");
        }
        int major;
        try {
            major = probe.majorVersion(executable);
        } catch (IOException e) {
            throw new IllegalArgumentException("Invalid Java for " + source + ": cannot run " + executable
                    + ": " + e.getMessage(), e);
        }
        if (major < 0) {
            throw new IllegalArgumentException("Invalid Java for " + source + ": cannot read the Java version of "
                    + executable);
        }
        if (major < MINIMUM_VERSION) {
            throw new IllegalArgumentException("Invalid Java for " + source + ": " + executable + " is Java "
                    + major + "; the SwingPilot MCP server needs Java 11 or newer. Pass "
                    + "-Dswingpilot.javaHome=C:\\path\\to\\jdk-11");
        }
        return new Selection(executable, major, source);
    }

    /** Runs {@code java -version} and parses the major version. */
    static int parseMajorVersion(String output) {
        if (output == null) {
            return -1;
        }
        String version = null;
        Matcher quoted = VERSION_QUOTED.matcher(output);
        if (quoted.find()) {
            version = quoted.group(1);
        } else {
            Matcher bare = VERSION_BARE.matcher(output);
            if (bare.find()) {
                version = bare.group(1);
            }
        }
        if (version == null) {
            return -1;
        }
        String value = version.trim();
        if (value.startsWith("1.")) {
            value = value.substring(2);
        }
        int end = 0;
        while (end < value.length() && Character.isDigit(value.charAt(end))) {
            end++;
        }
        if (end == 0) {
            return -1;
        }
        try {
            return Integer.parseInt(value.substring(0, end));
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    static VersionProbe processProbe() {
        return new ProcessProbe();
    }

    private static final class ProcessProbe implements VersionProbe {
        @Override
        public int majorVersion(File executable) throws IOException {
            ProcessBuilder builder = new ProcessBuilder(executable.getAbsolutePath(), "-version");
            builder.redirectErrorStream(true);
            Process process = builder.start();
            try {
                boolean finished;
                try {
                    finished = process.waitFor(VERSION_TIMEOUT_SECONDS, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IOException("interrupted while running " + executable + " -version", e);
                }
                if (!finished) {
                    process.destroyForcibly();
                    throw new IOException("timed out while running " + executable + " -version");
                }
                String output = new String(readAll(process), StandardCharsets.UTF_8);
                if (process.exitValue() != 0) {
                    throw new IOException(executable + " -version exited with code " + process.exitValue());
                }
                int major = parseMajorVersion(output);
                if (major < 0) {
                    throw new IOException("cannot read the Java version from " + executable + " -version");
                }
                return major;
            } finally {
                process.destroy();
            }
        }

        private static byte[] readAll(Process process) throws IOException {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            int read;
            java.io.InputStream in = process.getInputStream();
            while ((read = in.read(buffer)) >= 0) {
                out.write(buffer, 0, read);
            }
            return out.toByteArray();
        }
    }

    private static final class Candidate {
        private final File executable;
        private final String source;

        Candidate(File executable, String source) {
            this.executable = executable;
            this.source = source;
        }
    }

    private static List<Candidate> candidates(Map<String, String> env, String mavenJavaHome, Path userHome,
                                               boolean windows) {
        Map<String, Candidate> candidates = new LinkedHashMap<String, Candidate>();
        String javaHome = envValue(env, "JAVA_HOME");
        if (javaHome != null) {
            addHome(candidates, new File(javaHome), SOURCE_JAVA_HOME, windows);
        }
        String jdkHome = envValue(env, "JDK_HOME");
        if (jdkHome != null) {
            addHome(candidates, new File(jdkHome), SOURCE_JDK_HOME, windows);
        }
        if (mavenJavaHome != null && !mavenJavaHome.trim().isEmpty()) {
            addHome(candidates, new File(mavenJavaHome.trim()), SOURCE_MAVEN_JVM, windows);
        }
        if (env != null) {
            for (Map.Entry<String, String> entry : env.entrySet()) {
                String name = entry.getKey();
                if (name == null || entry.getValue() == null || entry.getValue().trim().isEmpty()) {
                    continue;
                }
                if (name.startsWith("JAVA_HOME_") || (name.startsWith("JDK") && name.endsWith("_HOME"))) {
                    addHome(candidates, new File(entry.getValue().trim()), name, windows);
                }
            }
            String path = env.get("PATH");
            if (path != null) {
                for (String entry : path.split(Pattern.quote(File.pathSeparator))) {
                    if (entry.trim().isEmpty()) {
                        continue;
                    }
                    File bin = new File(entry.trim());
                    addExecutable(candidates, javaExecutable(bin, windows), SOURCE_PATH);
                    if (bin.getParentFile() != null) {
                        addHome(candidates, bin.getParentFile(), SOURCE_PATH, windows);
                    }
                }
            }
        }
        List<File> roots = new ArrayList<File>();
        if (windows) {
            String programFiles = envValue(env, "ProgramFiles");
            if (programFiles == null) {
                programFiles = "C:\\Program Files";
            }
            File pf = new File(programFiles);
            for (String vendor : new String[]{"Eclipse Adoptium", "Java", "Zulu", "Microsoft", "BellSoft",
                    "Amazon Corretto", "Semeru"}) {
                roots.add(new File(pf, vendor));
            }
            if (userHome != null) {
                roots.add(userHome.resolve(".jdks").toFile());
            }
        } else {
            roots.add(new File("/usr/lib/jvm"));
            if (userHome != null) {
                roots.add(userHome.resolve(".jdks").toFile());
                roots.add(userHome.resolve(".sdkman").resolve("candidates").resolve("java").toFile());
            }
            roots.add(new File("/Library/Java/JavaVirtualMachines"));
        }
        for (File root : roots) {
            if (root.isDirectory()) {
                DirectoryStream<Path> stream = null;
                try {
                    stream = Files.newDirectoryStream(root.toPath());
                    for (Path child : stream) {
                        if (Files.isDirectory(child)) {
                            addHome(candidates, child.toFile(), SOURCE_COMMON, windows);
                        }
                    }
                } catch (IOException ignored) {
                    // unreadable directory
                } finally {
                    if (stream != null) {
                        try {
                            stream.close();
                        } catch (IOException ignored) {
                            // nothing to do
                        }
                    }
                }
            }
        }
        return new ArrayList<Candidate>(candidates.values());
    }

    private static void addHome(Map<String, Candidate> candidates, File home, String source, boolean windows) {
        addExecutable(candidates, javaExecutable(home, windows), source);
    }

    private static void addExecutable(Map<String, Candidate> candidates, File executable, String source) {
        if (executable == null || !executable.isFile()) {
            return;
        }
        File normalized = executable.getAbsoluteFile();
        String key = normalized.getPath();
        if (!candidates.containsKey(key)) {
            candidates.put(key, new Candidate(normalized, source));
        }
    }

    private static File javaExecutable(File directory, boolean windows) {
        if (directory == null) {
            return null;
        }
        List<String> names = windows
                ? Arrays.asList("java.exe", "java")
                : Arrays.asList("java", "java.exe");
        for (String name : names) {
            File executable = new File(new File(directory, "bin"), name);
            if (executable.isFile()) {
                return executable;
            }
        }
        return null;
    }

    private static String envValue(Map<String, String> env, String name) {
        if (env == null) {
            return null;
        }
        String value = env.get(name);
        if (value == null || value.trim().isEmpty()) {
            return null;
        }
        return value.trim();
    }

    static boolean isWindowsOs(String osName) {
        return osName != null && osName.toLowerCase(Locale.ROOT).startsWith("windows");
    }
}
