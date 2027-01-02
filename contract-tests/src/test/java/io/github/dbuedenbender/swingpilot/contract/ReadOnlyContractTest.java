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
package io.github.dbuedenbender.swingpilot.contract;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static io.github.dbuedenbender.swingpilot.contract.Target.assertError;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The second target runs with the agent argument readonly=true and no token: reads work, every POST is rejected. */
class ReadOnlyContractTest {

    private static Target t;

    @BeforeAll
    static void target() throws Exception {
        t = Target.readOnly();
    }

    @Test
    void readsWork() throws Exception {
        Map<?, ?> health = (Map<?, ?>) t.read("/health");
        assertEquals("ok", health.get("status"));
        assertEquals(true, health.get("readonly"), "readonly=true as an agent argument");
        assertEquals(false, health.get("strictSelectors"));
        assertEquals(false, health.get("hotreload"), "hot reload is off by default and rejected in read-only mode");
        assertTrue(((List<?>) t.read("/windows")).size() >= 1);
        assertEquals("saveButton", ((Map<?, ?>) t.read("/node?selector=saveButton")).get("name"));
        assertEquals(200, t.get("/exec?op=idle").statusCode());
        assertEquals(200, t.get("/exec?op=springContext").statusCode());
        assertEquals(200, t.get("/spring").statusCode());
        assertEquals(200, t.get("/exec?op=springBeans").statusCode());
        assertEquals(200, t.get("/spring/beans").statusCode());
        assertEquals(200, t.get("/exec?op=tableRows&selector=ordersTable").statusCode());
        assertEquals(200, t.get("/screenshot").statusCode());
    }

    @Test
    void everyPostIsRejected() throws Exception {
        for (String path : new String[]{"/click", "/setText", "/menu", "/exec", "/health", "/screen/open"}) {
            assertError(t.post(path, "selector=saveButton&text=x&path=File&op=idle"), 403, "READ_ONLY");
        }
        assertError(t.post("/exec", "op=openScreen&className=java.lang.String"), 403, "READ_ONLY");
        assertError(t.post("/screen/open", "className=java.lang.String"), 403, "READ_ONLY");
        assertError(t.post("/exec", "op=hotReload&classes=example.X"), 403, "READ_ONLY");
    }

    @Test
    void withoutATokenPostsNeedTheClientHeader() throws Exception {
        String response = t.raw("POST /click HTTP/1.1\r\nHost: 127.0.0.1:" + t.port
                + "\r\nContent-Type: application/x-www-form-urlencoded\r\nContent-Length: 19\r\nConnection: close\r\n\r\n"
                + "selector=saveButton");
        assertTrue(response.startsWith("HTTP/1.1 403"), response);
        assertTrue(response.contains("\"code\":\"FORBIDDEN\""), response);
    }
}
