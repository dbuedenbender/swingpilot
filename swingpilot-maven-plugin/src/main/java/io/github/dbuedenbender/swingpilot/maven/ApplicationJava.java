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

import org.apache.maven.toolchain.Toolchain;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

/**
 * Selects the JDK that runs the application. The order is the {@code javaHome} parameter, then the JDK
 * toolchain selected in the Maven build context by {@code maven-toolchains-plugin}, then the JVM that runs
 * Maven. Every choice is validated before the application is started.
 */
final class ApplicationJava {

    static final String SOURCE_PARAMETER = "parameter javaHome";
    static final String SOURCE_TOOLCHAIN = "Maven toolchain";
    static final String SOURCE_MAVEN_JVM = "Maven JVM";
    private static final long VERSION_TIMEOUT_SECONDS = 10;

    private final File home;
    private final File executable;
    private final String source;

    private ApplicationJava(File home, File executable, String source) {
        this.home = home;
        this.executable = executable;
        this.source = source;
    }

    /**
     * Selects and validates the application JDK.
     *
     * @throws IllegalArgumentException when the chosen Java home or executable does not exist
     */
    static ApplicationJava select(File javaHome, Toolchain toolchain, String mavenJavaHome, boolean windows) {
        String explicit = pathOf(javaHome);
        if (explicit != null) {
            return validate(new File(explicit), SOURCE_PARAMETER, windows);
        }
        if (toolchain != null) {
            String tool = toolchain.findTool("java");
            if (tool == null || tool.trim().isEmpty()) {
                throw new IllegalArgumentException("Invalid Java home for " + SOURCE_TOOLCHAIN
                        + ": the toolchain does not provide a java executable; configure jdkHome in "
                        + "toolchains.xml");
            }
            File toolExecutable = new File(tool.trim());
            File bin = toolExecutable.getParentFile();
            File toolHome = bin == null ? null : bin.getParentFile();
            if (toolHome == null) {
                throw new IllegalArgumentException("Invalid Java home for " + SOURCE_TOOLCHAIN + ": "
                        + tool.trim() + " is not inside a JDK bin directory");
            }
            return validate(toolHome, SOURCE_TOOLCHAIN, windows);
        }
        String maven = mavenJavaHome == null ? "" : mavenJavaHome;
        return validate(new File(maven), SOURCE_MAVEN_JVM, windows);
    }

    File home() {
        return home;
    }

    File executable() {
        return executable;
    }

    String source() {
        return source;
    }

    /** Runs {@code java -version} and returns its first output line. */
    String version() throws IOException {
        ProcessBuilder builder = new ProcessBuilder(executable.getAbsolutePath(), "-version");
        builder.redirectErrorStream(true);
        Process process = builder.start();
        try {
            boolean finished;
            try {
                finished = process.waitFor(VERSION_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IOException("Interrupted while running " + executable + " -version", e);
            }
            if (!finished) {
                process.destroyForcibly();
                throw new IOException("Timed out while running " + executable + " -version");
            }
            String first = firstLine(process);
            if (process.exitValue() != 0) {
                throw new IOException(executable + " -version exited with code " + process.exitValue());
            }
            if (first == null) {
                throw new IOException(executable + " -version produced no output");
            }
            return first;
        } finally {
            process.destroy();
        }
    }

    private static String firstLine(Process process) throws IOException {
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                String trimmed = line.trim();
                if (!trimmed.isEmpty()) {
                    return trimmed;
                }
            }
        }
        return null;
    }

    private static ApplicationJava validate(File home, String source, boolean windows) {
        String path = home == null ? "" : home.getPath().trim();
        if (path.isEmpty()) {
            throw new IllegalArgumentException("Invalid Java home for " + source + ": no path configured");
        }
        File directory = new File(path).getAbsoluteFile();
        if (!directory.exists()) {
            throw new IllegalArgumentException("Invalid Java home for " + source + ": " + directory
                    + " does not exist");
        }
        if (!directory.isDirectory()) {
            throw new IllegalArgumentException("Invalid Java home for " + source + ": " + directory
                    + " is not a directory");
        }
        File executable = executable(directory, windows);
        if (!executable.isFile()) {
            throw new IllegalArgumentException("Invalid Java home for " + source + ": " + directory
                    + " does not contain " + executable);
        }
        return new ApplicationJava(directory, executable, source);
    }

    static File executable(File home, boolean windows) {
        return new File(new File(home, "bin"), windows ? "java.exe" : "java");
    }

    private static String pathOf(File file) {
        if (file == null) {
            return null;
        }
        String trimmed = file.getPath().trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
