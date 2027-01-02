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

/**
 * Switch for the dangerous operations ({@code swingpilot.dangerous}), such as closing windows, and the separate
 * permission for hot reload ({@code swingpilot.hotreload}), both disabled by default. Also holds the
 * {@code swingpilot.strictSelectors} switch and the read-only state of the running endpoint, so hot reload can
 * reject code changes in read-only mode even when the hot reload switch is on.
 */
final class Policy {

    private static volatile boolean dangerousAllowed = false;
    private static volatile boolean hotReloadAllowed = false;
    private static volatile boolean readOnly = true;

    /** null while no endpoint runs. */
    private static volatile Boolean strictSelectors;

    private Policy() {
    }

    static void setDangerousAllowed(boolean allowed) {
        dangerousAllowed = allowed;
    }

    static boolean dangerousAllowed() {
        return dangerousAllowed;
    }

    static void setHotReloadAllowed(boolean allowed) {
        hotReloadAllowed = allowed;
    }

    static boolean hotReloadAllowed() {
        return hotReloadAllowed;
    }

    static void setReadOnly(boolean value) {
        readOnly = value;
    }

    static boolean readOnly() {
        return readOnly;
    }

    static void setStrictSelectors(Boolean strict) {
        strictSelectors = strict;
    }

    static Boolean strictSelectors() {
        return strictSelectors;
    }

    static void requireDangerous(String what) {
        if (!dangerousAllowed) {
            throw new SwingPilotException(403, Codes.DANGEROUS_DISABLED, what + " is disabled (swingpilot.dangerous=false)");
        }
    }
}
