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
import java.awt.Container;
import java.awt.Window;
import java.lang.ref.WeakReference;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.swing.AbstractButton;
import javax.swing.JComboBox;
import javax.swing.JFrame;
import javax.swing.JList;
import javax.swing.JSpinner;
import javax.swing.JTable;
import javax.swing.JTree;
import javax.swing.RootPaneContainer;
import javax.swing.text.JTextComponent;

/**
 * Finds the Spring {@code ApplicationContext} of a running Swing application without compiling against Spring
 * and without changing the application. The context is recognised by the class name
 * {@code org.springframework.context.ApplicationContext}; all access is reflective.
 *
 * <p>Sources, in preference order:
 * <ol>
 *   <li>static fields of application classes (main class, classes on thread stacks, shutdown hooks and visible
 *       windows),</li>
 *   <li>shutdown hook threads registered with the JVM,</li>
 *   <li>objects reachable from visible windows through fields, arrays, collections, maps and Swing/AWT
 *       relationships.</li>
 * </ol>
 *
 * <p>The search is bounded by {@code maxDepth} and {@code maxObjects}. Stored references are
 * {@link WeakReference}s, so a closed context can still be collected. When several contexts are found, the first
 * active context is chosen (preferring static fields over shutdown hooks over windows) and reported with the
 * others. When Spring or a context is missing, the answer says so without throwing an error.
 */
final class SpringContexts {

    static final String CONTEXT_CLASS = "org.springframework.context.ApplicationContext";

    static final int DEFAULT_MAX_DEPTH = 8;
    static final int MAX_DEPTH = 32;
    static final int DEFAULT_MAX_OBJECTS = 5000;
    static final int MAX_OBJECTS = 100000;

    private static final int MAX_PATH = 300;
    private static final int MAX_STATIC_CLASSES = 200;
    private static final int MAX_WINDOW_COMPONENTS = 200;

    private static final String[] EXCLUDED_PACKAGES = {
            "java.", "javax.", "jdk.", "sun.", "com.sun.",
            "org.springframework.", "org.junit.", "junit.", "org.hamcrest.",
            "org.apache.", "org.codehaus.", "org.eclipse.", "org.jacoco.",
            "org.gradle.", "io.github.dbuedenbender.swingpilot.internal."
    };

    private SpringContexts() {
    }

    /** One found context. Only a weak reference to the context object is kept. */
    static final class Found {
        final String type;
        final String source;
        final String where;
        final Boolean active;
        private final WeakReference<Object> reference;

        Found(Object context, String source, String where) {
            this.type = context.getClass().getName();
            this.source = source;
            this.where = where;
            this.active = active(context);
            this.reference = new WeakReference<Object>(context);
        }

        Object get() {
            return reference.get();
        }

        Map<String, Object> toMap(boolean chosen) {
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("type", type);
            m.put("source", source);
            m.put("where", where);
            if (active != null) {
                m.put("active", active);
            }
            m.put("chosen", Boolean.valueOf(chosen));
            return m;
        }
    }

    /** Result of one discovery run; the chosen context is also only held weakly. */
    static final class Result {
        final boolean springPresent;
        final List<Found> contexts;
        final Found chosen;
        final String chosenReason;
        final String message;
        final int maxDepth;
        final int maxObjects;
        final int scannedObjects;
        final boolean truncated;
        final List<String> notes;

