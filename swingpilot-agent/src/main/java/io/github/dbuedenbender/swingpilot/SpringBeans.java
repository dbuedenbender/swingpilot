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
import java.awt.Window;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.swing.JComponent;

/**
 * Lists Spring bean definitions through the {@code ApplicationContext} found by {@link SpringContexts}. All access
 * is reflective, so the agent keeps no Spring dependency and Java 7 compatibility.
 *
 * <p>Only bean definitions, their class names, scopes and flags are read. {@code getBean} is never called, so lazy
 * beans and other uncreated beans stay uncreated. Property values and bean attributes are never read, so
 * passwords and other configuration values cannot appear in the answer. Swing windows and Swing components
 * (panels) are listed separately from other beans; already-created windows and components that are showing at
 * the moment are marked {@code open=true}. Spring's own infrastructure beans are hidden unless
 * {@code includeSpring=true}; a text filter matches bean name or type and the result is limited.
 */
final class SpringBeans {

    static final int DEFAULT_LIMIT = 200;
    static final int MAX_LIMIT = 2000;

    private static final String SPRING_PREFIX = "org.springframework.";

    private SpringBeans() {
    }

    /** One bean definition without any property values. */
    private static final class BeanInfo {
        final String name;
        final String type;
        final String scope;
        final String factoryBeanName;
        final boolean abstractBean;
        final boolean lazy;
        final boolean spring;
        final Class<?> typeClass;

        BeanInfo(String name, String type, String scope, String factoryBeanName, boolean abstractBean,
                boolean lazy, boolean spring, Class<?> typeClass) {
            this.name = name;
            this.type = type;
            this.scope = scope;
            this.factoryBeanName = factoryBeanName;
            this.abstractBean = abstractBean;
            this.lazy = lazy;
            this.spring = spring;
            this.typeClass = typeClass;
        }

        boolean isWindow() {
            return typeClass != null && Window.class.isAssignableFrom(typeClass);
        }

        boolean isPanel() {
            return typeClass != null && !Window.class.isAssignableFrom(typeClass)
                    && JComponent.class.isAssignableFrom(typeClass);
        }
    }

    /** Default discovery limits. */
    static Map<String, Object> list(String filter, int limit, boolean includeSpring, int maxDepth, int maxObjects) {
        return list(SpringContexts.find(maxDepth, maxObjects), filter, limit, includeSpring);
    }

