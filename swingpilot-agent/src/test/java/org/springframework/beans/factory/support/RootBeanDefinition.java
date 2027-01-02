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

import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.beans.factory.config.BeanDefinition;

/** Test-only concrete bean definition holding metadata and a secret property map that must never be read. */
public class RootBeanDefinition implements BeanDefinition {

    private final String beanClassName;
    private String scope;
    private boolean singleton = true;
    private boolean prototype;
    private boolean abstractBean;
    private boolean lazy;
    private String factoryBeanName;
    private String factoryMethodName;
    private final Map<String, Object> propertyValues = new LinkedHashMap<String, Object>();

    public RootBeanDefinition(String beanClassName) {
        this.beanClassName = beanClassName;
        propertyValues.put("password", "top-secret-password");
        propertyValues.put("db.password", "s3cret!");
    }

    public RootBeanDefinition setScope(String value) {
        this.scope = value;
        return this;
    }

    public RootBeanDefinition setPrototype(boolean value) {
        this.prototype = value;
        this.singleton = !value;
        return this;
    }

    public RootBeanDefinition setFactory(String beanName, String methodName) {
        this.factoryBeanName = beanName;
        this.factoryMethodName = methodName;
        return this;
    }

    public RootBeanDefinition setAbstract(boolean value) {
        this.abstractBean = value;
        return this;
    }

    public RootBeanDefinition setLazyInit(boolean value) {
        this.lazy = value;
        return this;
    }

    /** Present only to prove that the bean listing does not read property values. */
    public Map<String, Object> getPropertyValues() {
        return propertyValues;
    }

    @Override
    public String getBeanClassName() {
        return beanClassName;
    }

    @Override
    public String getScope() {
        return scope;
    }

    @Override
    public boolean isSingleton() {
        return singleton;
    }

    @Override
    public boolean isPrototype() {
        return prototype;
    }

    @Override
    public boolean isAbstract() {
        return abstractBean;
    }

    @Override
    public boolean isLazyInit() {
        return lazy;
    }

    @Override
    public String getFactoryBeanName() {
        return factoryBeanName;
    }

    @Override
    public String getFactoryMethodName() {
        return factoryMethodName;
    }
}
