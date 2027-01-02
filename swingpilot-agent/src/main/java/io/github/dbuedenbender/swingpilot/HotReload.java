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
package io.github.dbuedenbender.swingpilot;

import java.io.File;
import java.io.IOException;
import java.lang.instrument.ClassDefinition;
import java.lang.instrument.Instrumentation;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Separate permission guard for hot reload. Hot reload is disabled unless {@code swingpilot.hotreload=true}
 * (or the agent argument {@code hotreload=true}, the environment variable {@code SWINGPILOT_HOTRELOAD}, or the
 * attach config key {@code hotreload}) is set and is always rejected in read-only mode. Only class files below
 * the configured class folders ({@code swingpilot.hotreloadFolders} / {@code SWINGPILOT_HOTRELOAD_FOLDERS}) are
 * accepted, class deny patterns also apply, and every attempt is written to the audit log with the class names.
 * The loaded class files are snapshotted in the background at startup; {@link #detectChanges} compares the
 * compiled class files with that state by method, ignoring line numbers and the order of the constant pool.
 */
final class HotReload {

    /** Applies the loaded class bytes in one step. Package-private for tests and later hot reload tools. */
    interface Redefiner {
        void redefine(Map<String, byte[]> classes) throws Exception;
    }

    private static final Pattern CLASS_NAME = Pattern.compile(
            "[A-Za-z_$][A-Za-z0-9_$]*(\\.[A-Za-z_$][A-Za-z0-9_$]*)*");
    private static volatile List<Path> classFolders = Collections.emptyList();

    private HotReload() {
    }

    /** Parses comma or path-separator separated folders; blank entries are ignored. */
    static List<Path> parseClassFolders(String raw) {
        if (Config.isBlank(raw)) {
            return Collections.emptyList();
        }
        Set<Path> folders = new LinkedHashSet<Path>();
        String separators = "," + Pattern.quote(File.pathSeparator);
        for (String part : raw.split("[" + separators + "]")) {
            String value = part.trim();
            if (value.isEmpty()) {
                continue;
            }
            try {
                folders.add(Paths.get(value).toAbsolutePath().normalize());
            } catch (InvalidPathException e) {
                throw new IllegalArgumentException("invalid hotreloadFolders entry '" + value + "': " + e.getMessage());
            }
        }
        return Collections.unmodifiableList(new ArrayList<Path>(folders));
    }

    static void setClassFolders(List<Path> folders) {
        if (folders == null || folders.isEmpty()) {
            classFolders = Collections.emptyList();
            return;
        }
        List<Path> copy = new ArrayList<Path>();
        for (Path folder : folders) {
            if (folder != null) {
                copy.add(folder.toAbsolutePath().normalize());
            }
        }
        classFolders = Collections.unmodifiableList(copy);
    }

    static List<Path> classFolders() {
        return classFolders;
    }

    static void clear() {
        classFolders = Collections.emptyList();
        ClassSnapshots.clear();
    }

    /** Effective permission: switched on and not read-only. */
    static boolean enabled() {
        return Policy.hotReloadAllowed() && !Policy.readOnly();
    }

    /**
     * True when the running JVM supports structural class changes (added or removed methods or fields,
     * new lambdas): JetBrains Runtime started with {@code -XX:+AllowEnhancedClassRedefinition}. On every
     * other JVM a standard class redefinition cannot change the class structure.
     */
    static boolean structuralChangesSupported() {
        return supportsStructuralChanges(System.getProperty("java.vendor"), inputArguments());
    }

    static boolean supportsStructuralChanges(String vendor, List<String> inputArguments) {
        if (vendor == null || !vendor.toLowerCase(Locale.ROOT).contains("jetbrains")) {
            return false;
        }
        boolean enabled = false;
        if (inputArguments != null) {
            for (String argument : inputArguments) {
                if ("-XX:+AllowEnhancedClassRedefinition".equals(argument)) {
                    enabled = true;
                } else if ("-XX:-AllowEnhancedClassRedefinition".equals(argument)) {
                    enabled = false;
                }
            }
        }
        return enabled;
    }

    private static List<String> inputArguments() {
        try {
            return ManagementFactory.getRuntimeMXBean().getInputArguments();
        } catch (RuntimeException e) {
            return Collections.emptyList();
        } catch (LinkageError e) {
            return Collections.emptyList();
        }
    }

    /** Rejects hot reload unless the switch is on and the endpoint is not read-only. */
    static void requireEnabled() {
        if (!Policy.hotReloadAllowed()) {
            throw new SwingPilotException(403, Codes.HOTRELOAD_DISABLED,
                    "Hot reload is disabled (swingpilot.hotreload=false)");
        }
        if (Policy.readOnly()) {
            throw new SwingPilotException(403, Codes.READ_ONLY,
                    "Hot reload is rejected in read-only mode (swingpilot.readonly=true)");
        }
    }

    /**
     * Reads the compiled class from the configured class folders after checking the permission, the deny list
     * and that the file resolves inside a configured folder.
     */
    static byte[] readClass(String className) {
        requireEnabled();
        String name = validateClassName(className);
        DenyList.checkClass(name, "Hot reload of class '" + name + "'");
        return loadClassBytes(name);
    }

    /**
     * Reloads the named classes from the configured class folders in one step and writes the attempt with its
     * class names to the audit log. Nothing is applied when a class is not allowed or outside the configured
     * folders.
     */
    static Map<String, Object> reload(List<String> requested, AuditLog audit) {
        return reload(requested, audit, null);
    }

    static synchronized Map<String, Object> reload(List<String> requested, AuditLog audit, Redefiner redefiner) {
        List<String> names = normalizeClassNames(requested);
        try {
            requireEnabled();
            Map<String, byte[]> classes = new LinkedHashMap<String, byte[]>();
            for (String name : names) {
                DenyList.checkClass(name, "Hot reload of class '" + name + "'");
                classes.put(name, loadClassBytes(name));
            }
            Redefiner apply = redefiner == null ? new InstrumentationRedefiner() : redefiner;
            apply.redefine(classes);
            for (Map.Entry<String, byte[]> entry : classes.entrySet()) {
                ClassSnapshots.record(entry.getKey(), entry.getValue());
            }
            if (audit != null) {
                audit.reload("applied", names, null);
            }
            Map<String, Object> result = new LinkedHashMap<String, Object>();
            result.put("outcome", "applied");
            result.put("classes", names);
            result.put("count", names.size());
            return result;
        } catch (SwingPilotException e) {
            if (audit != null) {
                audit.reload("rejected", names, e.code);
            }
            throw e;
        } catch (Exception | LinkageError e) {
            if (audit != null) {
                audit.reload("rejected", names, Codes.HOTRELOAD_REJECTED);
            }
            Map<String, Object> details = new LinkedHashMap<String, Object>();
            details.put("applied", Boolean.FALSE);
            throw new SwingPilotException(409, Codes.HOTRELOAD_REJECTED,
                    "Hot reload was rejected: " + e.getMessage(), details);
        }
    }

    /**
     * Compares the compiled classes with the recorded loaded state and applies every changed class in one
     * {@code redefineClasses} step. Structural changes are rejected for the whole batch before anything is
     * applied on a standard JVM, because its class redefinition cannot add or remove methods or fields; on
     * JetBrains Runtime with {@code -XX:+AllowEnhancedClassRedefinition} they are applied as well. Returns the
     * changed classes and their changed methods; an error carries a clear reason and {@code applied=false}.
     */
    static Map<String, Object> applyChanges(List<String> requested) {
        return applyChanges(requested, null, (String) null);
    }

    static Map<String, Object> applyChanges(List<String> requested, Redefiner redefiner) {
        return applyChanges(requested, redefiner, (String) null);
    }

    static Map<String, Object> applyChanges(List<String> requested, Redefiner redefiner, ScreenRebuild.Mode mode) {
        return applyChanges(requested, redefiner, mode == null ? null : mode.wire);
    }

    static Map<String, Object> applyChanges(List<String> requested, Redefiner redefiner,
            String rebuildMode) {
        return applyChanges(requested, redefiner, rebuildMode, structuralChangesSupported());
    }

    static synchronized Map<String, Object> applyChanges(List<String> requested, Redefiner redefiner,
            String rebuildMode, boolean structuralSupported) {
        List<String> names = normalizeClassNames(requested);
        requireEnabled();
        ScreenRebuild.Mode mode = ScreenRebuild.parseMode(rebuildMode);
        List<Map<String, Object>> changes = new ArrayList<Map<String, Object>>();
        List<String> changed = new ArrayList<String>();
        List<String> unchanged = new ArrayList<String>();
        List<String> structuralMessages = new ArrayList<String>();
        List<Map<String, Object>> changedMethods = new ArrayList<Map<String, Object>>();
        Map<String, byte[]> changedBytes = new LinkedHashMap<String, byte[]>();
        List<ClassChanges.Diff> changedDiffs = new ArrayList<ClassChanges.Diff>();
        for (String name : names) {
            DenyList.checkClass(name, "Hot reload of class '" + name + "'");
            byte[] currentBytes = loadClassBytes(name);
            byte[] originalBytes = ClassSnapshots.originalBytes(name);
            if (originalBytes == null) {
                throw rejectedWithDetails("Class '" + name + "' has no recorded state and its original class file "
                        + "could not be found; no class was changed", "noOriginalState", names, changed, unchanged,
                        changes, changedMethods, structuralMessages);
            }
            ClassFile original;
            ClassFile current;
            try {
                original = ClassFile.parse(originalBytes);
                current = ClassFile.parse(currentBytes);
            } catch (ClassFile.FormatException e) {
                throw rejectedWithDetails("Class '" + name + "' could not be compared: " + e.getMessage()
                        + "; no class was changed", "invalidClassFile", names, changed, unchanged, changes,
                        changedMethods, structuralMessages);
            }
            ClassChanges.Diff diff = ClassChanges.compare(original, current);
            changes.add(diff.toMap());
            if (diff.kind == ClassChanges.Kind.STRUCTURE_CHANGED) {
                structuralMessages.add(diff.message());
            }
            if (diff.changed()) {
                changed.add(name);
                changedBytes.put(name, currentBytes);
                changedDiffs.add(diff);
                for (ClassChanges.MethodChange method : diff.changedMethods) {
                    Map<String, Object> entry = new LinkedHashMap<String, Object>();
                    entry.put("className", name);
                    entry.put("name", method.name);
                    entry.put("descriptor", method.descriptor);
                    entry.put("display", method.display());
                    changedMethods.add(entry);
                }
            } else {
                unchanged.add(name);
            }
        }
        if (!structuralMessages.isEmpty() && !structuralSupported) {
            StringBuilder message = new StringBuilder("Hot reload was rejected: structural changes cannot be "
                    + "applied by class redefinition on a standard JVM; no class was changed. ");
            for (int i = 0; i < structuralMessages.size(); i++) {
                if (i > 0) {
                    message.append(" ");
                }
                message.append(structuralMessages.get(i));
            }
            message.append(" Restart the application to apply the change and replay a return plan to get back to "
                    + "the screen; restarting loses unsaved input.");
            throw rejectedWithDetails(message.toString(), "structuralChange", names, changed, unchanged, changes,
                    changedMethods, structuralMessages);
        }
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("applied", Boolean.valueOf(!changed.isEmpty()));
        result.put("classes", names);
        result.put("changed", changed);
        result.put("unchanged", unchanged);
        result.put("changedCount", Integer.valueOf(changed.size()));
        result.put("checkedCount", Integer.valueOf(names.size()));
        result.put("anyChanged", Boolean.valueOf(!changed.isEmpty()));
        result.put("changedMethods", changedMethods);
        result.put("changes", changes);
        result.put("mode", mode.wire);
        if (!structuralMessages.isEmpty()) {
            result.put("structuralChanges", structuralMessages);
        }
        if (changed.isEmpty()) {
            Map<String, Object> screens = ScreenRebuild.rebuild(changedDiffs, mode);
            putScreenResult(result, screens);
            result.put("outcome", "unchanged");
            String message = "No changed classes; nothing was reloaded.";
            if (screens.get("message") != null && mode != ScreenRebuild.Mode.AUTOMATIC) {
                message = message + " " + screens.get("message");
            }
            result.put("message", message);
            return result;
        }
        Redefiner apply = redefiner == null ? new InstrumentationRedefiner() : redefiner;
        try {
            apply.redefine(changedBytes);
        } catch (SwingPilotException e) {
            if (e.details != null && e.details.containsKey("applied")) {
                throw e;
            }
            Map<String, Object> details = new LinkedHashMap<String, Object>();
            details.put("applied", Boolean.FALSE);
            details.put("executed", Boolean.FALSE);
            details.put("reason", "redefinitionFailed");
            details.put("classes", names);
            details.put("changed", changed);
            details.put("unchanged", unchanged);
            details.put("changedMethods", changedMethods);
            details.put("changes", changes);
            throw new SwingPilotException(e.status, e.code, e.getMessage(), details);
        } catch (Exception | LinkageError e) {
            Map<String, Object> details = new LinkedHashMap<String, Object>();
            details.put("applied", Boolean.FALSE);
            details.put("executed", Boolean.FALSE);
            details.put("reason", "redefinitionFailed");
            details.put("classes", names);
            details.put("changed", changed);
            details.put("unchanged", unchanged);
            details.put("changedMethods", changedMethods);
            details.put("changes", changes);
            throw new SwingPilotException(409, Codes.HOTRELOAD_REJECTED,
                    "Hot reload was rejected: " + e.getMessage(), details);
        }
        for (Map.Entry<String, byte[]> entry : changedBytes.entrySet()) {
            ClassSnapshots.record(entry.getKey(), entry.getValue());
        }
        Map<String, Object> screens = ScreenRebuild.rebuild(changedDiffs, mode);
        putScreenResult(result, screens);
        result.put("outcome", "applied");
        String message = (structuralMessages.isEmpty() ? "Applied method body changes to "
                : "Applied structural changes to ") + changed.size() + " class(es): " + join(changed);
        Object screenMessage = screens.get("message");
        if (screenMessage != null && !"No open screen was rebuilt.".equals(screenMessage)) {
            message = message + " " + screenMessage;
        }
        result.put("message", message);
        return result;
    }

    private static void putScreenResult(Map<String, Object> result, Map<String, Object> screens) {
        for (Map.Entry<String, Object> entry : screens.entrySet()) {
            result.put(entry.getKey(), entry.getValue());
        }
    }

    /** Splits a comma-separated class list; blank entries are ignored. */
    static List<String> parseClassList(String raw) {
        List<String> names = new ArrayList<String>();
        if (Config.isBlank(raw)) {
            return names;
        }
        for (String part : raw.split(",")) {
            String name = part.trim();
            if (!name.isEmpty()) {
                names.add(name);
            }
        }
        return names;
    }

    private static SwingPilotException rejectedWithDetails(String message, String reason, List<String> names,
            List<String> changed, List<String> unchanged, List<Map<String, Object>> changes,
            List<Map<String, Object>> changedMethods, List<String> structuralMessages) {
        Map<String, Object> details = new LinkedHashMap<String, Object>();
        details.put("applied", Boolean.FALSE);
        details.put("executed", Boolean.FALSE);
        details.put("reason", reason);
        details.put("classes", names);
        details.put("changed", changed);
        details.put("unchanged", unchanged);
        details.put("changedMethods", changedMethods);
        details.put("changes", changes);
        if (!structuralMessages.isEmpty()) {
            details.put("structuralChanges", structuralMessages);
        }
        if ("structuralChange".equals(reason)) {
            details.put("restartRequired", Boolean.TRUE);
            details.put("restartWarning", "Restarting the application loses unsaved input.");
        }
        return new SwingPilotException(409, Codes.HOTRELOAD_REJECTED, message, details);
    }

    private static String join(List<String> values) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < values.size(); i++) {
            if (i > 0) {
                sb.append(", ");
            }
            sb.append(values.get(i));
        }
        return sb.toString();
    }

    /**
     * Compares the compiled classes in the configured folders with the recorded loaded state (or, when a
     * class was loaded later, its original class file from its jar). Every class is reported as
     * {@code unchanged}, {@code methodBodyChanged} or {@code structureChanged}, with the changed method
     * signatures, structural differences and a readable explanation. No class is applied.
     */
    static synchronized Map<String, Object> detectChanges(List<String> requested) {
        List<String> names = normalizeClassNames(requested);
        requireEnabled();
        List<Map<String, Object>> classes = new ArrayList<Map<String, Object>>();
        List<String> changed = new ArrayList<String>();
        List<String> unchanged = new ArrayList<String>();
        for (String name : names) {
            DenyList.checkClass(name, "Hot reload of class '" + name + "'");
            byte[] currentBytes = loadClassBytes(name);
            byte[] originalBytes = ClassSnapshots.originalBytes(name);
            if (originalBytes == null) {
                throw new SwingPilotException(409, Codes.HOTRELOAD_REJECTED,
                        "Class '" + name + "' has no recorded state and its original class file could not be found");
            }
            ClassFile original;
            ClassFile current;
            try {
                original = ClassFile.parse(originalBytes);
                current = ClassFile.parse(currentBytes);
            } catch (ClassFile.FormatException e) {
                throw new SwingPilotException(409, Codes.HOTRELOAD_REJECTED,
                        "Class '" + name + "' could not be compared: " + e.getMessage());
            }
            ClassChanges.Diff diff = ClassChanges.compare(original, current);
            classes.add(diff.toMap());
            if (diff.changed()) {
                changed.add(name);
            } else {
                unchanged.add(name);
            }
        }
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("classes", classes);
        result.put("changed", changed);
        result.put("unchanged", unchanged);
        result.put("changedCount", Integer.valueOf(changed.size()));
        result.put("checkedCount", Integer.valueOf(names.size()));
        result.put("anyChanged", Boolean.valueOf(!changed.isEmpty()));
        return result;
    }

    private static List<String> normalizeClassNames(List<String> requested) {
        if (requested == null || requested.isEmpty()) {
            throw new SwingPilotException(400, Codes.INVALID_VALUE, "classes is required");
        }
        List<String> names = new ArrayList<String>();
        for (String value : requested) {
            String name = validateClassName(value);
            if (!names.contains(name)) {
                names.add(name);
            }
        }
        return names;
    }

    private static String validateClassName(String className) {
        String name = className == null ? "" : className.trim();
        if (!CLASS_NAME.matcher(name).matches()) {
            throw new SwingPilotException(400, Codes.INVALID_VALUE,
                    "Invalid class name '" + className + "': use a binary class name such as com.example.Panel");
        }
        return name;
    }

    private static byte[] loadClassBytes(String name) {
        List<Path> folders = classFolders;
        if (folders.isEmpty()) {
            throw rejected("Class '" + name + "' is rejected: no class folders are configured "
                    + "(swingpilot.hotreloadFolders)");
        }
        String relative = name.replace('.', File.separatorChar) + ".class";
        List<Path> matchFolders = new ArrayList<Path>();
        List<Path> matchFiles = new ArrayList<Path>();
        for (Path folder : folders) {
            Path candidate = folder.resolve(relative).normalize();
            if (!candidate.startsWith(folder) || !Files.isRegularFile(candidate)) {
                continue;
            }
            try {
                Path real = candidate.toRealPath();
                Path realFolder = Files.isDirectory(folder) ? folder.toRealPath() : folder;
                if (!real.startsWith(realFolder)) {
                    throw rejected("Class '" + name + "' is rejected: its class file resolves outside the "
                            + "configured class folder " + folder);
                }
                matchFolders.add(folder);
                matchFiles.add(real);
            } catch (IOException e) {
                throw rejected("Class '" + name + "' could not be read from " + folder + ": " + e.getMessage());
            }
        }
        if (matchFiles.isEmpty()) {
            throw rejected("Class '" + name + "' is rejected: it is not in a configured class folder");
        }
        if (matchFiles.size() > 1) {
            List<String> locations = new ArrayList<String>();
            for (Path folder : matchFolders) {
                locations.add(folder.toString());
            }
            System.err.println("[swingpilot] WARNING: class '" + name + "' exists in " + matchFiles.size()
                    + " hot reload class folders (" + join(locations) + "); using " + matchFolders.get(0));
        }
        try {
            return Files.readAllBytes(matchFiles.get(0));
        } catch (IOException e) {
            throw rejected("Class '" + name + "' could not be read from " + matchFolders.get(0) + ": "
                    + e.getMessage());
        }
    }

    private static SwingPilotException rejected(String message) {
        return new SwingPilotException(403, Codes.HOTRELOAD_REJECTED, message);
    }

    /** Applies all class definitions through the agent's Instrumentation in one call. */
    private static final class InstrumentationRedefiner implements Redefiner {

        @Override
        public void redefine(Map<String, byte[]> classes) throws Exception {
            Instrumentation inst = JdkAccess.instrumentation();
            if (inst == null) {
                throw redefinitionRejected("Hot reload requires the Java agent; start the application with "
                        + "-javaagent:swingpilot-agent.jar=port=8766", "agentRequired");
            }
            if (!inst.isRedefineClassesSupported()) {
                throw redefinitionRejected("Class redefinition is not enabled in the agent manifest",
                        "redefinitionUnsupported");
            }
            ClassLoader loader = Thread.currentThread().getContextClassLoader();
            if (loader == null) {
                loader = HotReload.class.getClassLoader();
            }
            List<ClassDefinition> definitions = new ArrayList<ClassDefinition>();
            for (Map.Entry<String, byte[]> entry : classes.entrySet()) {
                Class<?> type = findLoadedClass(inst, entry.getKey(), loader);
                if (type == null) {
                    throw redefinitionRejected("Class '" + entry.getKey()
                            + "' is not loaded by the application", "classNotLoaded");
                }
                definitions.add(new ClassDefinition(type, entry.getValue()));
            }
            inst.redefineClasses(definitions.toArray(new ClassDefinition[definitions.size()]));
        }

        private static SwingPilotException redefinitionRejected(String message, String reason) {
            Map<String, Object> details = new LinkedHashMap<String, Object>();
            details.put("applied", Boolean.FALSE);
            details.put("executed", Boolean.FALSE);
            details.put("reason", reason);
            return new SwingPilotException(409, Codes.HOTRELOAD_REJECTED, message, details);
        }

        private static Class<?> findLoadedClass(Instrumentation inst, String name, ClassLoader loader) {
            try {
                return Class.forName(name, false, loader);
            } catch (ClassNotFoundException e) {
                // fall back to the classes the JVM actually loaded, including custom class loaders
            } catch (LinkageError e) {
                // fall through to the loaded class lookup
            }
            for (Class<?> candidate : inst.getAllLoadedClasses()) {
                if (candidate != null && !candidate.isArray() && name.equals(candidate.getName())) {
                    return candidate;
                }
            }
            return null;
        }
    }
}
