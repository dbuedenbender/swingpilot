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
import java.util.List;

/**
 * Compiles the project, resolves its runtime class path and starts the application in its own JVM with the
 * bundled SwingPilot agent ({@code port=0,token=auto,readonly=true} by default). The endpoint registers itself in
 * the process registry, so an MCP server without a URL finds the single running application without a port or
 * token setting. The deny list, strict selector check and audit file can be configured in the POM and are
 * forwarded before the application starts.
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

    /**
     * Whether actions are rejected. Defaults to true (read-only) when neither this parameter nor the property is
     * set; set to false to allow actions.
     */
    @Parameter(property = "swingpilot.readonly")
    private String readonly;

    /**
     * Comma-separated selectors of components that must not be driven, for example
     * {@code printButton,text=Delete all}. Applied before the application starts.
     */
    @Parameter(property = "swingpilot.deny")
    private String deny;

    /** Reject actions whose selector matches several components; defaults to false. */
    @Parameter(property = "swingpilot.strictSelectors")
    private String strictSelectors;

    /**
     * Separate permission for hot reload of compiled classes; defaults to false and is always rejected in
     * read-only mode. Set to true explicitly to allow class redefinition.
     */
    @Parameter(property = "swingpilot.hotreload")
    private String hotreload;

    /**
     * Comma-separated class folders from which hot reload may load compiled classes; overrides the automatic
     * output folders of the Maven reactor modules (for other build tools and special layouts). Relative paths are
     * resolved against the project folder and passed to the application as
     * {@code -Dswingpilot.hotreloadFolders}.
     */
    @Parameter(property = "swingpilot.hotreloadFolders")
    private String hotreloadFolders;

    /**
     * Optional JSONL audit log for write requests. Relative paths are resolved against the project folder and
     * the file is written by the application's SwingPilot agent.
     */
    @Parameter(property = "swingpilot.auditFile")
    private String auditFile;

    /** Provides the JDK toolchain selected in the build context by maven-toolchains-plugin (injected). */
    @Inject
    private ToolchainManager toolchainManager;

    @Override
    public void execute() throws MojoExecutionException {
        if (project == null) {
            throw new MojoExecutionException("The Maven project was not injected; run this goal through Maven.");
        }
        AgentOptions options = AgentOptions.forRun(readonly, deny, strictSelectors, auditFile, hotreload,
                hotreloadFolders, project, session);
        Toolchain toolchain = null;
        if (toolchainManager != null && session != null) {
            toolchain = toolchainManager.getToolchainFromBuildContext("jdk", session);
        }
        ApplicationLaunch launch = ApplicationLaunch.prepare(project, session, mainClass, javaHome, toolchain,
                getLog());
        if (launch == null) {
            return;
        }

        options.logMode(getLog());
        List<String> command = ApplicationLaunch.launchCommand(launch.applicationJava.executable().getAbsolutePath(),
                launch.agentJar.toString(), launch.classpathArgument, launch.mainClass,
                options.agentArguments(0));
        ApplicationLaunch.addTokenDirectory(command);
        options.addSystemProperties(command);

        ProcessBuilder builder = new ProcessBuilder(command);
        builder.directory(project.getBasedir());
        builder.inheritIO();
        final ApplicationProcess application;
        try {
            application = ApplicationProcess.start(builder);
        } catch (IOException e) {
            throw new MojoExecutionException("Could not start " + launch.mainClass + ": " + e.getMessage(), e);
        }
        Thread shutdownHook = new Thread(new Runnable() {
            @Override
            public void run() {
                application.stop();
            }
        }, "swingpilot-stop-application");
        Runtime.getRuntime().addShutdownHook(shutdownHook);
        try {
            getLog().info("Started " + launch.mainClass + " with the SwingPilot agent (port=0, token=auto); "
                    + "press Ctrl+C to stop");
            int exitCode = application.waitFor();
            if (application.wasStopped()) {
                getLog().info("Application stopped");
                return;
            }
            if (exitCode != 0) {
                throw new MojoExecutionException("Application " + launch.mainClass + " exited with code " + exitCode);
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
        return ApplicationLaunch.launchCommand(javaExecutable, agentJar, classpathArgument, mainClass,
                "port=0,token=auto");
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
        return ApplicationLaunch.isWindows();
    }
}
