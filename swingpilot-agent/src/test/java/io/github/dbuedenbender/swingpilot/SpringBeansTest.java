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

import io.github.dbuedenbender.swingpilot.internal.Json;
import io.github.dbuedenbender.swingpilot.springtest.SpringApp;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.beans.factory.support.RootBeanDefinition;
import org.springframework.context.support.GenericApplicationContext;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** Spring bean listing from definitions only: categories, open state, filter, limit, hiding and no creation. */
public class SpringBeansTest {

    @Before
    public void clearFixture() {
        SpringApp.clear();
    }

    @After
    public void cleanUp() {
        SpringApp.clear();
    }

    private static SpringContexts.Result discover(final int maxDepth, final int maxObjects) {
        final SpringContexts.Result[] out = new SpringContexts.Result[1];
        SpringApp.onStack(new Runnable() {
            @Override
            public void run() {
                out[0] = SpringContexts.find(maxDepth, maxObjects);
            }
        });
        return out[0];
    }

    private static Map<String, Object> list(final String filter, final int limit, final boolean includeSpring) {
        final AtomicReference<Map<String, Object>> out = new AtomicReference<Map<String, Object>>();
        SpringApp.onStack(new Runnable() {
            @Override
            public void run() {
                out.set(SpringBeans.list(filter, limit, includeSpring, 8, 5000));
            }
        });
        return out.get();
    }

    private static GenericApplicationContext generic(Object context) {
        return (GenericApplicationContext) context;
    }

    private static RootBeanDefinition bean(Class<?> type) {
        return new RootBeanDefinition(type.getName());
    }

    private static Map<?, ?> entry(List<?> list, String name) {
        for (Object item : list) {
            Map<?, ?> map = (Map<?, ?>) item;
            if (name.equals(map.get("name"))) {
                return map;
            }
        }
        return null;
    }

    private static Map<String, Object> withBeans() {
        GenericApplicationContext context = generic(SpringApp.newContext("beans-demo"));
        DefaultListableBeanFactory factory = context.getBeanFactory();
        factory.registerBeanDefinition("customerFrame",
                bean(SpringApp.CustomerFrame.class).setLazyInit(true));
        factory.registerBeanDefinition("customerPanel", bean(SpringApp.CustomerPanel.class));
        factory.registerBeanDefinition("customerService", bean(SpringApp.CustomerService.class));
        factory.registerBeanDefinition("prototypeService", bean(SpringApp.CustomerService.class).setPrototype(true));
        factory.registerBeanDefinition("requestService", bean(SpringApp.CustomerService.class).setScope("request"));
        factory.registerBeanDefinition("lazyService",
                bean(SpringApp.LazyService.class).setLazyInit(true));
        factory.registerBeanDefinition("factoryFrame",
                new RootBeanDefinition(null).setFactory("customerConfig", "customerFrame"));
        factory.registerResolvedType("factoryFrame", SpringApp.CustomerFrame.class);
        factory.registerBeanDefinition("org.springframework.context.annotation.internalConfiguration",
                bean(SpringApp.CustomerService.class));
        factory.registerBeanDefinition("environment",
                new RootBeanDefinition("org.springframework.core.env.StandardEnvironment"));
        SpringApp.contextA = context;
        return null;
    }

