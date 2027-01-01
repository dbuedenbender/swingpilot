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

import java.io.File;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Finds a JDK with the Attach API when the MCP server runs on a JRE. */
final class JdkLocator {

    private JdkLocator() {
    }

    static Path findJava() {
        List<Path> candidates = new ArrayList<>();
        String javaHome = System.getProperty("java.home");
        if (javaHome != null && !javaHome.isBlank()) {
            Path home = Path.of(javaHome).toAbsolutePath().normalize();
            candidates.add(home);
            if (home.getParent() != null) {
                candidates.add(home.getParent());
            }
        }
        for (String name : new String[]{"JAVA_HOME", "JDK_HOME"}) {
            String value = System.getenv(name);
            if (value != null && !value.isBlank()) {
                candidates.add(Path.of(value));
            }
        }
        for (String name : System.getenv().keySet()) {
            if (name.startsWith("JAVA_HOME_") || (name.startsWith("JDK") && name.endsWith("_HOME"))) {
                String value = System.getenv(name);
                if (value != null && !value.isBlank()) {
                    candidates.add(Path.of(value));
                }
            }
        }
        String path = System.getenv("PATH");
        if (path != null) {
            for (String entry : path.split(java.util.regex.Pattern.quote(File.pathSeparator))) {
                if (entry.isBlank()) {
                    continue;
                }
                Path bin = Path.of(entry);
                if (Files.isRegularFile(bin.resolve("javac.exe")) || Files.isRegularFile(bin.resolve("javac"))) {
                    candidates.add(bin.getParent());
                }
            }
        }
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        List<Path> roots = new ArrayList<>();
        if (os.startsWith("windows")) {
            String programFiles = System.getenv("ProgramFiles");
            if (programFiles != null) {
                roots.add(Path.of(programFiles, "Eclipse Adoptium"));
                roots.add(Path.of(programFiles, "Java"));
                roots.add(Path.of(programFiles, "Zulu"));
                roots.add(Path.of(programFiles, "Microsoft"));
            }
            String userHome = System.getProperty("user.home");
            if (userHome != null) {
                roots.add(Path.of(userHome, ".jdks"));
            }
        } else {
            roots.add(Path.of("/usr/lib/jvm"));
            String userHome = System.getProperty("user.home");
            if (userHome != null) {
                roots.add(Path.of(userHome, ".jdks"));
                roots.add(Path.of(userHome, ".sdkman", "candidates", "java"));
            }
            roots.add(Path.of("/Library/Java/JavaVirtualMachines"));
        }
        for (Path root : roots) {
            addChildren(root, candidates);
        }
        for (Path home : candidates) {
            Path java = javaExecutable(home);
            if (java != null && isJdk(home)) {
                return java;
            }
        }
        return null;
    }

    private static void addChildren(Path root, List<Path> candidates) {
        if (!Files.isDirectory(root)) {
            return;
        }
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(root)) {
            for (Path child : stream) {
                if (Files.isDirectory(child)) {
                    candidates.add(child);
                }
            }
        } catch (Exception ignored) {
            // unreadable directory
        }
    }

    static boolean isJdk(Path home) {
        return javaExecutable(home) != null
                && (Files.isRegularFile(home.resolve("bin").resolve("javac.exe"))
                || Files.isRegularFile(home.resolve("bin").resolve("javac"))
                || Files.isRegularFile(home.resolve("lib").resolve("tools.jar"))
                || Files.isDirectory(home.resolve("jmods")));
    }

    private static Path javaExecutable(Path home) {
        Path exe = home.resolve("bin").resolve("java.exe");
        if (Files.isRegularFile(exe)) {
            return exe;
        }
        Path one = home.resolve("bin").resolve("java");
        return Files.isRegularFile(one) ? one : null;
    }
}
