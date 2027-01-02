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
import org.apache.maven.plugin.AbstractMojo;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugins.annotations.Execute;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;
import org.apache.maven.plugins.annotations.ResolutionScope;
import org.apache.maven.project.MavenProject;
import org.apache.maven.toolchain.Toolchain;
import org.apache.maven.toolchain.ToolchainManager;

import javax.inject.Inject;
import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Compiles the project, resolves its runtime class path and starts the application in its own JVM with the
 * bundled SwingPilot agent ({@code port=0,token=auto}). The endpoint registers itself in the process registry,
 * so an MCP server without a URL finds the single running application without a port or token setting.
 */
@Mojo(name = "run", requiresProject = true, requiresDependencyResolution = ResolutionScope.RUNTIME,
        threadSafe = false)
@Execute(phase = LifecyclePhase.COMPILE)
public class RunMojo extends AbstractMojo {

    /** The project to run (injected). */
    @Parameter(defaultValue = "${project}", readonly = true, required = true)
    private MavenProject project;

    /** The Maven session with all reactor projects (injected). */
    @Parameter(defaultValue = "${session}", readonly = true, required = true)
    private MavenSession session;

    /** Overrides the main class; without it the jar, assembly or exec plugin settings or an existing jar are used. */
    @Parameter(property = "swingpilot.mainClass")
    private String mainClass;

    /**
     * Java home of the application JVM. When set it wins over the Maven toolchain and the JVM that runs Maven;
     * without it the JDK toolchain selected by maven-toolchains-plugin is used, then Maven's JVM.
     */
    @Parameter(property = "swingpilot.javaHome")
    private File javaHome;

    /** Provides the JDK toolchain selected in the build context by maven-toolchains-plugin (injected). */
    @Inject
    private ToolchainManager toolchainManager;

    @Override
    public void execute() throws MojoExecutionException {
        if (project == null) {
            throw new MojoExecutionException("The Maven project was not injected; run this goal through Maven.");
        }
        String resolved = MainClassResolver.resolve(project, mainClass);
        if (resolved == null) {
            if (isSkippedWithoutMainClass()) {
                getLog().info("Skipping " + project.getArtifactId()
                        + ": no main class configured and it is not an application module");
                return;
            }
            throw new MojoExecutionException("Could not determine the main class for " + project.getArtifactId()
                    + ". Set <mainClass> or -Dswingpilot.mainClass=..., or configure Main-Class in "
                    + "maven-jar-plugin, maven-assembly-plugin or exec-maven-plugin.");
        }

        ApplicationJava applicationJava;
        String javaVersion;
        try {
            Toolchain toolchain = null;
            if (toolchainManager != null && session != null) {
                toolchain = toolchainManager.getToolchainFromBuildContext("jdk", session);
            }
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
            getLog().info("Class path is longer than " + RunClasspath.WINDOWS_CLASSPATH_LIMIT
                    + " characters on Windows; using " + pathingJar);
        }

        List<String> command = launchCommand(applicationJava.executable().getAbsolutePath(),
                agentJar.toString(), classpathArgument, resolved);
        String tokenDir = System.getProperty("swingpilot.tokenDir");
        if (tokenDir != null && !tokenDir.trim().isEmpty()) {
            command.add(2, "-Dswingpilot.tokenDir=" + tokenDir.trim());
        }
        getLog().info("Main class: " + resolved);
        getLog().info("Java: " + command.get(0) + " (" + applicationJava.source() + ")");
        getLog().info("Java version: " + javaVersion);
        getLog().info("Class path: " + entries.size() + " entries");
        if (getLog().isDebugEnabled()) {
            for (String entry : entries) {
                getLog().debug("  " + entry);
            }
        }

        ProcessBuilder builder = new ProcessBuilder(command);
        builder.directory(project.getBasedir());
        builder.inheritIO();
        ApplicationProcess application;
        try {
            application = ApplicationProcess.start(builder);
        } catch (IOException e) {
            throw new MojoExecutionException("Could not start " + resolved + ": " + e.getMessage(), e);
        }
        Thread shutdownHook = new Thread(new Runnable() {
            @Override
            public void run() {
                application.stop();
            }
        }, "swingpilot-stop-application");
        Runtime.getRuntime().addShutdownHook(shutdownHook);
        try {
            getLog().info("Started " + resolved + " with the SwingPilot agent (port=0, token=auto); "
                    + "press Ctrl+C to stop");
            int exitCode = application.waitFor();
            if (application.wasStopped()) {
                getLog().info("Application stopped");
                return;
            }
            if (exitCode != 0) {
                throw new MojoExecutionException("Application " + resolved + " exited with code " + exitCode);
            }
            getLog().info("Application exited with code 0");
        } catch (InterruptedException e) {
            application.stop();
            Thread.currentThread().interrupt();
            throw new MojoExecutionException("Interrupted while waiting for the application", e);
        } finally {
            try {
                Runtime.getRuntime().removeShutdownHook(shutdownHook);
            } catch (IllegalStateException ignored) {
                // Maven is already shutting down; the hook stops the application.
            }
            application.stop();
        }
    }

    /** Builds the command line for the application JVM; exposed for tests. */
    static List<String> launchCommand(String javaExecutable, String agentJar, String classpathArgument,
                                      String mainClass) {
        List<String> command = new ArrayList<String>();
        command.add(javaExecutable);
        command.add("-javaagent:" + agentJar + "=port=0,token=auto");
        command.add("-cp");
        command.add(classpathArgument);
        command.add(mainClass);
        return command;
    }

    static String javaExecutable() {
        File home = new File(System.getProperty("java.home", ""));
        File java = ApplicationJava.executable(home, isWindows());
        if (java.isFile()) {
            return java.getAbsolutePath();
        }
        return new File(new File(home, "bin"), "java").getAbsolutePath();
    }

    static boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("windows");
    }

    /**
     * In a reactor, parent POMs and modules that another selected module depends on are not application modules.
     * They are skipped so {@code mvn swingpilot:run} can be invoked at the parent or with {@code -am}.
     */
    private boolean isSkippedWithoutMainClass() {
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
            if (dependsOn(other, project, new HashSet<String>())) {
                return true;
            }
        }
        return false;
    }

    private boolean dependsOn(MavenProject consumer, MavenProject target, Set<String> visited) {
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
                MavenProject next = findProject(key);
                if (next != null && dependsOn(next, target, visited)) {
                    return true;
                }
            }
        }
        return false;
    }

    private MavenProject findProject(String key) {
        for (MavenProject candidate : session.getProjects()) {
            if (candidate != null && key.equals(candidate.getGroupId() + ":" + candidate.getArtifactId())) {
                return candidate;
            }
        }
        return null;
    }
}
