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

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ServerJavaTest {

    private static Path javaExecutable(Path home, boolean windows) throws IOException {
        Path bin = home.resolve("bin");
        Files.createDirectories(bin);
        return Files.createFile(bin.resolve(windows ? "java.exe" : "java"));
    }

    private static ServerJava.VersionProbe probe(final Map<String, Integer> versions) {
        return new ServerJava.VersionProbe() {
            @Override
            public int majorVersion(File executable) throws IOException {
                Integer version = versions.get(executable.getAbsolutePath());
                if (version == null) {
                    throw new IOException("not runnable: " + executable);
                }
                return version;
            }
        };
    }

    @Test
    void parsesModernAndLegacyVersionOutput() {
        assertEquals(17, ServerJava.parseMajorVersion("openjdk version \"17.0.2\" 2022-01-18"));
        assertEquals(11, ServerJava.parseMajorVersion("java version \"11.0.20\" 2023-07-18 LTS"));
        assertEquals(8, ServerJava.parseMajorVersion("java version \"1.8.0_402\""));
        assertEquals(21, ServerJava.parseMajorVersion("openjdk version \"21-ea\""));
        assertEquals(17, ServerJava.parseMajorVersion("openjdk 17.0.1 2021-10-19"));
        assertEquals(-1, ServerJava.parseMajorVersion("not a version"));
        assertEquals(-1, ServerJava.parseMajorVersion(null));
        assertEquals(-1, ServerJava.parseMajorVersion("version \"x\""));
    }

    @Test
    void validatesExplicitHomeExecutableAndLowVersions(@TempDir Path temp) throws Exception {
        boolean windows = ServerJava.isWindowsOs(System.getProperty("os.name", ""));
        Path home = temp.resolve("jdk-17");
        Path executable = javaExecutable(home, windows);
        Map<String, Integer> versions = new HashMap<String, Integer>();
        versions.put(executable.toFile().getAbsolutePath(), 17);

        ServerJava.Selection fromHome = ServerJava.select(home.toFile(), new HashMap<String, String>(),
                null, temp, windows, probe(versions));
        assertEquals(executable.toFile().getAbsolutePath(), fromHome.executable().getPath());
        assertEquals(17, fromHome.majorVersion());
        assertEquals(ServerJava.SOURCE_PARAMETER, fromHome.source());

        ServerJava.Selection fromExe = ServerJava.validate(executable.toFile(), "test", windows,
                probe(versions));
        assertEquals(executable.toFile().getAbsolutePath(), fromExe.executable().getPath());

        Map<String, Integer> old = new HashMap<String, Integer>();
        old.put(executable.toFile().getAbsolutePath(), 8);
        IllegalArgumentException low = assertThrows(IllegalArgumentException.class,
                () -> ServerJava.validate(home.toFile(), ServerJava.SOURCE_PARAMETER, windows, probe(old)));
        assertTrue(low.getMessage().contains("is Java 8"), low.getMessage());
        assertTrue(low.getMessage().contains("Java 11 or newer"), low.getMessage());

        IllegalArgumentException missing = assertThrows(IllegalArgumentException.class,
                () -> ServerJava.validate(temp.resolve("missing").toFile(), "test", windows,
                        probe(versions)));
        assertTrue(missing.getMessage().contains("does not exist"), missing.getMessage());

        Path empty = Files.createDirectory(temp.resolve("empty"));
        IllegalArgumentException noExe = assertThrows(IllegalArgumentException.class,
                () -> ServerJava.validate(empty.toFile(), "test", windows, probe(versions)));
        assertTrue(noExe.getMessage().contains("does not contain bin/java"), noExe.getMessage());

        Path file = Files.createFile(temp.resolve("java-file"));
        IllegalArgumentException cannotRun = assertThrows(IllegalArgumentException.class,
                () -> ServerJava.validate(file.toFile(), "test", windows, probe(versions)));
        assertTrue(cannotRun.getMessage().contains("cannot run"), cannotRun.getMessage());

        IllegalArgumentException blank = assertThrows(IllegalArgumentException.class,
                () -> ServerJava.validate(new File("  "), "test", windows, probe(versions)));
        assertTrue(blank.getMessage().contains("no path configured"), blank.getMessage());

        Map<String, Integer> unreadable = new HashMap<String, Integer>();
        unreadable.put(executable.toFile().getAbsolutePath(), -1);
        IllegalArgumentException noVersion = assertThrows(IllegalArgumentException.class,
                () -> ServerJava.validate(home.toFile(), "test", windows, probe(unreadable)));
        assertTrue(noVersion.getMessage().contains("cannot read the Java version"), noVersion.getMessage());
    }

    @Test
    void discoversJavaFromEnvironmentMavenJvmPathAndFolders(@TempDir Path temp) throws Exception {
        boolean windows = ServerJava.isWindowsOs(System.getProperty("os.name", ""));
        Path javaHome = temp.resolve("jdk-home");
        Path javaExe = javaExecutable(javaHome, windows);
        Map<String, Integer> versions = new HashMap<String, Integer>();
        versions.put(javaExe.toFile().getAbsolutePath(), 17);
        Map<String, String> env = new HashMap<String, String>();
        env.put("JAVA_HOME", javaHome.toString());
        ServerJava.Selection fromEnv = ServerJava.select(null, env, null, temp, windows, probe(versions));
        assertNotNull(fromEnv);
        assertEquals(ServerJava.SOURCE_JAVA_HOME, fromEnv.source());

        env.clear();
        env.put("JDK_HOME", javaHome.toString());
        assertEquals(ServerJava.SOURCE_JDK_HOME,
                ServerJava.select(null, env, null, temp, windows, probe(versions)).source());

        env.clear();
        assertEquals(ServerJava.SOURCE_MAVEN_JVM,
                ServerJava.select(null, env, javaHome.toString(), temp, windows, probe(versions)).source());

        env.put("JDK17_HOME", javaHome.toString());
        assertEquals("JDK17_HOME",
                ServerJava.select(null, env, null, temp, windows, probe(versions)).source());

        env.clear();
        env.put("PATH", javaHome.resolve("bin").toString());
        assertEquals(ServerJava.SOURCE_PATH,
                ServerJava.select(null, env, null, temp, windows, probe(versions)).source());

        Path common = temp.resolve("ProgramFiles").resolve("Eclipse Adoptium").resolve("jdk-17");
        Path commonExe = javaExecutable(common, true);
        Map<String, Integer> commonVersions = new HashMap<String, Integer>();
        commonVersions.put(commonExe.toFile().getAbsolutePath(), 17);
        Map<String, String> commonEnv = new HashMap<String, String>();
        commonEnv.put("ProgramFiles", temp.resolve("ProgramFiles").toString());
        ServerJava.Selection discovered = ServerJava.select(null, commonEnv, null, temp, true,
                probe(commonVersions));
        assertNotNull(discovered);
        assertEquals(ServerJava.SOURCE_COMMON, discovered.source());

        Path unixHome = temp.resolve(".jdks");
        Path unixExe = javaExecutable(unixHome.resolve("jdk-17"), false);
        commonVersions.put(unixExe.toFile().getAbsolutePath(), 17);
        ServerJava.Selection unixDiscovered = ServerJava.select(null, new HashMap<String, String>(), null, temp,
                false, probe(commonVersions));
        assertNotNull(unixDiscovered);
        assertEquals(ServerJava.SOURCE_COMMON, unixDiscovered.source());
    }

    @Test
    void skipsOldJavasAndReturnsNullWhenNoneMatch(@TempDir Path temp) throws Exception {
        boolean windows = ServerJava.isWindowsOs(System.getProperty("os.name", ""));
        Path oldHome = temp.resolve("jdk-8");
        Path oldExe = javaExecutable(oldHome, windows);
        Path newHome = temp.resolve("jdk-17");
        Path newExe = javaExecutable(newHome, windows);
        Map<String, String> env = new HashMap<String, String>();
        env.put("JAVA_HOME", oldHome.toString());
        ServerJava.Selection selected = ServerJava.select(null, env, newHome.toString(), temp, windows,
                new ServerJava.VersionProbe() {
                    @Override
                    public int majorVersion(File executable) throws IOException {
                        if (executable.equals(oldExe.toFile().getAbsoluteFile())) {
                            return 8;
                        }
                        if (executable.equals(newExe.toFile().getAbsoluteFile())) {
                            return 17;
                        }
                        throw new IOException("missing");
                    }
                });
        assertNotNull(selected);
        assertEquals(newExe.toFile().getAbsolutePath(), selected.executable().getPath());

        ServerJava.VersionProbe allOld = new ServerJava.VersionProbe() {
            @Override
            public int majorVersion(File executable) {
                return 8;
            }
        };
        assertNull(ServerJava.select(null, new HashMap<String, String>(), null, temp, windows, allOld));
        assertTrue(ServerJava.select(null, new HashMap<String, String>(), null, temp, windows,
                new ServerJava.VersionProbe() {
                    @Override
                    public int majorVersion(File executable) throws IOException {
                        throw new IOException("broken");
                    }
                }) == null);
        assertFalse(ServerJava.isWindowsOs("Linux"));
        assertTrue(ServerJava.isWindowsOs("Windows 11"));
    }

    @Test
    void processProbeReadsTheRunningJavaVersion(@TempDir Path temp) throws Exception {
        Path javaHome = new File(System.getProperty("java.home")).toPath();
        boolean windows = ServerJava.isWindowsOs(System.getProperty("os.name", ""));
        Path exe = javaHome.resolve("bin").resolve(windows ? "java.exe" : "java");
        if (!Files.isRegularFile(exe)) {
            exe = javaHome.resolve("bin").resolve(windows ? "java" : "java.exe");
        }
        int major = ServerJava.processProbe().majorVersion(exe.toFile());
        assertTrue(major >= 11, "test JVM must be Java 11+ but was " + major);
        IOException error = assertThrows(IOException.class,
                () -> ServerJava.processProbe().majorVersion(javaExecutable(temp.resolve("fake"), windows)
                        .toFile()));
        assertTrue(error.getMessage().contains("java"), error.getMessage());
    }
}
