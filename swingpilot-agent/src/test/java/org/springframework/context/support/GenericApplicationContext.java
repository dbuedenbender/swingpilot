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
package org.springframework.context.support;

import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.context.ApplicationContext;

/** Test-only stand-in for a concrete Spring context; see {@link ApplicationContext}. */
public class GenericApplicationContext implements ApplicationContext {

    private final String id;
    private final DefaultListableBeanFactory beanFactory = new DefaultListableBeanFactory();
    private volatile boolean active = true;

    public GenericApplicationContext(String id) {
        this.id = id;
    }

    @Override
    public String getId() {
        return id;
    }

    @Override
    public boolean isActive() {
        return active;
    }

    public String[] getBeanDefinitionNames() {
        return beanFactory.getBeanDefinitionNames();
    }

    public DefaultListableBeanFactory getBeanFactory() {
        return beanFactory;
    }

    public boolean containsBean(String name) {
        return beanFactory.containsBean(name);
    }

    public Object getBean(String name) {
        return beanFactory.getBean(name);
    }

    public Class<?> getType(String name) {
        return beanFactory.getType(name);
    }

    public void close() {
        active = false;
    }
}
