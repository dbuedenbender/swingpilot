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

import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Map;

import static io.github.dbuedenbender.swingpilot.contract.Target.assertError;
import static io.github.dbuedenbender.swingpilot.contract.Target.q;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Transport security of the main target, which runs with {@code token=auto}: token, loopback Host header,
 * Origin, methods, POST for actions, body limit; and the deny list for typed text. The same rules hold in FxPilot; SECURITY.md lists them.
 */
class SecurityContractTest {

    private static Target t;

    @BeforeAll
    static void target() throws Exception {
        t = Target.main();
    }

    @Test
    void theTargetRunsWithAnAutoToken() {
        assertEquals(64, t.token.length(), "contract tests expect token=auto; token file for port " + t.port);
    }

    @Test
    void requestsWithoutOrWithAWrongTokenAreRejected() throws Exception {
        assertError(t.getWithoutToken("/health"), 401, "UNAUTHORIZED");
        assertError(t.getWithToken("/health", "wrong"), 401, "UNAUTHORIZED");
        assertError(t.getWithToken("/health", "auto"), 401, "UNAUTHORIZED");
        assertEquals(200, t.get("/health").statusCode());
    }

    @Test
    void foreignHostHeadersAreRejectedEvenWithTheToken() throws Exception {
        String response = t.raw("GET /health HTTP/1.1\r\nHost: evil.example:" + t.port + "\r\nX-SwingPilot-Token: "
                + t.token + "\r\nConnection: close\r\n\r\n");
        assertTrue(response.startsWith("HTTP/1.1 403"), response);
        assertTrue(response.contains("\"code\":\"HOST_REJECTED\""), response);
        for (String host : new String[]{"localhost", "127.0.0.1", "[::1]"}) {
            String ok = t.raw("GET /health HTTP/1.1\r\nHost: " + host + ":" + t.port + "\r\nX-SwingPilot-Token: "
                    + t.token + "\r\nConnection: close\r\n\r\n");
            assertTrue(ok.startsWith("HTTP/1.1 200"), host + ": " + ok);
        }
    }

    @Test
    void requestsFromWebPagesAreRejected() throws Exception {
        assertError(t.send(t.builder("/health").header("Origin", "http://evil.example").GET()), 403, "ORIGIN_REJECTED");
    }

    @Test
    void onlyGetAndPostAreAccepted() throws Exception {
        HttpResponse<String> r = t.send(t.builder("/health").method("OPTIONS", HttpRequest.BodyPublishers.noBody()));
        assertError(r, 405, "METHOD_NOT_ALLOWED");
        assertFalse(r.headers().firstValue("Access-Control-Allow-Origin").isPresent());
        assertError(t.send(t.builder("/health").DELETE()), 405, "METHOD_NOT_ALLOWED");
    }

    @Test
    void actionsRequirePost() throws Exception {
        for (String path : new String[]{"/click?selector=saveButton", "/setText?selector=nameField&text=x",
                "/key?key=ENTER", "/menu?path=File", "/exec?op=click&selector=saveButton",
                "/exec?op=openScreen&className=java.lang.String", "/screen/open?className=java.lang.String",
                "/exec?op=hotReload&classes=example.X"}) {
            assertError(t.get(path), 405, "METHOD_NOT_ALLOWED");
        }
    }

    /** The default button of the Posting tab is on the deny list. */
    @Test
    void typedAndCommittedTextCannotFireADeniedDefaultButton() throws Exception {
        t.ok("/select", "selector=tabs&value=Posting");
        try {
            t.ok("/setText", "selector=amountField&text=7");
            String status = t.status();
            for (String action : new String[]{"setText&text=x&commit=enter", "setText&text=x&commit=true",
                    "setText&text=x&commit=enter&typed=true", "type&text=x&commit=enter", "type&text=y%0A"}) {
                assertError(t.post("/exec", "selector=amountField&op=" + action), 403, "NODE_DENIED");
                String[] direct = action.split("&", 2);
                assertError(t.post("/" + direct[0], "selector=amountField&" + direct[1]), 403, "NODE_DENIED");
            }
            assertError(t.post("/key", "selector=amountField&key=ENTER"), 403, "NODE_DENIED");
            assertEquals("7", ((Map<?, ?>) t.read("/node?selector=amountField")).get("text"));
            assertEquals(status, t.status());
            t.ok("/setText", "selector=amountField&text=8&commit=tab");
            assertEquals("8", ((Map<?, ?>) t.read("/node?selector=amountField")).get("text"));
        } finally {
            t.ok("/select", "selector=tabs&index=0");
        }
    }

    /**
     * The demo's Security tab has a denied button behind a parent panel, next to a neighbour, under a visible
     * glass pane and under a cover label in a higher layered-pane layer. Naming any of them at the denied button's
     * point must not trigger it and must name the deny pattern.
     */
    @Test
    void deniedButtonCannotBeClickedThroughOtherComponentsInUserMode() throws Exception {
        t.ok("/select", "selector=tabs&value=Security");
        try {
            t.ok("/select", "selector=securityFixtures&value=Shield");
            assertDeniedAt("/click", "selector=shieldPanel&mode=user", "shieldPanel", "shieldButton");
            assertDeniedAt("/click", "selector=shieldNeighbor&mode=user", "shieldNeighbor", "shieldButton");
            t.ok("/select", "selector=securityFixtures&value=Glass");
            assertDeniedAt("/click", "selector=glassPane&mode=user", "glassPane", "glassButton");
            t.ok("/select", "selector=securityFixtures&value=Layers");
            assertDeniedAt("/click", "selector=layerCover&mode=user", "layerCover", "layerButton");
            for (String result : new String[]{"Shield clicked", "Glass clicked", "Layer clicked"}) {
                assertFalse(t.status().contains(result), "denied button ran: " + result);
            }
        } finally {
            t.ok("/select", "selector=tabs&index=0");
        }
    }

    private static void assertDeniedAt(String path, String form, String named, String pattern) throws Exception {
        Map<?, ?> from = (Map<?, ?>) t.read("/node?selector=" + q(named));
        Map<?, ?> to = (Map<?, ?>) t.read("/node?selector=" + q(pattern));
        Map<?, ?> fb = (Map<?, ?>) from.get("bounds");
        Map<?, ?> tb = (Map<?, ?>) to.get("bounds");
        assertTrue(fb != null && tb != null, named + " and " + pattern + " are showing: " + from + " / " + to);
        long x = ((Number) tb.get("screenX")).longValue() - ((Number) fb.get("screenX")).longValue()
                + ((Number) tb.get("width")).longValue() / 2;
        long y = ((Number) tb.get("screenY")).longValue() - ((Number) fb.get("screenY")).longValue()
                + ((Number) tb.get("height")).longValue() / 2;
        HttpResponse<String> r = t.post(path, form + "&x=" + x + "&y=" + y);
        assertError(r, 403, "NODE_DENIED");
        assertTrue(r.body().contains(pattern), r.body());
    }

    @Test
    void oversizedBodiesAreRejected() throws Exception {
        assertError(t.post("/setText", "selector=nameField&text=" + "x".repeat(1 << 20)), 413, "BODY_TOO_LARGE");
    }

    @Test
    void unknownEndpointsAre404() throws Exception {
        assertError(t.get("/admin"), 404, "UNKNOWN_ENDPOINT");
    }
}
