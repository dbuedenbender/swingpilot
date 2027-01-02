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

import org.apache.maven.execution.MavenSession;
import org.apache.maven.model.Build;
import org.apache.maven.model.Dependency;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugin.logging.Log;
import org.apache.maven.project.MavenProject;
import org.apache.maven.toolchain.Toolchain;
import org.apache.maven.toolchain.ToolchainManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SuppressWarnings("deprecation")
class RunMojoTest {

    private static void set(Object target, String name, Object value) throws Exception {
        Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

    private static MavenProject project(String artifactId, String packaging, Path basedir) {
        MavenProject project = new MavenProject();
        project.setGroupId("test");
        project.setArtifactId(artifactId);
        project.setVersion("1.0");
        project.setPackaging(packaging);
        project.setFile(basedir.resolve("pom.xml").toFile());
        Build build = new Build();
        build.setDirectory(basedir.resolve("target").toString());
        build.setOutputDirectory(basedir.resolve("target/classes").toString());
        build.setFinalName(artifactId + "-1.0");
        project.setBuild(build);
        return project;
    }

    private static RunMojo mojo(MavenProject project, MavenSession session, String mainClass, Log log) throws Exception {
        RunMojo mojo = new RunMojo();
        set(mojo, "project", project);
        set(mojo, "session", session);
        set(mojo, "mainClass", mainClass);
        mojo.setLog(log);
        return mojo;
    }

    private static MavenSession session(MavenProject... projects) {
        MavenSession session = new MavenSession(null,
                (org.eclipse.aether.RepositorySystemSession) null,
                new org.apache.maven.execution.DefaultMavenExecutionRequest(),
                new org.apache.maven.execution.DefaultMavenExecutionResult());
        session.setProjects(Arrays.asList(projects));
        return session;
    }

    private static ToolchainManager toolchainManager(final Toolchain toolchain) {
        return new ToolchainManager() {
            @Override
            public Toolchain getToolchainFromBuildContext(String type, MavenSession session) {
                return "jdk".equals(type) ? toolchain : null;
            }

            @Override
            public List<Toolchain> getToolchains(MavenSession session, String type,
                                                java.util.Map<String, String> requirements) {
                return toolchain == null ? Collections.<Toolchain>emptyList()
                        : Collections.singletonList(toolchain);
            }
        };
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

    private static String currentJavaExecutable() {
        return ApplicationJava.executable(new File(System.getProperty("java.home")), RunMojo.isWindows())
                .getAbsolutePath();
    }

    @Test
    void buildsTheLaunchCommandWithTheAgentAndRegistryDefaults() {
        List<String> command = RunMojo.launchCommand("/jdk/bin/java", "/tmp/agent.jar", "classes:lib.jar",
                "com.example.Main");
        assertEquals(Arrays.asList("/jdk/bin/java", "-javaagent:/tmp/agent.jar=port=0,token=auto", "-cp",
                "classes:lib.jar", "com.example.Main"), command);
        assertTrue(RunMojo.javaExecutable().length() > 0);
    }

    @Test
    void skipsParentPomsAndLibraryModulesInAReactor(@TempDir Path temp) throws Exception {
        MavenProject parent = project("parent", "pom", temp);
        MavenProject lib = project("lib", "jar", temp);
        MavenProject app = project("app", "jar", temp);
        Dependency dependency = new Dependency();
        dependency.setGroupId("test");
        dependency.setArtifactId("lib");
        dependency.setVersion("1.0");
        app.setDependencies(Arrays.asList(dependency));
        MavenSession session = new MavenSession(null, (org.eclipse.aether.RepositorySystemSession) null, new org.apache.maven.execution.DefaultMavenExecutionRequest(), new org.apache.maven.execution.DefaultMavenExecutionResult());
        session.setProjects(Arrays.asList(parent, lib, app));

        List<String> lines = new ArrayList<String>();
        mojo(parent, session, null, new RecordingLog(lines)).execute();
        assertTrue(lines.get(0).contains("Skipping parent"), String.valueOf(lines));
        lines.clear();
        mojo(lib, session, null, new RecordingLog(lines)).execute();
        assertTrue(lines.get(0).contains("Skipping lib"), String.valueOf(lines));

        MojoExecutionException error = assertThrows(MojoExecutionException.class,
                () -> mojo(app, session, null, new RecordingLog(new ArrayList<String>())).execute());
        assertTrue(error.getMessage().contains("Could not determine the main class for app"), error.getMessage());
    }

    @Test
    void rejectsAProjectWithoutMainClass() throws Exception {
        MavenProject project = project("app", "jar", Files.createTempDirectory("run-mojo"));
        MojoExecutionException error = assertThrows(MojoExecutionException.class,
                () -> mojo(project, null, null, new RecordingLog(new ArrayList<String>())).execute());
        assertTrue(error.getMessage().contains("-Dswingpilot.mainClass"), error.getMessage());
    }

    private static Path testClasses() throws Exception {
        return java.nio.file.Paths.get(RunMojoTest.class.getProtectionDomain().getCodeSource().getLocation()
                .toURI());
    }

    @Test
    void startsTheApplicationWithAgentAndTokenDirectory(@TempDir Path temp) throws Exception {
        MavenProject project = project("app", "jar", temp);
        project.getBuild().setOutputDirectory(testClasses().toString());
        MavenSession session = new MavenSession(null, (org.eclipse.aether.RepositorySystemSession) null, new org.apache.maven.execution.DefaultMavenExecutionRequest(), new org.apache.maven.execution.DefaultMavenExecutionResult());
        session.setProjects(Arrays.asList(project));
        String previousTokenDir = System.getProperty("swingpilot.tokenDir");
        System.setProperty("swingpilot.tokenDir", temp.resolve("tokens").toString());
        try {
            List<String> lines = new ArrayList<String>();
            mojo(project, session, MarkerMain.class.getName(), new RecordingLog(lines)).execute();
            String marker = new String(Files.readAllBytes(temp.resolve("run-marker.txt")), StandardCharsets.UTF_8);
            assertTrue(marker.contains("-javaagent:"), marker);
            assertTrue(marker.contains("port=0,token=auto,readonly=true"), marker);
            assertTrue(marker.contains("-Dswingpilot.tokenDir=" + temp.resolve("tokens")), marker);
            assertTrue(contains(lines, "SwingPilot mode: readonly=true"), String.valueOf(lines));
            assertTrue(contains(lines, "-Dswingpilot.readonly=false"), String.valueOf(lines));
            assertTrue(contains(lines, "<readonly>false</readonly>"), String.valueOf(lines));
            assertFalse(marker.contains("-Dswingpilot.mainClass"), marker);
            assertTrue(marker.contains(testClasses().toString()), marker);
            boolean sawStart = false;
            for (String line : lines) {
                sawStart |= line.contains("Started " + MarkerMain.class.getName());
            }
            assertTrue(sawStart, String.valueOf(lines));
        } finally {
            if (previousTokenDir == null) {
                System.clearProperty("swingpilot.tokenDir");
            } else {
                System.setProperty("swingpilot.tokenDir", previousTokenDir);
            }
        }
    }

    @Test
    void forwardsTheProtectionParametersToTheApplication(@TempDir Path temp) throws Exception {
        MavenProject project = project("app", "jar", temp);
        project.getBuild().setOutputDirectory(testClasses().toString());
        MavenSession session = session(project);
        String previousTokenDir = System.getProperty("swingpilot.tokenDir");
        System.setProperty("swingpilot.tokenDir", temp.resolve("tokens").toString());
        try {
            List<String> lines = new ArrayList<String>();
            RunMojo mojo = mojo(project, session, MarkerMain.class.getName(), new RecordingLog(lines));
            set(mojo, "readonly", "false");
            set(mojo, "deny", "printButton, text=Delete all");
            set(mojo, "strictSelectors", "true");
            set(mojo, "hotreload", "true");
            set(mojo, "hotreloadFolders", "target/classes");
            set(mojo, "auditFile", "target/swingpilot-audit.jsonl");
            mojo.execute();
            String marker = new String(Files.readAllBytes(temp.resolve("run-marker.txt")),
                    StandardCharsets.UTF_8);
            String audit = temp.resolve("target/swingpilot-audit.jsonl").toAbsolutePath().normalize().toString();
            String classes = temp.resolve("target/classes").toAbsolutePath().normalize().toString();
            assertTrue(marker.contains("readonly=false,strictSelectors=true,hotreload=true"), marker);
            assertTrue(marker.contains("-Dswingpilot.deny=printButton,text=Delete all"), marker);
            assertTrue(marker.contains("-Dswingpilot.auditFile=" + audit), marker);
            assertTrue(marker.contains("-Dswingpilot.hotreloadFolders=" + classes), marker);
            assertTrue(contains(lines, "SwingPilot mode: readonly=false, strictSelectors=true, denyPatterns=2, "
                    + "auditFile=" + audit + ", hotreload=true, hotreloadFolders=1"), String.valueOf(lines));
            assertTrue(contains(lines, "Hot reload is enabled"), String.valueOf(lines));
            assertTrue(contains(lines, "Actions are allowed (readonly=false)"), String.valueOf(lines));
        } finally {
            restoreTokenDir(previousTokenDir);
        }
    }

    @Test
    void rejectsInvalidProtectionSettingsBeforeStartingTheApplication(@TempDir Path temp) throws Exception {
        MavenProject project = project("app", "jar", temp);
        project.getBuild().setOutputDirectory(testClasses().toString());
        MavenSession session = session(project);

        String[][] invalid = {
                {"readonly", "yes", "readonly", "true or false"},
                {"strictSelectors", "maybe", "strictSelectors", "true or false"},
                {"hotreload", "sometimes", "hotreload", "true or false"},
                {"deny", "ref=frame/path", "deny", "ref= and uid="},
                {"deny", "text=", "deny", "no value"},
                {"deny", "bean=", "deny", "no value"},
                {"deny", "class= ", "deny", "no value"},
                {"deny", "not a selector!", "deny", "Invalid deny pattern"}
        };
        for (String[] values : invalid) {
            List<String> lines = new ArrayList<String>();
            RunMojo mojo = mojo(project, session, MarkerMain.class.getName(), new RecordingLog(lines));
            set(mojo, values[0], values[1]);
            MojoExecutionException error = assertThrows(MojoExecutionException.class, mojo::execute);
            assertTrue(error.getMessage().contains(values[2]), error.getMessage());
            assertTrue(error.getMessage().contains(values[3]), error.getMessage());
            assertFalse(Files.exists(temp.resolve("run-marker.txt")), "the application must not start for "
                    + values[0] + "=" + values[1]);
        }

        File directory = Files.createDirectory(temp.resolve("audit-dir")).toFile();
        List<String> lines = new ArrayList<String>();
        RunMojo mojo = mojo(project, session, MarkerMain.class.getName(), new RecordingLog(lines));
        set(mojo, "auditFile", directory.getAbsolutePath());
        MojoExecutionException error = assertThrows(MojoExecutionException.class, mojo::execute);
        assertTrue(error.getMessage().contains("auditFile"), error.getMessage());
        assertTrue(error.getMessage().contains("directory"), error.getMessage());
        assertFalse(Files.exists(temp.resolve("run-marker.txt")), "the application must not start");

        Path parentFile = Files.write(temp.resolve("not-a-dir"), "x".getBytes(StandardCharsets.UTF_8));
        RunMojo parentMojo = mojo(project, session, MarkerMain.class.getName(),
                new RecordingLog(new ArrayList<String>()));
        set(parentMojo, "auditFile", parentFile.resolve("audit.jsonl").toString());
        error = assertThrows(MojoExecutionException.class, parentMojo::execute);
        assertTrue(error.getMessage().contains("auditFile"), error.getMessage());
        assertTrue(error.getMessage().contains("not a directory"), error.getMessage());
        assertFalse(Files.exists(temp.resolve("run-marker.txt")), "the application must not start");
    }

    @Test
    void startsTheApplicationWithTheJavaHomeParameterAndIgnoresTheToolchain(@TempDir Path temp) throws Exception {
        MavenProject project = project("app", "jar", temp);
        project.getBuild().setOutputDirectory(testClasses().toString());
        MavenSession session = session(project);
        String previousTokenDir = System.getProperty("swingpilot.tokenDir");
        System.setProperty("swingpilot.tokenDir", temp.resolve("tokens").toString());
        try {
            List<String> lines = new ArrayList<String>();
            RunMojo mojo = mojo(project, session, MarkerMain.class.getName(), new RecordingLog(lines));
            set(mojo, "javaHome", new File(System.getProperty("java.home")));
            set(mojo, "toolchainManager", toolchainManager(
                    toolchain(temp.resolve("missing/bin/java").toString())));
            mojo.execute();
            String marker = new String(Files.readAllBytes(temp.resolve("run-marker.txt")),
                    StandardCharsets.UTF_8);
            assertTrue(marker.contains("java.home=" + System.getProperty("java.home")), marker);
            assertTrue(contains(lines, "Java: ") && contains(lines, "(parameter javaHome)"),
                    String.valueOf(lines));
            assertTrue(contains(lines, "Java version: "), String.valueOf(lines));
        } finally {
            restoreTokenDir(previousTokenDir);
        }
    }

    @Test
    void startsTheApplicationWithTheMavenToolchain(@TempDir Path temp) throws Exception {
        MavenProject project = project("app", "jar", temp);
        project.getBuild().setOutputDirectory(testClasses().toString());
        MavenSession session = session(project);
        String previousTokenDir = System.getProperty("swingpilot.tokenDir");
        System.setProperty("swingpilot.tokenDir", temp.resolve("tokens").toString());
        try {
            List<String> lines = new ArrayList<String>();
            RunMojo mojo = mojo(project, session, MarkerMain.class.getName(), new RecordingLog(lines));
            set(mojo, "toolchainManager", toolchainManager(toolchain(currentJavaExecutable())));
            mojo.execute();
            String marker = new String(Files.readAllBytes(temp.resolve("run-marker.txt")),
                    StandardCharsets.UTF_8);
            assertTrue(marker.contains("java.version="), marker);
            assertTrue(contains(lines, "(Maven toolchain)"), String.valueOf(lines));
            assertTrue(contains(lines, "Java version: "), String.valueOf(lines));
        } finally {
            restoreTokenDir(previousTokenDir);
        }
    }

    @Test
    void reportsInvalidJavaHomeBeforeStartingTheApplication(@TempDir Path temp) throws Exception {
        MavenProject project = project("app", "jar", temp);
        project.getBuild().setOutputDirectory(testClasses().toString());
        List<String> lines = new ArrayList<String>();
        RunMojo mojo = mojo(project, session(project), MarkerMain.class.getName(), new RecordingLog(lines));
        set(mojo, "javaHome", temp.resolve("missing-jdk").toFile());
        MojoExecutionException error = assertThrows(MojoExecutionException.class, mojo::execute);
        assertTrue(error.getMessage().contains("Invalid Java home for parameter javaHome"), error.getMessage());
        assertTrue(error.getMessage().contains("does not exist"), error.getMessage());
        assertFalse(Files.exists(temp.resolve("run-marker.txt")), "the application must not start");
    }

    @Test
    void reportsInvalidToolchainJavaHomeBeforeStartingTheApplication(@TempDir Path temp) throws Exception {
        MavenProject project = project("app", "jar", temp);
        project.getBuild().setOutputDirectory(testClasses().toString());
        List<String> lines = new ArrayList<String>();
        RunMojo mojo = mojo(project, session(project), MarkerMain.class.getName(), new RecordingLog(lines));
        set(mojo, "toolchainManager", toolchainManager(
                toolchain(temp.resolve("missing-toolchain/bin/java").toString())));
        MojoExecutionException error = assertThrows(MojoExecutionException.class, mojo::execute);
        assertTrue(error.getMessage().contains("Invalid Java home for Maven toolchain"), error.getMessage());
        assertTrue(error.getMessage().contains("does not exist"), error.getMessage());
        assertFalse(Files.exists(temp.resolve("run-marker.txt")), "the application must not start");
    }

    private static boolean contains(List<String> lines, String fragment) {
        for (String line : lines) {
            if (line.contains(fragment)) {
                return true;
            }
        }
        return false;
    }

    private static void restoreTokenDir(String previousTokenDir) {
        if (previousTokenDir == null) {
            System.clearProperty("swingpilot.tokenDir");
        } else {
            System.setProperty("swingpilot.tokenDir", previousTokenDir);
        }
    }

    @Test
    void failsWhenTheApplicationExitsWithAnError(@TempDir Path temp) throws Exception {
        MavenProject project = project("app", "jar", temp);
        project.getBuild().setOutputDirectory(testClasses().toString());
        String previousTokenDir = System.getProperty("swingpilot.tokenDir");
        System.setProperty("swingpilot.tokenDir", temp.resolve("tokens").toString());
        try {
            MojoExecutionException error = assertThrows(MojoExecutionException.class,
                    () -> mojo(project, null, FailingMain.class.getName(),
                            new RecordingLog(new ArrayList<String>())).execute());
            assertTrue(error.getMessage().contains("exited with code 7"), error.getMessage());
        } finally {
            if (previousTokenDir == null) {
                System.clearProperty("swingpilot.tokenDir");
            } else {
                System.setProperty("swingpilot.tokenDir", previousTokenDir);
            }
        }
    }

    /** Child application for the full run test. */
    public static final class MarkerMain {
        public static void main(String[] args) throws Exception {
            StringBuilder out = new StringBuilder();
            out.append("args=").append(java.lang.management.ManagementFactory.getRuntimeMXBean()
                    .getInputArguments()).append('\n');
            out.append("classpath=").append(System.getProperty("java.class.path")).append('\n');
            out.append("java.home=").append(System.getProperty("java.home")).append('\n');
            out.append("java.version=").append(System.getProperty("java.version")).append('\n');
            Files.write(java.nio.file.Paths.get("run-marker.txt"),
                    out.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }
    }

    /** Child application that fails with exit code 7. */
    public static final class FailingMain {
        public static void main(String[] args) {
            System.exit(7);
        }
    }

    private static final class RecordingLog implements Log {

        private final List<String> lines;

        RecordingLog(List<String> lines) {
            this.lines = lines;
        }

        @Override
        public boolean isDebugEnabled() {
            return false;
        }

        @Override
        public void debug(CharSequence content) {
            lines.add(String.valueOf(content));
        }

        @Override
        public void debug(CharSequence content, Throwable error) {
            lines.add(String.valueOf(content));
        }

        @Override
        public void debug(Throwable error) {
            lines.add(String.valueOf(error));
        }

        @Override
        public boolean isInfoEnabled() {
            return true;
        }

        @Override
        public void info(CharSequence content) {
            lines.add(String.valueOf(content));
        }

        @Override
        public void info(CharSequence content, Throwable error) {
            lines.add(String.valueOf(content));
        }

        @Override
        public void info(Throwable error) {
            lines.add(String.valueOf(error));
        }

        @Override
        public boolean isWarnEnabled() {
            return true;
        }

        @Override
        public void warn(CharSequence content) {
            lines.add(String.valueOf(content));
        }

        @Override
        public void warn(CharSequence content, Throwable error) {
            lines.add(String.valueOf(content));
        }

        @Override
        public void warn(Throwable error) {
            lines.add(String.valueOf(error));
        }

        @Override
        public boolean isErrorEnabled() {
            return true;
        }

        @Override
        public void error(CharSequence content) {
            lines.add(String.valueOf(content));
        }

        @Override
        public void error(CharSequence content, Throwable error) {
            lines.add(String.valueOf(content));
        }

        @Override
        public void error(Throwable error) {
            lines.add(String.valueOf(error));
        }
    }
}
