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
package io.github.dbuedenbender.swingpilot.mcp;

import com.sun.tools.attach.AgentLoadException;
import com.sun.tools.attach.VirtualMachine;

/** Direct Attach API access; {@link AttachHelper} runs the same code when the MCP server has no Attach API. */
final class AttachApi {

    private AttachApi() {
    }

    static void load(long pid, String agentJar, String args) throws Exception {
        VirtualMachine vm = VirtualMachine.attach(Long.toString(pid));
        try {
            try {
                vm.loadAgent(agentJar, args);
            } catch (AgentLoadException e) {
                if (!isJava78Success(e.getMessage())) {
                    throw e;
                }
            }
        } finally {
            try {
                vm.detach();
            } catch (Exception ignored) {
                // already detached
            }
        }
    }

    static boolean isJava78Success(String message) {
        return message != null && message.matches("(?:Failed to load agent library: )?0");
    }
}
