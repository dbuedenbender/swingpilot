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

/** A write was sent, but its answer never arrived: it may have run, may still be running or may never start. */
final class ResultUnknownException extends IOException {

    static final String CODE = "RESULT_UNKNOWN";
    private static final long serialVersionUID = 1L;

    ResultUnknownException(String base, IOException cause) {
        super(CODE + ": the connection to " + base + " ended before the answer to this action arrived (" + cause
                + "). The action may have been executed or may still be running. Check the state of the app first "
                + "(swing_get_view, swing_list_windows, swing_screenshot); do not repeat the action blindly.", cause);
    }
}
