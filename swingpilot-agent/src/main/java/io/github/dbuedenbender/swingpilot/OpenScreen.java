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
import java.awt.Window;
import java.beans.ConstructorProperties;
import java.lang.ref.WeakReference;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.SwingUtilities;

/**
 * Opens a screen (a window or a Swing panel) on the event dispatch thread. A Spring application is addressed by
 * bean name through the same reflective, dependency-free {@link SpringContexts} discovery as the bean listing; an
 * application without Spring is addressed by fully qualified class name through a constructor without parameters.
 * A panel is shown in a new frame. A screen that is already open is brought to the front instead of being created
 * twice, and the result names the window with its stable {@code uid}.
 *
 * <p>Classes and bean types are checked before anything is created, so an unsuitable class or non-screen bean is
 * rejected with a clear error and no empty window. Deny patterns for bean and class names ({@code bean=},
 * {@code class=}) run on names before a denied bean or class is created or its static initialiser can run. All
 * reflective access to Spring is by class and method name; the agent keeps no Spring dependency and remains
 * Java 7 compatible.
 */
final class OpenScreen {

    private static final int DEFAULT_WIDTH = 400;
    private static final int DEFAULT_HEIGHT = 300;
    private static final int MAX_SEARCH_COMPONENTS = 5000;

    /** Screens opened by the agent, keyed by class name or context and bean name. All access runs on the EDT. */
    private static final Map<String, Tracked> OPENED = new LinkedHashMap<String, Tracked>();

    /** One screen opened by the agent with the information needed to rebuild or report it. */
    static final class Tracked {
        final String key;
        final String source;
        final String bean;
        final String className;
        private final WeakReference<Component> reference;

        Tracked(String key, String source, String bean, String className, Component component) {
            this.key = key;
            this.source = source;
            this.bean = bean;
            this.className = className;
            this.reference = new WeakReference<Component>(component);
        }

        Component component() {
            return reference.get();
        }
    }

    private OpenScreen() {
    }

    /**
     * Opens a screen from {@code bean} (Spring) or {@code className} (without Spring). Exactly one of the two is
     * required. The work runs on the event dispatch thread.
     */
    static Map<String, Object> open(String bean, String className, final int maxDepth, final int maxObjects) {
        final String beanName = bean == null ? null : bean.trim();
        final String typeName = className == null ? null : className.trim();
        if (Config.isBlank(beanName) && Config.isBlank(typeName)) {
            throw new SwingPilotException(400, Codes.BAD_REQUEST,
                    "parameter 'bean' (Spring bean name) or 'className' (fully qualified class name) is required");
        }
        if (!Config.isBlank(beanName) && !Config.isBlank(typeName)) {
            throw new SwingPilotException(400, Codes.BAD_REQUEST,
                    "give either 'bean' or 'className', not both");
        }
        if (!Config.isBlank(beanName)) {
            DenyList.checkBean(beanName);
        } else {
            DenyList.checkClass(typeName, "Class '" + typeName + "'");
        }
        return Edt.interact(new Callable<Map<String, Object>>() {
            @Override
            public Map<String, Object> call() {
                if (!Config.isBlank(beanName)) {
                    return openBean(beanName, maxDepth, maxObjects);
                }
                return openClass(typeName);
            }
        });
    }

    // ---------------------------------------------------------------- Spring bean

