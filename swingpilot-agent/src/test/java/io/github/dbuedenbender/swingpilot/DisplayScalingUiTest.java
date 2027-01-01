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

import org.junit.Test;
import org.junit.experimental.categories.Category;

import java.awt.GraphicsEnvironment;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeFalse;
import static org.junit.Assume.assumeTrue;

/**
 * High-DPI checks: screenshots, robot coordinates, clicks and text input in the scaled coordinate system.
 * {@link #supports150PercentDisplayScaling} starts a child JVM with {@code -Dsun.java2d.uiScale=1.5}, so the
 * 150 % case is tested on CI machines with a 100 % desktop too (Windows honours fractional UI scale).
 */
@Category(UiTest.class)
public class DisplayScalingUiTest {

    @Test
    public void screenshotsAndUserClicksMatchCurrentDisplayScale() throws Exception {
        assumeFalse("needs a display; run with -Dtest.headless=false", GraphicsEnvironment.isHeadless());
        double scale = UiScaleProbe.verify(false);
        assertTrue("display scale must be positive: " + scale, scale > 0);
    }

    @Test
    public void supports150PercentDisplayScaling() throws Exception {
        assumeFalse("needs a display; run with -Dtest.headless=false", GraphicsEnvironment.isHeadless());
        String javaHome = System.getProperty("java.home");
        String executable = javaHome + File.separator + "bin" + File.separator + "java"
                + (isWindows() ? ".exe" : "");
        String classpath = System.getProperty("java.class.path", "");
        assumeTrue("no test classpath for the child JVM", classpath.length() > 0);
        File log = File.createTempFile("swingpilot-ui-scale-", ".log");
        try {
            List<String> command = new ArrayList<String>();
            command.add(executable);
            command.add("-Dsun.java2d.uiScale=1.5");
            command.add("-Djava.awt.headless=false");
            command.add("-Dfile.encoding=UTF-8");
            String laf = System.getProperty("test.laf", "");
            if (laf.trim().length() > 0) {
                command.add("-Dtest.laf=" + laf);
            }
            command.add("-cp");
            command.add(classpath);
            command.add(UiScaleProbe.class.getName());
            Process process = new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(log).start();
            long deadline = System.currentTimeMillis() + 90000;
            while (true) {
                try {
                    int code = process.exitValue();
                    String output = read(log);
                    if (code == 77) {
                        assumeTrue("platform ignored sun.java2d.uiScale=1.5: " + output, false);
                    }
                    assertEquals("UI scale probe failed:\n" + output, 0, code);
                    assertTrue(output, output.contains("UiScaleProbe OK scale="));
                    return;
                } catch (IllegalThreadStateException running) {
                    if (System.currentTimeMillis() > deadline) {
                        process.destroy();
                        throw new AssertionError("UI scale probe timed out:\n" + read(log));
                    }
                    Thread.sleep(100);
                }
            }
        } finally {
            log.delete();
        }
    }

    private static boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("windows");
    }

    private static String read(File file) throws Exception {
        StringBuilder out = new StringBuilder();
        BufferedReader reader = new BufferedReader(new InputStreamReader(new FileInputStream(file), "UTF-8"));
        try {
            String line;
            while ((line = reader.readLine()) != null) {
                out.append(line).append('\n');
            }
        } finally {
            reader.close();
        }
        return out.toString();
    }
}
