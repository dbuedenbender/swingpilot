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

import org.junit.runner.Description;
import org.junit.runner.notification.Failure;
import org.junit.runner.notification.RunListener;

import java.awt.Dialog;
import java.awt.Frame;
import java.awt.GraphicsConfiguration;
import java.awt.GraphicsEnvironment;
import java.awt.Rectangle;
import java.awt.Robot;
import java.awt.Window;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import javax.imageio.ImageIO;
import javax.swing.LookAndFeel;
import javax.swing.RootPaneContainer;
import javax.swing.UIManager;

/**
 * Surefire JUnit listener configured in swingpilot-agent/pom.xml. At the start of the test run it applies the
 * look and feel selected with {@code -Dtest.laf=...} globally, so every UI test uses it regardless of test order.
 * When a test fails, it saves a screenshot of every showing window and of the primary screen plus a short summary
 * (look and feel, display scale, window bounds) to {@code target/ui-failure-screenshots}. CI uploads that folder
 * on failure. Never fails a test.
 */
public final class UiTestListener extends RunListener {

    @Override
    public void testRunStarted(Description description) {
        String laf = System.getProperty("test.laf");
        if (laf == null || laf.trim().isEmpty()) {
            return;
        }
        try {
            LookAndFeel current = UIManager.getLookAndFeel();
            if (current == null || !current.getClass().getName().equals(laf.trim())) {
                UIManager.setLookAndFeel(laf.trim());
            }
        } catch (Throwable t) {
            System.err.println("could not set look and feel " + laf + ": " + t);
        }
    }

    @Override
    public void testFailure(Failure failure) {
        if (GraphicsEnvironment.isHeadless()) {
            return;
        }
        try {
            capture(failure);
        } catch (Throwable t) {
            System.err.println("could not save failure screenshots: " + t);
        }
    }

    private static void capture(Failure failure) throws Exception {
        final File dir = new File(System.getProperty("swingpilot.failureScreenshotsDir",
                "target/ui-failure-screenshots"));
        if (!dir.isDirectory() && !dir.mkdirs() && !dir.isDirectory()) {
            return;
        }
        Description description = failure.getDescription();
        String className = description.getClassName() == null ? "unknown" : description.getClassName();
        int dot = className.lastIndexOf('.');
        if (dot >= 0) {
            className = className.substring(dot + 1);
        }
        String base = sanitize(className + "."
                + (description.getMethodName() == null ? "class" : description.getMethodName()), 100);

        final StringBuilder summary = new StringBuilder();
        summary.append(failure.getTestHeader()).append('\n');
        summary.append(failure.getTrace()).append('\n');
        summary.append("laf=").append(UIManager.getLookAndFeel() == null ? "null"
                : UIManager.getLookAndFeel().getClass().getName()).append('\n');
        summary.append("os=").append(System.getProperty("os.name")).append(' ')
                .append(System.getProperty("os.version")).append('\n');
        summary.append("java=").append(System.getProperty("java.version")).append('\n');
        GraphicsConfiguration configuration = GraphicsEnvironment.getLocalGraphicsEnvironment()
                .getDefaultScreenDevice().getDefaultConfiguration();
        summary.append("screenBounds=").append(configuration.getBounds()).append('\n');
        summary.append("uiScale=").append(configuration.getDefaultTransform().getScaleX()).append('x')
                .append(configuration.getDefaultTransform().getScaleY()).append('\n');

        List<Shot> shots;
        try {
            shots = Edt.query(new Callable<List<Shot>>() {
                @Override
                public List<Shot> call() {
                    List<Shot> painted = new ArrayList<Shot>();
                    Window[] windows = Window.getWindows();
                    for (int i = 0; i < windows.length; i++) {
                        Window w = windows[i];
                        if (!w.isShowing() || w.getWidth() <= 0 || w.getHeight() <= 0) {
                            continue;
                        }
                        try {
                            java.awt.Component target = w instanceof RootPaneContainer
                                    ? ((RootPaneContainer) w).getRootPane() : w;
                            painted.add(new Shot(windowLabel(w, i), Screenshots.paint(target),
                                    w.getBounds()));
                        } catch (Throwable t) {
                            summary.append("could not paint window ").append(windowLabel(w, i)).append(": ")
                                    .append(t).append('\n');
                        }
                    }
                    return painted;
                }
            }, 5000);
        } catch (Throwable t) {
            summary.append("could not query windows: ").append(t).append('\n');
            shots = new ArrayList<Shot>();
        }
        for (int i = 0; i < shots.size(); i++) {
            Shot shot = shots.get(i);
            String file = base + "--" + shot.name + ".png";
            writePng(new File(dir, file), shot.image);
            summary.append("window ").append(shot.name).append(" bounds=").append(shot.bounds)
                    .append(" screenshot=").append(file).append('\n');
        }
        try {
            Rectangle screen = configuration.getBounds();
            BufferedImage image = new Robot().createScreenCapture(screen);
            String file = base + "--screen.png";
            writePng(new File(dir, file), image);
            summary.append("screen ").append(screen).append(" image=").append(image.getWidth()).append('x')
                    .append(image.getHeight()).append(" screenshot=").append(file).append('\n');
        } catch (Throwable t) {
            summary.append("could not capture screen: ").append(t).append('\n');
        }
        writeText(new File(dir, base + ".txt"), summary.toString());
    }

    private static String windowLabel(Window w, int index) {
        String title = null;
        if (w instanceof Frame) {
            title = ((Frame) w).getTitle();
        } else if (w instanceof Dialog) {
            title = ((Dialog) w).getTitle();
        }
        String type = w.getClass().getSimpleName();
        return sanitize("window" + index + "-" + type + (title == null || title.isEmpty() ? "" : "-" + title), 60);
    }

    private static String sanitize(String text, int max) {
        StringBuilder out = new StringBuilder();
        boolean lastUnderscore = false;
        for (int i = 0; i < text.length() && out.length() < max; i++) {
            char c = text.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9')
                    || c == '.' || c == '-' || c == '_';
            if (ok) {
                out.append(c);
                lastUnderscore = false;
            } else if (!lastUnderscore) {
                out.append('_');
                lastUnderscore = true;
            }
        }
        return out.length() == 0 ? "test" : out.toString();
    }

    private static void writePng(File file, BufferedImage image) throws Exception {
        OutputStream out = new FileOutputStream(file);
        try {
            ImageIO.write(image, "png", out);
        } finally {
            out.close();
        }
    }

    private static void writeText(File file, String text) throws Exception {
        OutputStream out = new FileOutputStream(file);
        try {
            out.write(text.getBytes("UTF-8"));
        } finally {
            out.close();
        }
    }

    private static final class Shot {
        final String name;
        final BufferedImage image;
        final Rectangle bounds;

        Shot(String name, BufferedImage image, Rectangle bounds) {
            this.name = name;
            this.image = image;
            this.bounds = bounds;
        }
    }
}