    private static Map<String, Object> openBean(String bean, int maxDepth, int maxObjects) {
        SpringContexts.Result discovery = SpringContexts.find(maxDepth, maxObjects);
        if (discovery == null || discovery.chosen == null || discovery.chosen.get() == null) {
            String reason = discovery == null ? "No Spring ApplicationContext was found."
                    : discovery.message;
            throw new SwingPilotException(404, Codes.NODE_NOT_FOUND, "Cannot open Spring bean '" + bean + "': "
                    + reason + " Pass className=<fully-qualified class> to open a screen without Spring.");
        }
        Object context = discovery.chosen.get();
        String key = "bean:" + System.identityHashCode(context) + ":" + bean;
        Component existing = reusableTracked(key);
        if (existing != null) {
            DenyList.checkClass(existing.getClass().getName(), "Spring bean '" + bean + "'");
        }
        if (existing == null) {
            Object factory = getBeanFactory(context);
            Object singleton = invoke(factory, "getSingleton", new Class<?>[]{String.class}, bean);
            if (singleton != null && !(singleton instanceof Component)) {
                throw new SwingPilotException(400, Codes.UNSUPPORTED_NODE, "Spring bean '" + bean
                        + "' has type " + singleton.getClass().getName()
                        + ", which is not a window (java.awt.Window) or panel (javax.swing.JComponent)");
            }
            if (singleton instanceof Component) {
                DenyList.checkClass(singleton.getClass().getName(), "Spring bean '" + bean + "'");
                existing = (Component) singleton;
                requireScreenInstance(existing, "Spring bean '" + bean + "'");
            }
        }
        if (existing != null) {
            return show(existing, "spring", bean, null, false, key);
        }

        validateBeanBeforeCreation(context, bean);
        Object instance;
        try {
            instance = invokeRequired(context, "getBean", new Class<?>[]{String.class}, bean);
        } catch (InvocationTargetException e) {
            Throwable cause = e.getCause() == null ? e : e.getCause();
            String message = causeMessage(cause);
            if (message.contains("NoSuchBeanDefinition")) {
                throw new SwingPilotException(404, Codes.NODE_NOT_FOUND, "No Spring bean named '" + bean
                        + "'. Use swing_spring_beans (GET /spring/beans) to list window and panel beans.");
            }
            throw new SwingPilotException(409, Codes.ACTION_FAILED,
                    "Opening Spring bean '" + bean + "' failed: " + message, details("executed", Boolean.FALSE));
        } catch (ReflectiveOperationException e) {
            throw new SwingPilotException(409, Codes.ACTION_FAILED,
                    "Opening Spring bean '" + bean + "' failed: " + causeMessage(e),
                    details("executed", Boolean.FALSE));
        }
        if (!(instance instanceof Component)) {
            throw new SwingPilotException(400, Codes.UNSUPPORTED_NODE, "Spring bean '" + bean + "' is "
                    + (instance == null ? "null" : "of type " + instance.getClass().getName())
                    + ", not a window (java.awt.Window) or panel (javax.swing.JComponent)");
        }
        DenyList.checkClass(instance.getClass().getName(), "Spring bean '" + bean + "'");
        Component component = (Component) instance;
        requireScreenInstance(component, "Spring bean '" + bean + "'");
        return show(component, "spring", bean, null, true, key);
    }

    private static void validateBeanBeforeCreation(Object context, String bean) {
        Object factory = getBeanFactory(context);
        Object contains = invoke(context, "containsBean", new Class<?>[]{String.class}, bean);
        Object definition = invoke(factory, "getBeanDefinition", new Class<?>[]{String.class}, bean);
        Object resolvedType = null;
        if (contains == null && definition == null) {
            resolvedType = invoke(factory, "getType", new Class<?>[]{String.class}, bean);
        }
        if (contains instanceof Boolean && !((Boolean) contains).booleanValue()) {
            throw unknownBean(bean);
        }
        if (contains == null && definition == null && resolvedType == null) {
            throw unknownBean(bean);
        }
        if (definition != null && bool(invoke(definition, "isAbstract", new Class<?>[0]))) {
            throw new SwingPilotException(400, Codes.UNSUPPORTED_NODE, "Spring bean '" + bean
                    + "' is abstract and cannot be opened");
        }
        String typeName = definition == null ? null
                : string(invoke(definition, "getBeanClassName", new Class<?>[0]));
        if (Config.isBlank(typeName)) {
            if (resolvedType == null) {
                resolvedType = invoke(factory, "getType", new Class<?>[]{String.class}, bean);
            }
            if (resolvedType instanceof Class) {
                typeName = ((Class<?>) resolvedType).getName();
            }
        }
        if (Config.isBlank(typeName) || typeName.indexOf('#') >= 0) {
            // created by a factory method: the type is only known after getBean, which checks it before showing
            return;
        }
        DenyList.checkClass(typeName, "Spring bean '" + bean + "' (class " + typeName + ")");
        Class<?> type = loadClass(typeName, classLoader(context));
        if (type == null) {
            return;
        }
        requireScreenType(type, "Spring bean '" + bean + "' (type " + typeName + ")");
    }

    private static SwingPilotException unknownBean(String bean) {
        return new SwingPilotException(404, Codes.NODE_NOT_FOUND, "No Spring bean named '" + bean
                + "'. Use swing_spring_beans (GET /spring/beans) to list window and panel beans.");
    }

