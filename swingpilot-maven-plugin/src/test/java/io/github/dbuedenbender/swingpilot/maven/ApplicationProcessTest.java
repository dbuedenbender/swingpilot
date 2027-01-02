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
package io.github.dbuedenbender.swingpilot.maven;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ApplicationProcessTest {

    @Test
    void stopsARunningApplicationAndIsIdempotent() throws Exception {
        ProcessBuilder builder = new ProcessBuilder(RunMojo.javaExecutable(), "-cp",
                System.getProperty("java.class.path"), SleeperMain.class.getName());
        ApplicationProcess application = ApplicationProcess.start(builder);
        assertFalse(application.wasStopped());
        application.stop();
        assertTrue(application.wasStopped());
        assertTrue(application.waitFor() >= 0);
        application.stop();
        assertTrue(application.wasStopped());
    }

    @Test
    void naturalExitIsNotReportedAsStopped(@TempDir Path temp) throws Exception {
        ProcessBuilder builder = new ProcessBuilder(RunMojo.javaExecutable(), "-version");
        builder.redirectErrorStream(true);
        builder.redirectOutput(temp.resolve("java-version.log").toFile());
        ApplicationProcess application = ApplicationProcess.start(builder);
        assertTrue(application.waitFor() >= 0);
        assertFalse(application.wasStopped());
        application.stop();
        assertTrue(application.wasStopped());
    }

    /** Child process for the stop test. */
    static final class SleeperMain {
        public static void main(String[] args) throws Exception {
            TimeUnit.MINUTES.sleep(5);
        }
    }
}
