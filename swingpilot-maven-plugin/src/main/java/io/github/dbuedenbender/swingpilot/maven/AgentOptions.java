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
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugin.logging.Log;
import org.apache.maven.project.MavenProject;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Validates the safety switches of the {@code run} and {@code replay} goals and forwards them to the bundled agent
 * before the application starts. The {@code run} goal is read-only unless {@code readonly=false} is set
 * explicitly; the {@code replay} goal requires that explicit setting because plans perform actions. Hot reload is
 * off unless {@code hotreload=true} is set and is always rejected in read-only mode.
 */
final class AgentOptions {

    private static final String[] SELECTOR_PREFIXES = {"name=", "text=", "text*=", "accessible=",
            "accessible*=", "label=", "label*=", "tooltip=", "tooltip*=", "title=", "title*=", "ref=", "uid=",
            "type=", "bean=", "class="};
    private static final String BARE_NAME = "[a-z_$][A-Za-z0-9_$\\-]*";
    private static final String TYPE_NAME = "[A-Za-z_$][A-Za-z0-9_$]*(\\.[A-Za-z_$][A-Za-z0-9_$]*)*";

    final boolean readOnly;
    final Boolean strictSelectors;
    final Boolean hotReload;
    final List<File> hotReloadFolders;
    final boolean hotReloadFoldersFromReactor;
    final String deny;
    final int denyPatternCount;
    final File auditFile;

    private AgentOptions(boolean readOnly, Boolean strictSelectors, Boolean hotReload, List<File> hotReloadFolders,
                         boolean hotReloadFoldersFromReactor, String deny, int denyPatternCount, File auditFile) {
        this.readOnly = readOnly;
        this.strictSelectors = strictSelectors;
        this.hotReload = hotReload;
        this.hotReloadFolders = hotReloadFolders;
        this.hotReloadFoldersFromReactor = hotReloadFoldersFromReactor;
        this.deny = deny;
        this.denyPatternCount = denyPatternCount;
        this.auditFile = auditFile;
    }

    /** Parses the {@code run} settings; without an explicit value the application starts read-only. */
    static AgentOptions forRun(String readonly, String deny, String strictSelectors, String auditFile,
                               File basedir) throws MojoExecutionException {
        return forRun(readonly, deny, strictSelectors, auditFile, null, null, basedir);
    }

    /** Parses the {@code run} settings including the separate hot reload permission and its class folders. */
    static AgentOptions forRun(String readonly, String deny, String strictSelectors, String auditFile,
                               String hotreload, String hotreloadFolders, File basedir)
            throws MojoExecutionException {
        Boolean configuredReadOnly = parseFlag(readonly, "readonly");
        boolean readOnly = configuredReadOnly == null || configuredReadOnly.booleanValue();
        return create(readOnly, deny, strictSelectors, auditFile, hotreload, hotreloadFolders, basedir, null, null);
    }

    /**
     * Parses the {@code run} settings and, when no {@code hotreloadFolders} parameter is set, uses the output
     * folders of all Maven reactor modules (including siblings found through the parent POM).
     */
    static AgentOptions forRun(String readonly, String deny, String strictSelectors, String auditFile,
                               String hotreload, String hotreloadFolders, MavenProject project,
                               MavenSession session) throws MojoExecutionException {
        Boolean configuredReadOnly = parseFlag(readonly, "readonly");
        boolean readOnly = configuredReadOnly == null || configuredReadOnly.booleanValue();
        File basedir = project == null ? null : project.getBasedir();
        return create(readOnly, deny, strictSelectors, auditFile, hotreload, hotreloadFolders, basedir, project,
                session);
    }

    /** Parses the {@code replay} settings; replay needs an explicit {@code readonly=false} to allow actions. */
    static AgentOptions forReplay(String readonly, String deny, String strictSelectors, String auditFile,
                                  File basedir) throws MojoExecutionException {
        return forReplay(readonly, deny, strictSelectors, auditFile, null, null, basedir);
    }

