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

import java.io.IOException;
import java.util.List;

/**
 * Removes the SwingPilot MCP server entries and copied server jar added by {@code swingpilot:setup}. Other
 * MCP servers and settings stay unchanged; files created by setup are deleted again after confirmation.
 */
@Mojo(name = "uninstall", requiresProject = false, threadSafe = false)
public class UninstallMojo extends AbstractClientMojo {

    @Override
    public void execute() throws MojoExecutionException {
        try {
            List<MavenClient> selected = parseClients(clients);
            SetupPaths setupPaths = paths();
            SetupService service = new SetupService(setupPaths);
            SetupService.UninstallPlan plan = service.planUninstall(selected);
            getLog().info("Uninstall plan:");
            if (plan.deleteJar) {
                getLog().info("  MCP server: delete " + setupPaths.jarPath());
            } else if (plan.jarExists) {
                getLog().info("  MCP server: keep " + setupPaths.jarPath()
                        + " (still used by another client)");
            } else {
                getLog().info("  MCP server: " + setupPaths.jarPath() + " (not installed)");
            }
            for (ClientConfig.Plan clientPlan : plan.clients) {
                logPlan(clientPlan);
            }
            if (plan.stateCleanup && !anyClientChange(plan)) {
                getLog().info("  Setup state: remove records for files created by setup");
            }
            if (!plan.hasChanges()) {
                getLog().info("Nothing to remove; SwingPilot is not set up for the selected clients.");
                return;
            }
            if (!confirm("Remove these changes?")) {
                getLog().info("Uninstall cancelled; nothing was changed.");
                return;
            }
            service.applyUninstall(plan);
            getLog().info("Uninstall complete.");
        } catch (IllegalArgumentException e) {
            throw new MojoExecutionException(e.getMessage(), e);
        } catch (IOException e) {
            throw new MojoExecutionException("Uninstall failed: " + e.getMessage(), e);
        }
    }

    private static boolean anyClientChange(SetupService.UninstallPlan plan) {
        for (ClientConfig.Plan clientPlan : plan.clients) {
            if (clientPlan.changes()) {
                return true;
            }
        }
        return false;
    }

    private void logPlan(ClientConfig.Plan plan) {
        String name = plan.client.displayName();
        switch (plan.kind) {
            case DELETE:
                getLog().info("  " + name + ": delete " + plan.path + " (created by setup)");
                break;
            case REMOVE:
                getLog().info("  " + name + ": remove swingpilot from " + plan.path + " (backup: "
                        + backupPath(plan.path) + ")");
                break;
            case ABSENT:
                getLog().info("  " + name + ": " + plan.path + " (" + plan.detail + ")");
                break;
            default:
                getLog().info("  " + name + ": " + plan.path + " (" + plan.detail + ")");
                break;
        }
    }
}
