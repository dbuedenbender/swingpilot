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

import org.junit.jupiter.api.Test;

import java.net.http.HttpResponse;
import java.util.LinkedHashMap;
import java.util.Map;

import static io.github.dbuedenbender.swingpilot.contract.Target.assertError;
import static io.github.dbuedenbender.swingpilot.contract.Target.q;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The default click and hover modes on the Java 7, 8 and 21 demo instances: a click without a mode must be
 * rejected when another component covers the target, while {@code mode=fire} still triggers it directly.
 */
class DefaultClickContractTest {

    @Test
    void coveredTargetsRejectClicksWithoutAModeOnJava7Java8AndJava21() throws Exception {
        Map<String, String> targets = new LinkedHashMap<>();
        targets.put("Java 7", System.getProperty("swingpilot.contract.url", ""));
        targets.put("Java 8", System.getProperty("swingpilot.contract.java8Url", ""));
        targets.put("Java 21", System.getProperty("swingpilot.contract.java21Url", ""));
        boolean any = false;
        for (Map.Entry<String, String> entry : targets.entrySet()) {
            if (entry.getValue().isBlank()) {
                continue;
            }
            any = true;
            verify(entry.getKey(), Target.fromUrl(entry.getValue()));
        }
        assertTrue(any, "swingpilot.contract.url is not set; start the demo with contract-tests/run.ps1 or run.sh");
    }

    private static void verify(String label, Target t) throws Exception {
        t.ok("/select", "selector=tabs&value=Security");
        try {
            t.ok("/select", "selector=securityFixtures&value=Layers");
            HttpResponse<String> click = t.post("/click", "selector=coveredClickButton");
            assertError(click, 409, "NODE_COVERED");
            assertTrue(click.body().contains("mode=fire"), label + ": " + click.body());
            assertTrue(click.body().contains("user could not"), label + ": " + click.body());
            HttpResponse<String> hover = t.post("/hover", "selector=coveredClickButton");
            assertError(hover, 409, "NODE_COVERED");

            t.ok("/click", "selector=coveredClickButton&mode=fire");
            assertEquals("Covered clicked", t.status(), label);
            Map<?, ?> reset = t.ok("/click", "selector=coveredClickButton&mode=fire");
            assertEquals("done", reset.get("status"), label);
        } finally {
            t.ok("/select", "selector=tabs&index=0");
        }
    }
}
