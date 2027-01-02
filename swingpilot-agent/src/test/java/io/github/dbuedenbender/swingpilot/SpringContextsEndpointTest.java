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

import io.github.dbuedenbender.swingpilot.internal.Json;
import io.github.dbuedenbender.swingpilot.springtest.SpringApp;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** The read operation and /spring endpoint of the Spring context discovery. */
public class SpringContextsEndpointTest {

    private String savedCommand;

    @Before
    public void clearFixture() {
        SpringApp.clear();
        savedCommand = System.getProperty("sun.java.command");
    }

    @After
    public void restore() {
        SwingPilotServer.stop();
        SpringApp.clear();
        if (savedCommand == null) {
            System.clearProperty("sun.java.command");
        } else {
            System.setProperty("sun.java.command", savedCommand);
        }
    }

    @Test
    public void withoutContextOrSpringTheEndpointAnswersClearlyAndWithoutError() throws Exception {
        SwingPilotServer.start(0, "none");
        for (String path : new String[]{"/exec?op=springContext", "/spring"}) {
            RawHttp r = RawHttp.get(path);
            assertEquals(r.toString(), 200, r.status);
            Map<?, ?> body = (Map<?, ?>) Json.parse(r.body);
            assertEquals(Boolean.FALSE, body.get("found"));
            assertEquals(0, ((Number) body.get("count")).intValue());
            assertNotNull(body.get("message"));
            assertTrue(String.valueOf(body.get("message")), String.valueOf(body.get("message")).length() > 10);
            assertFalse("no error field", body.containsKey("error"));
            assertFalse("no error code", body.containsKey("code"));
            List<?> contexts = (List<?>) body.get("contexts");
            assertTrue(contexts.isEmpty());
            assertEquals(Boolean.FALSE, body.get("truncated"));
        }
    }

    @Test
    public void operationFindsAContextInTheMainClassStaticFieldAndReportsLimits() throws Exception {
        SwingPilotServer.start(0, "none");
        System.setProperty("sun.java.command", SpringApp.class.getName());
        Object context = SpringApp.newContext("endpoint-demo");
        SpringApp.contextA = context;
        Map<?, ?> body = (Map<?, ?>) Json.parse(RawHttp.get("/exec?op=springContext&maxDepth=4&maxObjects=200").body);
        assertEquals(Boolean.TRUE, body.get("found"));
        assertEquals(Boolean.TRUE, body.get("springPresent"));
        assertEquals(1, ((Number) body.get("count")).intValue());
        assertEquals(4, ((Number) body.get("maxDepth")).intValue());
        assertEquals(200, ((Number) body.get("maxObjects")).intValue());
        Map<?, ?> chosen = (Map<?, ?>) body.get("chosen");
        assertEquals("static-field", chosen.get("source"));
        assertTrue(String.valueOf(chosen.get("where")).contains("SpringApp.contextA"));
        assertEquals(Boolean.TRUE, chosen.get("chosen"));

        Map<?, ?> direct = (Map<?, ?>) Json.parse(RawHttp.get("/spring?maxDepth=999&maxObjects=999999").body);
        assertEquals(Boolean.TRUE, direct.get("found"));
        assertEquals(SpringContexts.MAX_DEPTH, ((Number) direct.get("maxDepth")).intValue());
        assertEquals(SpringContexts.MAX_OBJECTS, ((Number) direct.get("maxObjects")).intValue());
        assertTrue(RawHttp.get("/exec?op=springContext&maxDepth=deep").hasCode("INVALID_NUMBER"));
        assertTrue(RawHttp.get("/spring?maxObjects=deep").hasCode("INVALID_NUMBER"));
    }

    @Test
    public void readOperationIsListedInOperations() throws Exception {
        SwingPilotServer.start(0, "none");
        Map<?, ?> body = (Map<?, ?>) Json.parse(RawHttp.get("/operations").body);
        assertTrue(((List<?>) body.get("read")).contains("springContext"));
        assertFalse(((List<?>) body.get("write")).contains("springContext"));
    }
}
