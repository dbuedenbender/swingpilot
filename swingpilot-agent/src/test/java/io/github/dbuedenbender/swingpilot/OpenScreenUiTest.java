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
import org.junit.Rule;
import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.junit.rules.TemporaryFolder;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.beans.factory.support.RootBeanDefinition;
import org.springframework.context.support.GenericApplicationContext;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Container;
import java.awt.EventQueue;
import java.awt.GraphicsEnvironment;
import java.awt.Window;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import javax.swing.JFrame;
import javax.swing.JPanel;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeFalse;

/** Opening windows and panels, with and without Spring, on the event thread and without creating twice. */
@Category(UiTest.class)
public class OpenScreenUiTest {

    @Rule
    public TemporaryFolder temp = new TemporaryFolder();

    private String savedCommand;
    private final List<Window> before = new ArrayList<Window>();

    @Before
    public void setUp() {
        assumeFalse("needs a display; run with -Dtest.headless=false", GraphicsEnvironment.isHeadless());
        before.clear();
        for (Window window : Window.getWindows()) {
            before.add(window);
        }
        savedCommand = System.getProperty("sun.java.command");
        SpringApp.clear();
        DenyList.setDenyPatterns(Collections.<String>emptyList());
    }

    @After
    public void tearDown() throws Exception {
        SpringApp.clear();
        DenyList.setDenyPatterns(Collections.<String>emptyList());
        final List<Window> extra = new ArrayList<Window>();
        for (Window window : Window.getWindows()) {
            if (!containsIdentity(before, window)) {
                extra.add(window);
            }
        }
        EventQueue.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                for (Window window : extra) {
                    window.dispose();
                }
            }
        });
        if (savedCommand == null) {
            System.clearProperty("sun.java.command");
        } else {
            System.setProperty("sun.java.command", savedCommand);
        }
    }

    private static boolean containsIdentity(List<Window> windows, Window target) {
        for (Window window : windows) {
            if (window == target) {
                return true;
            }
        }
        return false;
    }

    private static Map<String, Object> open(String bean, String className) {
        return OpenScreen.open(bean, className, 8, 5000);
    }

    private static Map<?, ?> map(Object value) {
        return (Map<?, ?>) value;
    }

    private static Window showingByUid(String uid) {
        for (Window window : Window.getWindows()) {
            if (window.isShowing() && uid.equals(windowUid(window))) {
                return window;
            }
        }
        return null;
    }

    private static String windowUid(Window window) {
        return ComponentRegistry.uid(window);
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

    private static Component findByName(Component root, String name) {
        if (root == null) {
            return null;
        }
        if (name.equals(root.getName())) {
            return root;
        }
        if (root instanceof Container) {
            for (Component child : ((Container) root).getComponents()) {
                Component found = findByName(child, name);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    @Test
    public void opensAndReusesAClassWindowAndPanelWithoutSpring() {
        Map<String, Object> windowResult = open(null, SpringApp.ScreenFrame.class.getName());
        assertEquals("done", windowResult.get("status"));
        assertEquals(Boolean.TRUE, windowResult.get("created"));
        assertEquals(Boolean.FALSE, windowResult.get("reused"));
        assertEquals("class", windowResult.get("source"));
        assertEquals(SpringApp.ScreenFrame.class.getName(), windowResult.get("className"));
        String windowUid = String.valueOf(windowResult.get("uid"));
        Map<?, ?> windowMap = map(windowResult.get("window"));
        assertEquals(windowUid, windowMap.get("uid"));
        assertEquals("Opened Screen", windowMap.get("title"));
        Window shownWindow = showingByUid(windowUid);
        assertNotNull("window is showing with the returned uid", shownWindow);
        assertEquals(SpringApp.ScreenFrame.class.getName(), shownWindow.getClass().getName());
        assertEquals(1, SpringApp.ScreenFrame.created);
        assertTrue("constructor ran on the event thread", SpringApp.ScreenFrame.createdOnEdt);

        Map<String, Object> again = open(null, SpringApp.ScreenFrame.class.getName());
        assertEquals(Boolean.FALSE, again.get("created"));
        assertEquals(Boolean.TRUE, again.get("reused"));
        assertEquals(windowUid, again.get("uid"));
        assertEquals(1, SpringApp.ScreenFrame.created);
        assertEquals(1, countShowing(SpringApp.ScreenFrame.class));

        Map<String, Object> panelResult = open(null, SpringApp.ScreenPanel.class.getName());
        assertEquals(Boolean.TRUE, panelResult.get("created"));
        assertEquals("class", panelResult.get("source"));
        String panelWindowUid = String.valueOf(panelResult.get("uid"));
        Map<?, ?> panelWindow = map(panelResult.get("window"));
        assertEquals(panelWindowUid, panelWindow.get("uid"));
        assertEquals("ScreenPanel", panelWindow.get("title"));
        assertEquals("JFrame", panelWindow.get("type"));
        Window panelFrame = showingByUid(panelWindowUid);
        assertNotNull("panel is shown in a new frame with the returned uid", panelFrame);
        assertNotNull("the panel is inside the new frame", findByName(panelFrame, "openedScreenPanel"));
        assertEquals(1, SpringApp.ScreenPanel.created);
        assertTrue("panel constructor ran on the event thread", SpringApp.ScreenPanel.createdOnEdt);
        int windows = showingWindows();

        Map<String, Object> panelAgain = open(null, SpringApp.ScreenPanel.class.getName());
        assertEquals(Boolean.FALSE, panelAgain.get("created"));
        assertEquals(Boolean.TRUE, panelAgain.get("reused"));
        assertEquals(panelWindowUid, panelAgain.get("uid"));
        assertEquals(1, SpringApp.ScreenPanel.created);
        assertEquals(windows, showingWindows());
    }

    private static int countShowing(Class<?> type) {
        int count = 0;
        for (Window window : Window.getWindows()) {
            if (window.isShowing() && window.getClass().equals(type)) {
                count++;
            }
        }
        return count;
    }

    @Test
    public void opensAndReusesSpringWindowAndPanelBeans() {
        GenericApplicationContext context = (GenericApplicationContext) SpringApp.newContext("open-screen");
        DefaultListableBeanFactory factory = context.getBeanFactory();
        factory.registerBeanDefinition("screenFrame",
                new RootBeanDefinition(SpringApp.ScreenFrame.class.getName()).setLazyInit(true));
        factory.registerBeanDefinition("screenPanel",
                new RootBeanDefinition(SpringApp.ScreenPanel.class.getName()).setLazyInit(true));
        factory.registerBeanDefinition("customerService",
                new RootBeanDefinition(SpringApp.CustomerService.class.getName()));
        SpringApp.contextA = context;
        System.setProperty("sun.java.command", SpringApp.class.getName());

        Map<String, Object> frameResult = open("screenFrame", null);
        assertEquals("done", frameResult.get("status"));
        assertEquals(Boolean.TRUE, frameResult.get("created"));
        assertEquals("spring", frameResult.get("source"));
        assertEquals("screenFrame", frameResult.get("bean"));
        String frameUid = String.valueOf(frameResult.get("uid"));
        Map<?, ?> frameMap = map(frameResult.get("window"));
        assertEquals(frameUid, frameMap.get("uid"));
        assertEquals("Opened Screen", frameMap.get("title"));
        assertNotNull(showingByUid(frameUid));
        assertEquals(1, SpringApp.ScreenFrame.created);
        assertTrue(SpringApp.ScreenFrame.createdOnEdt);
        assertEquals(1, factory.getBeanCalls);
        assertEquals(1, factory.createdBeans);

        Map<String, Object> frameAgain = open("screenFrame", null);
        assertEquals(Boolean.FALSE, frameAgain.get("created"));
        assertEquals(Boolean.TRUE, frameAgain.get("reused"));
        assertEquals(frameUid, frameAgain.get("uid"));
        assertEquals(1, SpringApp.ScreenFrame.created);
        assertEquals("the singleton bean is not fetched again", 1, factory.getBeanCalls);
        assertEquals(1, factory.createdBeans);

        Map<String, Object> panelResult = open("screenPanel", null);
        assertEquals(Boolean.TRUE, panelResult.get("created"));
        assertEquals("spring", panelResult.get("source"));
        assertEquals("screenPanel", panelResult.get("bean"));
        String panelUid = String.valueOf(panelResult.get("uid"));
        Map<?, ?> panelMap = map(panelResult.get("window"));
        assertEquals(panelUid, panelMap.get("uid"));
        assertEquals("screenPanel", panelMap.get("title"));
        assertEquals("JFrame", panelMap.get("type"));
        Window panelFrame = showingByUid(panelUid);
        assertNotNull(panelFrame);
        assertNotNull(findByName(panelFrame, "openedScreenPanel"));
        assertEquals(1, SpringApp.ScreenPanel.created);
        assertTrue(SpringApp.ScreenPanel.createdOnEdt);
        assertEquals(2, factory.createdBeans);
        int windows = showingWindows();

        Map<String, Object> panelAgain = open("screenPanel", null);
        assertEquals(Boolean.FALSE, panelAgain.get("created"));
        assertEquals(Boolean.TRUE, panelAgain.get("reused"));
        assertEquals(panelUid, panelAgain.get("uid"));
        assertEquals(1, SpringApp.ScreenPanel.created);
        assertEquals(windows, showingWindows());
        assertEquals(2, factory.getBeanCalls);
    }

    @Test
    public void bringsAnAlreadyShowingSpringPanelAndItsWindowToTheFront() throws Exception {
        final GenericApplicationContext context = (GenericApplicationContext) SpringApp.newContext("open-embedded");
        final DefaultListableBeanFactory factory = context.getBeanFactory();
        factory.registerBeanDefinition("embeddedPanel",
                new RootBeanDefinition(SpringApp.ScreenPanel.class.getName()));
        factory.registerSingleton("embeddedPanel", new SpringApp.ScreenPanel());
        SpringApp.contextA = context;
        System.setProperty("sun.java.command", SpringApp.class.getName());
        final JFrame[] holder = new JFrame[1];
        final SpringApp.ScreenPanel[] panel = new SpringApp.ScreenPanel[1];
        EventQueue.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                panel[0] = new SpringApp.ScreenPanel();
                JPanel content = new JPanel(new BorderLayout());
                content.add(panel[0], BorderLayout.CENTER);
                holder[0] = new JFrame("Embedded Screen");
                holder[0].setName("embeddedFrame");
                holder[0].setContentPane(content);
                holder[0].setSize(260, 160);
                holder[0].setVisible(true);
            }
        });
        factory.registerSingleton("embeddedPanel", panel[0]);
        String expectedUid = ComponentRegistry.uid(holder[0]);

        Map<String, Object> result = open("embeddedPanel", null);
        assertEquals(Boolean.FALSE, result.get("created"));
        assertEquals(Boolean.TRUE, result.get("reused"));
        assertEquals("spring", result.get("source"));
        assertEquals(expectedUid, result.get("uid"));
        assertEquals("Embedded Screen", map(result.get("window")).get("title"));
        assertEquals(0, factory.getBeanCalls);
        assertEquals(0, factory.createdBeans);
    }

    @Test
    public void endpointOpensAScreenAndRejectsGet() throws Exception {
        SwingPilotServer.start(0, "none");
        try {
            Map<?, ?> body = (Map<?, ?>) Json.parse(RawHttp.post("/exec",
                    "op=openScreen&className=" + SpringApp.ScreenPanel.class.getName(),
                    "X-SwingPilot-Client: test").body);
            assertEquals("done", body.get("status"));
            assertEquals(Boolean.TRUE, body.get("created"));
            String uid = String.valueOf(body.get("uid"));
            assertEquals(uid, map(body.get("window")).get("uid"));
            assertNotNull(showingByUid(uid));

            Map<?, ?> direct = (Map<?, ?>) Json.parse(RawHttp.post("/screen/open",
                    "className=" + SpringApp.ScreenFrame.class.getName(),
                    "X-SwingPilot-Client: test").body);
            assertEquals("done", direct.get("status"));
            assertEquals(Boolean.TRUE, direct.get("created"));
            assertEquals(SpringApp.ScreenFrame.class.getName(), direct.get("className"));
            assertNotNull(showingByUid(String.valueOf(direct.get("uid"))));

            assertTrue(RawHttp.get("/exec?op=openScreen&className=" + SpringApp.ScreenPanel.class.getName())
                    .hasCode("METHOD_NOT_ALLOWED"));
            assertTrue(RawHttp.get("/screen/open?className=" + SpringApp.ScreenPanel.class.getName())
                    .hasCode("METHOD_NOT_ALLOWED"));

            Map<?, ?> operations = (Map<?, ?>) Json.parse(RawHttp.get("/operations").body);
            assertTrue(((List<?>) operations.get("write")).contains("openScreen"));
            assertTrue(!((List<?>) operations.get("read")).contains("openScreen"));
            assertTrue(RawHttp.get("/exec?op=openScreen").status == 405);
        } finally {
            SwingPilotServer.stop();
        }
    }

    @Test
    public void openedScreenIsWrittenToTheAuditLog() throws Exception {
        Path auditFile = temp.newFile("open-screen-audit.jsonl").toPath();
        Map<String, String> args = new HashMap<String, String>();
        args.put("auditFile", auditFile.toString());
        SwingPilotServer.start(0, "none", args);
        try {
            RawHttp response = RawHttp.post("/screen/open",
                    "className=" + SpringApp.ScreenPanel.class.getName(), "X-SwingPilot-Client: test");
            assertEquals(response.toString(), 200, response.status);
        } finally {
            SwingPilotServer.stop();
        }
        List<String> lines = Files.readAllLines(auditFile, StandardCharsets.UTF_8);
        Map<?, ?> opened = null;
        for (String line : lines) {
            Map<?, ?> entry = (Map<?, ?>) Json.parse(line);
            if ("screen".equals(entry.get("event"))) {
                opened = entry;
            }
        }
        assertNotNull("opened screen entry", opened);
        assertEquals("opened", opened.get("outcome"));
        assertEquals("class", opened.get("source"));
        assertEquals(SpringApp.ScreenPanel.class.getName(), opened.get("className"));
        assertEquals(Boolean.TRUE, opened.get("created"));
        assertNotNull(opened.get("uid"));
    }
}
