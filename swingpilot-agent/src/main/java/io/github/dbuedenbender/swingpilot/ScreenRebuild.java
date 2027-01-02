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

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Container;
import java.awt.Frame;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.LayoutManager;
import java.awt.Rectangle;
import java.awt.Window;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import javax.swing.JComponent;
import javax.swing.SwingUtilities;

/**
 * Rebuilds open screens after a hot reload applied a changed class. In the default {@code automatic} mode a
 * screen is rebuilt only when one of its constructors, one of its init methods ({@code init},
 * {@code initComponents}, {@code initialize}, ...) or a method they call changed. Listener callbacks such as
 * {@code actionPerformed}, painting and other methods that run later are not reached from a constructor and
 * therefore leave the screen and its typed input alone. {@code never} disables the rebuild and {@code all}
 * rebuilds every open screen. A screen is rebuilt by creating a new instance with a constructor without
 * parameters, or by calling its init method when no such constructor exists; a screen that offers neither is
 * reported with a clear message saying that it has to be opened again.
 *
 * <p>Rebuilding a screen runs its initialisation code again. Listeners or resources that the application
 * registered outside the screen (on a shared model, timer, static registry or parent container) can be
 * registered twice; keep rebuild mode {@code never} for such screens.
 */
final class ScreenRebuild {

    enum Mode {
        AUTOMATIC("automatic"),
        NEVER("never"),
        ALL("all");

        final String wire;

        Mode(String wire) {
            this.wire = wire;
        }
    }

    private static final String[] MODE_PARAMS = {
            "mode", "rebuild", "rebuildMode", "screens", "screenRebuild", "screenMode", "screensMode",
            "rebuildScreens"
    };
    private static final int MAX_CALL_GRAPH_METHODS = 5000;
    private static final int MAX_CALL_GRAPH_CLASSES = 500;

    private ScreenRebuild() {
    }

    static Mode parseMode(String raw) {
        String value = raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
        if (value.isEmpty() || "automatic".equals(value) || "auto".equals(value)) {
            return Mode.AUTOMATIC;
        }
        if ("never".equals(value)) {
            return Mode.NEVER;
        }
        if ("all".equals(value)) {
            return Mode.ALL;
        }
        throw new SwingPilotException(400, Codes.INVALID_VALUE,
                "screen rebuild mode must be automatic, never or all");
    }

    /** Reads the rebuild mode from a request; blank means automatic. Unknown values are rejected. */
    static Mode requestedMode(Map<String, String> parameters) {
        if (parameters == null) {
            return Mode.AUTOMATIC;
        }
        for (String name : MODE_PARAMS) {
            String value = parameters.get(name);
            if (!Config.isBlank(value)) {
                return parseMode(value);
            }
        }
        return Mode.AUTOMATIC;
    }

    private static final class MethodId {
        final String owner;
        final String name;
        final String descriptor;

        MethodId(String owner, String name, String descriptor) {
            this.owner = owner;
            this.name = name;
            this.descriptor = descriptor;
        }

        @Override
        public boolean equals(Object other) {
            if (!(other instanceof MethodId)) {
                return false;
            }
            MethodId m = (MethodId) other;
            return owner.equals(m.owner) && name.equals(m.name) && descriptor.equals(m.descriptor);
        }

        @Override
        public int hashCode() {
            int result = owner.hashCode();
            result = 31 * result + name.hashCode();
            return 31 * result + descriptor.hashCode();
        }

        String sortKey() {
            return owner + "." + name + descriptor;
        }
    }

    private static final class Call {
        final String owner;
        final String name;
        final String descriptor;

        Call(String owner, String name, String descriptor) {
            this.owner = owner;
            this.name = name;
            this.descriptor = descriptor;
        }
    }

    private static final class Resolver {
        private final Map<String, ClassFile> files = new LinkedHashMap<String, ClassFile>();
        private final Set<String> missing = new LinkedHashSet<String>();
        private final Map<String, List<Call>> calls = new LinkedHashMap<String, List<Call>>();

