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
package io.github.dbuedenbender.swingpilot.mcp;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.imageio.ImageIO;

/** Screenshot and pixel-diff tools. */
final class ImageTools {

    private ImageTools() {
    }

    static Map<String, Object> screenshot(Map<String, Object> a, String base) throws Exception {
        HttpResponse<byte[]> r = EndpointClient.http().send(EndpointClient.request("/screenshot", a, false, base),
                HttpResponse.BodyHandlers.ofByteArray());
        if (r.statusCode() != 200) {
            throw EndpointClient.failure(r.statusCode(), new String(r.body(), StandardCharsets.UTF_8));
        }
        Map<String, Object> img = new LinkedHashMap<>();
        img.put("type", "image");
        img.put("data", Base64.getEncoder().encodeToString(r.body()));
        img.put("mimeType", "image/png");
        return Map.of("content", List.of(img));
    }

    static Map<String, Object> screenshotDiff(Map<String, Object> a, String base) throws Exception {
        Object baselineArg = a.get("baseline");
        if (baselineArg == null || String.valueOf(baselineArg).isBlank()) {
            throw new RpcError(-32602, "baseline is required (path to a PNG file)");
        }
        boolean update = Boolean.TRUE.equals(a.get("update"));
        Path requested = Path.of(String.valueOf(baselineArg));
        // Use the path ToolPolicy returns: with SWINGPILOT_DANGEROUS=false it resolves symlinks and the file
        // operation must use exactly the path that was checked.
        Path baseline = update || !Files.exists(requested)
                ? ToolPolicy.writablePath(requested.toString())
                : ToolPolicy.readablePath(requested.toString());
        double tolerance = a.get("tolerance") instanceof Number ? ((Number) a.get("tolerance")).doubleValue() : 0.01;
        HttpResponse<byte[]> r = EndpointClient.http().send(
                EndpointClient.request("/screenshot", ToolHandlers.withSelector(a, "window"), false, base),
                HttpResponse.BodyHandlers.ofByteArray());
        if (r.statusCode() != 200) {
            throw EndpointClient.failure(r.statusCode(), new String(r.body(), StandardCharsets.UTF_8));
        }
        BufferedImage current = ImageIO.read(new ByteArrayInputStream(r.body()));
        if (current == null) {
            return Results.toolError("Screenshot is not a readable PNG");
        }
        if (update || !Files.exists(baseline)) {
            if (baseline.getParent() != null) {
                Files.createDirectories(baseline.getParent());
            }
            ImageIO.write(current, "png", baseline.toFile());
            return Results.text((update ? "UPDATED" : "BASELINE CREATED") + " " + baseline.toAbsolutePath());
        }
        BufferedImage reference = ImageIO.read(baseline.toFile());
        if (reference == null) {
            return Results.toolError("Cannot read baseline PNG " + baseline);
        }
        if (reference.getWidth() != current.getWidth() || reference.getHeight() != current.getHeight()) {
            return Results.toolError("FAIL size " + current.getWidth() + "x" + current.getHeight()
                    + " differs from baseline " + reference.getWidth() + "x" + reference.getHeight());
        }
        int width = current.getWidth();
        int height = current.getHeight();
        int diffPixels = 0;
        BufferedImage diffImage = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                boolean changed = channelDiff(current.getRGB(x, y), reference.getRGB(x, y)) > 8;
                if (changed) {
                    diffPixels++;
                }
                diffImage.setRGB(x, y, changed ? 0xFFFF0000 : 0x22000000);
            }
        }
        double ratio = (double) diffPixels / ((double) width * height);
        String diffPath = Results.str(a.get("saveDiff"));
        if (diffPath != null && !diffPath.isBlank()) {
            Path p = ToolPolicy.writablePath(diffPath);
            if (p.getParent() != null) {
                Files.createDirectories(p.getParent());
            }
            ImageIO.write(diffImage, "png", p.toFile());
        }
        String summary = (ratio <= tolerance ? "PASS" : "FAIL") + " diff="
                + String.format(java.util.Locale.ROOT, "%.4f", ratio) + " (" + diffPixels + " px), tolerance="
                + tolerance + ", baseline=" + baseline;
        return ratio <= tolerance ? Results.text(summary) : Results.toolError(summary);
    }

    private static int channelDiff(int a, int b) {
        int alpha = Math.abs(((a >> 24) & 0xFF) - ((b >> 24) & 0xFF));
        int red = Math.abs(((a >> 16) & 0xFF) - ((b >> 16) & 0xFF));
        int green = Math.abs(((a >> 8) & 0xFF) - ((b >> 8) & 0xFF));
        int blue = Math.abs((a & 0xFF) - (b & 0xFF));
        return Math.max(Math.max(alpha, red), Math.max(green, blue));
    }
}
