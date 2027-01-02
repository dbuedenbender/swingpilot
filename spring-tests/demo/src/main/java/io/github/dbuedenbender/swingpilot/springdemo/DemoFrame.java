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
package io.github.dbuedenbender.swingpilot.springdemo;

import java.awt.BorderLayout;
import javax.swing.JFrame;
import javax.swing.JLabel;

/** A window bean that is opened through {@code /screen/open?bean=demoFrame}. */
public class DemoFrame extends JFrame {

    private static final long serialVersionUID = 1L;

    public DemoFrame() {
        super("SwingPilot Spring Screen");
        setName("springScreenFrame");
        getContentPane().setLayout(new BorderLayout());
        getContentPane().add(new JLabel("Opened from a Spring window bean"), BorderLayout.CENTER);
        setDefaultCloseOperation(JFrame.HIDE_ON_CLOSE);
        setSize(360, 160);
    }
}