    @Test
    public void listsDefinitionsInCategoriesWithoutCreatingBeansOrLeakingPropertyValues() {
        withBeans();
        DefaultListableBeanFactory factory = generic(SpringApp.contextA).getBeanFactory();
        factory.registerSingleton("customerPanel", new SpringApp.CustomerPanel());
        Map<String, Object> result = list("", 200, false);

        assertEquals(Boolean.TRUE, result.get("found"));
        assertEquals(Boolean.TRUE, result.get("springPresent"));
        assertEquals(Boolean.TRUE, result.get("readable"));
        assertEquals(9, result.get("total"));
        assertEquals(7, result.get("matched"));
        assertEquals(7, result.get("returned"));
        assertEquals(2, result.get("springBeansHidden"));
        assertEquals(Boolean.FALSE, result.get("truncated"));
        assertNotNull(result.get("context"));

        List<?> windows = (List<?>) result.get("windows");
        List<?> panels = (List<?>) result.get("panels");
        List<?> beans = (List<?>) result.get("beans");
        assertEquals(2, windows.size());
        assertEquals(1, panels.size());
        assertEquals(4, beans.size());

        Map<?, ?> frame = entry(windows, "customerFrame");
        assertNotNull(frame);
        assertEquals(SpringApp.CustomerFrame.class.getName(), frame.get("type"));
        assertEquals("singleton", frame.get("scope"));
        assertEquals(Boolean.TRUE, frame.get("lazy"));
        assertEquals(Boolean.FALSE, frame.get("open"));
        Map<?, ?> factoryFrame = entry(windows, "factoryFrame");
        assertNotNull(factoryFrame);
        assertEquals(SpringApp.CustomerFrame.class.getName(), factoryFrame.get("type"));
        assertEquals("singleton", factoryFrame.get("scope"));
        assertEquals(Boolean.FALSE, factoryFrame.get("open"));

        Map<?, ?> panel = entry(panels, "customerPanel");
        assertNotNull(panel);
        assertEquals(SpringApp.CustomerPanel.class.getName(), panel.get("type"));
        assertEquals("singleton", panel.get("scope"));
        assertEquals(Boolean.FALSE, panel.get("open"));

        assertEquals("singleton", entry(beans, "customerService").get("scope"));
        assertEquals("prototype", entry(beans, "prototypeService").get("scope"));
        assertEquals("request", entry(beans, "requestService").get("scope"));
        assertEquals("singleton", entry(beans, "lazyService").get("scope"));
        assertEquals(Boolean.TRUE, entry(beans, "lazyService").get("lazy"));
        assertFalse("other beans have no open flag", entry(beans, "customerService").containsKey("open"));
        assertFalse("other beans have no lazy flag when lazy is false",
                entry(beans, "customerService").containsKey("lazy"));

        assertEquals("getBean must not be called", 0, factory.getBeanCalls);
        assertEquals("no bean was created", 0, factory.createdBeans);
        assertEquals("lazy service was not constructed", 0, SpringApp.LazyService.created);

        String json = Json.write(result);
        assertFalse("password property leaked", json.contains("top-secret-password"));
        assertFalse("property map leaked", json.contains("s3cret!"));
        assertFalse("property key leaked", json.contains("\"password\""));
    }

    @Test
    public void filterMatchesNameOrTypeAndLimitAppliesAcrossCategories() {
        withBeans();
        Map<String, Object> byName = list("prototypeService", 200, false);
        assertEquals(1, byName.get("matched"));
        assertEquals(1, ((List<?>) byName.get("beans")).size());
        assertEquals("prototypeService", ((Map<?, ?>) ((List<?>) byName.get("beans")).get(0)).get("name"));

        Map<String, Object> byType = list("CustomerService", 200, false);
        assertEquals(3, byType.get("matched"));
        assertEquals(3, ((List<?>) byType.get("beans")).size());

        Map<String, Object> byWindowType = list("CUSTOMERFRAME", 200, false);
        assertEquals(2, byWindowType.get("matched"));
        assertEquals(2, ((List<?>) byWindowType.get("windows")).size());

        Map<String, Object> limited = list("", 2, false);
        assertEquals(7, limited.get("matched"));
        assertEquals(2, limited.get("returned"));
        assertEquals(Boolean.TRUE, limited.get("truncated"));
        assertEquals(1, ((List<?>) limited.get("windows")).size());
        assertEquals(1, ((List<?>) limited.get("panels")).size());
        assertTrue(((List<?>) limited.get("beans")).isEmpty());

        Map<String, Object> noMatch = list("does-not-exist", 200, false);
        assertEquals(0, noMatch.get("matched"));
        assertEquals(0, noMatch.get("returned"));
        assertEquals(Boolean.FALSE, noMatch.get("truncated"));
        assertTrue(((List<?>) noMatch.get("windows")).isEmpty());

        Map<String, Object> clamped = list("", 0, false);
        assertEquals(1, clamped.get("limit"));
        assertEquals(1, clamped.get("returned"));
    }

