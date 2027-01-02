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
import org.apache.maven.plugin.logging.Log;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;
import org.apache.maven.plugins.annotations.ResolutionScope;
import org.apache.maven.project.MavenProject;
import org.apache.maven.toolchain.Toolchain;
import org.apache.maven.toolchain.ToolchainManager;

import javax.inject.Inject;
import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.URL;
import java.nio.charset.Charset;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;

/**
 * Starts the application with the bundled agent on a free loopback port, waits until the endpoint answers, runs
 * the configured plans through the bundled MCP replay CLI and stops the application again. Each plan writes a
 * JUnit XML report; failed steps are saved as PNG screenshots. Variables come from environment variables or
 * files and their values are never printed. A failed plan fails the build. Replay requires an explicit
 * {@code readonly=false} so plans can perform actions.
 */
@Mojo(name = "replay", defaultPhase = LifecyclePhase.INTEGRATION_TEST, requiresProject = true,
        requiresDependencyResolution = ResolutionScope.RUNTIME, threadSafe = false)
public class ReplayMojo extends AbstractMojo {

    /** The project to replay (injected). */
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
     * Java 11+ home or java executable that runs the bundled MCP replay CLI. When omitted, a suitable Java is
     * searched like {@code swingpilot:setup} does: JAVA_HOME, JDK_HOME, Maven's JVM, versioned JDK variables,
     * PATH and the common install folders.
     */
    @Parameter(property = "swingpilot.mcpJavaHome")
    private File mcpJavaHome;

    /**
     * Whether actions are rejected. Replay needs an explicit {@code false} to allow the plans to run; without
     * it the goal stops with a message naming this parameter and the property.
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

    /** Plan files or directories with {@code *.json} plans to replay, in order. */
    @Parameter(property = "swingpilot.plans")
    private List<String> plans;

    /**
     * Variables whose values are read from environment variables: the map key is the plan variable name, the
     * value is the environment variable name. Values are never logged.
     */
    @Parameter
    private Map<String, String> varEnv;

    /**
     * Variables whose values are read from UTF-8 files: the map key is the plan variable name, the value is the
     * file path (relative paths are resolved against the project folder). Values are never logged.
     */
    @Parameter
    private Map<String, String> varFile;

    /** Fixed loopback port for the application endpoint; {@code 0} picks a free port. */
    @Parameter(property = "swingpilot.replayPort", defaultValue = "0")
    private int port;

    /** Seconds to wait for the application endpoint to answer before the build fails. */
    @Parameter(property = "swingpilot.startupTimeout", defaultValue = "60")
    private int startupTimeout;

    /** Seconds a single plan may run; {@code 0} waits without limit. */
    @Parameter(property = "swingpilot.planTimeout", defaultValue = "300")
    private int planTimeout;

    /** Folder for the JUnit XML reports, one per plan. */
    @Parameter(defaultValue = "${project.build.directory}/swingpilot-reports",
            property = "swingpilot.reportsDirectory")
    private File reportsDirectory;

    /** Folder for failure screenshots; each plan writes to its own subfolder. */
    @Parameter(defaultValue = "${project.build.directory}/swingpilot-failures",
            property = "swingpilot.screenshotsDirectory")
    private File screenshotsDirectory;

    /** Pause between steps in milliseconds. */
    @Parameter(property = "swingpilot.delayMs", defaultValue = "300")
    private long delayMs;

    /** Retries per step (default 0); steps that may have changed the application are never repeated. */
    @Parameter(property = "swingpilot.retries", defaultValue = "0")
    private int retries;

    /** Run the remaining steps of a plan after a failed step. A failed plan still fails the build. */
    @Parameter(property = "swingpilot.continueOnError", defaultValue = "false")
    private boolean continueOnError;

    /** Provides the JDK toolchain selected in the build context by maven-toolchains-plugin (injected). */
    @Inject
    private ToolchainManager toolchainManager;

    /** Version probe for the Java 11+ discovery; package-private so tests can supply a fake Java installation. */
    transient ServerJava.VersionProbe versionProbe = ServerJava.processProbe();

    /** Environment for varEnv lookups and the replay CLI; null uses the process environment. */
    transient Map<String, String> environment;