        ClassFile get(String className) {
            if (Config.isBlank(className)) {
                return null;
            }
            if (files.containsKey(className)) {
                return files.get(className);
            }
            if (missing.contains(className)) {
                return null;
            }
            byte[] bytes = ClassSnapshots.originalBytes(className);
            if (bytes == null) {
                missing.add(className);
                return null;
            }
            try {
                ClassFile parsed = ClassFile.parse(bytes);
                files.put(className, parsed);
                return parsed;
            } catch (ClassFile.FormatException e) {
                missing.add(className);
                return null;
            }
        }

        List<Call> calls(String owner, ClassFile.MethodInfo method) {
            String key = owner + "." + method.name + method.descriptor;
            List<Call> cached = calls.get(key);
            if (cached != null) {
                return cached;
            }
            List<Call> parsed = parseCalls(method.body);
            calls.put(key, parsed);
            return parsed;
        }

        /** Resolves a call to the class that declares the method, walking application superclasses. */
        MethodId resolve(Call call) {
            if (isJdkClass(call.owner)) {
                return null;
            }
            ClassFile current = get(call.owner);
            String declaring = call.owner;
            int guard = 0;
            while (current != null && guard++ < 32 && !hasMethod(current, call.name, call.descriptor)) {
                String next = current.superName;
                if (Config.isBlank(next) || isJdkClass(next)) {
                    break;
                }
                ClassFile parent = get(next);
                if (parent == null) {
                    break;
                }
                declaring = parent.name;
                current = parent;
            }
            return new MethodId(declaring, call.name, call.descriptor);
        }
    }

    private static final class ScreenTarget {
        final Component component;
        final String source;
        final String bean;
        final String requestedClassName;

        ScreenTarget(Component component, String source, String bean, String requestedClassName) {
            this.component = component;
            this.source = source;
            this.bean = bean;
            this.requestedClassName = requestedClassName;
        }

        String className() {
            return component.getClass().getName();
        }
    }

    /**
     * Rebuilds open screens on the event dispatch thread according to {@code mode} and returns the summary
     * merged into the hot reload answer. Failures of a single screen are reported in the answer instead of
     * failing the already applied class changes.
     */
    static Map<String, Object> rebuild(final List<ClassChanges.Diff> changedDiffs, final Mode mode) {
        try {
            return Edt.query(new Callable<Map<String, Object>>() {
                @Override
                public Map<String, Object> call() {
                    return rebuildOnEdt(changedDiffs, mode);
                }
            });
        } catch (SwingPilotException e) {
            Map<String, Object> result = emptyResult(mode);
            result.put("message", "Open screens were not rebuilt: " + e.getMessage());
            return result;
        }
    }

    /** True when a changed constructor, init method or method they call belongs to the screen class. */
    static boolean affected(String screenClassName, List<ClassChanges.Diff> changedDiffs) {
        if (Config.isBlank(screenClassName) || changedDiffs == null || changedDiffs.isEmpty()) {
            return false;
        }
        Resolver resolver = new Resolver();
        return intersects(changedMethods(changedDiffs), reachable(screenClassName, resolver));
    }

    private static Set<MethodId> changedMethods(List<ClassChanges.Diff> changedDiffs) {
        Set<MethodId> methods = new LinkedHashSet<MethodId>();
        if (changedDiffs != null) {
            for (ClassChanges.Diff diff : changedDiffs) {
                if (diff == null || !diff.changed()) {
                    continue;
                }
                for (ClassChanges.MethodChange method : diff.changedMethods) {
                    methods.add(new MethodId(diff.className, method.name, method.descriptor));
                }
            }
        }
        return methods;
    }

