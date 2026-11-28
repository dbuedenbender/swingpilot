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
package io.github.dbuedenbender.swingpilot.internal;

import org.junit.Test;

import java.math.BigInteger;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.fail;

public class JsonTest {

    private static void assertRejected(String input) {
        try {
            Json.parse(input);
            fail("accepted: " + input);
        } catch (Json.ParseException expected) {
            // ok
        }
    }

    @Test
    public void writesNull() {
        assertEquals("null", Json.write(null));
    }

    @Test
    public void writesAndEscapesStrings() {
        assertEquals("\"hello\"", Json.write("hello"));
        assertEquals("\"a\\\"b\"", Json.write("a\"b"));
        assertEquals("\"a\\\\b\"", Json.write("a\\b"));
        assertEquals("\"line1\\nline2\"", Json.write("line1\nline2"));
        assertEquals("\"tab\\there\"", Json.write("tab\there"));
        assertEquals("\"\\r\"", Json.write("\r"));
        assertEquals("\"\\u0001\"", Json.write("\u0001"));
    }

    @Test
    public void parsesAllEscapeSequences() {
        assertEquals("\"", Json.parse("\"\\\"\""));
        assertEquals("\\", Json.parse("\"\\\\\""));
        assertEquals("/", Json.parse("\"\\/\""));
        assertEquals("\b", Json.parse("\"\\b\""));
        assertEquals("\f", Json.parse("\"\\f\""));
        assertEquals("\n", Json.parse("\"\\n\""));
        assertEquals("\r", Json.parse("\"\\r\""));
        assertEquals("\t", Json.parse("\"\\t\""));
        assertEquals("A", Json.parse("\"\\u0041\""));
        assertRejected("\"\\q\"");
    }

    @Test
    public void writesIntegralNumbersWithoutDecimalPoint() {
        assertEquals("42", Json.write(42));
        assertEquals("42", Json.write(42.0));
        assertEquals("-7", Json.write(-7L));
    }

    @Test
    public void writesFractionalNumbers() {
        assertEquals("3.5", Json.write(3.5));
    }

    @Test
    public void writesLargeIntegralNumbersExactly() {
        assertEquals("9007199254740993", Json.write(9007199254740993L));
        assertEquals(String.valueOf(Long.MAX_VALUE), Json.write(Long.MAX_VALUE));
        assertEquals("123456789012345678901234567890",
                Json.write(new BigInteger("123456789012345678901234567890")));
    }

    @Test
    public void writesNonFiniteNumbersAsNull() {
        assertEquals("null", Json.write(Double.NaN));
        assertEquals("null", Json.write(Double.POSITIVE_INFINITY));
        assertEquals("null", Json.write(Double.NEGATIVE_INFINITY));
        assertEquals("[null,null,1.5]", Json.write(Arrays.<Object>asList(Double.NaN, Float.POSITIVE_INFINITY, 1.5)));
    }

    @Test
    public void writesBooleans() {
        assertEquals("true", Json.write(true));
        assertEquals("false", Json.write(false));
    }

    @Test
    public void writesMapInInsertionOrder() {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("a", 1);
        map.put("b", "x");
        assertEquals("{\"a\":1,\"b\":\"x\"}", Json.write(map));
    }

    @Test
    public void writesCollections() {
        assertEquals("[1,2,3]", Json.write(Arrays.asList(1, 2, 3)));
        assertEquals("[]", Json.write(Collections.emptyList()));
    }

    @Test
    public void writesNestedStructures() {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("items", Arrays.asList("a", null));
        map.put("ok", true);
        assertEquals("{\"items\":[\"a\",null],\"ok\":true}", Json.write(map));
    }

    @Test
    public void parsesValidNumbers() {
        assertEquals(1L, Json.parse("1"));
        assertEquals(-1L, Json.parse("-1"));
        assertEquals(1.5, Json.parse("1.5"));
        assertEquals(100.0, Json.parse("1e2"));
        assertEquals(0.01, Json.parse("1e-2"));
        assertEquals(Arrays.<Object>asList(1L, 2.5), Json.parse("[1, 2.5]"));
    }

    @Test
    public void rejectsInvalidNumbers() {
        for (String invalid : new String[]{"+1", "01", "-01", ".5", "1.", "1e", "1e+", "1e309", "-1e309", "--1"}) {
            assertRejected(invalid);
        }
    }

    @Test
    public void parsesEmptyContainers() {
        assertEquals(Collections.emptyMap(), Json.parse("{}"));
        assertEquals(Collections.emptyList(), Json.parse("[]"));
    }

    @Test
    public void parsesObjectsWithWhitespace() {
        Map<String, Object> expected = new LinkedHashMap<>();
        expected.put("a", 1L);
        expected.put("b", Arrays.<Object>asList(true, false, null));
        assertEquals(expected, Json.parse(" { \"a\" : 1 , \"b\" : [ true , false , null ] } "));
    }

    @Test
    public void rejectsNullInput() {
        assertRejected(null);
    }

    @Test
    public void rejectsMalformedInput() {
        for (String invalid : new String[]{"", " ", "{", "[", "{\"a\" 1}", "{\"a\":1 \"b\":2}",
                "[1 2]", "1 2", "tru", "fals", "nul", "x", "\"unterminated", "{1:2}"}) {
            assertRejected(invalid);
        }
    }

    @Test
    public void rejectsIntegersOutsideTheLongRange() {
        assertRejected("99999999999999999999");
    }

    @Test
    public void rejectsUnescapedControlCharactersInStrings() {
        assertRejected("\"\u0001\"");
    }

    @Test
    public void rejectsDeeplyNestedInput() {
        StringBuilder deep = new StringBuilder();
        for (int i = 0; i < 300; i++) {
            deep.append('[');
        }
        deep.append('0');
        for (int i = 0; i < 300; i++) {
            deep.append(']');
        }
        assertRejected(deep.toString());
    }

    @Test
    public void fallsBackToToStringForUnknownTypes() {
        Object value = new Object() {
            @Override
            public String toString() {
                return "1";
            }
        };
        assertEquals("\"1\"", Json.write(value));
    }
}
