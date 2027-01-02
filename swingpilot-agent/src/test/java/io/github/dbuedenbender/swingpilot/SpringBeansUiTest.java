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

import io.github.dbuedenbender.swingpilot.springtest.SpringApp;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.beans.factory.support.RootBeanDefinition;
import org.springframework.context.support.GenericApplicationContext;

import java.awt.EventQueue;
import java.awt.GraphicsEnvironment;
import java.awt.BorderLayout;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assume.assumeFalse;

/** Open state of Spring window and panel beans that are showing on screen. */
@Category(UiTest.class)
public class SpringBeansUiTest {

    private SpringApp.CustomerFrame frame;

    @Before
    public void clearFixture() {
        assumeFalse("needs a display; run with -Dtest.headless=false", GraphicsEnvironment.isHeadless());
        SpringApp.clear();
    }

    @After
    public void closeWindow() throws Exception {
        SpringApp.clear();
        if (frame != null) {
            EventQueue.invokeAndWait(new Runnable() {
                @Override
                public void run() {
                    frame.dispose();
                }
            });
            frame = null;
        }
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

    @Test
    public void showingWindowAndPanelBeansAreMarkedOpenAndClosedOnesAreNot() throws Exception {
        final GenericApplicationContext context = (GenericApplicationContext) SpringApp.newContext("open-demo");
        final DefaultListableBeanFactory factory = context.getBeanFactory();
        factory.registerBeanDefinition("customerFrame", new RootBeanDefinition(SpringApp.CustomerFrame.class.getName()));
        factory.registerBeanDefinition("customerPanel", new RootBeanDefinition(SpringApp.CustomerPanel.class.getName()));
        factory.registerBeanDefinition("otherFrame", new RootBeanDefinition(SpringApp.CustomerFrame.class.getName()));
        factory.registerBeanDefinition("lazyPanel", new RootBeanDefinition(SpringApp.CustomerPanel.class.getName())
                .setLazyInit(true));
        SpringApp.contextA = context;
        final AtomicReference<Map<String, Object>> out = new AtomicReference<Map<String, Object>>();

        EventQueue.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                frame = new SpringApp.CustomerFrame();
                SpringApp.CustomerPanel panel = new SpringApp.CustomerPanel();
                frame.add(panel, BorderLayout.CENTER);
                factory.registerSingleton("customerFrame", frame);
                factory.registerSingleton("customerPanel", panel);
                frame.setVisible(true);
                SpringApp.onStack(new Runnable() {
                    @Override
                    public void run() {
                        out.set(SpringBeans.list("", 200, false, 8, 5000));
                    }
                });
            }
        });
        Map<String, Object> result = out.get();
        assertEquals(Boolean.TRUE, result.get("found"));
        List<?> windows = (List<?>) result.get("windows");
        List<?> panels = (List<?>) result.get("panels");
        assertEquals(Boolean.TRUE, entry(windows, "customerFrame").get("open"));
        assertEquals(Boolean.FALSE, entry(windows, "otherFrame").get("open"));
        assertEquals(Boolean.TRUE, entry(panels, "customerPanel").get("open"));
        assertEquals(Boolean.FALSE, entry(panels, "lazyPanel").get("open"));
        assertNotNull(entry(panels, "lazyPanel"));
        assertEquals(0, factory.getBeanCalls);
        assertEquals(0, factory.createdBeans);

        EventQueue.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                frame.dispose();
                frame = null;
                SpringApp.onStack(new Runnable() {
                    @Override
                    public void run() {
                        out.set(SpringBeans.list("", 200, false, 8, 5000));
                    }
                });
            }
        });
        Map<String, Object> afterClose = out.get();
        assertEquals(Boolean.FALSE,
                entry((List<?>) afterClose.get("windows"), "customerFrame").get("open"));
        assertEquals(Boolean.FALSE,
                entry((List<?>) afterClose.get("panels"), "customerPanel").get("open"));
        assertEquals(0, factory.getBeanCalls);
        assertEquals(0, factory.createdBeans);
    }
}
