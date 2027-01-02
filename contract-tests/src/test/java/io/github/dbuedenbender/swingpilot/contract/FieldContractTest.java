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

import io.github.dbuedenbender.swingpilot.internal.Json;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static io.github.dbuedenbender.swingpilot.contract.Target.q;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The Java fields of the demo's input fields on the Java 7, 8 and 21 demo instances: every input field shows
 * its Java field and application class, and field= finds it with and without the class name.
 */
class FieldContractTest {

    private static final String[][] FIELDS = {
            {"nameField", "name", "CustomerPanel"},
            {"label=Password", "password", "CustomerPanel"},
            {"countryCombo", "country", "CustomerPanel"},
            {"newsletterCheck", "newsletter", "CustomerPanel"},
            {"amountField", "amount", "PostingForm"},
            {"verifiedField", "code", "FocusPanel"},
            {"formattedField", "formattedAmount", "FocusPanel"}
    };

    @Test
    void allInputFieldsShowTheirJavaFieldOnJava7Java8AndJava21() throws Exception {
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
        for (String[] expected : FIELDS) {
            String selector = expected[0];
            String field = expected[1];
            String type = expected[2];
            Map<?, ?> node = (Map<?, ?>) t.read("/node?selector=" + q(selector));
            assertEquals(field, node.get("field"), label + " " + selector + ": " + node);
            assertTrue(String.valueOf(node.get("fieldClass")).endsWith(".DemoApp$" + type),
                    label + " " + selector + ": " + node);

            Map<?, ?> unqualified = (Map<?, ?>) t.read("/node?selector=" + q("field=" + field));
            assertEquals(node.get("uid"), unqualified.get("uid"), label + " field=" + field);
            Map<?, ?> qualified = (Map<?, ?>) t.read("/node?selector=" + q("field=" + type + "." + field));
            assertEquals(node.get("uid"), qualified.get("uid"), label + " field=" + type + "." + field);
        }

        t.ok("/select", "selector=tabs&index=0");
        String view = Json.write(t.read("/view?window=" + q("title:SwingPilot Demo")));
        assertTrue(view.contains("\"field\":\"password\""), label + ": " + view);
        assertTrue(view.contains("\"fieldClass\":\""), label + ": " + view);
        String text = t.get("/view?window=" + q("title:SwingPilot Demo") + "&format=text").body();
        assertTrue(text.contains("field=CustomerPanel.password"), label + ": " + text);
    }
}