        Result(boolean springPresent, List<Found> contexts, Found chosen, String chosenReason, String message,
                int maxDepth, int maxObjects, int scannedObjects, boolean truncated, List<String> notes) {
            this.springPresent = springPresent;
            this.contexts = Collections.unmodifiableList(contexts);
            this.chosen = chosen;
            this.chosenReason = chosenReason;
            this.message = message;
            this.maxDepth = maxDepth;
            this.maxObjects = maxObjects;
            this.scannedObjects = scannedObjects;
            this.truncated = truncated;
            this.notes = Collections.unmodifiableList(notes);
        }

        Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("found", Boolean.valueOf(chosen != null));
            m.put("springPresent", Boolean.valueOf(springPresent));
            m.put("count", Integer.valueOf(contexts.size()));
            List<Map<String, Object>> list = new ArrayList<Map<String, Object>>();
            for (Found f : contexts) {
                list.add(f.toMap(f == chosen));
            }
            m.put("contexts", list);
            if (chosen != null) {
                m.put("chosen", chosen.toMap(true));
                if (chosenReason != null) {
                    m.put("chosenReason", chosenReason);
                }
            }
            m.put("message", message);
            m.put("maxDepth", Integer.valueOf(maxDepth));
            m.put("maxObjects", Integer.valueOf(maxObjects));
            m.put("scannedObjects", Integer.valueOf(scannedObjects));
            m.put("truncated", Boolean.valueOf(truncated));
            if (!notes.isEmpty()) {
                m.put("notes", new ArrayList<String>(notes));
            }
            return m;
        }
    }

    /** Default discovery with the configured limits. */
    static Result find(int maxDepth, int maxObjects) {
        int depth = Math.max(1, Math.min(MAX_DEPTH, maxDepth));
        int objects = Math.max(1, Math.min(MAX_OBJECTS, maxObjects));
        ClassLoader tccl = Thread.currentThread().getContextClassLoader();
        Class<?> type = loadContextType(tccl);
        if (type == null && tccl != SpringContexts.class.getClassLoader()) {
            type = loadContextType(SpringContexts.class.getClassLoader());
        }
        ClassLoader loader = tccl != null ? tccl : SpringContexts.class.getClassLoader();
        return discover(type, loader, depth, objects);
    }

    /** Discovery with an explicit class loader; used to test the no-Spring case. */
    static Result find(ClassLoader loader, int maxDepth, int maxObjects) {
        ClassLoader actual = loader != null ? loader : SpringContexts.class.getClassLoader();
        return discover(loadContextType(actual), actual,
                Math.max(1, Math.min(MAX_DEPTH, maxDepth)), Math.max(1, Math.min(MAX_OBJECTS, maxObjects)));
    }

    private static Class<?> loadContextType(ClassLoader loader) {
        try {
            return Class.forName(CONTEXT_CLASS, false, loader);
        } catch (ClassNotFoundException e) {
            return null;
        } catch (LinkageError e) {
            return null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static Result discover(Class<?> contextType, ClassLoader loader, int maxDepth, int maxObjects) {
        if (contextType == null) {
            String message = "No Spring: " + CONTEXT_CLASS + " is not on the application classpath.";
            return new Result(false, new ArrayList<Found>(), null, null, message, maxDepth, maxObjects, 0, false,
                    new ArrayList<String>());
        }
        Search search = new Search(contextType, maxDepth, maxObjects);
        search.run(loader);
        return search.result();
    }

    private static Boolean active(Object context) {
        try {
            Method method = context.getClass().getMethod("isActive");
            Object value = method.invoke(context);
            if (value instanceof Boolean) {
                return (Boolean) value;
            }
        } catch (Exception ignored) {
            // not a Spring context implementation with isActive(), or not accessible
        } catch (LinkageError ignored) {
            // ignore
        }
        return null;
    }

    private static final class Item {
        final Object value;
        final int depth;
        final String source;
        final String path;

        Item(Object value, int depth, String source, String path) {
            this.value = value;
            this.depth = depth;
            this.source = source;
            this.path = path;
        }
    }

    private static final class Search {

        final Class<?> contextType;
        final int maxDepth;
        final int maxObjects;
        final IdentityHashMap<Object, Boolean> seen = new IdentityHashMap<Object, Boolean>();
        final ArrayDeque<Item> queue = new ArrayDeque<Item>();
        final List<Found> contexts = new ArrayList<Found>();
        final IdentityHashMap<Object, Boolean> contextObjects = new IdentityHashMap<Object, Boolean>();
        final List<String> notes = new ArrayList<String>();
        int scanned;
        boolean truncated;

        Search(Class<?> contextType, int maxDepth, int maxObjects) {
            this.contextType = contextType;
            this.maxDepth = maxDepth;
            this.maxObjects = maxObjects;
        }

        void run(ClassLoader loader) {
            List<Thread> hooks = shutdownHooks();
            List<Window> windows = showingWindows();
            List<Class<?>> classes = candidateClasses(loader, hooks, windows);
            for (Class<?> type : classes) {
                scanStaticFields(type);
            }
            drain();
            for (Thread hook : hooks) {
                enqueue(hook, 0, "shutdown-hook", shorten("shutdown hook thread \"" + hook.getName() + "\""));
            }
            drain();
            for (int i = 0; i < windows.size(); i++) {
                Window window = windows.get(i);
                enqueue(window, 0, "window", shorten("window " + i + " (" + window.getClass().getSimpleName() + ")"));
            }
            drain();
        }

        private void drain() {
            while (!queue.isEmpty()) {
                visit(queue.poll());
            }
        }

        Result result() {
            if (contexts.isEmpty()) {
                StringBuilder message = new StringBuilder();
                message.append("Spring is on the classpath, but no ApplicationContext was found in static fields of "
                        + "application classes, shutdown hooks or objects reachable from visible windows");
                message.append(" (maxDepth=").append(maxDepth).append(", maxObjects=").append(maxObjects)
                        .append(", scannedObjects=").append(scanned).append(").");
                if (truncated) {
                    message.append(" The search stopped at the configured limit; increase maxDepth or maxObjects.");
                }
                return new Result(true, contexts, null, null, message.toString(), maxDepth, maxObjects, scanned,
                        truncated, notes);
            }
            Found chosen = choose();
            String reason = contexts.size() == 1
                    ? "the only context found"
                    : chosen.active != null && chosen.active.booleanValue()
                    ? "first active context, preferring static fields over shutdown hooks over visible windows"
                    : "first context found (none reported active), preferring static fields over shutdown hooks "
                    + "over visible windows";
            String message = "Found " + contexts.size() + " Spring ApplicationContext"
                    + (contexts.size() == 1 ? "" : "s") + "; chose " + chosen.type + " from " + chosen.source
                    + " (" + chosen.where + ")." + (truncated
                    ? " The search also stopped at the configured limit; increase maxDepth or maxObjects to scan more."
                    : "");
            return new Result(true, contexts, chosen, reason, message, maxDepth, maxObjects, scanned, truncated, notes);
        }

        private Found choose() {
            Found best = null;
            int bestRank = Integer.MAX_VALUE;
            for (Found f : contexts) {
                if (f.active != null && !f.active.booleanValue()) {
                    continue;
                }
                int rank = rank(f.source);
                if (best == null || rank < bestRank) {
                    best = f;
                    bestRank = rank;
                }
            }
            if (best != null) {
                return best;
            }
            best = contexts.get(0);
            bestRank = rank(best.source);
            for (Found f : contexts) {
                int rank = rank(f.source);
                if (rank < bestRank) {
                    best = f;
                    bestRank = rank;
                }
            }
            return best;
        }

        private static int rank(String source) {
            if ("static-field".equals(source)) {
                return 0;
            }
            if ("shutdown-hook".equals(source)) {
                return 1;
            }
            return 2;
        }

        private void enqueue(Object value, int depth, String source, String path) {
            if (value == null || isLeaf(value) || seen.containsKey(value)) {
                return;
            }
            if (scanned >= maxObjects) {
                truncated = true;
                return;
            }
            seen.put(value, Boolean.TRUE);
            scanned++;
            queue.add(new Item(value, depth, source, path));
        }

        /** Called before another item of a loop is enqueued: more objects exist than the budget allows. */
        private boolean budgetReached() {
            if (scanned >= maxObjects) {
                truncated = true;
                return true;
            }
            return false;
        }

        private void visit(Item item) {
            Object obj = item.value;
            if (contextType.isInstance(obj)) {
                if (!contextObjects.containsKey(obj)) {
                    contextObjects.put(obj, Boolean.TRUE);
                    contexts.add(new Found(obj, item.source, item.path));
                }
                return;
            }
            if (item.depth >= maxDepth) {
                return;
            }
            addChildren(obj, item);
        }

        private void addChildren(Object obj, Item item) {
            int depth = item.depth + 1;
            String base = item.path;
            if (obj.getClass().isArray()) {
                Class<?> component = obj.getClass().getComponentType();
                if (!component.isPrimitive()) {
                    Object[] array = (Object[]) obj;
                    for (int i = 0; i < array.length; i++) {
                        if (budgetReached()) {
                            return;
                        }
                        enqueue(array[i], depth, item.source, shorten(base + " -> array[" + i + "]"));
                    }
                }
                return;
            }
            if (obj instanceof Collection) {
                int index = 0;
                try {
                    Iterator<?> it = ((Collection<?>) obj).iterator();
                    while (it.hasNext()) {
                        if (budgetReached()) {
                            return;
                        }
                        enqueue(it.next(), depth, item.source, shorten(base + " -> item[" + index + "]"));
                        index++;
                    }
                } catch (RuntimeException ignored) {
                    // concurrent modification or an exotic collection: keep what was read
                }
                return;
            }
            if (obj instanceof Map) {
                try {
                    int index = 0;
                    for (Map.Entry<?, ?> e : ((Map<?, ?>) obj).entrySet()) {
                        if (budgetReached()) {
                            return;
                        }
                        enqueue(e.getKey(), depth, item.source, shorten(base + " -> key[" + index + "]"));
                        enqueue(e.getValue(), depth, item.source, shorten(base + " -> value[" + index + "]"));
                        index++;
                    }
                } catch (RuntimeException ignored) {
                    // concurrent modification or an exotic map: keep what was read
                }
                return;
            }
            if (obj instanceof java.util.concurrent.atomic.AtomicReference) {
                try {
                    enqueue(((java.util.concurrent.atomic.AtomicReference<?>) obj).get(), depth, item.source,
                            shorten(base + " -> reference"));
                } catch (RuntimeException ignored) {
                    // ignore
                }
                return;
            }
            if (obj instanceof Thread) {
                Object target = threadTarget((Thread) obj);
                if (target != null) {
                    enqueue(target, depth, item.source, shorten(base + " -> thread target"));
                }
            }
            if (obj instanceof Component) {
                addComponentChildren((Component) obj, item, depth);
            }
            try {
                for (Class<?> type = obj.getClass(); type != null && type != Object.class; type = type.getSuperclass()) {
                    if (isJdkClass(type)) {
                        break;
                    }
                    Field[] fields = type.getDeclaredFields();
                    Arrays.sort(fields, new Comparator<Field>() {
                        @Override
                        public int compare(Field a, Field b) {
                            return a.getName().compareTo(b.getName());
                        }
                    });
                    for (Field field : fields) {
                        if (Modifier.isStatic(field.getModifiers()) || field.getType().isPrimitive()) {
                            continue;
                        }
                        Object value;
                        try {
                            field.setAccessible(true);
                            value = field.get(obj);
                        } catch (Exception ignored) {
                            continue;
                        } catch (LinkageError ignored) {
                            continue;
                        }
                        if (value != null) {
                            enqueue(value, depth, item.source, shorten(base + " -> field " + field.getName()));
                        }
                    }
                }
            } catch (RuntimeException ignored) {
                // security manager or an unusual class: keep what was read
            }
        }

        private void addComponentChildren(Component component, Item item, int depth) {
            String base = item.path;
            if (component instanceof Container) {
                Component[] children = ((Container) component).getComponents();
                if (children != null) {
                    for (int i = 0; i < children.length; i++) {
                        if (budgetReached()) {
                            return;
                        }
                        enqueue(children[i], depth, item.source, shorten(base + " -> component[" + i + "]"));
                    }
                }
            }
            if (component instanceof RootPaneContainer) {
                enqueue(((RootPaneContainer) component).getRootPane(), depth, item.source, shorten(base + " -> rootPane"));
            }
            if (component instanceof Window) {
                enqueue(((Window) component).getOwner(), depth, item.source, shorten(base + " -> owner"));
            }
            if (component instanceof JFrame) {
                enqueue(((JFrame) component).getJMenuBar(), depth, item.source, shorten(base + " -> menuBar"));
            }
            if (component instanceof AbstractButton) {
                AbstractButton button = (AbstractButton) component;
                enqueueAll(button.getActionListeners(), depth, item.source, base + " -> actionListeners");
                enqueueAll(button.getChangeListeners(), depth, item.source, base + " -> changeListeners");
                enqueueAll(button.getItemListeners(), depth, item.source, base + " -> itemListeners");
            }
            if (component instanceof JTextComponent) {
                enqueue(((JTextComponent) component).getDocument(), depth, item.source, shorten(base + " -> document"));
            }
            if (component instanceof JComboBox) {
                JComboBox<?> combo = (JComboBox<?>) component;
                enqueue(combo.getModel(), depth, item.source, shorten(base + " -> model"));
                enqueueAll(combo.getActionListeners(), depth, item.source, base + " -> actionListeners");
                enqueueAll(combo.getItemListeners(), depth, item.source, base + " -> itemListeners");
            }
            if (component instanceof JList) {
                enqueue(((JList<?>) component).getModel(), depth, item.source, shorten(base + " -> model"));
            }
            if (component instanceof JTable) {
                JTable table = (JTable) component;
                enqueue(table.getModel(), depth, item.source, shorten(base + " -> model"));
                enqueue(table.getColumnModel(), depth, item.source, shorten(base + " -> columnModel"));
            }
            if (component instanceof JTree) {
                enqueue(((JTree) component).getModel(), depth, item.source, shorten(base + " -> model"));
            }
            if (component instanceof JSpinner) {
                enqueue(((JSpinner) component).getModel(), depth, item.source, shorten(base + " -> model"));
            }
        }

        private void enqueueAll(Object[] values, int depth, String source, String label) {
            if (values == null) {
                return;
            }
            for (int i = 0; i < values.length; i++) {
                if (budgetReached()) {
                    return;
                }
                enqueue(values[i], depth, source, shorten(label + "[" + i + "]"));
            }
        }

        private void scanStaticFields(Class<?> type) {
            if (!isApplicationClass(type)) {
                return;
            }
            try {
                for (Class<?> c = type; c != null && c != Object.class; c = c.getSuperclass()) {
                    if (!isApplicationClass(c)) {
                        continue;
                    }
                    Field[] fields = c.getDeclaredFields();
                    Arrays.sort(fields, new Comparator<Field>() {
                        @Override
                        public int compare(Field a, Field b) {
                            return a.getName().compareTo(b.getName());
                        }
                    });
                    for (Field field : fields) {
                        if (!Modifier.isStatic(field.getModifiers()) || field.getType().isPrimitive()
                                || "serialVersionUID".equals(field.getName())) {
                            continue;
                        }
                        Object value;
                        try {
                            field.setAccessible(true);
                            value = field.get(null);
                        } catch (Exception ignored) {
                            continue;
                        } catch (LinkageError ignored) {
                            continue;
                        }
                        if (value != null) {
                            enqueue(value, 0, "static-field",
                                    shorten("static field " + c.getName() + "." + field.getName()));
                        }
                    }
                }
            } catch (RuntimeException ignored) {
                // security manager or unusual class: keep what was read
            }
        }

        private List<Thread> shutdownHooks() {
            List<Thread> hooks = new ArrayList<Thread>();
            try {
                JdkAccess.openLang();
                Class<?> type = Class.forName("java.lang.ApplicationShutdownHooks");
                Field field = type.getDeclaredField("hooks");
                field.setAccessible(true);
                Object value = field.get(null);
                if (value instanceof Map) {
                    for (Object key : ((Map<?, ?>) value).keySet()) {
                        if (key instanceof Thread) {
                            hooks.add((Thread) key);
                        }
                    }
                } else if (value != null) {
                    notes.add("Shutdown hooks could not be inspected on this Java runtime (unexpected hook registry).");
                }
            } catch (ClassNotFoundException e) {
                notes.add("Shutdown hooks could not be inspected on this Java runtime (no hook registry).");
            } catch (Exception e) {
                notes.add("Shutdown hooks could not be inspected on this Java runtime ("
                        + e.getClass().getSimpleName() + ").");
            } catch (LinkageError e) {
                notes.add("Shutdown hooks could not be inspected on this Java runtime ("
                        + e.getClass().getSimpleName() + ").");
            }
            return hooks;
        }

        private List<Class<?>> candidateClasses(ClassLoader loader, List<Thread> hooks, List<Window> windows) {
            Set<Class<?>> found = new LinkedHashSet<Class<?>>();
            addClass(found, loadClass(TokenFile.mainClass(), loader));
            for (Thread hook : hooks) {
                addClass(found, hook.getClass());
                Object target = threadTarget(hook);
                if (target != null) {
                    addClass(found, target.getClass());
                }
            }
            int count = 0;
            for (Window window : windows) {
                count = collectComponentClasses(window, 0, count, found);
            }
            try {
                Map<Thread, StackTraceElement[]> traces = Thread.getAllStackTraces();
                for (Map.Entry<Thread, StackTraceElement[]> entry : traces.entrySet()) {
                    StackTraceElement[] frames = entry.getValue();
                    if (frames == null) {
                        continue;
                    }
                    for (StackTraceElement frame : frames) {
                        String name = frame.getClassName();
                        if (isExcludedClassName(name)) {
                            continue;
                        }
                        addClass(found, loadClass(name, loader));
                        if (found.size() >= MAX_STATIC_CLASSES) {
                            return new ArrayList<Class<?>>(found);
                        }
                    }
                }
            } catch (Exception ignored) {
                // security manager or VM without thread stacks: use the other sources
            } catch (LinkageError ignored) {
                // ignore
            }
            return new ArrayList<Class<?>>(found);
        }
    } // end Search

    private static int collectComponentClasses(Component component, int depth, int count, Set<Class<?>> found) {
        if (component == null || depth > 30 || count >= MAX_WINDOW_COMPONENTS) {
            return count;
        }
        count++;
        addClass(found, component.getClass());
        if (component instanceof RootPaneContainer) {
            addClass(found, ((RootPaneContainer) component).getRootPane() == null ? null
                    : ((RootPaneContainer) component).getRootPane().getClass());
        }
        if (component instanceof JFrame) {
            JFrame frame = (JFrame) component;
            addClass(found, frame.getJMenuBar() == null ? null : frame.getJMenuBar().getClass());
        }
        if (component instanceof Container) {
            Component[] children = ((Container) component).getComponents();
            if (children != null) {
                for (int i = 0; i < children.length; i++) {
                    count = collectComponentClasses(children[i], depth + 1, count, found);
                    if (count >= MAX_WINDOW_COMPONENTS) {
                        return count;
                    }
                }
            }
        }
        return count;
    }

    private static void addClass(Set<Class<?>> found, Class<?> type) {
        if (type != null && isApplicationClass(type) && found.size() < MAX_STATIC_CLASSES) {
            found.add(type);
        }
    }

    private static Class<?> loadClass(String name, ClassLoader loader) {
        if (Config.isBlank(name) || isExcludedClassName(name)) {
            return null;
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

    private static List<Window> showingWindows() {
        List<Window> windows = new ArrayList<Window>();
        try {
            windows.addAll(WindowInfo.showingWindows());
        } catch (RuntimeException ignored) {
            // headless or no AWT: no windows
        } catch (LinkageError ignored) {
            // ignore
        }
        return windows;
    }

    private static Object threadTarget(Thread thread) {
        try {
            Field field = Thread.class.getDeclaredField("target");
            field.setAccessible(true);
            return field.get(thread);
        } catch (Exception ignored) {
            return null;
        } catch (LinkageError ignored) {
            return null;
        }
    }

    private static boolean isExcludedClassName(String name) {
        if (name == null) {
            return true;
        }
        for (String prefix : EXCLUDED_PACKAGES) {
            if (name.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isJdkClass(Class<?> type) {
        String name = type.getName();
        return name.startsWith("java.") || name.startsWith("javax.") || name.startsWith("jdk.")
                || name.startsWith("sun.") || name.startsWith("com.sun.");
    }

    private static boolean isApplicationClass(Class<?> type) {
        if (type == null) {
            return false;
        }
        String name = type.getName();
        if (name.startsWith("[") || isExcludedClassName(name)) {
            return false;
        }
        return !isAgentImplementation(type);
    }

    /**
     * Agent classes in the flat endpoint package are not application classes. Classes in a subpackage (for
     * example the demo) and test classes compiled to a different output folder are.
     */
    private static boolean isAgentImplementation(Class<?> type) {
        String prefix = "io.github.dbuedenbender.swingpilot.";
        String name = type.getName();
        if (!name.startsWith(prefix)) {
            return false;
        }
        if (name.startsWith(prefix + "internal.")) {
            return true;
        }
        if (name.indexOf('.', prefix.length()) >= 0) {
            return false;
        }
        return sameCodeSource(type, SpringContexts.class);
    }

    private static boolean sameCodeSource(Class<?> a, Class<?> b) {
        try {
            java.security.CodeSource ca = a.getProtectionDomain().getCodeSource();
            java.security.CodeSource cb = b.getProtectionDomain().getCodeSource();
            if (ca == null || cb == null || ca.getLocation() == null || cb.getLocation() == null) {
                return true;
            }
            // URL.equals does DNS resolution; compare the external form as strings instead
            return ca.getLocation().toString().equals(cb.getLocation().toString());
        } catch (RuntimeException e) {
            return true;
        }
    }

    private static boolean isLeaf(Object value) {
        return value instanceof String || value instanceof Number || value instanceof Boolean
                || value instanceof Character || value instanceof Enum || value instanceof Class
                || value instanceof ClassLoader || value instanceof Method || value instanceof Field
                || value instanceof Constructor || value instanceof Package || value instanceof java.io.File
                || value instanceof java.lang.ref.Reference || value instanceof java.lang.invoke.MethodHandle;
    }

    private static String shorten(String path) {
        if (path.length() <= MAX_PATH) {
            return path;
        }
        return path.substring(0, MAX_PATH - 3) + "...";
    }
}
