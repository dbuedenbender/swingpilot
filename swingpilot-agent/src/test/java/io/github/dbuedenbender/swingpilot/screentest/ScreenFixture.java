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
package io.github.dbuedenbender.swingpilot.screentest;

import java.awt.BorderLayout;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextField;

/** Screens used by the screen rebuild tests; all classes are plain Java 7 Swing. */
public final class ScreenFixture {

    public static int panelCreated;
    public static int otherCreated;
    public static int windowCreated;
    public static int initOnlyCreated;
    public static int initCalls;
    public static int unbuildableCreated;

    private ScreenFixture() {
    }

    public static void reset() {
        panelCreated = 0;
        otherCreated = 0;
        windowCreated = 0;
        initOnlyCreated = 0;
        initCalls = 0;
        unbuildableCreated = 0;
    }

    /** A panel screen with a text field and a constructor without parameters. */
    public static final class PanelScreen extends JPanel {
        private static final long serialVersionUID = 1L;

        public PanelScreen() {
            panelCreated++;
            setName("rebuildPanel");
            setLayout(new BorderLayout());
            JTextField field = new JTextField();
            field.setName("rebuildField");
            add(field, BorderLayout.CENTER);
            add(new JLabel("Panel layout"), BorderLayout.SOUTH);
        }
    }

    /** A second panel screen that must stay open when another screen is rebuilt. */
    public static final class OtherPanelScreen extends JPanel {
        private static final long serialVersionUID = 1L;

        public OtherPanelScreen() {
            otherCreated++;
            setName("otherRebuildPanel");
            setLayout(new BorderLayout());
            JTextField field = new JTextField();
            field.setName("otherRebuildField");
            add(field, BorderLayout.CENTER);
        }
    }

    /** A window screen with a constructor without parameters. */
    public static final class WindowScreen extends JFrame {
        private static final long serialVersionUID = 1L;

        public WindowScreen() {
            super("Rebuild Window");
            windowCreated++;
            setName("rebuildWindow");
            getContentPane().setLayout(new BorderLayout());
            JTextField field = new JTextField();
            field.setName("windowRebuildField");
            getContentPane().add(field, BorderLayout.CENTER);
            setSize(300, 160);
        }
    }

    /** A window that has no constructor without parameters but an init method. */
    public static final class InitOnlyFrame extends JFrame {
        private static final long serialVersionUID = 1L;

        public InitOnlyFrame(String title) {
            super(title);
            initOnlyCreated++;
            setName("initOnlyFrame");
            setSize(280, 150);
        }

        /** Rebuild entry point for screens without a constructor without parameters. */
        public void init() {
            initCalls++;
            getContentPane().removeAll();
            getContentPane().add(new JLabel("Initialised"), BorderLayout.CENTER);
            getContentPane().revalidate();
            getContentPane().repaint();
        }
    }

    /** A window that cannot be rebuilt automatically. */
    public static final class UnbuildableFrame extends JFrame {
        private static final long serialVersionUID = 1L;

        public UnbuildableFrame(String title) {
            super(title);
            unbuildableCreated++;
            setName("unbuildableFrame");
            setSize(280, 150);
        }
    }
}
