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
package io.github.dbuedenbender.swingpilot.springtest;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.EventQueue;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JPanel;

/**
 * Test fixture that looks like a small Swing application with static fields, a shutdown hook runnable and a
 * window holding a controller. It lives in a subpackage of the agent package, so the discovery treats it as
 * application code.
 */
public final class SpringApp {

    public static volatile Object contextA;
    public static volatile Object contextB;
    public static volatile Object root;
    public static boolean deniedScreenInitialized;
    public static int deniedScreenCreated;

    private SpringApp() {
    }

    /** Runs {@code action} while this application class is on the call stack. */
    public static void onStack(Runnable action) {
        action.run();
    }

    public static Object newContext(String id) {
        return new org.springframework.context.support.GenericApplicationContext(id);
    }

    public static void clear() {
        contextA = null;
        contextB = null;
        root = null;
        LazyService.created = 0;
        ScreenPanel.created = 0;
        ScreenPanel.createdOnEdt = false;
        ScreenFrame.created = 0;
        ScreenFrame.createdOnEdt = false;
        deniedScreenInitialized = false;
        deniedScreenCreated = 0;
    }

    public static final class Node {
        public final Object next;
        public final Object value;

        public Node(Object next, Object value) {
            this.next = next;
            this.value = value;
        }
    }

    /** A chain of {@code length} nodes whose last {@code next} is {@code value}. */
    public static Object chain(int length, Object value) {
        Object current = value;
        for (int i = 0; i < length; i++) {
            current = new Node(current, null);
        }
        return current;
    }

    public static final class HookTask implements Runnable {
        public final Object context;

        public HookTask(Object context) {
            this.context = context;
        }

        @Override
        public void run() {
            // a real application would close the context here
        }
    }

    public static final class Controller {
        public final Object context;

        public Controller(Object context) {
            this.context = context;
        }
    }

    public static final class ContextFrame extends JFrame {
        private static final long serialVersionUID = 1L;
        public final Controller controller;

        public ContextFrame(Object context) {
            super("Spring Context Test");
            this.controller = new Controller(context);
            add(new JPanel(new BorderLayout()), BorderLayout.CENTER);
            setSize(200, 120);
        }
    }

    public static final class ContextListener implements ActionListener {
        public final Object context;

        public ContextListener(Object context) {
            this.context = context;
        }

        @Override
        public void actionPerformed(ActionEvent event) {
            // a real listener would use the Spring beans here
        }
    }

    public static final class CustomerFrame extends JFrame {
        private static final long serialVersionUID = 1L;

        public CustomerFrame() {
            super("Customer");
            setSize(200, 120);
        }
    }

    public static final class CustomerPanel extends JPanel {
        private static final long serialVersionUID = 1L;

        public CustomerPanel() {
            setName("customerPanel");
        }
    }

    public static final class CustomerService {
    }

    /** A panel opened through swing_open_screen in tests; records the thread and the instance count. */
    public static final class ScreenPanel extends JPanel {
        private static final long serialVersionUID = 1L;
        public static int created;
        public static boolean createdOnEdt;

        public ScreenPanel() {
            created++;
            createdOnEdt = EventQueue.isDispatchThread();
            setName("openedScreenPanel");
            add(new JButton("Opened"));
            setPreferredSize(new Dimension(240, 140));
        }
    }

    /** A window opened through swing_open_screen in tests. */
    public static final class ScreenFrame extends JFrame {
        private static final long serialVersionUID = 1L;
        public static int created;
        public static boolean createdOnEdt;

        public ScreenFrame() {
            super("Opened Screen");
            created++;
            createdOnEdt = EventQueue.isDispatchThread();
            setName("openedScreenFrame");
            setSize(240, 140);
        }
    }

    /** A screen that records whether its class was initialised or an instance was created. */
    public static final class DeniedScreen extends JPanel {
        private static final long serialVersionUID = 1L;

        static {
            deniedScreenInitialized = true;
        }

        public DeniedScreen() {
            deniedScreenCreated++;
            setName("deniedScreen");
        }
    }

    /** A panel whose only constructor needs parameters, for the clear constructor error. */
    public static final class ParamPanel extends JPanel {
        private static final long serialVersionUID = 1L;

        public ParamPanel(String title, int count) {
            setName("paramPanel");
        }
    }

    public static final class LazyService {
        public static int created;

        public LazyService() {
            created++;
        }
    }

    /** The only reference to the context is in a button listener. */
    public static final class ListenerFrame extends JFrame {
        private static final long serialVersionUID = 1L;

        public ListenerFrame(Object context) {
            super("Spring Context Listener Test");
            JButton button = new JButton("Open");
            button.setName("openButton");
            button.addActionListener(new ContextListener(context));
            JPanel panel = new JPanel(new BorderLayout());
            panel.add(button, BorderLayout.CENTER);
            add(panel, BorderLayout.CENTER);
            setSize(200, 120);
        }
    }
}
