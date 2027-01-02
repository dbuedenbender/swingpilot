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
import org.apache.maven.model.Dependency;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugin.logging.Log;
import org.apache.maven.project.MavenProject;
import org.apache.maven.toolchain.Toolchain;

import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Resolves the main class, application JDK, runtime class path (including the Windows pathing jar) and the
 * bundled agent for the {@code run} and {@code replay} goals.
 */
final class ApplicationLaunch {

    final String mainClass;
    final ApplicationJava applicationJava;
    final String javaVersion;
    final List<String> classpathEntries;
    final Path agentJar;
    final String classpathArgument;
    final File buildDirectory;

    private ApplicationLaunch(String mainClass, ApplicationJava applicationJava, String javaVersion,
                              List<String> classpathEntries, Path agentJar, String classpathArgument,
                              File buildDirectory) {
        this.mainClass = mainClass;
        this.applicationJava = applicationJava;
        this.javaVersion = javaVersion;
        this.classpathEntries = classpathEntries;
        this.agentJar = agentJar;
        this.classpathArgument = classpathArgument;
        this.buildDirectory = buildDirectory;
    }

    /**
     * Prepares the launch of the project's application. Returns {@code null} when the project has no main class
     * and is a parent POM or a library module of the reactor.
     */
    static ApplicationLaunch prepare(MavenProject project, MavenSession session, String mainClassOverride,
                                     File javaHome, Toolchain toolchain, Log log) throws MojoExecutionException {
        String resolved = MainClassResolver.resolve(project, mainClassOverride);
        if (resolved == null) {
            if (isSkippedWithoutMainClass(project, session)) {
                log.info("Skipping " + project.getArtifactId()
                        + ": no main class configured and it is not an application module");
                return null;
            }
            throw new MojoExecutionException("Could not determine the main class for " + project.getArtifactId()
                    + ". Set <mainClass> or -Dswingpilot.mainClass=..., or configure Main-Class in "
                    + "maven-jar-plugin, maven-assembly-plugin or exec-maven-plugin.");
        }

        ApplicationJava applicationJava;
        String javaVersion;
        try {
            applicationJava = ApplicationJava.select(javaHome, toolchain,
                    System.getProperty("java.home", ""), isWindows());
            javaVersion = applicationJava.version();
        } catch (IllegalArgumentException e) {
            throw new MojoExecutionException(e.getMessage(), e);
        } catch (IOException e) {
            throw new MojoExecutionException("Could not determine the Java version: " + e.getMessage(), e);
        }

        List<String> entries = RunClasspath.entries(project, session);
        File buildDirectory = new File(project.getBuild().getDirectory());
        Path agentJar;
        try {
            agentJar = BundledArtifacts.extractAgent(new File(buildDirectory, "swingpilot/swingpilot-agent.jar")
                    .toPath());
        } catch (IOException | RuntimeException e) {
            throw new MojoExecutionException("Could not extract the bundled SwingPilot agent: " + e.getMessage(), e);
        }

        boolean windows = isWindows();
        String classpath = RunClasspath.join(entries, File.pathSeparator);
        String classpathArgument = classpath;
        if (RunClasspath.needsPathingJar(windows, classpath)) {
            Path pathingJar = new File(buildDirectory, "swingpilot/classpath.jar").toPath();
            try {
                RunClasspath.writePathingJar(pathingJar, entries);
            } catch (IOException e) {
                throw new MojoExecutionException("Could not write the Windows class path jar: " + e.getMessage(), e);
            }
            classpathArgument = pathingJar.toString();
            log.info("Class path is longer than " + RunClasspath.WINDOWS_CLASSPATH_LIMIT
                    + " characters on Windows; using " + pathingJar);
        }

        log.info("Main class: " + resolved);
        log.info("Java: " + applicationJava.executable().getAbsolutePath() + " (" + applicationJava.source() + ")");
        log.info("Java version: " + javaVersion);
        log.info("Class path: " + entries.size() + " entries");
        if (log.isDebugEnabled()) {
            for (String entry : entries) {
                log.debug("  " + entry);
            }
        }
        return new ApplicationLaunch(resolved, applicationJava, javaVersion, entries, agentJar,
                classpathArgument, buildDirectory);
    }

    /** Builds the command line for the application JVM; exposed for tests. */
    static List<String> launchCommand(String javaExecutable, String agentJar, String classpathArgument,
                                      String mainClass, String agentOptions) {
        List<String> command = new ArrayList<String>();
        command.add(javaExecutable);
        command.add("-javaagent:" + agentJar + "=" + agentOptions);
        command.add("-cp");
        command.add(classpathArgument);
        command.add(mainClass);
        return command;
    }

    /** Adds the private token directory option when the plugin runs with {@code -Dswingpilot.tokenDir=...}. */
    static void addTokenDirectory(List<String> command) {
        String tokenDir = System.getProperty("swingpilot.tokenDir");
        if (tokenDir != null && !tokenDir.trim().isEmpty()) {
            command.add(2, "-Dswingpilot.tokenDir=" + tokenDir.trim());
        }
    }

    static boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("windows");
    }

    /**
     * In a reactor, parent POMs and modules that another selected module depends on are not application modules.
     * They are skipped so {@code mvn swingpilot:run} or {@code mvn swingpilot:replay} can be invoked at the parent
     * or with {@code -am}.
     */
    static boolean isSkippedWithoutMainClass(MavenProject project, MavenSession session) {
        if ("pom".equals(project.getPackaging())) {
            return true;
        }
        if (session == null || session.getProjects() == null) {
            return false;
        }
        for (MavenProject other : session.getProjects()) {
            if (other == null || other == project) {
                continue;
            }
            if (dependsOn(other, project, session, new HashSet<String>())) {
                return true;
            }
        }
        return false;
    }

    private static boolean dependsOn(MavenProject consumer, MavenProject target, MavenSession session,
                                     Set<String> visited) {
        String targetKey = target.getGroupId() + ":" + target.getArtifactId();
        if (consumer.getDependencies() == null) {
            return false;
        }
        for (Dependency dependency : consumer.getDependencies()) {
            String key = dependency.getGroupId() + ":" + dependency.getArtifactId();
            if (targetKey.equals(key)) {
                return true;
            }
            if (visited.add(key)) {
                MavenProject next = findProject(session, key);
                if (next != null && dependsOn(next, target, session, visited)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static MavenProject findProject(MavenSession session, String key) {
        for (MavenProject candidate : session.getProjects()) {
            if (candidate != null && key.equals(candidate.getGroupId() + ":" + candidate.getArtifactId())) {
                return candidate;
            }
        }
        return null;
    }
}
