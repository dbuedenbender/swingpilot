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
import java.util.Map;

/** Reads and writes recorded plan files, including the UTF-8 BOM that Windows editors add. */
final class Plan {

    /** Current plan format; plans without the field are version 1 (the first release). */
    static final int VERSION = 1;

    /**
     * Explicit marker of a plan that only returns to the screen being worked on. A replay repeats real
     * actions such as saving, so only plans with {@code "returnPlan": true} may run after a restart.
     */
    static final String RETURN_PLAN = "returnPlan";

    private Plan() {
    }

    static boolean isReturnPlan(Map<?, ?> plan) {
        return plan != null && Boolean.TRUE.equals(plan.get(RETURN_PLAN));
    }

    static String read(Path path) throws IOException {
        String text = Files.readString(path, StandardCharsets.UTF_8);
        // Windows editors (and PowerShell) may write a UTF-8 BOM, which is not part of the JSON.
        return !text.isEmpty() && text.charAt(0) == '\uFEFF' ? text.substring(1) : text;
    }

    static void write(Path path, String json) throws IOException {
        if (path.getParent() != null) {
            Files.createDirectories(path.getParent());
        }
        Files.writeString(path, json, StandardCharsets.UTF_8);
    }
}