    private static Map<String, Object> rebuildOnEdt(List<ClassChanges.Diff> changedDiffs, Mode mode) {
        Resolver resolver = new Resolver();
        Set<MethodId> changedMethods = changedMethods(changedDiffs);
        List<ScreenTarget> targets = discoverTargets();
        List<String> rebuilt = new ArrayList<String>();
        List<String> unaffected = new ArrayList<String>();
        List<String> unrebuildable = new ArrayList<String>();
        List<Map<String, Object>> details = new ArrayList<Map<String, Object>>();
        List<Map<String, Object>> rebuiltScreens = new ArrayList<Map<String, Object>>();
        List<Map<String, Object>> unrebuildableScreens = new ArrayList<Map<String, Object>>();
        for (ScreenTarget target : targets) {
            String className = target.className();
            Map<String, Object> detail = new LinkedHashMap<String, Object>();
            detail.put("className", className);
            if (!Config.isBlank(target.source)) {
                detail.put("source", target.source);
            }
            if (!Config.isBlank(target.bean)) {
                detail.put("bean", target.bean);
            }
            if (mode == Mode.NEVER) {
                detail.put("affected", Boolean.FALSE);
                detail.put("status", "skipped");
                detail.put("rebuilt", Boolean.FALSE);
                detail.put("reason", "modeNever");
                detail.put("message", "Screen rebuild mode is never; screen '" + className + "' was left unchanged.");
                details.add(detail);
                continue;
            }
            boolean affected = mode == Mode.ALL || intersects(changedMethods, reachable(className, resolver));
            detail.put("affected", Boolean.valueOf(affected));
            if (!affected) {
                detail.put("status", "unaffected");
                detail.put("rebuilt", Boolean.FALSE);
                detail.put("message", "Screen '" + className + "' was left alone; no constructor, init method or "
                        + "code they call changed.");
                unaffected.add(className);
                details.add(detail);
                continue;
            }
            String failure = rebuildOne(target, detail);
            if (failure == null) {
                detail.put("status", "rebuilt");
                detail.put("rebuilt", Boolean.TRUE);
                rebuilt.add(className);
                rebuiltScreens.add(detail);
            } else {
                detail.put("rebuilt", Boolean.FALSE);
                detail.put("message", failure);
                if ("rebuildFailed".equals(detail.get("reason")) || "noParent".equals(detail.get("reason"))) {
                    detail.put("status", "failed");
                } else {
                    detail.put("status", "unrebuildable");
                }
                unrebuildable.add(className);
                unrebuildableScreens.add(detail);
            }
            details.add(detail);
        }
        Map<String, Object> result = emptyResult(mode);
        result.put("rebuilt", rebuilt);
        result.put("unaffected", unaffected);
        result.put("unrebuildable", unrebuildable);
        result.put("rebuiltScreens", rebuiltScreens);
        result.put("unrebuildableScreens", unrebuildableScreens);
        result.put("screens", details);
        result.put("rebuiltCount", Integer.valueOf(rebuilt.size()));
        result.put("unaffectedCount", Integer.valueOf(unaffected.size()));
        result.put("unrebuildableCount", Integer.valueOf(unrebuildable.size()));
        if (!rebuilt.isEmpty()) {
            result.put("warning", "Listeners or resources registered outside a rebuilt screen may be registered twice.");
        }
        result.put("message", summary(mode, rebuilt, unrebuildable, unrebuildableScreens));
        return result;
    }

    private static Map<String, Object> emptyResult(Mode mode) {
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("mode", mode.wire);
        result.put("rebuilt", new ArrayList<String>());
        result.put("unaffected", new ArrayList<String>());
        result.put("unrebuildable", new ArrayList<String>());
        result.put("rebuiltScreens", new ArrayList<Map<String, Object>>());
        result.put("unrebuildableScreens", new ArrayList<Map<String, Object>>());
        result.put("screens", new ArrayList<Map<String, Object>>());
        result.put("rebuiltCount", Integer.valueOf(0));
        result.put("unaffectedCount", Integer.valueOf(0));
        result.put("unrebuildableCount", Integer.valueOf(0));
        return result;
    }

