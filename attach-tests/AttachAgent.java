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
import com.sun.tools.attach.AgentLoadException;
import com.sun.tools.attach.VirtualMachine;

/**
 * Small Attach API driver for the compatibility matrix in docs/compatibility.md. Runs on Java 11 or newer
 * (single-file source launch) and loads swingpilot-agent.jar into another JVM.
 *
 * <pre>
 * java AttachAgent.java &lt;pid&gt; &lt;agent-jar&gt; [agent-args]
 * </pre>
 *
 * The agent arguments are passed through unchanged to {@code SwingPilotAgent.agentmain}, for example
 * {@code port=8766,token=probe}. Prints the target's VM id and exits non-zero when attaching fails; the stack
 * trace on stderr names the failing Attach API step.
 *
 * <p>Attach clients from JDK 9+ report {@code AgentLoadException: 0} when the target runs Java 7 or 8: those
 * targets answer a successful load with {@code 0}, while newer clients expect {@code return code: 0}. The agent
 * has then started; this driver prints a NOTE and lets the caller verify the endpoint instead of reporting a
 * failure.
 */
public final class AttachAgent {

    private AttachAgent() {
    }

    public static void main(String[] args) throws Exception {
        if (args.length < 2 || args.length > 3) {
            System.err.println("usage: java AttachAgent.java <pid> <agent-jar> [agent-args]");
            System.exit(2);
        }
        String pid = args[0];
        String agentJar = args[1];
        String agentArgs = args.length == 3 ? args[2] : null;
        VirtualMachine vm = VirtualMachine.attach(pid);
        try {
            System.out.println("attached to " + vm.id());
            try {
                vm.loadAgent(agentJar, agentArgs);
                System.out.println("loaded " + agentJar);
            } catch (AgentLoadException e) {
                String message = e.getMessage();
                if (message == null || !message.matches("(?:Failed to load agent library: )?0")) {
                    throw e;
                }
                // Java 7/8 success response; JDK 9+ clients parse it as an error. The caller verifies /health.
                System.err.println("NOTE: Attach API reported AgentLoadException: " + message
                        + " (the success response of a Java 7/8 target); agent was loaded");
            }
        } finally {
            vm.detach();
        }
    }
}