    private static Object getBeanFactory(Object context) {
        Object factory = invoke(context, "getBeanFactory", new Class<?>[0]);
        if (factory == null) {
            factory = invoke(context, "getAutowireCapableBeanFactory", new Class<?>[0]);
        }
        return factory;
    }

    private static ClassLoader classLoader(Object context) {
        ClassLoader loader = context.getClass().getClassLoader();
        if (loader == null) {
            loader = Thread.currentThread().getContextClassLoader();
        }
        if (loader == null) {
            loader = OpenScreen.class.getClassLoader();
        }
        return loader;
    }

    // ---------------------------------------------------------------- class without Spring

    private static Map<String, Object> openClass(String className) {
        DenyList.checkClass(className, "Class '" + className + "'");
        String key = "class:" + className;
        Component existing = reusableTracked(key);
        if (existing != null) {
            return show(existing, "class", null, className, false, key);
        }
        Class<?> type = loadClass(className, classLoader());
        if (type == null) {
            throw new SwingPilotException(404, Codes.NODE_NOT_FOUND,
                    "Class '" + className + "' was not found on the application classpath");
        }
        requireScreenType(type, "Class '" + className + "'");
        Component onScreen = findOnScreen(type);
        if (onScreen != null) {
            return show(onScreen, "class", null, className, false, key);
        }
        Constructor<?> constructor = noArgConstructor(type, className);
        Component component = instantiate(constructor, className);
        return show(component, "class", null, className, true, key);
    }

    private static ClassLoader classLoader() {
        ClassLoader loader = Thread.currentThread().getContextClassLoader();
        return loader != null ? loader : OpenScreen.class.getClassLoader();
    }

