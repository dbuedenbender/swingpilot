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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** The read operation and /spring/beans endpoint of the Spring bean listing. */
public class SpringBeansEndpointTest {

    private String savedCommand;

    @Before
    public void clearFixture() {
        SpringApp.clear();
        savedCommand = System.getProperty("sun.java.command");
    }

    @After
    public void restore() {
        SwingPilotServer.stop();
        SpringApp.clear();
        if (savedCommand == null) {
            System.clearProperty("sun.java.command");
        } else {
            System.setProperty("sun.java.command", savedCommand);
        }
    }

    @Test
    public void withoutContextTheEndpointAnswersClearlyAndWithoutError() throws Exception {
        SwingPilotServer.start(0, "none");
        for (String path : new String[]{"/exec?op=springBeans", "/spring/beans"}) {
            RawHttp r = RawHttp.get(path);
            assertEquals(r.toString(), 200, r.status);
            Map<?, ?> body = (Map<?, ?>) Json.parse(r.body);
            assertEquals(Boolean.FALSE, body.get("found"));
            assertEquals(Boolean.FALSE, body.get("readable"));
            assertEquals(0, ((Number) body.get("total")).intValue());
            assertTrue(String.valueOf(body.get("message")).length() > 10);
            assertFalse("no error field", body.containsKey("error"));
            assertFalse("no error code", body.containsKey("code"));
            assertTrue(((List<?>) body.get("windows")).isEmpty());
            assertTrue(((List<?>) body.get("panels")).isEmpty());
            assertTrue(((List<?>) body.get("beans")).isEmpty());
        }
    }

    @Test
    public void operationListsBeansWithFilterLimitAndHiddenSpringBeans() throws Exception {
        SwingPilotServer.start(0, "none");
        System.setProperty("sun.java.command", SpringApp.class.getName());
        GenericApplicationContext context = (GenericApplicationContext) SpringApp.newContext("endpoint-beans");
        DefaultListableBeanFactory factory = context.getBeanFactory();
        factory.registerBeanDefinition("customerFrame",
                new RootBeanDefinition(SpringApp.CustomerFrame.class.getName()).setLazyInit(true));
        factory.registerBeanDefinition("customerPanel",
                new RootBeanDefinition(SpringApp.CustomerPanel.class.getName()));
        factory.registerBeanDefinition("customerService",
                new RootBeanDefinition(SpringApp.CustomerService.class.getName()));
        factory.registerBeanDefinition("lazyService",
                new RootBeanDefinition(SpringApp.LazyService.class.getName()).setLazyInit(true));
        factory.registerBeanDefinition("org.springframework.context.annotation.internalConfiguration",
                new RootBeanDefinition(SpringApp.CustomerService.class.getName()));
        SpringApp.contextA = context;

        RawHttp filtered = RawHttp.get("/exec?op=springBeans&filter=customer&limit=1");
        assertEquals(filtered.toString(), 200, filtered.status);
        Map<?, ?> body = (Map<?, ?>) Json.parse(filtered.body);
        assertEquals(Boolean.TRUE, body.get("found"));
        assertEquals(Boolean.TRUE, body.get("readable"));
        assertEquals(5, ((Number) body.get("total")).intValue());
        assertEquals(3, ((Number) body.get("matched")).intValue());
        assertEquals(1, ((Number) body.get("returned")).intValue());
        assertEquals(1, ((Number) body.get("springBeansHidden")).intValue());
        assertEquals(Boolean.TRUE, body.get("truncated"));
        assertEquals("customer", body.get("filter"));
        assertEquals(1, ((List<?>) body.get("windows")).size());
        Map<?, ?> window = (Map<?, ?>) ((List<?>) body.get("windows")).get(0);
        assertEquals("customerFrame", window.get("name"));
        assertEquals("singleton", window.get("scope"));
        assertEquals(Boolean.FALSE, window.get("open"));
        assertTrue(((List<?>) body.get("panels")).isEmpty());

        RawHttp direct = RawHttp.get("/spring/beans?includeSpring=true&limit=50");
        Map<?, ?> all = (Map<?, ?>) Json.parse(direct.body);
        assertEquals(Boolean.TRUE, all.get("found"));
        assertEquals(0, ((Number) all.get("springBeansHidden")).intValue());
        assertEquals(5, ((Number) all.get("returned")).intValue());
        assertEquals(Boolean.FALSE, all.get("truncated"));
        assertFalse(filtered.body.contains("top-secret-password"));
        assertFalse(filtered.body.contains("s3cret!"));
        assertFalse(direct.body.contains("top-secret-password"));
        assertEquals(0, factory.getBeanCalls);
        assertEquals(0, factory.createdBeans);
        assertEquals(0, SpringApp.LazyService.created);

        assertTrue(RawHttp.get("/exec?op=springBeans&limit=deep").hasCode("INVALID_NUMBER"));
        assertTrue(RawHttp.get("/spring/beans?includeSpring=yes").hasCode("INVALID_VALUE"));
    }

    @Test
    public void readOperationIsListedInOperations() throws Exception {
        SwingPilotServer.start(0, "none");
        Map<?, ?> body = (Map<?, ?>) Json.parse(RawHttp.get("/operations").body);
        assertTrue(((List<?>) body.get("read")).contains("springBeans"));
        assertFalse(((List<?>) body.get("write")).contains("springBeans"));
    }
}
