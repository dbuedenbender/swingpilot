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
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.beans.factory.support.RootBeanDefinition;
import org.springframework.context.support.GenericApplicationContext;

import java.awt.Window;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** Error paths and validation of screen opening; successful opening is covered by {@link OpenScreenUiTest}. */
public class OpenScreenTest {

    private String savedCommand;

    @Before
    public void clearFixture() {
        SpringApp.clear();
        savedCommand = System.getProperty("sun.java.command");
    }

    @After
    public void restore() {
        SpringApp.clear();
        disposeWindows();
        if (savedCommand == null) {
            System.clearProperty("sun.java.command");
        } else {
            System.setProperty("sun.java.command", savedCommand);
        }
    }

    private static void disposeWindows() {
        for (Window window : Window.getWindows()) {
            if (window.isDisplayable()) {
                window.dispose();
            }
        }
    }

    private static SwingPilotException failure(String bean, String className) {
        try {
            OpenScreen.open(bean, className, 8, 5000);
            fail("expected opening to fail");
            return null;
        } catch (SwingPilotException e) {
            return e;
        }
    }

    private static GenericApplicationContext contextWith(String name, Class<?> type) {
        GenericApplicationContext context = (GenericApplicationContext) SpringApp.newContext("open-screen-test");
        DefaultListableBeanFactory factory = context.getBeanFactory();
        factory.registerBeanDefinition(name, new RootBeanDefinition(type.getName()));
        SpringApp.contextA = context;
        System.setProperty("sun.java.command", SpringApp.class.getName());
        return context;
    }

    @Test
    public void needsExactlyOneOfBeanAndClassName() {
        assertEquals(400, failure(null, null).status);
        assertEquals("BAD_REQUEST", failure(null, null).code);
        assertEquals("BAD_REQUEST", failure(" ", "  ").code);
        SwingPilotException both = failure("customerFrame", SpringApp.CustomerFrame.class.getName());
        assertEquals(400, both.status);
        assertEquals("BAD_REQUEST", both.code);
        assertTrue(both.getMessage(), both.getMessage().contains("either"));
    }

    @Test
    public void classWithoutSpringUsesNoArgConstructorAndNamesRequiredParameters() {
        SwingPilotException missing = failure(null, "no.such.Screen");
        assertEquals(404, missing.status);
        assertEquals("NODE_NOT_FOUND", missing.code);
        assertTrue(missing.getMessage(), missing.getMessage().contains("no.such.Screen"));

        SwingPilotException params = failure(null, SpringApp.ParamPanel.class.getName());
        assertEquals(400, params.status);
        assertEquals("UNSUPPORTED_NODE", params.code);
        assertTrue(params.getMessage(), params.getMessage().contains("no constructor without parameters"));
        assertTrue(params.getMessage(), params.getMessage().contains(SpringApp.ParamPanel.class.getName()));
        assertTrue(params.getMessage(), params.getMessage().contains("java.lang.String"));
        assertTrue(params.getMessage(), params.getMessage().contains("int"));
        assertEquals(0, SpringApp.ScreenFrame.created);
        assertEquals(0, SpringApp.ScreenPanel.created);
    }

    @Test
    public void unsuitableAbstractAndNonScreenClassesFailClearlyWithoutAWindow() {
        SwingPilotException notScreen = failure(null, SpringApp.CustomerService.class.getName());
        assertEquals(400, notScreen.status);
        assertEquals("UNSUPPORTED_NODE", notScreen.code);
        assertTrue(notScreen.getMessage(), notScreen.getMessage().contains("not a window"));
        assertTrue(notScreen.getMessage(), notScreen.getMessage().contains("CustomerService"));

        SwingPilotException plain = failure(null, "java.lang.String");
        assertEquals(400, plain.status);
        assertEquals("UNSUPPORTED_NODE", plain.code);
        assertTrue(plain.getMessage(), plain.getMessage().contains("not a window"));

        SwingPilotException abstractClass = failure(null, "javax.swing.JComponent");
        assertEquals(400, abstractClass.status);
        assertEquals("UNSUPPORTED_NODE", abstractClass.code);
        assertTrue(abstractClass.getMessage(), abstractClass.getMessage().contains("abstract"));
        assertEquals(0, showingWindows());
    }

    @Test
    public void springBeanWithoutContextExplainsHowToUseAClass() {
        SwingPilotException noContext = failure("customerFrame", null);
        assertEquals(404, noContext.status);
        assertEquals("NODE_NOT_FOUND", noContext.code);
        assertTrue(noContext.getMessage(),
                noContext.getMessage().contains("Cannot open Spring bean 'customerFrame'"));
        assertTrue(noContext.getMessage(), noContext.getMessage().contains("className"));
        assertEquals(0, showingWindows());
    }

    @Test
    public void springRejectsUnknownAndNonScreenBeansBeforeCreatingThem() {
        GenericApplicationContext context = contextWith("customerService", SpringApp.CustomerService.class);
        DefaultListableBeanFactory factory = context.getBeanFactory();
        factory.registerBeanDefinition("customerFrame",
                new RootBeanDefinition(SpringApp.CustomerFrame.class.getName()).setLazyInit(true));
        factory.registerBeanDefinition("abstractFrame",
                new RootBeanDefinition(SpringApp.CustomerFrame.class.getName()).setAbstract(true));

        SwingPilotException unknown = failure("doesNotExist", null);
        assertEquals(404, unknown.status);
        assertEquals("NODE_NOT_FOUND", unknown.code);
        assertTrue(unknown.getMessage(), unknown.getMessage().contains("doesNotExist"));
        assertTrue(unknown.getMessage(), unknown.getMessage().contains("swing_spring_beans"));

        SwingPilotException service = failure("customerService", null);
        assertEquals(400, service.status);
        assertEquals("UNSUPPORTED_NODE", service.code);
        assertTrue(service.getMessage(), service.getMessage().contains("not a window"));
        assertTrue(service.getMessage(), service.getMessage().contains("CustomerService"));

        SwingPilotException abstractBean = failure("abstractFrame", null);
        assertEquals(400, abstractBean.status);
        assertEquals("UNSUPPORTED_NODE", abstractBean.code);
        assertTrue(abstractBean.getMessage(), abstractBean.getMessage().contains("abstract"));

        assertEquals("getBean must not be called for rejected beans", 0, factory.getBeanCalls);
        assertEquals(0, factory.createdBeans);
        assertEquals(0, showingWindows());
    }

    @Test
    public void springCreationFailureIsReportedClearly() {
        contextWith("paramPanel", SpringApp.ParamPanel.class);
        SwingPilotException failed = failure("paramPanel", null);
        assertEquals(409, failed.status);
        assertEquals("ACTION_FAILED", failed.code);
        assertTrue(failed.getMessage(), failed.getMessage().contains("paramPanel"));
        assertEquals(0, showingWindows());
    }

    private static int showingWindows() {
        int count = 0;
        for (Window window : Window.getWindows()) {
            if (window.isShowing()) {
                count++;
            }
        }
        return count;
    }
}
