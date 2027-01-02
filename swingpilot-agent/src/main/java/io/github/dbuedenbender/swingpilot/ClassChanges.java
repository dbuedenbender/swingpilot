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

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Compares two parsed class files and explains what changed. Existing methods whose normalised body
 * differs are reported as method body changes; added or removed fields and methods, changed modifiers,
 * constants, superclass or interfaces are structural changes and make the class unsuitable for a plain
 * class redefinition. A new lambda adds a synthetic method and therefore counts as a structural change.
 */
final class ClassChanges {

    enum Kind {
        UNCHANGED("unchanged"),
        METHOD_BODY_CHANGED("methodBodyChanged"),
        STRUCTURE_CHANGED("structureChanged");

        final String wire;

        Kind(String wire) {
            this.wire = wire;
        }
    }

    static final class MethodChange {
        final String name;
        final String descriptor;

        MethodChange(String name, String descriptor) {
            this.name = name;
            this.descriptor = descriptor;
        }

        String display() {
            return name + descriptor;
        }

        Map<String, Object> toMap() {
            Map<String, Object> map = new LinkedHashMap<String, Object>();
            map.put("name", name);
            map.put("descriptor", descriptor);
            map.put("display", display());
            return map;
        }
    }

    static final class Diff {
        final String className;
        final Kind kind;
        final List<MethodChange> changedMethods;
        final List<String> structuralChanges;

        Diff(String className, Kind kind, List<MethodChange> changedMethods, List<String> structuralChanges) {
            this.className = className;
            this.kind = kind;
            this.changedMethods = changedMethods;
            this.structuralChanges = structuralChanges;
        }

        boolean changed() {
            return kind != Kind.UNCHANGED;
        }

        String message() {
            if (kind == Kind.UNCHANGED) {
                return "No changes in class '" + className + "'.";
            }
            if (kind == Kind.METHOD_BODY_CHANGED) {
                return "Method body changed in class '" + className + "': " + methodList(changedMethods) + ".";
            }
            StringBuilder message = new StringBuilder("Structure changed in class '").append(className)
                    .append("': ").append(join(structuralChanges));
            if (!changedMethods.isEmpty()) {
                message.append("; method body changed: ").append(methodList(changedMethods));
            }
            return message.append('.').toString();
        }

        Map<String, Object> toMap() {
            Map<String, Object> map = new LinkedHashMap<String, Object>();
            map.put("className", className);
            map.put("status", kind.wire);
            List<Map<String, Object>> methods = new ArrayList<Map<String, Object>>(changedMethods.size());
            for (MethodChange change : changedMethods) {
                methods.add(change.toMap());
            }
            map.put("changedMethods", methods);
            map.put("structuralChanges", new ArrayList<String>(structuralChanges));
            map.put("message", message());
            return map;
        }
    }

    private ClassChanges() {
    }

    static Diff compare(ClassFile original, ClassFile current) {
        List<String> structural = new ArrayList<String>();
        List<MethodChange> methods = new ArrayList<MethodChange>();

        if (!equal(original.name, current.name)) {
            structural.add("class name changed from " + original.name + " to " + current.name);
        }
        if (original.accessFlags != current.accessFlags) {
            structural.add("class modifiers changed from 0x" + Integer.toHexString(original.accessFlags)
                    + " to 0x" + Integer.toHexString(current.accessFlags));
        }
        if (!equal(original.superName, current.superName)) {
            structural.add("superclass changed from " + original.superName + " to " + current.superName);
        }
        if (!original.interfaces.equals(current.interfaces)) {
            structural.add("interfaces changed from " + original.interfaces + " to " + current.interfaces);
        }

        Map<String, ClassFile.FieldInfo> oldFields = new LinkedHashMap<String, ClassFile.FieldInfo>();
        for (ClassFile.FieldInfo field : original.fields) {
            oldFields.put(field.name + ":" + field.descriptor, field);
        }
        Map<String, ClassFile.FieldInfo> newFields = new LinkedHashMap<String, ClassFile.FieldInfo>();
        for (ClassFile.FieldInfo field : current.fields) {
            newFields.put(field.name + ":" + field.descriptor, field);
        }
        for (ClassFile.FieldInfo field : original.fields) {
            String key = field.name + ":" + field.descriptor;
            if (!newFields.containsKey(key)) {
                structural.add("removed field " + field.display());
            } else {
                ClassFile.FieldInfo other = newFields.get(key);
                if (field.accessFlags != other.accessFlags) {
                    structural.add("modifiers of field " + field.display() + " changed");
                }
                if (!equal(field.constant, other.constant)) {
                    structural.add("constant of field " + field.display() + " changed");
                }
            }
        }
        for (ClassFile.FieldInfo field : current.fields) {
            if (!oldFields.containsKey(field.name + ":" + field.descriptor)) {
                structural.add("added field " + field.display());
            }
        }

        Map<String, ClassFile.MethodInfo> oldMethods = new LinkedHashMap<String, ClassFile.MethodInfo>();
        for (ClassFile.MethodInfo method : original.methods) {
            oldMethods.put(method.display(), method);
        }
        Map<String, ClassFile.MethodInfo> newMethods = new LinkedHashMap<String, ClassFile.MethodInfo>();
        for (ClassFile.MethodInfo method : current.methods) {
            newMethods.put(method.display(), method);
        }
        for (ClassFile.MethodInfo method : original.methods) {
            ClassFile.MethodInfo other = newMethods.get(method.display());
            if (other == null) {
                structural.add("removed method " + method.display());
            } else {
                if (method.accessFlags != other.accessFlags) {
                    structural.add("modifiers of method " + method.display() + " changed");
                }
                if (!equal(method.body, other.body)) {
                    methods.add(new MethodChange(method.name, method.descriptor));
                }
            }
        }
        for (ClassFile.MethodInfo method : current.methods) {
            if (!oldMethods.containsKey(method.display())) {
                structural.add("added method " + method.display());
            }
        }

        Kind kind;
        if (!structural.isEmpty()) {
            kind = Kind.STRUCTURE_CHANGED;
        } else if (!methods.isEmpty()) {
            kind = Kind.METHOD_BODY_CHANGED;
        } else {
            kind = Kind.UNCHANGED;
        }
        return new Diff(original.name, kind, methods, structural);
    }

    private static boolean equal(String first, String second) {
        return first == null ? second == null : first.equals(second);
    }

    private static String methodList(List<MethodChange> changes) {
        List<String> names = new ArrayList<String>(changes.size());
        for (MethodChange change : changes) {
            names.add(change.display());
        }
        return join(names);
    }

    private static String join(List<String> values) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < values.size(); i++) {
            if (i > 0) {
                sb.append("; ");
            }
            sb.append(values.get(i));
        }
        return sb.toString();
    }
}
