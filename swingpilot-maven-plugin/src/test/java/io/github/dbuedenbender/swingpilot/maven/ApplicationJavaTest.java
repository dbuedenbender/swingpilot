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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ApplicationJavaTest {

    private static Path executable(Path home, boolean windows) throws IOException {
        Path bin = home.resolve("bin");
        Files.createDirectories(bin);
        return Files.createFile(bin.resolve(windows ? "java.exe" : "java"));
    }

    private static Toolchain toolchain(final String javaExecutable) {
        return new Toolchain() {
            @Override
            public String getType() {
                return "jdk";
            }

            @Override
            public String findTool(String tool) {
                return "java".equals(tool) ? javaExecutable : null;
            }
        };
    }

    @Test
    void prefersTheParameterOverTheToolchainAndMavenJvm(@TempDir Path temp) throws Exception {
        boolean windows = RunMojo.isWindows();
        Path home = temp.resolve("jdk-app");
        Path java = executable(home, windows);
        File mavenHome = new File(System.getProperty("java.home"));

        ApplicationJava selected = ApplicationJava.select(home.toFile(),
                toolchain(temp.resolve("other/bin/java").toString()), mavenHome.getPath(), windows);

        assertEquals(home.toFile().getAbsoluteFile(), selected.home());
        assertEquals(java.toFile().getAbsoluteFile(), selected.executable());
        assertEquals(ApplicationJava.SOURCE_PARAMETER, selected.source());
    }

    @Test
    void usesTheMavenToolchainWithoutParameter() throws Exception {
        boolean windows = RunMojo.isWindows();
        File mavenHome = new File(System.getProperty("java.home"));
        File execut = ApplicationJava.executable(mavenHome, windows).getAbsoluteFile();

        ApplicationJava selected = ApplicationJava.select(null, toolchain(execut.getPath()),
                new File(System.getProperty("java.home")).getPath(), windows);

        assertEquals(mavenHome.getAbsoluteFile(), selected.home());
        assertEquals(execut, selected.executable());
        assertEquals(ApplicationJava.SOURCE_TOOLCHAIN, selected.source());
    }

    @Test
    void fallsBackToTheMavenJvm() {
        boolean windows = RunMojo.isWindows();
        String mavenHome = System.getProperty("java.home");

        ApplicationJava selected = ApplicationJava.select(new File("   "), null, mavenHome, windows);

        assertEquals(new File(mavenHome).getAbsoluteFile(), selected.home());
        assertEquals(ApplicationJava.executable(new File(mavenHome), windows).getAbsoluteFile(),
                selected.executable());
        assertEquals(ApplicationJava.SOURCE_MAVEN_JVM, selected.source());
    }

    @Test
    void rejectsMissingAndIncompleteJavaHomes(@TempDir Path temp) throws Exception {
        boolean windows = RunMojo.isWindows();
        Path missing = temp.resolve("missing-jdk");
        IllegalArgumentException absent = assertThrows(IllegalArgumentException.class,
                () -> ApplicationJava.select(missing.toFile(), null, null, windows));
        assertTrue(absent.getMessage().contains("Invalid Java home for parameter javaHome"), absent.getMessage());
        assertTrue(absent.getMessage().contains("does not exist"), absent.getMessage());

        Path file = Files.createFile(temp.resolve("not-a-dir"));
        IllegalArgumentException notDirectory = assertThrows(IllegalArgumentException.class,
                () -> ApplicationJava.select(file.toFile(), null, null, windows));
        assertTrue(notDirectory.getMessage().contains("is not a directory"), notDirectory.getMessage());

        Path empty = Files.createDirectory(temp.resolve("empty-jdk"));
        IllegalArgumentException noExecutable = assertThrows(IllegalArgumentException.class,
                () -> ApplicationJava.select(empty.toFile(), null, null, windows));
        assertTrue(noExecutable.getMessage().contains("does not contain"), noExecutable.getMessage());
    }

    @Test
    void rejectsAToolchainWithoutJavaOrAnInvalidHome(@TempDir Path temp) throws Exception {
        boolean windows = RunMojo.isWindows();
        IllegalArgumentException missingTool = assertThrows(IllegalArgumentException.class,
                () -> ApplicationJava.select(null, toolchain(null), null, windows));
        assertTrue(missingTool.getMessage().contains("Maven toolchain"), missingTool.getMessage());
        assertTrue(missingTool.getMessage().contains("does not provide a java executable"),
                missingTool.getMessage());

        IllegalArgumentException outsideBin = assertThrows(IllegalArgumentException.class,
                () -> ApplicationJava.select(null, toolchain("java"), null, windows));
        assertTrue(outsideBin.getMessage().contains("not inside a JDK bin directory"),
                outsideBin.getMessage());

        String missing = temp.resolve("gone/bin/java").toString();
        IllegalArgumentException invalidHome = assertThrows(IllegalArgumentException.class,
                () -> ApplicationJava.select(null, toolchain(missing), null, windows));
        assertTrue(invalidHome.getMessage().contains("Maven toolchain"), invalidHome.getMessage());
        assertTrue(invalidHome.getMessage().contains("does not exist"), invalidHome.getMessage());
    }

    @Test
    void printsTheVersionOfTheChosenJdk(@TempDir Path temp) throws Exception {
        boolean windows = RunMojo.isWindows();
        String mavenHome = System.getProperty("java.home");
        ApplicationJava selected = ApplicationJava.select(null, null, mavenHome, windows);
        String version = selected.version();
        assertTrue(version.toLowerCase().contains("version"), version);

        Path fakeHome = temp.resolve("fake-jdk");
        Files.createDirectories(fakeHome.resolve("bin"));
        Files.createFile(fakeHome.resolve("bin").resolve(windows ? "java.exe" : "java"));
        ApplicationJava fake = ApplicationJava.select(fakeHome.toFile(), null, null, windows);
        IOException error = assertThrows(IOException.class, fake::version);
        assertTrue(error.getMessage().contains("fake-jdk"), error.getMessage());
    }
}
