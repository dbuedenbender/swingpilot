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

import java.io.IOException;
import java.io.InputStream;
import java.util.concurrent.TimeUnit;

/**
 * The application JVM started by {@code swingpilot:run}. {@link #stop()} is idempotent so both the Maven
 * shutdown hook and the normal wait path can call it.
 */
final class ApplicationProcess {

    private static final long STOP_GRACE_SECONDS = 5;

    private final Process process;
    private boolean stopped;

    ApplicationProcess(Process process) {
        this.process = process;
    }

    static ApplicationProcess start(ProcessBuilder builder) throws IOException {
        return new ApplicationProcess(builder.start());
    }

    int waitFor() throws InterruptedException {
        return process.waitFor();
    }

    boolean isAlive() {
        return process.isAlive();
    }

    boolean waitFor(long timeout, TimeUnit unit) throws InterruptedException {
        return process.waitFor(timeout, unit);
    }

    int exitValue() {
        return process.exitValue();
    }

    InputStream inputStream() {
        return process.getInputStream();
    }

    /** True when {@link #stop()} was called, for example from the Maven shutdown hook. */
    synchronized boolean wasStopped() {
        return stopped;
    }

    /** Stops the application, first normally and then forcibly after a grace period. */
    synchronized void stop() {
        if (stopped) {
            return;
        }
        stopped = true;
        if (!process.isAlive()) {
            return;
        }
        process.destroy();
        try {
            if (!process.waitFor(STOP_GRACE_SECONDS, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                process.waitFor(STOP_GRACE_SECONDS, TimeUnit.SECONDS);
            }
        } catch (InterruptedException e) {
            process.destroyForcibly();
            Thread.currentThread().interrupt();
        }
    }
}