    /** Parses the {@code replay} settings including the separate hot reload permission and its class folders. */
    static AgentOptions forReplay(String readonly, String deny, String strictSelectors, String auditFile,
                                  String hotreload, String hotreloadFolders, File basedir)
            throws MojoExecutionException {
        Boolean configuredReadOnly = parseFlag(readonly, "readonly");
        validateReplayReadOnly(configuredReadOnly);
        return create(false, deny, strictSelectors, auditFile, hotreload, hotreloadFolders, basedir, null, null);
    }

    /**
     * Parses the {@code replay} settings and, when no {@code hotreloadFolders} parameter is set, uses the output
     * folders of all Maven reactor modules (including siblings found through the parent POM).
     */
    static AgentOptions forReplay(String readonly, String deny, String strictSelectors, String auditFile,
                                  String hotreload, String hotreloadFolders, MavenProject project,
                                  MavenSession session) throws MojoExecutionException {
        Boolean configuredReadOnly = parseFlag(readonly, "readonly");
        validateReplayReadOnly(configuredReadOnly);
        File basedir = project == null ? null : project.getBasedir();
        return create(false, deny, strictSelectors, auditFile, hotreload, hotreloadFolders, basedir, project,
                session);
    }

    private static void validateReplayReadOnly(Boolean configuredReadOnly) throws MojoExecutionException {
        if (configuredReadOnly == null) {
            throw new MojoExecutionException("swingpilot:replay needs actions to run plans. "
                    + "Set <readonly>false</readonly> in the plugin configuration or pass "
                    + "-Dswingpilot.readonly=false.");
        }
        if (configuredReadOnly.booleanValue()) {
            throw new MojoExecutionException("readonly=true rejects actions, so swingpilot:replay cannot run plans. "
                    + "Set <readonly>false</readonly> in the plugin configuration or pass "
                    + "-Dswingpilot.readonly=false.");
        }
    }

    private static AgentOptions create(boolean readOnly, String deny, String strictSelectors, String auditFile,
                                       String hotreload, String hotreloadFolders, File basedir,
                                       MavenProject project, MavenSession session)
            throws MojoExecutionException {
        Boolean strict = parseFlag(strictSelectors, "strictSelectors");
        Boolean hot = parseFlag(hotreload, "hotreload");
        List<File> folders;
        boolean fromReactor = false;
        if (hotreloadFolders == null && project != null) {
            folders = normalizeReactorFolders(ReactorClassFolders.resolve(project, session));
            fromReactor = true;
        } else {
            folders = resolveHotReloadFolders(hotreloadFolders, basedir);
        }
        DenyPatterns patterns = parseDeny(deny);
        File resolvedAuditFile = resolveAuditFile(auditFile, basedir);
        return new AgentOptions(readOnly, strict, hot, folders, fromReactor, patterns.joined, patterns.count,
                resolvedAuditFile);
    }

    private static List<File> normalizeReactorFolders(List<File> folders) throws MojoExecutionException {
        Set<File> normalized = new LinkedHashSet<File>();
        for (File folder : folders) {
            if (folder == null) {
                continue;
            }
            File absolute = folder.toPath().toAbsolutePath().normalize().toFile();
            if (absolute.exists() && !absolute.isDirectory()) {
                throw new MojoExecutionException("Invalid hotreloadFolders entry '" + folder + "': " + absolute
                        + " is not a directory");
            }
            normalized.add(absolute);
        }
        return Collections.unmodifiableList(new ArrayList<File>(normalized));
    }

    private static Boolean parseFlag(String raw, String name) throws MojoExecutionException {
        if (raw == null || raw.trim().isEmpty()) {
            return null;
        }
        String value = raw.trim();
        if ("true".equalsIgnoreCase(value)) {
            return Boolean.TRUE;
        }
        if ("false".equalsIgnoreCase(value)) {
            return Boolean.FALSE;
        }
        throw new MojoExecutionException("Invalid value for " + name + ": '" + value
                + "' (expected true or false)");
    }

