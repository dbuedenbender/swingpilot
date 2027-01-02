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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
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
            assertTrue(marker.contains("port=0,token=auto"), marker);
            assertTrue(marker.contains("-Dswingpilot.tokenDir=" + temp.resolve("tokens")), marker);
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