    static Map<String, Object> list(SpringContexts.Result discovery, String filter, int limit,
            boolean includeSpring) {
        int boundedLimit = Math.max(1, Math.min(MAX_LIMIT, limit));
        String text = filter == null ? "" : filter.trim();
        String needle = text.toLowerCase(java.util.Locale.ROOT);
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        if (discovery == null || discovery.chosen == null || discovery.chosen.get() == null) {
            boolean present = discovery != null && discovery.springPresent;
            out.put("found", Boolean.FALSE);
            out.put("springPresent", Boolean.valueOf(present));
            out.put("readable", Boolean.FALSE);
            out.put("message", discovery != null && discovery.message != null
                    ? discovery.message : "No Spring ApplicationContext was found.");
            out.put("filter", text);
            out.put("limit", Integer.valueOf(boundedLimit));
            out.put("includeSpring", Boolean.valueOf(includeSpring));
            out.put("total", Integer.valueOf(0));
            out.put("matched", Integer.valueOf(0));
            out.put("returned", Integer.valueOf(0));
            out.put("truncated", Boolean.FALSE);
            out.put("springBeansHidden", Integer.valueOf(0));
            out.put("windows", new ArrayList<Object>());
            out.put("panels", new ArrayList<Object>());
            out.put("beans", new ArrayList<Object>());
            return out;
        }

        Object context = discovery.chosen.get();
        Object beanFactory = getBeanFactory(context);
        String[] names = beanDefinitionNames(context, beanFactory);
        if (names == null) {
            out.put("found", Boolean.TRUE);
            out.put("springPresent", Boolean.TRUE);
            out.put("readable", Boolean.FALSE);
            out.put("message", "Found the Spring ApplicationContext (" + discovery.chosen.type
                    + "), but it does not expose bean definitions.");
            out.put("context", discovery.chosen.toMap(true));
            out.put("filter", text);
            out.put("limit", Integer.valueOf(boundedLimit));
            out.put("includeSpring", Boolean.valueOf(includeSpring));
            out.put("total", Integer.valueOf(0));
            out.put("matched", Integer.valueOf(0));
            out.put("returned", Integer.valueOf(0));
            out.put("truncated", Boolean.FALSE);
            out.put("springBeansHidden", Integer.valueOf(0));
            out.put("windows", new ArrayList<Object>());
            out.put("panels", new ArrayList<Object>());
            out.put("beans", new ArrayList<Object>());
            return out;
        }

        ClassLoader loader = classLoader(context);
        List<Object> windows = new ArrayList<Object>();
        List<Object> panels = new ArrayList<Object>();
        List<Object> beans = new ArrayList<Object>();
        int matched = 0;
        int returned = 0;
        int hidden = 0;
        boolean truncated = false;
        for (String name : names) {
            if (Config.isBlank(name)) {
                continue;
            }
            BeanInfo info = describe(beanFactory, name, loader);
            if (info.spring) {
                if (!includeSpring) {
                    hidden++;
                    continue;
                }
            }
            if (!needle.isEmpty() && !matches(info, needle)) {
                continue;
            }
            matched++;
            if (returned >= boundedLimit) {
                truncated = true;
                continue;
            }
            Map<String, Object> entry = entry(info);
            if (info.isWindow()) {
                entry.put("open", Boolean.valueOf(isOpen(info, beanFactory)));
                windows.add(entry);
            } else if (info.isPanel()) {
                entry.put("open", Boolean.valueOf(isOpen(info, beanFactory)));
                panels.add(entry);
            } else {
                beans.add(entry);
            }
            returned++;
        }

        StringBuilder message = new StringBuilder();
        message.append("Found ").append(names.length).append(" Spring bean definition")
                .append(names.length == 1 ? "" : "s");
        if (hidden > 0) {
            message.append("; hid ").append(hidden).append(" Spring bean").append(hidden == 1 ? "" : "s");
        }
        if (!needle.isEmpty()) {
            message.append("; filter '").append(text).append("' matched ").append(matched);
        }
        message.append("; listing ").append(returned).append(" (").append(windows.size()).append(" window")
                .append(windows.size() == 1 ? "" : "s").append(", ").append(panels.size()).append(" panel")
                .append(panels.size() == 1 ? "" : "s").append(", ").append(beans.size()).append(" other bean")
                .append(beans.size() == 1 ? "" : "s").append(").");
        if (truncated) {
            message.append(" Raise limit to list more.");
        }

        out.put("found", Boolean.TRUE);
        out.put("springPresent", Boolean.TRUE);
        out.put("readable", Boolean.TRUE);
        out.put("message", message.toString());
        out.put("context", discovery.chosen.toMap(true));
        out.put("filter", text);
        out.put("limit", Integer.valueOf(boundedLimit));
        out.put("includeSpring", Boolean.valueOf(includeSpring));
        out.put("total", Integer.valueOf(names.length));
        out.put("matched", Integer.valueOf(matched));
        out.put("returned", Integer.valueOf(returned));
        out.put("truncated", Boolean.valueOf(truncated));
        out.put("springBeansHidden", Integer.valueOf(hidden));
        out.put("windows", windows);
        out.put("panels", panels);
        out.put("beans", beans);
        return out;
    }

