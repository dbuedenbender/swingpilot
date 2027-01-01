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

import com.sun.tools.attach.AgentInitializationException;
import com.sun.tools.attach.AgentLoadException;
import com.sun.tools.attach.AttachNotSupportedException;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AttachErrorsTest {

    @Test
    void classifiesTheDocumentedAttachFailuresWithNextSteps() {
        ToolError own = AttachErrors.classify(new ToolError(AttachErrors.OWN_PROCESS, "own"), 1);
        assertEquals(AttachErrors.OWN_PROCESS, own.code);

        ToolError missing = AttachErrors.classify(new IOException("no such process"), 42);
        assertEquals(AttachErrors.PROCESS_NOT_FOUND, missing.code);
        assertTrue(missing.getMessage().contains("swing_list_apps"));

        ToolError permission = AttachErrors.classify(new IOException("Access is denied"), 42);
        assertEquals(AttachErrors.PERMISSION_DENIED, permission.code);
        assertTrue(permission.getMessage().contains("-javaagent"));

        ToolError dynamic = AttachErrors.classify(
                new AgentLoadException("Dynamic agent loading is disabled"), 42);
        assertEquals(AttachErrors.DYNAMIC_AGENT_DISABLED, dynamic.code);
        assertTrue(dynamic.getMessage().contains("-XX:+EnableDynamicAgentLoading"));

        ToolError blocked = AttachErrors.classify(
                new AgentInitializationException("Agent JAR loaded but agent failed to initialize"), 42);
        assertEquals(AttachErrors.UNSUPPORTED_JVM, blocked.code);
        assertTrue(blocked.getMessage().contains("-javaagent"));

        ToolError unsupported = AttachErrors.classify(new AttachNotSupportedException("no providers"), 42);
        assertEquals(AttachErrors.UNSUPPORTED_JVM, unsupported.code);

        ToolError version = AttachErrors.classify(new UnsupportedClassVersionError("Unsupported class"), 42);
        assertEquals(AttachErrors.UNSUPPORTED_JVM, version.code);

        ToolError generic = AttachErrors.classify(new IOException("something else"), 42);
        assertEquals(AttachErrors.FAILED, generic.code);
        assertTrue(generic.getMessage().contains("PID 42"));

        ToolError api = AttachErrors.apiUnavailable(42);
        assertEquals(AttachErrors.API_UNAVAILABLE, api.code);
        assertTrue(api.getMessage().contains("JDK"));
        assertTrue(api.getMessage().contains("-javaagent"));
    }

    @Test
    void recognisesJava78SuccessResponses() {
        assertTrue(AttachApi.isJava78Success("0"));
        assertTrue(AttachApi.isJava78Success("Failed to load agent library: 0"));
        assertFalse(AttachApi.isJava78Success("Failed to load agent library: 102"));
        assertFalse(AttachApi.isJava78Success(null));
    }

    @Test
    void findsAUsableJdk() {
        Path java = JdkLocator.findJava();
        assertNotNull(java, "the test JVM runs on a JDK");
        assertTrue(JdkLocator.isJdk(Path.of(System.getProperty("java.home"))));
        assertTrue(java.toString().contains("java"));
    }
}
