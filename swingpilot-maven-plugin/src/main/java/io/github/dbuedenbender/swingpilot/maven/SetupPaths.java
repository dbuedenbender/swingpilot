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

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Locale;
import java.util.Map;

/** Resolves the per-user configuration files and the fixed install folder for the MCP server jar. */
final class SetupPaths {

    static final String JAR_NAME = "swingpilot.jar";
    static final String STATE_NAME = "swingpilot-setup.json";

    private final Path userHome;
    private final Path installDir;
    private final String osName;
    private final Map<String, String> env;
    private final boolean useEnvOverrides;

    SetupPaths(Path userHome, Path installDir, String osName, Map<String, String> env, boolean useEnvOverrides) {
        this.userHome = userHome.toAbsolutePath().normalize();
        this.osName = osName == null ? "" : osName;
        this.env = env;
        this.useEnvOverrides = useEnvOverrides;
        this.installDir = (installDir == null
                ? defaultInstallDir(this.userHome, this.osName, env, useEnvOverrides)
                : installDir).toAbsolutePath().normalize();
    }

    Path userHome() {
        return userHome;
    }

    Path installDir() {
        return installDir;
    }

    Path jarPath() {
        return installDir.resolve(JAR_NAME);
    }

    Path stateFile() {
        return installDir.resolve(STATE_NAME);
    }

    boolean isWindows() {
        return osName.toLowerCase(Locale.ROOT).startsWith("windows");
    }

    boolean isMac() {
        String lower = osName.toLowerCase(Locale.ROOT);
        return lower.startsWith("mac") || lower.startsWith("darwin");
    }

    Path configPath(MavenClient client) {
        switch (client) {
            case CLAUDE_CODE: {
                String dir = envValue("CLAUDE_CONFIG_DIR");
                if (dir != null) {
                    return resolve(dir).resolve(".claude.json");
                }
                return userHome.resolve(".claude.json");
            }
            case CLAUDE_DESKTOP:
                if (isWindows()) {
                    return userHome.resolve("AppData").resolve("Roaming").resolve("Claude")
                            .resolve("claude_desktop_config.json");
                }
                if (isMac()) {
                    return userHome.resolve("Library").resolve("Application Support").resolve("Claude")
                            .resolve("claude_desktop_config.json");
                }
                return userHome.resolve(".config").resolve("Claude").resolve("claude_desktop_config.json");
            case CURSOR:
                return userHome.resolve(".cursor").resolve("mcp.json");
            case CODEX: {
                String dir = envValue("CODEX_HOME");
                return (dir != null ? resolve(dir) : userHome.resolve(".codex")).resolve("config.toml");
            }
            case OPENCODE: {
                String dir = envValue("OPENCODE_CONFIG_DIR");
                return (dir != null ? resolve(dir) : userHome.resolve(".config").resolve("opencode"))
                        .resolve("opencode.json");
            }
            default:
                throw new IllegalArgumentException("Unsupported client " + client.key());
        }
    }

    private String envValue(String name) {
        if (!useEnvOverrides || env == null) {
            return null;
        }
        String value = env.get(name);
        if (value == null || value.trim().isEmpty()) {
            return null;
        }
        return value.trim();
    }

    private Path resolve(String value) {
        Path path = Paths.get(value);
        return path.isAbsolute() ? path.normalize() : Paths.get("").toAbsolutePath().resolve(path).normalize();
    }

    private static Path defaultInstallDir(Path userHome, String osName, Map<String, String> env,
                                          boolean useEnvOverrides) {
        String lower = osName == null ? "" : osName.toLowerCase(Locale.ROOT);
        if (lower.startsWith("windows")) {
            String localAppData = useEnvOverrides && env != null ? env.get("LOCALAPPDATA") : null;
            if (localAppData != null && !localAppData.trim().isEmpty()) {
                return Paths.get(localAppData.trim()).resolve("SwingPilot");
            }
            return userHome.resolve("AppData").resolve("Local").resolve("SwingPilot");
        }
        String xdgCache = useEnvOverrides && env != null ? env.get("XDG_CACHE_HOME") : null;
        if (xdgCache != null && !xdgCache.trim().isEmpty()) {
            return Paths.get(xdgCache.trim()).resolve("swingpilot");
        }
        return userHome.resolve(".cache").resolve("swingpilot");
    }
}
