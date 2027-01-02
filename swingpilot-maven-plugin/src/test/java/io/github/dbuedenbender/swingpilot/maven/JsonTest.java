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
package io.github.dbuedenbender.swingpilot.maven;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JsonTest {

    @Test
    void parsesAndWritesAllValueKindsAndKeepsNumberText() {
        String input = "\uFEFF{\"text\":\"a\\\"b\\n\\u0041\",\"int\":12345678901234567890,"
                + "\"float\":1.50,\"bool\":true,\"none\":null,\"list\":[1,\"x\",false],\"object\":{}}";
        Object parsed = Json.parse(input);
        assertTrue(parsed instanceof Map);
        Map<?, ?> map = (Map<?, ?>) parsed;
        assertEquals("a\"b\nA", map.get("text"));
        assertEquals(new BigDecimal("12345678901234567890"),
                new BigDecimal(map.get("int").toString()));
        assertEquals(Boolean.TRUE, map.get("bool"));
        assertNull(map.get("none"));
        String written = Json.write(map);
        assertTrue(written.contains("\"int\":12345678901234567890"), written);
        assertTrue(written.contains("\"float\":1.50"), written);
        assertEquals(map, Json.parse(written));
    }

    @Test
    void prettyPrintIndentsObjectsAndKeepsScalarArraysInline() {
        Map<String, Object> root = new LinkedHashMap<String, Object>();
        Map<String, Object> nested = new LinkedHashMap<String, Object>();
        List<Object> args = new ArrayList<Object>();
        args.add("-jar");
        args.add("C:\\path\\swingpilot.jar");
        nested.put("args", args);
        List<Object> mixed = new ArrayList<Object>();
        mixed.add(nested);
        mixed.add(new LinkedHashMap<String, Object>());
        root.put("mcpServers", nested);
        root.put("empty", new LinkedHashMap<String, Object>());
        root.put("mixed", mixed);
        String pretty = Json.writePretty(root);
        assertTrue(pretty.contains("\"args\": [\"-jar\",\"C:\\\\path\\\\swingpilot.jar\"]"), pretty);
        assertTrue(pretty.contains("\"empty\": {}"), pretty);
        assertTrue(pretty.contains("[\n"), pretty);
        assertFalse(pretty.endsWith("\n"), "no implicit trailing newline");
        assertEquals(root, Json.parse(pretty));
    }

    @Test
    void rejectsMalformedJson() {
        assertThrows(Json.ParseException.class, () -> Json.parse(null));
        assertThrows(Json.ParseException.class, () -> Json.parse(""));
        assertThrows(Json.ParseException.class, () -> Json.parse("{} trailing"));
        assertThrows(Json.ParseException.class, () -> Json.parse("{\"a\":}"));
        assertThrows(Json.ParseException.class, () -> Json.parse("{a:1}"));
        assertThrows(Json.ParseException.class, () -> Json.parse("[1,]"));
        assertThrows(Json.ParseException.class, () -> Json.parse("\"\\q\""));
        assertThrows(Json.ParseException.class, () -> Json.parse("\"\\u12\""));
        assertThrows(Json.ParseException.class, () -> Json.parse("01"));
        assertThrows(Json.ParseException.class, () -> Json.parse("\"line\nbreak\""));
        StringBuilder deep = new StringBuilder();
        for (int i = 0; i < 300; i++) {
            deep.append('[');
        }
        assertThrows(Json.ParseException.class, () -> Json.parse(deep.toString()));
    }

    @Test
    void comparesNumbersByValue() {
        Json.Number first = new Json.Number("1.0");
        Json.Number second = new Json.Number("1.00");
        Json.Number third = new Json.Number("2");
        assertEquals(first, second);
        assertEquals(first.hashCode(), second.hashCode());
        assertFalse(first.equals(third));
        assertEquals("1.0", first.toString());
    }
}