    @Override
    public void execute() throws MojoExecutionException {
        if (project == null) {
            throw new MojoExecutionException("The Maven project was not injected; run this goal through Maven.");
        }
        if (startupTimeout < 1) {
            throw new MojoExecutionException("startupTimeout must be at least 1 second");
        }
        if (planTimeout < 0) {
            throw new MojoExecutionException("planTimeout must not be negative");
        }
        File basedir = project.getBasedir();
        AgentOptions options = AgentOptions.forReplay(readonly, deny, strictSelectors, auditFile, hotreload,
                hotreloadFolders, project, session);
        List<File> planFiles = resolvePlans(basedir);
        Variables variables = resolveVariables(basedir);
        if (!variables.env.isEmpty() || !variables.file.isEmpty()) {
            getLog().info("Variables: " + describeVariables(variables));
        }

        Toolchain toolchain = null;
        if (toolchainManager != null && session != null) {
            toolchain = toolchainManager.getToolchainFromBuildContext("jdk", session);
        }
        ApplicationLaunch launch = ApplicationLaunch.prepare(project, session, mainClass, javaHome, toolchain,
                getLog());
        if (launch == null) {
            return;
        }

        ServerJava.Selection replayJava;
        try {
            ServerJava.VersionProbe probe = versionProbe == null ? ServerJava.processProbe() : versionProbe;
            replayJava = ServerJava.select(mcpJavaHome, System.getenv(), System.getProperty("java.home", ""),
                    new File(System.getProperty("user.home", ".")).toPath(), ApplicationLaunch.isWindows(), probe);
        } catch (IllegalArgumentException e) {
            throw new MojoExecutionException(e.getMessage(), e);
        }
        if (replayJava == null) {
            throw new MojoExecutionException("No Java 11 or newer was found for the replay CLI. Pass "
                    + "-Dswingpilot.mcpJavaHome=<java home or java executable>.");
        }
        getLog().info("Java for the replay CLI: " + replayJava.executable() + " (Java " + replayJava.majorVersion()
                + ", " + replayJava.source() + ")");

        Path mcpJar;
        try {
            mcpJar = BundledArtifacts.extractMcp(new File(launch.buildDirectory, "swingpilot/swingpilot.jar")
                    .toPath());
        } catch (IOException | RuntimeException e) {
            throw new MojoExecutionException("Could not extract the bundled SwingPilot MCP server: "
                    + e.getMessage(), e);
        }

        int actualPort;
        if (port > 0) {
            if (port > 65535) {
                throw new MojoExecutionException("port must be between 0 and 65535");
            }
            actualPort = port;
        } else {
            actualPort = freePort();
        }
        File reports = reportsDirectory != null ? reportsDirectory
                : new File(launch.buildDirectory, "swingpilot-reports");
        File screenshots = screenshotsDirectory != null ? screenshotsDirectory
                : new File(launch.buildDirectory, "swingpilot-failures");

        options.logMode(getLog());
        List<String> appCommand = ApplicationLaunch.launchCommand(
                launch.applicationJava.executable().getAbsolutePath(), launch.agentJar.toString(),
                launch.classpathArgument, launch.mainClass, options.agentArguments(actualPort));
        ApplicationLaunch.addTokenDirectory(appCommand);
        options.addSystemProperties(appCommand);
        ProcessBuilder appBuilder = new ProcessBuilder(appCommand);
        appBuilder.directory(basedir);
        appBuilder.inheritIO();
        final ApplicationProcess application;
        try {
            application = ApplicationProcess.start(appBuilder);
        } catch (IOException e) {
            throw new MojoExecutionException("Could not start " + launch.mainClass + ": " + e.getMessage(), e);
        }
        Thread shutdownHook = new Thread(new Runnable() {
            @Override
            public void run() {
                application.stop();
            }
        }, "swingpilot-stop-replay-application");
        Runtime.getRuntime().addShutdownHook(shutdownHook);
        try {
            getLog().info("Started " + launch.mainClass + " with the SwingPilot agent (port=" + actualPort
                    + ", token=auto); waiting for the endpoint");
            waitForReady(application, actualPort, launch.mainClass, startupTimeout, getLog());

            String tokenDir = System.getProperty("swingpilot.tokenDir");
            Set<String> usedNames = new LinkedHashSet<String>();
            List<String> failed = new ArrayList<String>();
            for (File plan : planFiles) {
                String baseName = planBaseName(plan, usedNames);
                File report = new File(reports, baseName + ".xml");
                File planScreenshots = new File(screenshots, baseName);
                List<String> command = replayCommand(replayJava.executable().getAbsolutePath(), mcpJar.toFile(),
                        plan, actualPort, delayMs, retries, continueOnError, report, planScreenshots,
                        variables.env, variables.file, basedir);
                getLog().info("Replaying " + plan.getName() + " (report: " + report + ")");
                try {
                    int exitCode = runReplay(command, basedir, tokenDir, baseName, planTimeout, getLog(),
                            environment);
                    if (exitCode == 0) {
                        getLog().info("Replay passed for " + plan.getName() + " (report: " + report + ")");
                    } else {
                        getLog().error("Replay failed for " + plan.getName() + " (exit code " + exitCode
                                + "); report: " + report);
                        failed.add(plan.getName() + " (exit code " + exitCode + ")");
                    }
                } catch (ReplayTimeoutException e) {
                    getLog().error("Replay of " + plan.getName() + " timed out after " + planTimeout
                            + " seconds and was stopped; report: " + report);
                    failed.add(plan.getName() + " (timed out after " + planTimeout + "s)");
                }
            }
            if (!failed.isEmpty()) {
                throw new MojoExecutionException("SwingPilot replay failed for: " + join(failed)
                        + ". See reports in " + reports);
            }
        } catch (InterruptedException e) {
            application.stop();
            Thread.currentThread().interrupt();
            throw new MojoExecutionException("Interrupted while replaying plans", e);
        } finally {
            try {
                Runtime.getRuntime().removeShutdownHook(shutdownHook);
            } catch (IllegalStateException ignored) {
                // Maven is already shutting down; the hook stops the application.
            }
            application.stop();
        }
    }