    private static String summary(Mode mode, List<String> rebuilt, List<String> unrebuildable,
            List<Map<String, Object>> unrebuildableScreens) {
        StringBuilder message = new StringBuilder();
        if (mode == Mode.NEVER) {
            return "Screen rebuild mode is never; open screens were left unchanged.";
        }
        if (!rebuilt.isEmpty()) {
            message.append("Rebuilt ").append(rebuilt.size()).append(rebuilt.size() == 1 ? " affected screen: " : " affected screens: ");
            appendNames(message, rebuilt);
            message.append('.');
        }
        if (!unrebuildable.isEmpty()) {
            if (message.length() > 0) {
                message.append(' ');
            }
            message.append(unrebuildable.size())
                    .append(unrebuildable.size() == 1 ? " screen cannot be rebuilt" : " screens cannot be rebuilt")
                    .append(": ");
            for (int i = 0; i < unrebuildableScreens.size(); i++) {
                if (i > 0) {
                    message.append("; ");
                }
                Map<?, ?> detail = unrebuildableScreens.get(i);
                message.append(detail.get("className")).append(" (").append(detail.get("reason"))
                        .append("), open it again");
            }
            message.append('.');
        }
        if (message.length() == 0) {
            message.append("No open screen was rebuilt.");
        }
        return message.toString();
    }

    private static void appendNames(StringBuilder message, List<String> names) {
        for (int i = 0; i < names.size(); i++) {
            if (i > 0) {
                message.append(", ");
            }
            message.append(names.get(i));
        }
    }

    private static List<ScreenTarget> discoverTargets() {
        List<ScreenTarget> targets = new ArrayList<ScreenTarget>();
        IdentityHashMap<Component, Boolean> seen = new IdentityHashMap<Component, Boolean>();
        IdentityHashMap<Window, Boolean> trackedWindows = new IdentityHashMap<Window, Boolean>();
        for (OpenScreen.Tracked tracked : OpenScreen.trackedScreens()) {
            Component component = tracked.component();
            if (component == null || !isShowing(component) || seen.containsKey(component)) {
                continue;
            }
            seen.put(component, Boolean.TRUE);
            if (!(component instanceof Window)) {
                for (Component parent = component.getParent(); parent != null; parent = parent.getParent()) {
                    if (parent instanceof Window) {
                        trackedWindows.put((Window) parent, Boolean.TRUE);
                    }
                }
            }
            targets.add(new ScreenTarget(component, tracked.source, tracked.bean, tracked.className));
        }
        for (Window window : WindowInfo.showingWindows()) {
            if (seen.containsKey(window) || trackedWindows.containsKey(window)) {
                continue;
            }
            String name = window.getClass().getName();
            if (isJdkClass(name)) {
                continue;
            }
            seen.put(window, Boolean.TRUE);
            targets.add(new ScreenTarget(window, "window", null, name));
        }
        return targets;
    }

    private static boolean isShowing(Component component) {
        if (component instanceof Window) {
            return ((Window) component).isShowing();
        }
        if (component instanceof JComponent) {
            Window window = SwingUtilities.getWindowAncestor(component);
            return window != null && window.isShowing();
        }
        return false;
    }

    // ---------------------------------------------------------------- affected screen analysis

