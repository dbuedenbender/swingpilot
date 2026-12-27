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

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** How swing_context_menu waits for a menu that opens late, against a scripted endpoint. */
class MenuToolsTest {

    private static final String NO_ITEMS = "{\"status\":\"done\",\"warning\":\"no context menu opened\"}";
    private static final String MISSING = "{\"error\":\"no context menu is open\",\"code\":\"MENU_NOT_FOUND\"}";

    private final AtomicInteger itemCalls = new AtomicInteger();
    private HttpServer server;
    private String base;
    private volatile String openAnswer;
    private volatile int failures;
    private volatile String failure = MISSING;

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", ex -> {
            String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            int status = 200;
            String answer;
            if (body.contains("op=contextMenuItem")) {
                boolean fail = itemCalls.incrementAndGet() <= failures;
                status = fail ? 404 : 200;
                answer = fail ? failure : "{\"status\":\"done\",\"path\":\"Copy\"}";
            } else {
                answer = ex.getRequestURI().getPath().equals("/exec") ? openAnswer : "{\"read\":[],\"write\":[]}";
            }
            byte[] bytes = answer.getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(status, bytes.length);
            ex.getResponseBody().write(bytes);
            ex.close();
        });
        server.start();
        base = "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private Map<String, Object> fire() throws Exception {
        return MenuTools.contextMenu(Map.of("selector", "list", "item", "Copy"), base);
    }

    @Test
    void retriesUntilALateMenuIsOpen() throws Exception {
        openAnswer = NO_ITEMS;
        failures = 2;
        assertTrue(Results.textOf(fire()).contains("Copy"));
        assertEquals(3, itemCalls.get());
    }

    @Test
    void givesUpAfterTwoSeconds() {
        openAnswer = NO_ITEMS;
        failures = Integer.MAX_VALUE;
        long start = System.currentTimeMillis();
        assertEquals("MENU_NOT_FOUND", assertThrows(HttpFailure.class, this::fire).code);
        long took = System.currentTimeMillis() - start;
        assertTrue(took >= 1900 && took < 10000, "took " + took + " ms");
    }

    @Test
    void aMissingItemInAnOpenMenuAndOtherErrorsFailAtOnce() {
        openAnswer = "{\"status\":\"done\",\"items\":[\"Paste\"]}";
        failures = Integer.MAX_VALUE;
        assertThrows(HttpFailure.class, this::fire);
        assertEquals(1, itemCalls.get());

        openAnswer = NO_ITEMS;
        failure = "{\"error\":\"denied\",\"code\":\"NODE_DENIED\"}";
        assertEquals("NODE_DENIED", assertThrows(HttpFailure.class, this::fire).code);
        assertEquals(2, itemCalls.get());
    }

    @Test
    void aDialogWhileOpeningComesBackAndNoItemIsFired() throws Exception {
        openAnswer = "{\"status\":\"pending\",\"pendingReason\":\"modal-dialog\",\"dialogs\":[{\"title\":\"Error\"}]}";
        assertTrue(Results.textOf(fire()).contains("modal-dialog"));
        assertEquals(0, itemCalls.get());
    }
}