    /** Static part of the replay command line; exposed for tests. */
    static List<String> replayCommand(String javaExecutable, File mcpJar, File plan, int port, long delayMs,
                                      int retries, boolean continueOnError, File report, File screenshotDirectory,
                                      Map<String, String> varEnv, Map<String, String> varFile, File basedir) {
        List<String> command = new ArrayList<String>();
        command.add(javaExecutable);
        command.add("-jar");
        command.add(mcpJar.getAbsoluteFile().getPath());
        command.add("--replay");
        command.add(plan.getAbsoluteFile().getPath());
        command.add("--port");
        command.add(String.valueOf(port));
        command.add("--delay");
        command.add(String.valueOf(delayMs));
        command.add("--retry");
        command.add(String.valueOf(retries));
        if (continueOnError) {
            command.add("--continue-on-error");
        }
        command.add("--screenshot-on-failure");
        command.add("--screenshot-dir");
        command.add(screenshotDirectory.getAbsoluteFile().getPath());
        command.add("--report");
        command.add(report.getAbsoluteFile().getPath());
        if (varEnv != null) {
            for (Map.Entry<String, String> entry : new TreeMap<String, String>(varEnv).entrySet()) {
                command.add("--var-env");
                command.add(entry.getKey() + "=" + entry.getValue());
            }
        }
        if (varFile != null) {
            for (Map.Entry<String, String> entry : new TreeMap<String, String>(varFile).entrySet()) {
                command.add("--var-file");
                command.add(entry.getKey() + "=" + resolvePath(basedir, entry.getValue()).getPath());
            }
        }
        return command;
    }

