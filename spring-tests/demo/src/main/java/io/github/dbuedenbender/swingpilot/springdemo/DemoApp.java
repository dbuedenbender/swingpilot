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
import javax.swing.SwingUtilities;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.support.ClassPathXmlApplicationContext;
import org.springframework.core.SpringVersion;

/**
 * Small Swing application with a real Spring context, used by the Spring compatibility matrix. Pass {@code xml}
 * or {@code annotation} to select the configuration; both define the same {@code greetingService},
 * {@code demoFrame} (a lazy window) and {@code demoPanel} (a lazy panel). The static context field is found by
 * SwingPilot's reflection-only Spring discovery.
 */
public final class DemoApp {

    /** Static field found by SwingPilot's reflective Spring context discovery. */
    private static volatile ApplicationContext context;

    private DemoApp() {
    }

    public static void main(String[] args) throws Exception {
        String mode = args.length == 0 ? "annotation" : args[0];
        if ("xml".equals(mode)) {
            context = new ClassPathXmlApplicationContext("applicationContext.xml");
        } else if ("annotation".equals(mode)) {
            context = new AnnotationConfigApplicationContext(AnnotationConfig.class);
        } else {
            throw new IllegalArgumentException("usage: DemoApp [xml|annotation]");
        }
        final JFrame host = new JFrame("SwingPilot Spring Demo (Spring " + SpringVersion.getVersion() + ")");
        host.setName("springHostFrame");
        host.getContentPane().setLayout(new BorderLayout());
        host.getContentPane().add(new JLabel("Configuration: " + mode), BorderLayout.CENTER);
        host.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        host.setSize(360, 120);
        SwingUtilities.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                host.setLocationByPlatform(true);
                host.setVisible(true);
            }
        });
    }
}
