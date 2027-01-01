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

import java.awt.EventQueue;
import java.awt.GraphicsEnvironment;
import java.awt.GridLayout;
import java.awt.Point;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.net.URLEncoder;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicInteger;
import javax.imageio.ImageIO;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.UIManager;

/**
 * Probe for high-DPI behaviour, run in a child JVM with {@code -Dsun.java2d.uiScale=1.5} by
 * {@link DisplayScalingUiTest} and directly for the current display scale. Opens a window, starts the endpoint
 * and checks that component bounds, paint and robot screenshots, {@code mode=user} clicks and text input all
 * agree in the scaled coordinate system. Exit code 77 from {@link #main} means the platform did not apply the
 * fractional UI scale (Linux X11 may ignore it).
 */
public final class UiScaleProbe {

    private UiScaleProbe() {
    }

    public static void main(String[] args) {
        try {
            double scale = verify(true);
            System.out.println("UiScaleProbe OK scale=" + scale);
            System.exit(0);
        } catch (SkipException e) {
            System.out.println("UiScaleProbe SKIPPED: " + e.getMessage());
            System.exit(77);
        } catch (Throwable t) {
            t.printStackTrace();
            System.exit(1);
        }
    }

    /** Runs the in-process checks for the current display scale and returns that scale. */
    static double verify(final boolean required150) throws Exception {
        if (GraphicsEnvironment.isHeadless()) {
            throw new IllegalStateException("needs a display");
        }
        String laf = System.getProperty("test.laf");
        if (laf != null && !laf.trim().isEmpty()) {
            try {
                UIManager.setLookAndFeel(laf.trim());
            } catch (Exception e) {
                throw new IllegalStateException("cannot set look and feel " + laf + ": " + e, e);
            }
        }
        final JFrame[] frameHolder = new JFrame[1];
        final JTextField[] fieldHolder = new JTextField[1];
        final JButton[] buttonHolder = new JButton[1];
        final AtomicInteger clicks = new AtomicInteger();
        final double[] sizeHolder = new double[4];
        final Point[] pointHolder = new Point[1];

        EventQueue.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                JFrame frame = new JFrame("UI Scale Probe");
                JTextField field = new JTextField("Grüße @€", 20);
                field.setName("scaleField");
                JButton button = new JButton("Click");
                button.setName("scaleButton");
                button.addActionListener(new ActionListener() {
                    @Override
                    public void actionPerformed(ActionEvent e) {
                        clicks.incrementAndGet();
                    }
                });
                JPanel panel = new JPanel(new GridLayout(2, 1));
                panel.add(field);
                panel.add(button);
                frame.getContentPane().add(panel);
                frame.setName("scaleFrame");
                frame.setSize(520, 220);
                frame.setVisible(true);
                frame.validate();
                frameHolder[0] = frame;
                fieldHolder[0] = field;
                buttonHolder[0] = button;
                sizeHolder[0] = frame.getWidth();
                sizeHolder[1] = frame.getHeight();
                sizeHolder[2] = button.getWidth();
                sizeHolder[3] = button.getHeight();
                Point inButton = new Point(Math.max(1, button.getWidth() / 2),
                        Math.max(1, button.getHeight() / 2));
                Point inRoot = javax.swing.SwingUtilities.convertPoint(button, inButton, frame.getRootPane());
                pointHolder[0] = DenyList.checkPoint(frame, inRoot.x, inRoot.y);
            }
        });
        final JFrame frame = frameHolder[0];
        final JTextField field = fieldHolder[0];
        final JButton button = buttonHolder[0];
        double scale = frame.getGraphicsConfiguration().getDefaultTransform().getScaleX();
        double scaleY = frame.getGraphicsConfiguration().getDefaultTransform().getScaleY();
        if (Math.abs(scale - scaleY) > 0.001) {
            throw new AssertionError("non-uniform display scale " + scale + " x " + scaleY);
        }
        if (Math.abs(scale - 1.5) > 0.02) {
            if (required150) {
                if (isWindows()) {
                    throw new AssertionError("expected 150 % display scaling (sun.java2d.uiScale=1.5) but got "
                            + scale);
                }
                throw new SkipException("platform ignored fractional uiScale=1.5 (scale=" + scale + ")");
            }
        }
        SwingPilotServer.start(0, "none");
        try {
            Map<?, ?> health = (Map<?, ?>) Json.parse(RawHttp.get("/health").body);
            if (health.get("status") == null) {
                throw new AssertionError("health failed: " + health);
            }
            RawHttp node = RawHttp.get("/node?selector=scaleButton");
            check(node.status == 200, "node: " + node);
            Map<?, ?> nodeInfo = (Map<?, ?>) Json.parse(node.body);
            Map<?, ?> bounds = (Map<?, ?>) nodeInfo.get("bounds");
            check(number(bounds, "width") == sizeHolder[2] && number(bounds, "height") == sizeHolder[3],
                    "button bounds in /node differ from Swing size: " + bounds + " vs " + sizeHolder[2] + "x"
                            + sizeHolder[3]);

            // mode=user clicks through the window at the component's point in user coordinates
            RawHttp click = RawHttp.post("/click", "selector=scaleButton&mode=user",
                    "X-SwingPilot-Client: test");
            check(click.status == 200 && click.body.contains("\"status\":\"done\""), "click: " + click);
            check(clicks.get() == 1, "mode=user click did not fire once: " + clicks.get());
            final Point center = pointHolder[0];
            final Point[] screen = new Point[1];
            EventQueue.invokeAndWait(new Runnable() {
                @Override
                public void run() {
                    screen[0] = button.getLocationOnScreen();
                }
            });
            check(center.x >= screen[0].x && center.x < screen[0].x + sizeHolder[2]
                            && center.y >= screen[0].y && center.y < screen[0].y + sizeHolder[3],
                    "robot point " + center + " is outside button at " + screen[0] + " " + sizeHolder[2] + "x"
                            + sizeHolder[3]);

            // typed text with umlauts and AltGr characters still arrives correctly at 150 %
            String text = "Größe: @€{[]}\\|~µ";
            RawHttp typed = RawHttp.post("/setText", "selector=scaleField&typed=true&text="
                    + URLEncoder.encode(text, "UTF-8"), "X-SwingPilot-Client: test");
            check(typed.status == 200, "setText: " + typed);
            final String expected = text;
            String actual = Edt.query(new Callable<String>() {
                @Override
                public String call() {
                    return field.getText();
                }
            });
            check(expected.equals(actual), "field text: " + actual + " vs " + expected);

            // paint and robot screenshots cover the component in user-space pixels at any scale
            RawHttp paint = RawHttp.get("/screenshot?selector=scaleButton&mode=paint");
            RawHttp robot = RawHttp.get("/screenshot?selector=scaleButton&mode=robot");
            BufferedImage paintImage = image(paint, "paint");
            BufferedImage robotImage = image(robot, "robot");
            int buttonW = (int) sizeHolder[2];
            int buttonH = (int) sizeHolder[3];
            check(paintImage.getWidth() == buttonW && paintImage.getHeight() == buttonH,
                    "paint screenshot " + paintImage.getWidth() + "x" + paintImage.getHeight() + " vs "
                            + buttonW + "x" + buttonH);
            check(robotImage.getWidth() == buttonW && robotImage.getHeight() == buttonH,
                    "robot screenshot " + robotImage.getWidth() + "x" + robotImage.getHeight() + " vs "
                            + buttonW + "x" + buttonH);
            // the button is painted into both images (not a blank/foreign region)
            check(hasContent(paintImage) && hasContent(robotImage), "screenshot is blank");
            System.out.println("scale=" + scale + " frame=" + sizeHolder[0] + "x" + sizeHolder[1]
                    + " button=" + buttonW + "x" + buttonH + " paint=" + paintImage.getWidth() + "x"
                    + paintImage.getHeight() + " robot=" + robotImage.getWidth() + "x"
                    + robotImage.getHeight() + " robotPoint=" + center);
            return scale;
        } finally {
            SwingPilotServer.stop();
            EventQueue.invokeAndWait(new Runnable() {
                @Override
                public void run() {
                    frame.dispose();
                }
            });
        }
    }

    private static BufferedImage image(RawHttp response, String mode) throws Exception {
        check(response.status == 200, mode + " screenshot status: " + response);
        BufferedImage image = ImageIO.read(new ByteArrayInputStream(response.raw));
        check(image != null, mode + " screenshot is not a PNG");
        return image;
    }

    /** At least two colours or non-zero alpha pixels, so a completely empty image fails. */
    private static boolean hasContent(BufferedImage image) {
        int first = image.getRGB(0, 0);
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                if (image.getRGB(x, y) != first) {
                    return true;
                }
            }
        }
        return false;
    }

    private static int number(Map<?, ?> map, String key) {
        Object value = map == null ? null : map.get(key);
        return value instanceof Number ? ((Number) value).intValue() : -1;
    }

    private static boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("windows");
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    private static final class SkipException extends RuntimeException {
        private static final long serialVersionUID = 1L;

        SkipException(String message) {
            super(message);
        }
    }
}
