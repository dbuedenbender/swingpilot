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
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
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
                return Files.readAllBytes(real);
            } catch (IOException e) {
                throw rejected("Class '" + name + "' could not be read from " + folder + ": " + e.getMessage());
            }
        }
        throw rejected("Class '" + name + "' is rejected: it is not in a configured class folder");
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
                throw new SwingPilotException(409, Codes.HOTRELOAD_REJECTED,
                        "Hot reload requires the Java agent; start the application with "
                                + "-javaagent:swingpilot-agent.jar=port=8766");
            }
            if (!inst.isRedefineClassesSupported()) {
                throw new SwingPilotException(409, Codes.HOTRELOAD_REJECTED,
                        "Class redefinition is not enabled in the agent manifest");
            }
            ClassLoader loader = Thread.currentThread().getContextClassLoader();
            if (loader == null) {
                loader = HotReload.class.getClassLoader();
            }
            List<ClassDefinition> definitions = new ArrayList<ClassDefinition>();
            for (Map.Entry<String, byte[]> entry : classes.entrySet()) {
                Class<?> type;
                try {
                    type = Class.forName(entry.getKey(), false, loader);
                } catch (ClassNotFoundException e) {
                    throw new SwingPilotException(409, Codes.HOTRELOAD_REJECTED,
                            "Class '" + entry.getKey() + "' is not loaded by the application");
                }
                definitions.add(new ClassDefinition(type, entry.getValue()));
            }
            inst.redefineClasses(definitions.toArray(new ClassDefinition[definitions.size()]));
        }
    }
}