    private static Map<String, Object> entry(BeanInfo info) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("name", info.name);
        m.put("type", info.type);
        m.put("scope", info.scope);
        if (info.lazy) {
            m.put("lazy", Boolean.TRUE);
        }
        if (info.abstractBean) {
            m.put("abstract", Boolean.TRUE);
        }
        return m;
    }

    private static boolean matches(BeanInfo info, String needle) {
        return info.name.toLowerCase(java.util.Locale.ROOT).contains(needle)
                || info.type.toLowerCase(java.util.Locale.ROOT).contains(needle);
    }

    private static BeanInfo describe(Object beanFactory, String name, ClassLoader loader) {
        Object definition = beanFactory == null ? null : invoke(beanFactory, "getBeanDefinition", name);
        String className = definition == null ? null : string(invoke(definition, "getBeanClassName"));
        String factoryBeanName = definition == null ? null : string(invoke(definition, "getFactoryBeanName"));
        String factoryMethodName = definition == null ? null : string(invoke(definition, "getFactoryMethodName"));
        String type = className;
        if (Config.isBlank(type) && beanFactory != null) {
            Object resolved = invoke(beanFactory, "getType", name);
            if (resolved instanceof Class) {
                type = ((Class<?>) resolved).getName();
            }
        }
        if (Config.isBlank(type)) {
            if (!Config.isBlank(factoryBeanName) && !Config.isBlank(factoryMethodName)) {
                type = factoryBeanName + "#" + factoryMethodName + "()";
            } else if (!Config.isBlank(factoryBeanName)) {
                type = factoryBeanName;
            } else {
                type = "unknown";
            }
        }
        String scope = definition == null ? "unknown" : scope(definition);
        boolean lazy = definition != null && bool(invoke(definition, "isLazyInit"));
        boolean abstractBean = definition != null && bool(invoke(definition, "isAbstract"));
        boolean spring = isSpring(name, className, type, factoryBeanName);
        Class<?> typeClass = loadClass(type, loader);
        return new BeanInfo(name, type, scope, factoryBeanName, abstractBean, lazy, spring, typeClass);
    }

    private static String scope(Object definition) {
        String scope = string(invoke(definition, "getScope"));
        if (!Config.isBlank(scope)) {
            return scope;
        }
        if (bool(invoke(definition, "isPrototype"))) {
            return "prototype";
        }
        if (bool(invoke(definition, "isSingleton"))) {
            return "singleton";
        }
        return "singleton";
    }

    private static boolean isSpring(String name, String className, String type, String factoryBeanName) {
        return name.startsWith(SPRING_PREFIX)
                || (className != null && className.startsWith(SPRING_PREFIX))
                || (type != null && type.startsWith(SPRING_PREFIX))
                || (factoryBeanName != null && factoryBeanName.startsWith(SPRING_PREFIX));
    }

    private static Object getBeanFactory(Object context) {
        Object factory = invoke(context, "getBeanFactory");
        if (factory == null) {
            factory = invoke(context, "getAutowireCapableBeanFactory");
        }
        return factory;
    }

    private static String[] beanDefinitionNames(Object context, Object beanFactory) {
        Object names = invoke(context, "getBeanDefinitionNames");
        if (!(names instanceof String[]) && beanFactory != null) {
            names = invoke(beanFactory, "getBeanDefinitionNames");
        }
        return names instanceof String[] ? (String[]) names : null;
    }

    /** Checks whether an already-created singleton instance is showing, without creating the bean. */
    private static boolean isOpen(BeanInfo info, Object beanFactory) {
        Object instance = beanFactory == null ? null : invoke(beanFactory, "getSingleton", info.name);
        if (instance instanceof Window) {
            return ((Window) instance).isShowing();
        }
        if (instance instanceof Component) {
            return ((Component) instance).isShowing();
        }
        return false;
    }

    private static ClassLoader classLoader(Object context) {
        ClassLoader loader = context.getClass().getClassLoader();
        if (loader == null) {
            loader = Thread.currentThread().getContextClassLoader();
        }
        if (loader == null) {
            loader = SpringBeans.class.getClassLoader();
        }
        return loader;
    }

    private static Class<?> loadClass(String name, ClassLoader loader) {
        if (Config.isBlank(name) || name.startsWith("[") || "unknown".equals(name)) {
            return null;
        }
        ClassLoader[] loaders = new ClassLoader[]{
                loader, Thread.currentThread().getContextClassLoader(), SpringBeans.class.getClassLoader()
        };
        for (ClassLoader cl : loaders) {
            if (cl == null) {
                continue;
            }
            try {
                return Class.forName(name, false, cl);
            } catch (ClassNotFoundException ignored) {
                // try the next loader
            } catch (LinkageError ignored) {
                return null;
            } catch (RuntimeException ignored) {
                return null;
            }
        }
        return null;
    }

    private static Object invoke(Object target, String method, Object... args) {
        if (target == null) {
            return null;
        }
        try {
            Method m = findMethod(target.getClass(), method, args.length);
            if (m == null) {
                return null;
            }
            try {
                m.setAccessible(true);
            } catch (RuntimeException ignored) {
                // public method of a public class works without it
            }
            return m.invoke(target, args);
        } catch (Exception ignored) {
            return null;
        } catch (LinkageError ignored) {
            return null;
        }
    }

    private static Method findMethod(Class<?> type, String name, int argCount) {
        try {
            for (Method method : type.getMethods()) {
                if (method.getName().equals(name) && method.getParameterTypes().length == argCount) {
                    return method;
                }
            }
        } catch (RuntimeException ignored) {
            // fall through
        } catch (LinkageError ignored) {
            // fall through
        }
        return null;
    }

    private static String string(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    private static boolean bool(Object value) {
        return value instanceof Boolean && ((Boolean) value).booleanValue();
    }
}
