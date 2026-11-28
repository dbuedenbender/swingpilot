/*
 * Copyright 2026 SwingPilot contributors
 * Derived from FxPilot 1.1.1 (https://github.com/dbuedenbender/fxpilot), Copyright 2026 FxPilot contributors.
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

import java.awt.AWTException;
import java.awt.Component;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Robot;
import java.awt.Window;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.concurrent.Callable;
import javax.imageio.ImageIO;
import javax.swing.JComponent;
import javax.swing.RootPaneContainer;

/**
 * PNG screenshots of a window or a component. By default the component paints itself into an image
 * ({@code mode=paint}), which needs no screen access and works for covered windows. {@code mode=robot} copies
 * the screen with {@link Robot} instead, for heavyweight AWT components and custom painting that the first way
 * misses; it is also the fallback when painting fails.
 */
final class Screenshots {

    private Screenshots() {
    }

    static byte[] screenshot(final Window window, final Component component, double x, double y, double width,
            double height, String mode) throws IOException {
        final Component target = component != null ? component
                : window instanceof RootPaneContainer ? ((RootPaneContainer) window).getRootPane() : window;
        boolean robot = "robot".equalsIgnoreCase(mode);
        if (mode != null && !robot && !"paint".equalsIgnoreCase(mode)) {
            throw new SwingPilotException(400, Codes.INVALID_VALUE, "mode must be paint or robot");
        }
        BufferedImage image = null;
        if (!robot) {
            try {
                image = Edt.query(new Callable<BufferedImage>() {
                    @Override
                    public BufferedImage call() {
                        return paint(target);
                    }
                });
            } catch (SwingPilotException e) {
                throw e;
            } catch (RuntimeException e) {
                image = null; // some custom painting fails off screen; the screen copy below still works
            }
        }
        if (image == null) {
            image = robot(target);
        }
        return png(crop(image, x, y, width, height));
    }

    /** Must run on the EDT. */
    static BufferedImage paint(Component c) {
        int w = c.getWidth();
        int h = c.getHeight();
        if (w <= 0 || h <= 0) {
            throw new SwingPilotException(400, Codes.INVALID_VALUE, "component has no size (" + w + "x" + h + ")");
        }
        BufferedImage image = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = image.createGraphics();
        try {
            if (c instanceof JComponent) {
                c.paint(g);
            } else {
                c.printAll(g);
            }
        } finally {
            g.dispose();
        }
        return image;
    }

    private static BufferedImage robot(final Component target) {
        if (GraphicsEnvironment.isHeadless()) {
            throw new SwingPilotException(409, Codes.ACTION_FAILED, "no screen to copy (headless JVM); use mode=paint");
        }
        Rectangle area = Edt.query(new Callable<Rectangle>() {
            @Override
            public Rectangle call() {
                if (!target.isShowing()) {
                    throw new SwingPilotException(409, Codes.NODE_HIDDEN, "component is not on screen; use mode=paint");
                }
                Point p = target.getLocationOnScreen();
                return new Rectangle(p.x, p.y, target.getWidth(), target.getHeight());
            }
        });
        if (area.width <= 0 || area.height <= 0) {
            throw new SwingPilotException(400, Codes.INVALID_VALUE, "component has no size");
        }
        try {
            return new Robot().createScreenCapture(area);
        } catch (AWTException e) {
            throw new SwingPilotException(409, Codes.ACTION_FAILED, "screen copy failed: " + e.getMessage());
        }
    }

    static BufferedImage crop(BufferedImage img, double x, double y, double width, double height) {
        int imageWidth = img.getWidth();
        int imageHeight = img.getHeight();
        int clipX = Math.max(0, Math.min(imageWidth, (int) Math.round(x)));
        int clipY = Math.max(0, Math.min(imageHeight, (int) Math.round(y)));
        int clipWidth = width > 0 ? Math.min(imageWidth - clipX, (int) Math.round(width)) : imageWidth - clipX;
        int clipHeight = height > 0 ? Math.min(imageHeight - clipY, (int) Math.round(height)) : imageHeight - clipY;
        if (clipWidth <= 0 || clipHeight <= 0) {
            throw new SwingPilotException(400, Codes.INVALID_VALUE, "screenshot region is empty");
        }
        if (clipX == 0 && clipY == 0 && clipWidth == imageWidth && clipHeight == imageHeight) {
            return img;
        }
        return img.getSubimage(clipX, clipY, clipWidth, clipHeight);
    }

    static byte[] png(BufferedImage image) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        return out.toByteArray();
    }
}