    private static DenyPatterns parseDeny(String raw) throws MojoExecutionException {
        if (raw == null || raw.trim().isEmpty()) {
            return new DenyPatterns(null, 0);
        }
        List<String> patterns = new ArrayList<String>();
        for (String part : raw.split(",", -1)) {
            String pattern = part.trim();
            if (pattern.isEmpty()) {
                continue;
            }
            validateDenyPattern(pattern);
            patterns.add(pattern);
        }
        if (patterns.isEmpty()) {
            return new DenyPatterns(null, 0);
        }
        StringBuilder joined = new StringBuilder();
        for (String pattern : patterns) {
            if (joined.length() > 0) {
                joined.append(',');
            }
            joined.append(pattern);
        }
        return new DenyPatterns(joined.toString(), patterns.size());
    }

    /** Mirrors the agent's selector rules so an invalid deny list stops the build instead of the endpoint. */
    private static void validateDenyPattern(String pattern) throws MojoExecutionException {
        String normalized = null;
        for (String prefix : SELECTOR_PREFIXES) {
            if (pattern.startsWith(prefix)) {
                normalized = pattern;
                break;
            }
        }
        if (normalized == null) {
            if (pattern.matches(BARE_NAME)) {
                normalized = "name=" + pattern;
            } else if (pattern.matches(TYPE_NAME)) {
                normalized = "type=" + pattern;
            } else {
                throw invalidDeny(pattern, "use a component name, a type name or one of name=, text=, text*=, "
                        + "tooltip=, title=, accessible=, label=, bean=, class=");
            }
        }
        if (normalized.startsWith("ref=") || normalized.startsWith("uid=")) {
            throw invalidDeny(pattern, "ref= and uid= are not allowed in deny patterns");
        }
        int equals = normalized.indexOf('=');
        if (equals < 0 || normalized.substring(equals + 1).trim().isEmpty()) {
            throw invalidDeny(pattern, "the pattern has no value");
        }
    }

    private static MojoExecutionException invalidDeny(String pattern, String reason) {
        return new MojoExecutionException("Invalid deny pattern '" + pattern + "': " + reason);
    }

    private static List<File> resolveHotReloadFolders(String raw, File basedir) throws MojoExecutionException {
        if (raw == null || raw.trim().isEmpty()) {
            return Collections.emptyList();
        }
        Set<File> folders = new LinkedHashSet<File>();
        String separators = "," + Pattern.quote(File.pathSeparator);
        for (String part : raw.split("[" + separators + "]")) {
            String value = part.trim();
            if (value.isEmpty()) {
                continue;
            }
            try {
                File folder = new File(value);
                if (!folder.isAbsolute() && basedir != null) {
                    folder = new File(basedir, value);
                }
                folder = folder.toPath().toAbsolutePath().normalize().toFile();
                if (folder.exists() && !folder.isDirectory()) {
                    throw new MojoExecutionException("Invalid hotreloadFolders entry '" + value + "': " + folder
                            + " is not a directory");
                }
                folders.add(folder);
            } catch (MojoExecutionException e) {
                throw e;
            } catch (RuntimeException e) {
                throw new MojoExecutionException("Invalid hotreloadFolders entry '" + value + "': "
                        + e.getMessage(), e);
            }
        }
        return Collections.unmodifiableList(new ArrayList<File>(folders));
    }

    private static File resolveAuditFile(String raw, File basedir) throws MojoExecutionException {
        if (raw == null || raw.trim().isEmpty()) {
            return null;
        }
        String value = raw.trim();
        File file;
        try {
            file = new File(value);
            if (!file.isAbsolute() && basedir != null) {
                file = new File(basedir, value);
            }
            file = file.toPath().toAbsolutePath().normalize().toFile();
        } catch (RuntimeException e) {
            throw new MojoExecutionException("Invalid auditFile '" + value + "': " + e.getMessage(), e);
        }
        if (file.isDirectory()) {
            throw new MojoExecutionException("Invalid auditFile '" + value + "': it is a directory, expected a file");
        }
        File parent = file.getParentFile();
        if (parent != null && parent.exists() && !parent.isDirectory()) {
            throw new MojoExecutionException("Invalid auditFile '" + value + "': parent " + parent
                    + " is not a directory");
        }
        return file;
    }

