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

import org.apache.maven.plugin.AbstractMojo;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugins.annotations.Parameter;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.Charset;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.Locale;

/** Shared parameters, path resolution and confirmation prompt for the setup and uninstall goals. */
abstract class AbstractClientMojo extends AbstractMojo {

    /**
     * Comma-separated clients to change: claude-code, claude-desktop, cursor, codex, opencode; the default
     * {@code all} selects every supported client.
     */
    @Parameter(property = "swingpilot.clients")
    protected String clients;

    /** Home directory used to locate client configuration files and the default install folder. */
    @Parameter(property = "swingpilot.userHome", defaultValue = "${user.home}")
    protected File userHome;

    /** Folder where swingpilot.jar is copied; defaults to the per-user SwingPilot cache folder. */
    @Parameter(property = "swingpilot.installDir")
    protected File installDir;

    /** Skip the confirmation prompt, for unattended scripts. */
    @Parameter(property = "swingpilot.yes", defaultValue = "false")
    protected boolean yes;

    private transient BufferedReader input;

    protected SetupPaths paths() {
        Path actualHome = Paths.get(System.getProperty("user.home", ".")).toAbsolutePath().normalize();
        Path home = userHome == null ? actualHome : userHome.toPath().toAbsolutePath().normalize();
        boolean isolated = !home.equals(actualHome);
        Path target = installDir == null ? null : installDir.toPath();
        String osName = System.getProperty("os.name", "");
        return new SetupPaths(home, target, osName, System.getenv(), !isolated);
    }

    protected static List<MavenClient> parseClients(String value) throws MojoExecutionException {
        try {
            return MavenClient.parseList(value);
        } catch (IllegalArgumentException e) {
            throw new MojoExecutionException(e.getMessage(), e);
        }
    }

    protected String askLine(String message) throws MojoExecutionException {
        getLog().info(message);
        try {
            if (input == null) {
                input = new BufferedReader(new InputStreamReader(System.in, Charset.defaultCharset()));
            }
            return input.readLine();
        } catch (IOException e) {
            throw new MojoExecutionException("Could not read input: " + e.getMessage(), e);
        }
    }

    protected boolean confirm(String question) throws MojoExecutionException {
        if (yes) {
            return true;
        }
        String answer = askLine(question + " [y/N]");
        if (answer == null) {
            throw new MojoExecutionException("Not confirmed; pass -Dswingpilot.yes=true to run without a prompt.");
        }
        String normalized = answer.trim().toLowerCase(Locale.ROOT);
        return "y".equals(normalized) || "yes".equals(normalized);
    }

    protected static Path backupPath(Path path) {
        return path.resolveSibling(path.getFileName().toString() + ".bak");
    }
}
