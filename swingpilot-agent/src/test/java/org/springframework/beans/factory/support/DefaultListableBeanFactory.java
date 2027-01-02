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
package org.springframework.beans.factory.support;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.config.BeanDefinition;

/**
 * Test-only bean factory: exposes definitions, types and already-created singletons; count-guards any attempt to
 * create a bean through {@code getBean}.
 */
public class DefaultListableBeanFactory {

    private final Map<String, BeanDefinition> definitions = new LinkedHashMap<String, BeanDefinition>();
    private final Map<String, Object> singletons = new LinkedHashMap<String, Object>();
    private final Map<String, Class<?>> resolvedTypes = new LinkedHashMap<String, Class<?>>();
    public int getBeanCalls;
    public int createdBeans;

    public void registerBeanDefinition(String name, BeanDefinition definition) {
        definitions.put(name, definition);
    }

    public void registerSingleton(String name, Object instance) {
        singletons.put(name, instance);
    }

    public void registerResolvedType(String name, Class<?> type) {
        resolvedTypes.put(name, type);
    }

    public BeanDefinition getBeanDefinition(String name) {
        return definitions.get(name);
    }

    public String[] getBeanDefinitionNames() {
        return definitions.keySet().toArray(new String[definitions.size()]);
    }

    public Class<?> getType(String name) {
        BeanDefinition definition = definitions.get(name);
        if (definition != null && definition.getBeanClassName() != null) {
            try {
                return Class.forName(definition.getBeanClassName(), false,
                        Thread.currentThread().getContextClassLoader());
            } catch (ClassNotFoundException e) {
                return null;
            }
        }
        return resolvedTypes.get(name);
    }

    public String[] getSingletonNames() {
        return singletons.keySet().toArray(new String[singletons.size()]);
    }

    public Object getSingleton(String name) {
        return singletons.get(name);
    }

    public boolean containsBean(String name) {
        return definitions.containsKey(name) || singletons.containsKey(name);
    }

    /** Creates a bean on demand for the open-screen tests; the bean listing tests assert that this is not called. */
    public Object getBean(String name) {
        getBeanCalls++;
        if (singletons.containsKey(name)) {
            return singletons.get(name);
        }
        BeanDefinition definition = definitions.get(name);
        if (definition == null || definition.getBeanClassName() == null) {
            throw new IllegalArgumentException("No bean named '" + name + "' is defined");
        }
        try {
            Class<?> type = Class.forName(definition.getBeanClassName(), true,
                    Thread.currentThread().getContextClassLoader());
            java.lang.reflect.Constructor<?> constructor = type.getDeclaredConstructor();
            constructor.setAccessible(true);
            Object instance = constructor.newInstance();
            createdBeans++;
            if (!definition.isPrototype()) {
                singletons.put(name, instance);
            }
            return instance;
        } catch (Exception e) {
            throw new IllegalStateException("Could not create bean '" + name + "': " + e, e);
        }
    }

    public List<String> definitions() {
        return new ArrayList<String>(definitions.keySet());
    }
}
