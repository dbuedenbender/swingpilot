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

import java.awt.Component;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * Finds the Java field of the application that holds a component, by looking at the fields of its parent
 * containers and windows (and their enclosing instances) with reflection. The result is cached per component
 * in a weak map, so closed windows can be collected, and each lookup has a time and work limit. Must be called
 * on the EDT.
 */
final class FieldInfo {

    /** How long one field lookup may take. A huge window with thousands of fields must not stall the EDT. */
    static final long SEARCH_LIMIT_NANOS = 10L * 1000 * 1000;
    static final int MAX_OWNERS = 128;
    static final int MAX_CLASSES = 128;
    static final int MAX_FIELDS = 4000;

    /** The field and declaring application class of a component, or an error when the module system blocks it. */
    static final class Info {
        final String field;
        final String className;
        final String simpleClassName;
        final String error;

        Info(String field, String className, String simpleClassName, String error) {
            this.field = field;
            this.className = className;
            this.simpleClassName = simpleClassName;
            this.error = error;
        }

        boolean found() {
            return field != null;
        }

        /** Value for {@code field=}: simple class name and field, e.g. {@code CustomerPanel.txtEmail}. */
        String selectorValue() {
            return simpleClassName == null || simpleClassName.isEmpty() ? field : simpleClassName + "." + field;
        }
    }

    private static final Info NONE = new Info(null, null, null, null);
    private static final Map<Component, Info> CACHE = new WeakHashMap<Component, Info>();
    private static final Map<Class<?>, WeakReference<ClassFields>> CLASSES =
            new WeakHashMap<Class<?>, WeakReference<ClassFields>>();

    private FieldInfo() {
    }

    /** The field that holds {@code c}, or an info without a field when there is none or reflection failed. */
    static Info find(Component c) {
        if (c == null) {
            return NONE;
        }
        synchronized (CACHE) {
            Info cached = CACHE.get(c);
            if (cached != null) {
                return cached;
            }
        }
        Info found = search(c);
        synchronized (CACHE) {
            CACHE.put(c, found);
        }
        return found;
    }

    /** True when {@code selectorValue} is the field name, optionally qualified with the class name. */
    static boolean matches(Component c, String selectorValue) {
        Info info = find(c);
        if (!info.found() || selectorValue == null) {
            return false;
        }
        int dot = selectorValue.lastIndexOf('.');
        String fieldName = dot < 0 ? selectorValue : selectorValue.substring(dot + 1);
        if (!info.field.equals(fieldName)) {
            return false;
        }
        if (dot < 0) {
            return true;
        }
        String wantedClass = selectorValue.substring(0, dot);
        if (wantedClass.isEmpty()) {
            return false;
        }
        return matchesClass(info.className, info.simpleClassName, wantedClass);
    }

    private static boolean matchesClass(String className, String simpleName, String wanted) {
        if (className.equals(wanted) || simpleName.equals(wanted)) {
            return true;
        }
        int dot = className.lastIndexOf('.');
        String binary = dot < 0 ? className : className.substring(dot + 1);
        return binary.equals(wanted) || binary.replace('$', '.').equals(wanted);
    }

    /** For tests: forget all cached results and class metadata. */
    static void clearCache() {
        synchronized (CACHE) {
            CACHE.clear();
        }
        synchronized (CLASSES) {
            CLASSES.clear();
        }
    }

    private static Info search(Component target) {
        Search search = new Search(target);
        ArrayDeque<Object> owners = new ArrayDeque<Object>();
        for (Component parent = Selectors.parent(target); parent != null; parent = Selectors.parent(parent)) {
            owners.add(parent);
        }
        Set<Object> visited = Collections.newSetFromMap(new IdentityHashMap<Object, Boolean>());
        while (!owners.isEmpty()) {
            if (!search.hasTime() || search.owners >= MAX_OWNERS) {
                search.timedOut = true;
                break;
            }
            Object owner = owners.removeFirst();
            if (owner == null || !visited.add(owner)) {
                continue;
            }
            search.owners++;
            for (Class<?> type = owner.getClass(); type != null && !skip(type); type = type.getSuperclass()) {
                if (!search.hasTime() || search.classes >= MAX_CLASSES) {
                    search.timedOut = true;
                    return search.result();
                }
                search.classes++;
                ClassFields fields = classFields(type);
                if (fields == null) {
                    continue;
                }
                // Anonymous and local classes keep their outer application instance in "this$0".
                for (Field outer : fields.outers) {
                    Object enclosing = read(outer, owner, search);
                    if (enclosing != null) {
                        owners.addLast(enclosing);
                    }
                }
                for (Field field : fields.fields) {
                    if (!search.hasTime() || search.fields >= MAX_FIELDS) {
                        search.timedOut = true;
                        return search.result();
                    }
                    search.fields++;
                    Object value = read(field, owner, search);
                    if (value == target) {
                        return found(field);
                    }
                }
            }
        }
        return search.result();
    }

    private static Info found(Field field) {
        Class<?> declaring = field.getDeclaringClass();
        String simple = declaring.getSimpleName();
        if (simple.isEmpty()) {
            simple = declaring.getName();
        }
        return new Info(field.getName(), declaring.getName(), simple, null);
    }

