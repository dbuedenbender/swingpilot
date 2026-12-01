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

import org.junit.After;
import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * The agent entry points are normally loaded by the JVM through {@code -javaagent}; these tests call
 * them directly. {@code Instrumentation} is not used by the implementation, so {@code null} is enough.
 */
public class SwingPilotAgentTest {

    @After
    public void stop() {
        SwingPilotServer.stop();
        System.clearProperty("swingpilot.port");
        System.clearProperty("swingpilot.token");
    }

    @Test
    public void startsEndpointFromAgentArguments() {
        SwingPilotAgent.premain("port = 0, token = secret", null);
        assertTrue(SwingPilotServer.isRunning());
        assertTrue(SwingPilotServer.port() > 0);
    }

    @Test
    public void fallsBackToThePortProperty() {
        System.setProperty("swingpilot.port", "0");
        System.setProperty("swingpilot.token", "none");
        SwingPilotAgent.agentmain(null, null);
        assertTrue(SwingPilotServer.isRunning());
    }

    @Test
    public void ignoresUnknownArgumentsAndABlankPort() {
        SwingPilotAgent.premain("unknown,also=ignored,port= ", null);
        assertFalse(SwingPilotServer.isRunning());
    }

    @Test
    public void rejectsAnInvalidPort() {
        SwingPilotAgent.premain("port=not-a-number", null);
        assertFalse(SwingPilotServer.isRunning());
    }
}