    /** Agent arguments for the bundled agent, including the active read-only and strict selector switches. */
    String agentArguments(int port) {
        StringBuilder args = new StringBuilder();
        args.append("port=").append(port).append(",token=auto,readonly=").append(readOnly);
        if (strictSelectors != null) {
            args.append(",strictSelectors=").append(strictSelectors.booleanValue());
        }
        if (hotReload != null) {
            args.append(",hotreload=").append(hotReload.booleanValue());
        }
        return args.toString();
    }

    /** Adds the deny list, audit file and hot reload class folders as JVM system properties. */
    void addSystemProperties(List<String> command) {
        int index = 2;
        if (deny != null) {
            command.add(index++, "-Dswingpilot.deny=" + deny);
        }
        if (auditFile != null) {
            command.add(index++, "-Dswingpilot.auditFile=" + auditFile.getAbsolutePath());
        }
        if (!hotReloadFolders.isEmpty()) {
            command.add(index, "-Dswingpilot.hotreloadFolders=" + joinFolders(hotReloadFolders));
        }
    }

    boolean strictSelectorsEnabled() {
        if (strictSelectors != null) {
            return strictSelectors.booleanValue();
        }
        String env = System.getenv("SWINGPILOT_STRICT");
        return env != null && "true".equalsIgnoreCase(env.trim());
    }

    /** Effective hot reload permission: switched on and not read-only. */
    boolean hotReloadEnabled() {
        return hotReload != null && hotReload.booleanValue() && !readOnly;
    }

    private static String joinFolders(List<File> folders) {
        StringBuilder joined = new StringBuilder();
        for (File folder : folders) {
            if (joined.length() > 0) {
                joined.append(',');
            }
            joined.append(folder.getAbsolutePath());
        }
        return joined.toString();
    }

    /** Prints the active safety mode and, in read-only mode, how the developer can allow actions. */
    void logMode(Log log) {
        log.info("SwingPilot mode: readonly=" + readOnly + ", strictSelectors=" + strictSelectorsEnabled()
                + ", denyPatterns=" + denyPatternCount + ", auditFile="
                + (auditFile == null ? "none" : auditFile.getAbsolutePath())
                + ", hotreload=" + hotReloadEnabled() + ", hotreloadFolders=" + hotReloadFolders.size());
        if (!hotReloadFolders.isEmpty()) {
            log.info("Hot reload class folders (" + (hotReloadFoldersFromReactor ? "Maven reactor" : "configured")
                    + "): " + joinFolders(hotReloadFolders));
        }
        if (readOnly) {
            log.info("Read-only mode: actions are rejected. To allow actions set <readonly>false</readonly> in the "
                    + "plugin configuration or pass -Dswingpilot.readonly=false.");
        } else {
            log.info("Actions are allowed (readonly=false)");
        }
        if (Boolean.TRUE.equals(hotReload) && readOnly) {
            log.info("Hot reload is configured but rejected in read-only mode.");
        } else if (hotReloadEnabled()) {
            if (hotReloadFolders.isEmpty()) {
                log.warn("Hot reload is enabled but no class folders are configured; every reload will be rejected.");
            } else {
                log.warn("Hot reload is enabled (hotreload=true): compiled classes from "
                        + hotReloadFolders.size() + " class folder(s) can be loaded into the application.");
            }
        }
    }

    private static final class DenyPatterns {
        final String joined;
        final int count;

        DenyPatterns(String joined, int count) {
            this.joined = joined;
            this.count = count;
        }
    }
}