    /** Runs one replay process, forwards its (already masked) output and stops it when the timeout expires. */
    static int runReplay(List<String> command, File workingDirectory, final String tokenDir, final String label,
                         final int timeoutSeconds, final Log log, Map<String, String> environment)
            throws InterruptedException, ReplayTimeoutException, MojoExecutionException {
        ProcessBuilder builder = new ProcessBuilder(command);
        builder.directory(workingDirectory);
        builder.redirectErrorStream(true);
        if (environment != null) {
            builder.environment().putAll(environment);
        }
        if (tokenDir != null && !tokenDir.trim().isEmpty()) {
            builder.environment().put("SWINGPILOT_TOKEN_DIR", tokenDir.trim());
        }
        final ApplicationProcess replay;
        try {
            replay = ApplicationProcess.start(builder);
        } catch (IOException e) {
            throw new MojoExecutionException("Could not start the replay CLI: " + e.getMessage(), e);
        }
        Thread pump = pumpOutput(replay.inputStream(), label, log);
        try {
            boolean finished;
            if (timeoutSeconds > 0) {
                finished = replay.waitFor(timeoutSeconds, TimeUnit.SECONDS);
            } else {
                replay.waitFor();
                finished = true;
            }
            if (!finished) {
                replay.stop();
                throw new ReplayTimeoutException();
            }
            return replay.exitValue();
        } finally {
            replay.stop();
            if (pump != null) {
                try {
                    pump.join(2000L);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
        }
    }

    private static Thread pumpOutput(InputStream stream, final String label, final Log log) {
        final BufferedReader reader = new BufferedReader(new InputStreamReader(stream, Charset.defaultCharset()));
        Thread pump = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    String line;
                    while ((line = reader.readLine()) != null) {
                        log.info("[" + label + "] " + line);
                    }
                } catch (IOException ignored) {
                    // the process was stopped
                } finally {
                    try {
                        reader.close();
                    } catch (IOException ignored) {
                        // nothing to close
                    }
                }
            }
        }, "swingpilot-replay-output");
        pump.setDaemon(true);
        pump.start();
        return pump;
    }

    static void waitForReady(ApplicationProcess application, int port, String mainClass, int timeoutSeconds,
                             Log log) throws InterruptedException, MojoExecutionException {
        long deadline = System.currentTimeMillis() + timeoutSeconds * 1000L;
        while (System.currentTimeMillis() < deadline) {
            if (!application.isAlive()) {
                int code = application.waitFor();
                throw new MojoExecutionException("Application " + mainClass + " exited with code " + code
                        + " before the endpoint became ready on port " + port);
            }
            if (endpointReady(port)) {
                log.info("Endpoint ready on http://127.0.0.1:" + port);
                return;
            }
            Thread.sleep(200L);
        }
        throw new MojoExecutionException("Application " + mainClass + " did not become ready on port " + port
                + " within " + timeoutSeconds + " seconds");
    }

    static boolean endpointReady(int port) {
        HttpURLConnection connection = null;
        try {
            URL url = new URL("http://127.0.0.1:" + port + "/health");
            connection = (HttpURLConnection) url.openConnection();
            connection.setConnectTimeout(500);
            connection.setReadTimeout(500);
            connection.setUseCaches(false);
            connection.setRequestMethod("GET");
            return connection.getResponseCode() > 0;
        } catch (IOException e) {
            return false;
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    static int freePort() throws MojoExecutionException {
        ServerSocket socket = null;
        try {
            socket = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"));
            return socket.getLocalPort();
        } catch (IOException e) {
            throw new MojoExecutionException("Could not find a free loopback port: " + e.getMessage(), e);
        } finally {
            if (socket != null) {
                try {
                    socket.close();
                } catch (IOException ignored) {
                    // nothing to release
                }
            }
        }
    }

    List<File> resolvePlans(File basedir) throws MojoExecutionException {
        if (plans == null || plans.isEmpty()) {
            throw new MojoExecutionException("No plans configured. Set <plans> in the plugin configuration or "
                    + "-Dswingpilot.plans=...");
        }
        Set<File> result = new LinkedHashSet<File>();
        for (String configured : plans) {
            String raw = configured == null ? "" : configured.trim();
            if (raw.isEmpty()) {
                continue;
            }
            File entry = resolvePath(basedir, raw);
            if (entry.isDirectory()) {
                List<Path> children = new ArrayList<Path>();
                DirectoryStream<Path> stream = null;
                try {
                    stream = Files.newDirectoryStream(entry.toPath());
                    for (Path child : stream) {
                        String name = child.getFileName().toString().toLowerCase(java.util.Locale.ROOT);
                        if (name.endsWith(".json") && Files.isRegularFile(child)) {
                            children.add(child);
                        }
                    }
                } catch (IOException e) {
                    throw new MojoExecutionException("Could not read plan directory " + entry + ": "
                            + e.getMessage(), e);
                } finally {
                    if (stream != null) {
                        try {
                            stream.close();
                        } catch (IOException ignored) {
                            // nothing to close
                        }
                    }
                }
                Collections.sort(children, new Comparator<Path>() {
                    @Override
                    public int compare(Path left, Path right) {
                        return left.getFileName().toString().compareTo(right.getFileName().toString());
                    }
                });
                if (children.isEmpty()) {
                    throw new MojoExecutionException("No plan files (*.json) found in " + entry);
                }
                for (Path child : children) {
                    result.add(child.toFile().getAbsoluteFile());
                }
            } else if (entry.isFile()) {
                if (!entry.canRead()) {
                    throw new MojoExecutionException("Plan file is not readable: " + entry);
                }
                result.add(entry.getAbsoluteFile());
            } else {
                throw new MojoExecutionException("Plan not found: " + raw);
            }
        }
        if (result.isEmpty()) {
            throw new MojoExecutionException("No plans configured. Set <plans> in the plugin configuration or "
                    + "-Dswingpilot.plans=...");
        }
        return new ArrayList<File>(result);
    }

    private Variables resolveVariables(File basedir) throws MojoExecutionException {
        Map<String, String> env = new TreeMap<String, String>();
        Map<String, String> file = new TreeMap<String, String>();
        Map<String, String> actualEnv = environment != null ? environment : System.getenv();
        if (varEnv != null) {
            for (Map.Entry<String, String> entry : varEnv.entrySet()) {
                String name = variableName(entry.getKey(), "varEnv");
                String source = entry.getValue() == null ? "" : entry.getValue().trim();
                if (source.isEmpty()) {
                    throw new MojoExecutionException("Variable '" + name
                            + "': the environment variable name must not be empty");
                }
                String value = actualEnv.get(source);
                if (value == null || value.isEmpty()) {
                    throw new MojoExecutionException("Variable '" + name
                            + "': the environment variable is not set or empty");
                }
                env.put(name, source);
            }
        }
        if (varFile != null) {
            for (Map.Entry<String, String> entry : varFile.entrySet()) {
                String name = variableName(entry.getKey(), "varFile");
                String source = entry.getValue() == null ? "" : entry.getValue().trim();
                if (source.isEmpty()) {
                    throw new MojoExecutionException("Variable '" + name + "': the file path must not be empty");
                }
                File valueFile = resolvePath(basedir, source);
                if (!valueFile.isFile() || !valueFile.canRead()) {
                    throw new MojoExecutionException("Variable '" + name
                            + "': the file does not exist or is not readable");
                }
                file.put(name, valueFile.getPath());
            }
        }
        return new Variables(env, file);
    }

    private static String variableName(String raw, String parameter) throws MojoExecutionException {
        String name = raw == null ? "" : raw.trim();
        if (name.isEmpty() || name.indexOf('=') >= 0 || name.matches(".*\\s.*")) {
            throw new MojoExecutionException("Invalid variable name '" + name + "' in " + parameter
                    + "; use a name without blanks or '='");
        }
        return name;
    }

    private static String describeVariables(Variables variables) {
        List<String> described = new ArrayList<String>();
        for (String name : variables.env.keySet()) {
            described.add(name + " (environment)");
        }
        for (String name : variables.file.keySet()) {
            described.add(name + " (file)");
        }
        return join(described);
    }

    static String planBaseName(File plan, Set<String> usedNames) {
        String name = plan.getName();
        if (name.toLowerCase(java.util.Locale.ROOT).endsWith(".json")) {
            name = name.substring(0, name.length() - 5);
        }
        StringBuilder safe = new StringBuilder();
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            safe.append(Character.isLetterOrDigit(c) || c == '.' || c == '_' || c == '-' ? c : '_');
        }
        String base = safe.length() == 0 ? "plan" : safe.toString();
        String candidate = base;
        int suffix = 2;
        while (!usedNames.add(candidate)) {
            candidate = base + "-" + suffix++;
        }
        return candidate;
    }

    static File resolvePath(File basedir, String raw) {
        File file = new File(raw);
        if (!file.isAbsolute() && basedir != null) {
            file = new File(basedir, raw);
        }
        return file.toPath().toAbsolutePath().normalize().toFile();
    }

    private static String join(List<String> items) {
        StringBuilder out = new StringBuilder();
        for (String item : items) {
            if (out.length() > 0) {
                out.append(", ");
            }
            out.append(item);
        }
        return out.toString();
    }

    private static final class Variables {
        final Map<String, String> env;
        final Map<String, String> file;

        Variables(Map<String, String> env, Map<String, String> file) {
            this.env = env;
            this.file = file;
        }
    }

    /** A replay plan exceeded {@code planTimeout}; its process has already been stopped. */
    static final class ReplayTimeoutException extends Exception {
        private static final long serialVersionUID = 1L;
    }
}