    private static boolean intersects(Set<MethodId> changedMethods, Set<MethodId> reachable) {
        if (changedMethods.isEmpty() || reachable.isEmpty()) {
            return false;
        }
        for (MethodId method : changedMethods) {
            if (reachable.contains(method)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Methods reachable from the screen's constructors and init methods through direct calls in the class
     * files. Listener and paint callbacks are not called from a constructor and are not part of this set.
     */
    private static Set<MethodId> reachable(String screenClassName, Resolver resolver) {
        Set<MethodId> reachable = new LinkedHashSet<MethodId>();
        ArrayDeque<MethodId> queue = new ArrayDeque<MethodId>();
        ClassFile screen = resolver.get(screenClassName);
        if (screen == null) {
            return reachable;
        }
        addRoots(screen, true, queue, reachable);
        addInitMethods(screen, queue, reachable);
        for (Class<?> type = loadedClass(screenClassName); type != null; type = type.getSuperclass()) {
            if (type == Object.class || isJdkClass(type.getName())) {
                break;
            }
            ClassFile file = resolver.get(type.getName());
            if (file != null) {
                addRoots(file, true, queue, reachable);
                addInitMethods(file, queue, reachable);
            }
        }
        int visited = 0;
        while (!queue.isEmpty() && visited++ < MAX_CALL_GRAPH_METHODS) {
            MethodId method = queue.poll();
            if (isJdkClass(method.owner)) {
                continue;
            }
            ClassFile file = resolver.get(method.owner);
            if (file == null) {
                continue;
            }
            ClassFile.MethodInfo info = findMethod(file, method.name, method.descriptor);
            if (info == null || info.body == null) {
                continue;
            }
            for (Call call : resolver.calls(method.owner, info)) {
                MethodId target = resolver.resolve(call);
                if (target != null && reachable.add(target)) {
                    queue.add(target);
                }
            }
        }
        return reachable;
    }

    private static void addRoots(ClassFile file, boolean constructors, ArrayDeque<MethodId> queue,
            Set<MethodId> reachable) {
        for (ClassFile.MethodInfo method : file.methods) {
            if (constructors && "<init>".equals(method.name)) {
                MethodId id = new MethodId(file.name, method.name, method.descriptor);
                if (reachable.add(id)) {
                    queue.add(id);
                }
            }
        }
    }

    private static void addInitMethods(ClassFile file, ArrayDeque<MethodId> queue, Set<MethodId> reachable) {
        for (ClassFile.MethodInfo method : file.methods) {
            if (isInitMethod(method) && !Modifier.isStatic(method.accessFlags)) {
                MethodId id = new MethodId(file.name, method.name, method.descriptor);
                if (reachable.add(id)) {
                    queue.add(id);
                }
            }
        }
    }

    private static boolean isInitMethod(ClassFile.MethodInfo method) {
        if (!method.descriptor.startsWith("()") || method.name == null || method.name.startsWith("<")) {
            return false;
        }
        return isInitMethodName(method.name);
    }

    private static ClassFile.MethodInfo findMethod(ClassFile file, String name, String descriptor) {
        for (ClassFile.MethodInfo method : file.methods) {
            if (name.equals(method.name) && descriptor.equals(method.descriptor)) {
                return method;
            }
        }
        return null;
    }

    private static boolean hasMethod(ClassFile file, String name, String descriptor) {
        return findMethod(file, name, descriptor) != null;
    }

    private static List<Call> parseCalls(String body) {
        if (body == null || body.isEmpty()) {
            return Collections.emptyList();
        }
        List<Call> calls = new ArrayList<Call>();
        String[] lines = body.split("\n");
        for (String line : lines) {
            if (!(line.startsWith("invokevirtual ") || line.startsWith("invokespecial ")
                    || line.startsWith("invokestatic ") || line.startsWith("invokeinterface "))) {
                continue;
            }
            int space = line.indexOf(' ');
            if (space < 0) {
                continue;
            }
            String operand = line.substring(space + 1).trim();
            String prefix;
            if (operand.startsWith("method:")) {
                prefix = "method:";
            } else if (operand.startsWith("imethod:")) {
                prefix = "imethod:";
            } else {
                continue;
            }
            String rest = operand.substring(prefix.length());
            int colon = rest.indexOf(':');
            if (colon <= 0) {
                continue;
            }
            String qualified = rest.substring(0, colon);
            int dot = qualified.lastIndexOf('.');
            if (dot <= 0 || dot >= qualified.length() - 1) {
                continue;
            }
            String owner = qualified.substring(0, dot);
            String name = qualified.substring(dot + 1);
            String descriptor = rest.substring(colon + 1);
            if (!isJdkClass(owner)) {
                calls.add(new Call(owner, name, descriptor));
            }
        }
        return calls;
    }

    private static Class<?> loadedClass(String name) {
        ClassLoader loader = Thread.currentThread().getContextClassLoader();
        if (loader == null) {
            loader = ScreenRebuild.class.getClassLoader();
        }
        try {
            return Class.forName(name, false, loader);
        } catch (ClassNotFoundException e) {
            return null;
        } catch (LinkageError e) {
            return null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    // ---------------------------------------------------------------- rebuild one screen

    /** Returns null on success, otherwise a message explaining why the screen has to be opened again. */
    private static String rebuildOne(ScreenTarget target, Map<String, Object> detail) {
        Component old = target.component;
        Class<?> type = old.getClass();
        if (Modifier.isAbstract(type.getModifiers()) || type.isInterface()) {
            detail.put("reason", "abstract");
            return "Screen '" + type.getName() + "' cannot be rebuilt because it is abstract; open it again.";
        }
        Constructor<?> constructor = noArgConstructor(type);
        Method init = constructor == null ? initMethod(type) : null;
        if (constructor == null && init == null) {
            detail.put("reason", "noConstructorOrInit");
            return "Screen '" + type.getName() + "' cannot be rebuilt automatically: it has no constructor without "
                    + "parameters and no init method, so it has to be opened again, for example with "
                    + "swing_open_screen.";
        }
        try {
            if (constructor != null) {
                Component replacement = instantiate(constructor, old);
                String uid = replaceComponent(old, replacement);
                OpenScreen.replaceTracked(old, replacement);
                detail.put("method", "constructor");
                if (uid != null) {
                    detail.put("uid", uid);
                }
                detail.put("message", "Rebuilt screen '" + type.getName() + "' through its constructor without parameters.");
            } else {
                invokeInit(init, old);
                detail.put("method", "init");
                detail.put("message", "Rebuilt screen '" + type.getName() + "' through its init method " + init.getName() + "().");
            }
            return null;
        } catch (RebuildException e) {
            detail.put("reason", e.reason);
            return e.getMessage();
        } catch (Exception e) {
            detail.put("reason", "rebuildFailed");
            return "Screen '" + type.getName() + "' could not be rebuilt (" + causeMessage(e)
                    + "); open it again, for example with swing_open_screen.";
        } catch (LinkageError e) {
            detail.put("reason", "rebuildFailed");
            return "Screen '" + type.getName() + "' could not be rebuilt (" + e
                    + "); open it again, for example with swing_open_screen.";
        }
    }

    private static final class RebuildException extends Exception {
        private static final long serialVersionUID = 1L;
        final String reason;

        RebuildException(String reason, String message) {
            super(message);
            this.reason = reason;
        }
    }

    private static Constructor<?> noArgConstructor(Class<?> type) {
        try {
            Constructor<?> constructor = type.getDeclaredConstructor();
            try {
                constructor.setAccessible(true);
            } catch (RuntimeException ignored) {
                // a public constructor of a public class works without it
            }
            return constructor;
        } catch (NoSuchMethodException e) {
            return null;
        } catch (SecurityException e) {
            return null;
        }
    }

    private static Method initMethod(Class<?> type) {
        for (Class<?> current = type; current != null && current != Object.class; current = current.getSuperclass()) {
            if (current != type && isJdkClass(current.getName())) {
                break;
            }
            for (Method method : current.getDeclaredMethods()) {
                if (Modifier.isStatic(method.getModifiers()) || method.isSynthetic()
                        || method.getParameterTypes().length != 0) {
                    continue;
                }
                if (!isInitMethodName(method.getName())) {
                    continue;
                }
                try {
                    method.setAccessible(true);
                } catch (RuntimeException ignored) {
                    // a public method of a public class works without it
                }
                return method;
            }
        }
        return null;
    }

    private static boolean isInitMethodName(String name) {
        if (name == null) {
            return false;
        }
        return "init".equals(name) || name.startsWith("init")
                || "initialize".equals(name) || "initialise".equals(name)
                || "initializeUI".equals(name) || "createUI".equals(name) || "createComponents".equals(name)
                || "buildUI".equals(name) || "buildComponents".equals(name) || "setupUI".equals(name)
                || "configureUI".equals(name) || "createAndShow".equals(name);
    }

    private static Component instantiate(Constructor<?> constructor, Component old) throws Exception {
        Object value = constructor.newInstance();
        if (!(value instanceof Component)) {
            throw new RebuildException("rebuildFailed", "Screen '" + old.getClass().getName()
                    + "' did not create a window or panel when rebuilt; open it again, for example with swing_open_screen.");
        }
        Component replacement = (Component) value;
        if (!(replacement instanceof Window) && !(replacement instanceof JComponent)) {
            throw new RebuildException("rebuildFailed", "Screen '" + old.getClass().getName()
                    + "' created " + replacement.getClass().getName()
                    + " instead of a window or panel when rebuilt; open it again.");
        }
        if (old instanceof Window && !(replacement instanceof Window)) {
            throw new RebuildException("rebuildFailed", "Screen '" + old.getClass().getName()
                    + "' created a panel instead of a window when rebuilt; open it again.");
        }
        if (!(old instanceof Window) && replacement instanceof Window) {
            throw new RebuildException("rebuildFailed", "Screen '" + old.getClass().getName()
                    + "' created a window instead of a panel when rebuilt; open it again.");
        }
        return replacement;
    }

    private static void invokeInit(Method init, Component component) throws Exception {
        init.invoke(component);
        component.invalidate();
        component.validate();
        component.repaint();
        Container parent = component.getParent();
        if (parent != null) {
            parent.invalidate();
            parent.validate();
            parent.repaint();
        }
    }

    private static String replaceComponent(Component old, Component replacement) throws RebuildException {
        if (old instanceof Window && replacement instanceof Window) {
            Window oldWindow = (Window) old;
            Window newWindow = (Window) replacement;
            Rectangle bounds = oldWindow.getBounds();
            int extendedState = Frame.NORMAL;
            if (oldWindow instanceof Frame) {
                extendedState = ((Frame) oldWindow).getExtendedState();
            }
            if (bounds != null && bounds.width > 0 && bounds.height > 0) {
                newWindow.setBounds(bounds);
            }
            if (newWindow instanceof Frame) {
                ((Frame) newWindow).setExtendedState(extendedState);
            }
            newWindow.setVisible(true);
            if (newWindow instanceof Frame) {
                ((Frame) newWindow).toFront();
            }
            oldWindow.dispose();
            return ComponentRegistry.uid(newWindow);
        }
        Container parent = old.getParent();
        if (parent == null) {
            throw new RebuildException("noParent", "Screen '" + old.getClass().getName()
                    + "' has no parent container and cannot be replaced; open it again, for example with swing_open_screen.");
        }
        LayoutManager layout = parent.getLayout();
        GridBagConstraints gridConstraints = null;
        if (layout instanceof GridBagLayout) {
            gridConstraints = ((GridBagLayout) layout).getConstraints(old);
        }
        Rectangle oldBounds = old.getBounds();
        int index = parent.getComponentZOrder(old);
        parent.remove(old);
        if (layout instanceof BorderLayout) {
            parent.add(replacement, BorderLayout.CENTER);
        } else if (gridConstraints != null) {
            parent.add(replacement, gridConstraints);
        } else if (index >= 0) {
            parent.add(replacement, index);
        } else {
            parent.add(replacement);
        }
        if (layout == null && oldBounds != null) {
            replacement.setBounds(oldBounds);
        }
        parent.invalidate();
        parent.validate();
        parent.repaint();
        Window ancestor = SwingUtilities.getWindowAncestor(replacement);
        if (ancestor != null) {
            ancestor.validate();
            ancestor.repaint();
        }
        return ComponentRegistry.uid(replacement);
    }

    private static String causeMessage(Throwable error) {
        Throwable current = error;
        while (current.getCause() != null && current.getCause() != current
                && (current instanceof InvocationTargetException || current instanceof RuntimeException)) {
            current = current.getCause();
        }
        String message = current.getMessage();
        return current.getClass().getName() + (Config.isBlank(message) ? "" : ": " + message);
    }

    private static boolean isJdkClass(String name) {
        return name == null || name.startsWith("java.") || name.startsWith("javax.")
                || name.startsWith("jdk.") || name.startsWith("sun.") || name.startsWith("com.sun.");
    }
}