    private static Class<?> loadClass(String name, ClassLoader loader) {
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

    private static void requireScreenType(Class<?> type, String what) {
        boolean screen = Window.class.isAssignableFrom(type) || JComponent.class.isAssignableFrom(type);
        if (!screen) {
            throw new SwingPilotException(400, Codes.UNSUPPORTED_NODE, what
                    + " is not a window (java.awt.Window) or panel (javax.swing.JComponent) and cannot be opened");
        }
        if (type.isInterface() || Modifier.isAbstract(type.getModifiers())) {
            throw new SwingPilotException(400, Codes.UNSUPPORTED_NODE, what
                    + " is abstract or an interface and cannot be opened");
        }
    }

    private static void requireScreenInstance(Component component, String what) {
        if (!(component instanceof Window) && !(component instanceof JComponent)) {
            throw new SwingPilotException(400, Codes.UNSUPPORTED_NODE, what + " is "
                    + component.getClass().getName() + ", not a window (java.awt.Window) or panel "
                    + "(javax.swing.JComponent)");
        }
    }

    private static Component findOnScreen(Class<?> type) {
        String name = type.getName();
        if (name.startsWith("java.") || name.startsWith("javax.")) {
            return null;
        }
        if (Window.class.isAssignableFrom(type)) {
            for (Window window : Window.getWindows()) {
                if (window.isShowing() && window.getClass().equals(type)) {
                    return window;
                }
            }
            return null;
        }
        int[] count = new int[]{0};
        for (Window window : Window.getWindows()) {
            if (!window.isShowing()) {
                continue;
            }
            JComponent found = findComponent(window, type, 0, count);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    private static JComponent findComponent(Component root, Class<?> type, int depth, int[] count) {
        if (root == null || depth > 50 || count[0] >= MAX_SEARCH_COMPONENTS) {
            return null;
        }
        count[0]++;
        if (root.getClass().equals(type) && root.isShowing()) {
            return (JComponent) root;
        }
        if (root instanceof Container) {
            Component[] children = ((Container) root).getComponents();
            if (children != null) {
                for (Component child : children) {
                    JComponent found = findComponent(child, type, depth + 1, count);
                    if (found != null) {
                        return found;
                    }
                }
            }
        }
        return null;
    }

    private static Constructor<?> noArgConstructor(Class<?> type, String className) {
        try {
            Constructor<?> constructor = type.getDeclaredConstructor();
            try {
                constructor.setAccessible(true);
            } catch (RuntimeException ignored) {
                // a public constructor of a public class does not need it
            }
            return constructor;
        } catch (NoSuchMethodException e) {
            Constructor<?>[] constructors = type.getDeclaredConstructors();
            Arrays.sort(constructors, new Comparator<Constructor<?>>() {
                @Override
                public int compare(Constructor<?> a, Constructor<?> b) {
                    int byCount = a.getParameterTypes().length - b.getParameterTypes().length;
                    return byCount != 0 ? byCount : signature(a).compareTo(signature(b));
                }
            });
            List<String> signatures = new ArrayList<String>();
            for (Constructor<?> constructor : constructors) {
                if (!constructor.isSynthetic()) {
                    signatures.add(signature(constructor));
                }
            }
            StringBuilder message = new StringBuilder("Class '").append(className)
                    .append("' has no constructor without parameters");
            if (!signatures.isEmpty()) {
                message.append("; its constructors need parameters: ").append(join(signatures));
            } else {
                message.append('.');
            }
            throw new SwingPilotException(400, Codes.UNSUPPORTED_NODE, message.toString());
        }
    }

    private static String signature(Constructor<?> constructor) {
        Class<?>[] types = constructor.getParameterTypes();
        String[] names = null;
        ConstructorProperties properties = constructor.getAnnotation(ConstructorProperties.class);
        if (properties != null && properties.value().length == types.length) {
            names = properties.value();
        }
        StringBuilder out = new StringBuilder("(");
        for (int i = 0; i < types.length; i++) {
            if (i > 0) {
                out.append(", ");
            }
            if (names != null) {
                out.append(names[i]).append(' ');
            }
            out.append(types[i].getName());
        }
        return out.append(')').toString();
    }

    private static String join(List<String> parts) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < parts.size(); i++) {
            if (i > 0) {
                out.append(", ");
            }
            out.append(parts.get(i));
        }
        return out.toString();
    }

    private static Component instantiate(Constructor<?> constructor, String className) {
        try {
            Object value = constructor.newInstance();
            if (!(value instanceof Component)) {
                throw new SwingPilotException(400, Codes.UNSUPPORTED_NODE, "Class '" + className
                        + "' did not create a window or panel");
            }
            Component component = (Component) value;
            requireScreenInstance(component, "Class '" + className + "'");
            return component;
        } catch (InvocationTargetException e) {
            Throwable cause = e.getCause() == null ? e : e.getCause();
            if (cause instanceof SwingPilotException) {
                throw (SwingPilotException) cause;
            }
            throw new SwingPilotException(409, Codes.ACTION_FAILED,
                    "Opening class '" + className + "' failed: " + causeMessage(cause),
                    details("executed", Boolean.FALSE));
        } catch (InstantiationException e) {
            throw new SwingPilotException(400, Codes.UNSUPPORTED_NODE, "Class '" + className
                    + "' cannot be created: " + causeMessage(e));
        } catch (IllegalAccessException e) {
            throw new SwingPilotException(400, Codes.UNSUPPORTED_NODE, "Class '" + className
                    + "' has no accessible constructor without parameters: " + causeMessage(e));
        } catch (LinkageError e) {
            throw new SwingPilotException(409, Codes.ACTION_FAILED,
                    "Opening class '" + className + "' failed: " + causeMessage(e),
                    details("executed", Boolean.FALSE));
        }
    }

    // ---------------------------------------------------------------- show and reuse

    private static Map<String, Object> show(Component component, String source, String bean, String className,
            boolean created, String key) {
        requireScreenInstance(component, bean != null ? "Spring bean '" + bean + "'" : "Class '" + className + "'");
        Window window;
        if (component instanceof Window) {
            window = (Window) component;
        } else {
            Window ancestor = SwingUtilities.getWindowAncestor(component);
            if (ancestor != null && ancestor.isShowing()) {
                window = ancestor;
            } else {
                window = showInFrame((JComponent) component, frameTitle(component, bean, className));
            }
        }
        if (!window.isShowing()) {
            if (window.getWidth() <= 0 || window.getHeight() <= 0) {
                window.pack();
                if (window.getWidth() <= 0 || window.getHeight() <= 0) {
                    window.setSize(DEFAULT_WIDTH, DEFAULT_HEIGHT);
                }
            }
            window.setLocationByPlatform(true);
            window.setVisible(true);
        }
        bringToFront(window);
        track(key, component, source, bean, className);

        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("status", "done");
        result.put("created", Boolean.valueOf(created));
        result.put("reused", Boolean.valueOf(!created));
        result.put("source", source);
        if (bean != null) {
            result.put("bean", bean);
        }
        if (className != null) {
            result.put("className", className);
        }
        result.put("window", WindowInfo.describe(window));
        result.put("uid", ComponentRegistry.uid(window));
        return result;
    }

    private static String frameTitle(Component component, String bean, String className) {
        if (bean != null) {
            return bean;
        }
        String name = component.getClass().getSimpleName();
        return name.isEmpty() ? className : name;
    }

    private static Window showInFrame(JComponent panel, String title) {
        JFrame frame = new JFrame(title);
        frame.setName(title);
        frame.setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
        frame.getContentPane().setLayout(new BorderLayout());
        frame.getContentPane().add(panel, BorderLayout.CENTER);
        frame.pack();
        if (frame.getWidth() < 100 || frame.getHeight() < 50) {
            frame.setSize(DEFAULT_WIDTH, DEFAULT_HEIGHT);
        }
        frame.setLocationByPlatform(true);
        frame.setVisible(true);
        return frame;
    }

    private static void bringToFront(Window window) {
        if (window instanceof Frame) {
            Frame frame = (Frame) window;
            if ((frame.getExtendedState() & Frame.ICONIFIED) != 0) {
                frame.setExtendedState(Frame.NORMAL);
            }
        }
        window.toFront();
        window.requestFocus();
    }

    // ---------------------------------------------------------------- tracking and reflection helpers

    private static synchronized Component reusableTracked(String key) {
        Tracked tracked = OPENED.get(key);
        if (tracked == null) {
            return null;
        }
        Component component = tracked.component();
        if (component == null || !isReusable(component)) {
            OPENED.remove(key);
            return null;
        }
        return component;
    }

    private static boolean isReusable(Component component) {
        if (component instanceof Window) {
            return ((Window) component).isShowing();
        }
        if (component instanceof JComponent) {
            Window window = SwingUtilities.getWindowAncestor(component);
            return window != null && window.isShowing();
        }
        return false;
    }

    private static synchronized void track(String key, Component component, String source, String bean,
            String className) {
        for (Iterator<Map.Entry<String, Tracked>> it = OPENED.entrySet().iterator(); it.hasNext();) {
            if (it.next().getValue().component() == null) {
                it.remove();
            }
        }
        OPENED.put(key, new Tracked(key, source, bean, className, component));
    }

    /** Screens opened by the agent that are still open. All access runs on the EDT. */
    static synchronized List<Tracked> trackedScreens() {
        List<Tracked> screens = new ArrayList<Tracked>();
        for (Iterator<Map.Entry<String, Tracked>> it = OPENED.entrySet().iterator(); it.hasNext();) {
            Tracked tracked = it.next().getValue();
            if (tracked.component() == null) {
                it.remove();
            } else if (isReusable(tracked.component())) {
                screens.add(tracked);
            }
        }
        return screens;
    }

    /** Replaces the tracked component after a screen was rebuilt under the same key. */
    static synchronized void replaceTracked(Component oldComponent, Component newComponent) {
        for (Map.Entry<String, Tracked> entry : OPENED.entrySet()) {
            Tracked tracked = entry.getValue();
            if (tracked.component() == oldComponent) {
                entry.setValue(new Tracked(tracked.key, tracked.source, tracked.bean, tracked.className, newComponent));
                return;
            }
        }
    }

    private static Object invoke(Object target, String method, Class<?>[] types, Object... args) {
        if (target == null) {
            return null;
        }
        try {
            Method m = target.getClass().getMethod(method, types);
            try {
                m.setAccessible(true);
            } catch (RuntimeException ignored) {
                // public method of a public class works without it
            }
            return m.invoke(target, args);
        } catch (InvocationTargetException e) {
            return null;
        } catch (ReflectiveOperationException e) {
            return null;
        } catch (RuntimeException e) {
            return null;
        } catch (LinkageError e) {
            return null;
        }
    }

    private static Object invokeRequired(Object target, String method, Class<?>[] types, Object... args)
            throws ReflectiveOperationException {
        Method m = target.getClass().getMethod(method, types);
        try {
            m.setAccessible(true);
        } catch (RuntimeException ignored) {
            // public method of a public class works without it
        }
        return m.invoke(target, args);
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

    private static Map<String, Object> details(String name, Object value) {
        Map<String, Object> details = new LinkedHashMap<String, Object>();
        details.put(name, value);
        return details;
    }

    private static String string(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    private static boolean bool(Object value) {
        return value instanceof Boolean && ((Boolean) value).booleanValue();
    }
}
