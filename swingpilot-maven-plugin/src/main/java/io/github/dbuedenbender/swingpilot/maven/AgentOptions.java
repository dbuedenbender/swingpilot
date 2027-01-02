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
import org.apache.maven.plugin.logging.Log;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * Validates the safety switches of the {@code run} and {@code replay} goals and forwards them to the bundled agent
 * before the application starts. The {@code run} goal is read-only unless {@code readonly=false} is set
 * explicitly; the {@code replay} goal requires that explicit setting because plans perform actions.
 */
final class AgentOptions {

    private static final String[] SELECTOR_PREFIXES = {"name=", "text=", "text*=", "accessible=",
            "accessible*=", "label=", "label*=", "tooltip=", "tooltip*=", "title=", "title*=", "ref=", "uid=",
            "type=", "bean=", "class="};
    private static final String BARE_NAME = "[a-z_$][A-Za-z0-9_$\\-]*";
    private static final String TYPE_NAME = "[A-Za-z_$][A-Za-z0-9_$]*(\\.[A-Za-z_$][A-Za-z0-9_$]*)*";

    final boolean readOnly;
    final Boolean strictSelectors;
    final String deny;
    final int denyPatternCount;
    final File auditFile;

    private AgentOptions(boolean readOnly, Boolean strictSelectors, String deny, int denyPatternCount,
                         File auditFile) {
        this.readOnly = readOnly;
        this.strictSelectors = strictSelectors;
        this.deny = deny;
        this.denyPatternCount = denyPatternCount;
        this.auditFile = auditFile;
    }

    /** Parses the {@code run} settings; without an explicit value the application starts read-only. */
    static AgentOptions forRun(String readonly, String deny, String strictSelectors, String auditFile,
                               File basedir) throws MojoExecutionException {
        Boolean configuredReadOnly = parseFlag(readonly, "readonly");
        boolean readOnly = configuredReadOnly == null || configuredReadOnly.booleanValue();
        return create(readOnly, deny, strictSelectors, auditFile, basedir);
    }

    /** Parses the {@code replay} settings; replay needs an explicit {@code readonly=false} to allow actions. */
    static AgentOptions forReplay(String readonly, String deny, String strictSelectors, String auditFile,
                                  File basedir) throws MojoExecutionException {
        Boolean configuredReadOnly = parseFlag(readonly, "readonly");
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
        return create(false, deny, strictSelectors, auditFile, basedir);
    }

    private static AgentOptions create(boolean readOnly, String deny, String strictSelectors, String auditFile,
                                       File basedir) throws MojoExecutionException {
        Boolean strict = parseFlag(strictSelectors, "strictSelectors");
        DenyPatterns patterns = parseDeny(deny);
        File resolvedAuditFile = resolveAuditFile(auditFile, basedir);
        return new AgentOptions(readOnly, strict, patterns.joined, patterns.count, resolvedAuditFile);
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
        return args.toString();
    }

    /** Adds the deny list and audit file as JVM system properties before the class path and main class. */
    void addSystemProperties(List<String> command) {
        int index = 2;
        if (deny != null) {
            command.add(index++, "-Dswingpilot.deny=" + deny);
        }
        if (auditFile != null) {
            command.add(index, "-Dswingpilot.auditFile=" + auditFile.getAbsolutePath());
        }
    }

    boolean strictSelectorsEnabled() {
        if (strictSelectors != null) {
            return strictSelectors.booleanValue();
        }
        String env = System.getenv("SWINGPILOT_STRICT");
        return env != null && "true".equalsIgnoreCase(env.trim());
    }

    /** Prints the active safety mode and, in read-only mode, how the developer can allow actions. */
    void logMode(Log log) {
        log.info("SwingPilot mode: readonly=" + readOnly + ", strictSelectors=" + strictSelectorsEnabled()
                + ", denyPatterns=" + denyPatternCount + ", auditFile="
                + (auditFile == null ? "none" : auditFile.getAbsolutePath()));
        if (readOnly) {
            log.info("Read-only mode: actions are rejected. To allow actions set <readonly>false</readonly> in the "
                    + "plugin configuration or pass -Dswingpilot.readonly=false.");
        } else {
            log.info("Actions are allowed (readonly=false)");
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
