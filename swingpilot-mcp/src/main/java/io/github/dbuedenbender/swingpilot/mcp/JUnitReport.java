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

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

/** Collects the steps of a replay and writes them as a JUnit XML report. */
final class JUnitReport {

    private final StringBuilder cases = new StringBuilder();
    private int tests;
    private int failures;
    private int skipped;

    void passed(int step, String tool, long millis) {
        testcase(step, tool, millis, "");
    }

    void failed(int step, String tool, long millis, String message) {
        failures++;
        testcase(step, tool, millis, "<failure message=\"" + escape(message) + "\"/>");
    }

    /** A step that did not run because an earlier one ended the replay. */
    void skipped(int step, String tool, String reason) {
        skipped++;
        testcase(step, tool, 0, "<skipped message=\"" + escape(reason) + "\"/>");
    }

    private void testcase(int step, String tool, long millis, String outcome) {
        tests++;
        cases.append("  <testcase name=\"step ").append(step).append(' ').append(escape(tool))
                .append("\" classname=\"swingpilot\" time=\"").append(seconds(millis)).append("\">")
                .append(outcome).append("</testcase>\n");
    }

    void write(Path path, long millis) throws IOException {
        if (path.getParent() != null) {
            Files.createDirectories(path.getParent());
        }
        Files.writeString(path, "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                + "<testsuite name=\"swingpilot\" tests=\"" + tests + "\" failures=\"" + failures
                + "\" errors=\"0\" skipped=\"" + skipped + "\" time=\"" + seconds(millis) + "\">\n"
                + cases + "</testsuite>\n", StandardCharsets.UTF_8);
    }

    private static String seconds(long millis) {
        return String.format(Locale.ROOT, "%.3f", millis / 1000.0);
    }

    /**
     * Text for an attribute value. Line breaks and tabs become character references, or the parser would turn
     * them into spaces; characters that XML 1.0 forbids even as references become U+FFFD.
     */
    static String escape(String value) {
        StringBuilder out = new StringBuilder();
        String text = value == null ? "" : value;
        for (int i = 0; i < text.length();) {
            int c = text.codePointAt(i);
            i += Character.charCount(c);
            switch (c) {
                case '&': out.append("&amp;"); break;
                case '<': out.append("&lt;"); break;
                case '>': out.append("&gt;"); break;
                case '"': out.append("&quot;"); break;
                case '\t': case '\n': case '\r': out.append("&#").append(c).append(';'); break;
                default: out.appendCodePoint(allowed(c) ? c : 0xFFFD);
            }
        }
        return out.toString();
    }

    private static boolean allowed(int c) {
        return c >= 0x20 && c <= 0xD7FF || c >= 0xE000 && c <= 0xFFFD || c >= 0x10000;
    }
}