    private static boolean skip(Class<?> type) {
        String name = type.getName();
        return name.startsWith("java.") || name.startsWith("javax.") || name.startsWith("sun.")
                || name.startsWith("com.sun.") || name.startsWith("jdk.") || name.startsWith("oracle.")
                || name.startsWith("apple.");
    }

    private static final class ClassFields {
        final List<Field> fields;
        final List<Field> outers;

        ClassFields(List<Field> fields, List<Field> outers) {
            this.fields = fields;
            this.outers = outers;
        }
    }

    private static ClassFields classFields(Class<?> type) {
        synchronized (CLASSES) {
            WeakReference<ClassFields> ref = CLASSES.get(type);
            if (ref != null) {
                ClassFields cached = ref.get();
                if (cached != null) {
                    return cached;
                }
            }
        }
        List<Field> fields = new ArrayList<Field>();
        List<Field> outers = new ArrayList<Field>();
        Field[] declared;
        try {
            declared = type.getDeclaredFields();
        } catch (RuntimeException e) {
            return null;
        } catch (LinkageError e) {
            return null;
        }
        for (Field field : declared) {
            if (field.isSynthetic()) {
                if (field.getName().startsWith("this$") && !Modifier.isStatic(field.getModifiers())
                        && !Component.class.isAssignableFrom(field.getType())) {
                    outers.add(field);
                }
                continue;
            }
            if (Component.class.isAssignableFrom(field.getType())) {
                fields.add(field);
            }
        }
        ClassFields info = new ClassFields(fields, outers);
        synchronized (CLASSES) {
            CLASSES.put(type, new WeakReference<ClassFields>(info));
        }
        return info;
    }

    private static final class Search {
        final Component target;
        final long deadline = System.nanoTime() + SEARCH_LIMIT_NANOS;
        int owners;
        int classes;
        int fields;
        boolean timedOut;
        String moduleError;

        Search(Component target) {
            this.target = target;
        }

        boolean hasTime() {
            return System.nanoTime() <= deadline;
        }

        void recordModuleError(Class<?> type, String fieldName, Throwable cause) {
            if (moduleError == null) {
                moduleError = moduleErrorMessage(type, fieldName, cause);
            }
        }

        Info result() {
            if (moduleError != null) {
                return new Info(null, null, null, moduleError);
            }
            return NONE;
        }
    }

    private static Object read(Field field, Object owner, Search search) {
        RuntimeException accessError = null;
        try {
            if (!field.isAccessible()) {
                try {
                    field.setAccessible(true);
                } catch (RuntimeException e) {
                    accessError = e;
                    if (isModuleError(e)) {
                        search.recordModuleError(field.getDeclaringClass(), field.getName(), e);
                    }
                }
            }
            return field.get(owner);
        } catch (IllegalAccessException e) {
            if (accessError == null || isModuleError(accessError) || namedModule(field.getDeclaringClass())) {
                search.recordModuleError(field.getDeclaringClass(), field.getName(),
                        accessError != null ? accessError : e);
            }
            return null;
        } catch (RuntimeException e) {
            if (isModuleError(e)) {
                search.recordModuleError(field.getDeclaringClass(), field.getName(), e);
            }
            return null;
        } catch (ExceptionInInitializerError e) {
            return null;
        }
    }

    private static boolean isModuleError(Throwable error) {
        for (Throwable t = error; t != null; t = t.getCause()) {
            if ("java.lang.reflect.InaccessibleObjectException".equals(t.getClass().getName())) {
                return true;
            }
            String message = t.getMessage();
            if (message != null) {
                String lower = message.toLowerCase(Locale.ROOT);
                if (lower.contains("module") || lower.contains("does not open")
                        || lower.contains("inaccessibleobject")) {
                    return true;
                }
            }
            if (t.getCause() == t) {
                break;
            }
        }
        return false;
    }

    private static boolean namedModule(Class<?> type) {
        try {
            Object module = Class.class.getMethod("getModule").invoke(type);
            if (module == null) {
                return false;
            }
            Object named = module.getClass().getMethod("isNamed").invoke(module);
            return Boolean.TRUE.equals(named);
        } catch (Throwable e) {
            return false;
        }
    }

    private static String moduleName(Class<?> type) {
        try {
            Object module = Class.class.getMethod("getModule").invoke(type);
            if (module == null) {
                return null;
            }
            Object name = module.getClass().getMethod("getName").invoke(module);
            return name == null ? null : String.valueOf(name);
        } catch (Throwable e) {
            return null;
        }
    }

    static String moduleErrorMessage(Class<?> type, String fieldName, Throwable cause) {
        String className = type.getName();
        int dot = className.lastIndexOf('.');
        String pkg = dot > 0 ? className.substring(0, dot) : "";
        String module = moduleName(type);
        String target = (module == null ? "<module>" : module) + "/" + pkg;
        String detail = cause == null || cause.getMessage() == null ? "" : ": " + cause.getMessage();
        return "Cannot read Java field '" + fieldName + "' of " + className + " because the Java module system "
                + "does not open it to SwingPilot" + detail + ". Start the application with --add-opens "
                + target + "=ALL-UNNAMED.";
    }
}