    @Test
    public void springBeansAreHiddenByDefaultAndShownOnRequest() {
        withBeans();
        Map<String, Object> hidden = list("", 200, false);
        for (Object group : new Object[]{hidden.get("windows"), hidden.get("panels"), hidden.get("beans")}) {
            for (Object item : (List<?>) group) {
                assertFalse(String.valueOf(((Map<?, ?>) item).get("name")).startsWith("org.springframework."));
                assertFalse(String.valueOf(((Map<?, ?>) item).get("type")).startsWith("org.springframework."));
            }
        }
        assertEquals(2, hidden.get("springBeansHidden"));

        Map<String, Object> shown = list("springframework", 200, true);
        assertEquals(0, shown.get("springBeansHidden"));
        assertEquals(2, shown.get("matched"));
        List<?> beans = (List<?>) shown.get("beans");
        assertNotNull(entry(beans, "environment"));
        assertNotNull(entry(beans, "org.springframework.context.annotation.internalConfiguration"));
        assertEquals(Boolean.TRUE, shown.get("includeSpring"));
    }

    @Test
    public void withoutSpringOrContextTheAnswerIsClearAndHasNoError() {
        SpringApp.contextA = SpringApp.newContext("hidden-by-loader");
        ClassLoader hiding = new ClassLoader(SpringBeansTest.class.getClassLoader()) {
            @Override
            public Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
                if (name.startsWith("org.springframework.")) {
                    throw new ClassNotFoundException(name);
                }
                return super.loadClass(name, resolve);
            }
        };
        SpringContexts.Result noSpringDiscovery = SpringContexts.find(hiding, 8, 5000);
        final Map<String, Object> noSpring = SpringBeans.list(noSpringDiscovery, "", 200, false);
        assertEquals(Boolean.FALSE, noSpring.get("found"));
        assertEquals(Boolean.FALSE, noSpring.get("springPresent"));
        assertEquals(Boolean.FALSE, noSpring.get("readable"));
        assertTrue(String.valueOf(noSpring.get("message")).contains("No Spring"));
        assertFalse(noSpring.containsKey("error"));
        assertFalse(noSpring.containsKey("code"));
        assertEquals(0, noSpring.get("total"));
        assertTrue(((List<?>) noSpring.get("windows")).isEmpty());
        assertTrue(((List<?>) noSpring.get("panels")).isEmpty());
        assertTrue(((List<?>) noSpring.get("beans")).isEmpty());

        SpringApp.clear();
        Map<String, Object> noContext = list("", 200, false);
        assertEquals(Boolean.FALSE, noContext.get("found"));
        assertEquals(Boolean.TRUE, noContext.get("springPresent"));
        assertTrue(String.valueOf(noContext.get("message")).contains("no ApplicationContext"));
        assertFalse(noContext.containsKey("error"));
        assertFalse(noContext.containsKey("code"));
        assertTrue(((List<?>) noContext.get("windows")).isEmpty());
    }

    @Test
    public void contextWithoutBeanDefinitionAccessAnswersClearly() {
        SpringApp.contextA = new SpringContextsOnlyContext();
        Map<String, Object> result = list("", 200, false);
        assertEquals(Boolean.TRUE, result.get("found"));
        assertEquals(Boolean.FALSE, result.get("readable"));
        assertTrue(String.valueOf(result.get("message")).contains("does not expose bean definitions"));
        assertTrue(((List<?>) result.get("windows")).isEmpty());
        assertFalse(result.containsKey("error"));
    }

    private static final class SpringContextsOnlyContext
            implements org.springframework.context.ApplicationContext {
        @Override
        public String getId() {
            return "no-definitions";
        }

        @Override
        public boolean isActive() {
            return true;
        }
    }
}
