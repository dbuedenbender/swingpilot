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

import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;

import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.Map;

/**
 * Connects the chosen MCP clients to the SwingPilot MCP server: copies the bundled server jar to a fixed
 * per-user folder, finds a Java 11+ executable, shows every change first and asks for confirmation. Existing
 * client settings are kept and changed files are backed up as {@code <file>.bak}.
 */
@Mojo(name = "setup", requiresProject = false, threadSafe = false)
public class SetupMojo extends AbstractClientMojo {

    /**
     * Java home or java executable (Java 11 or newer) used by the MCP server; when omitted a suitable Java is
     * searched and, if none is found, the goal asks for its path.
     */
    @Parameter(property = "swingpilot.javaHome")
    private File javaHome;

    /** Endpoint URL passed to the MCP server as SWINGPILOT_URL. */
    @Parameter(property = "swingpilot.url", defaultValue = "http://127.0.0.1:8766")
    private String url;

    /** Optional endpoint token passed to the MCP server as SWINGPILOT_TOKEN. */
    @Parameter(property = "swingpilot.token")
    private String token;

    /** Version probe for the Java discovery; package-private so tests can supply a fake Java installation. */
    transient ServerJava.VersionProbe versionProbe = ServerJava.processProbe();

    @Override
    public void execute() throws MojoExecutionException {
        try {
            List<MavenClient> selected = parseClients(clients);
            SetupPaths setupPaths = paths();
            Map<String, String> env = System.getenv();
            String mavenJavaHome = System.getProperty("java.home", "");
            ServerJava.VersionProbe probe = versionProbe == null ? ServerJava.processProbe() : versionProbe;
            ServerJava.Selection java = ServerJava.select(javaHome, env, mavenJavaHome, setupPaths.userHome(),
                    setupPaths.isWindows(), probe);
            if (java == null) {
                String answer = askLine("No Java 11 or newer was found. Enter the path to a Java 11+ home or "
                        + "java executable:");
                if (answer == null || answer.trim().isEmpty()) {
                    throw new MojoExecutionException("No Java 11 or newer was found. Pass "
                            + "-Dswingpilot.javaHome=<java home or java executable>.");
                }
                java = ServerJava.validate(new File(answer.trim()), ServerJava.SOURCE_PARAMETER,
                        setupPaths.isWindows(), probe);
            }
            getLog().info("Java for the MCP server: " + java.executable() + " (Java " + java.majorVersion()
                    + ", " + java.source() + ")");

            ClientEntry entry = new ClientEntry(java.executable().getAbsolutePath(), setupPaths.jarPath(),
                    url, token);
            SetupService service = new SetupService(setupPaths);
            SetupService.SetupPlan plan = service.planSetup(selected, entry);
            getLog().info("Setup plan:");
            if (plan.copyJar) {
                getLog().info("  MCP server: copy to " + setupPaths.jarPath());
            } else {
                getLog().info("  MCP server: " + setupPaths.jarPath() + " (already up to date)");
            }
            for (ClientConfig.Plan clientPlan : plan.clients) {
                logPlan(clientPlan);
            }
            if (!plan.hasChanges()) {
                getLog().info("Nothing to change; SwingPilot is already set up for the selected clients.");
                return;
            }
            if (!confirm("Apply these changes?")) {
                getLog().info("Setup cancelled; nothing was changed.");
                return;
            }
            service.applySetup(plan);
            getLog().info("Setup complete. Restart the configured clients, then call swing_health.");
        } catch (IllegalArgumentException e) {
            throw new MojoExecutionException(e.getMessage(), e);
        } catch (IOException e) {
            throw new MojoExecutionException("Setup failed: " + e.getMessage(), e);
        }
    }

    private void logPlan(ClientConfig.Plan plan) {
        String name = plan.client.displayName();
        switch (plan.kind) {
            case CREATE:
                getLog().info("  " + name + ": create " + plan.path);
                getLog().info("    " + plan.preview);
                break;
            case UPDATE:
                getLog().info("  " + name + ": update " + plan.path + " (backup: " + backupPath(plan.path) + ")");
                getLog().info("    " + plan.preview);
                break;
            case UNCHANGED:
                getLog().info("  " + name + ": " + plan.path + " (already up to date)");
                break;
            default:
                getLog().info("  " + name + ": " + plan.path + " (" + plan.detail + ")");
                break;
        }
    }
}
