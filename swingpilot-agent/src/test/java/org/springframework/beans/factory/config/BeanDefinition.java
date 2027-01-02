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
package org.springframework.beans.factory.config;

/**
 * Test-only stand-in for Spring's BeanDefinition with the metadata methods used by {@code SpringBeans}. The
 * property value methods of the real interface are deliberately absent here; see
 * {@link org.springframework.beans.factory.support.RootBeanDefinition#getPropertyValues()}.
 */
public interface BeanDefinition {

    String getBeanClassName();

    String getScope();

    boolean isSingleton();

    boolean isPrototype();

    boolean isAbstract();

    boolean isLazyInit();

    String getFactoryBeanName();

    String getFactoryMethodName();
}
