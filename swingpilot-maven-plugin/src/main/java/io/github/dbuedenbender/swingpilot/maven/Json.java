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

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Minimal JSON parser and writer for the client configuration files. Numbers keep their original text so an
 * existing file's settings are not changed by a round trip. The plugin has no runtime dependencies beyond Maven,
 * so this small parser is part of the plugin itself.
 *
 * <p>Parsing returns {@link LinkedHashMap}, {@link ArrayList}, {@link String}, {@link Number}, {@link Boolean}
 * and {@code null}.
 */
final class Json {

    /** Malformed JSON input. */
    static final class ParseException extends IllegalArgumentException {
        private static final long serialVersionUID = 1L;

        ParseException(String message) {
            super(message);
        }
    }

    /** A JSON number, written back with the exact text it had in the input. */
    static final class Number {
        private final String text;
        private final BigDecimal value;

        Number(String text) {
            this.text = text;
            this.value = new BigDecimal(text);
        }

        @Override
        public String toString() {
            return text;
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof Number && value.compareTo(((Number) other).value) == 0;
        }

        @Override
        public int hashCode() {
            return value.stripTrailingZeros().hashCode();
        }
    }

    private static final int MAX_DEPTH = 256;
    private static final Pattern NUMBER = Pattern.compile("-?(?:0|[1-9][0-9]*)(?:\\.[0-9]+)?(?:[eE][+-]?[0-9]+)?");

    private final String source;
    private int index;
    private int depth;

    private Json(String source) {
        this.source = source;
    }

    /** Parses one JSON value; throws {@link ParseException} for malformed input. */
    static Object parse(String text) {
        if (text == null) {
            throw new ParseException("no JSON input");
        }
        String input = text;
        if (!input.isEmpty() && input.charAt(0) == '\uFEFF') {
            input = input.substring(1);
        }
        Json parser = new Json(input);
        try {
            parser.whitespace();
            Object value = parser.value();
            parser.whitespace();
            if (parser.index != input.length()) {
                throw new ParseException("trailing characters in JSON");
            }
            return value;
        } catch (IndexOutOfBoundsException e) {
            throw new ParseException("unexpected end of JSON");
        } catch (NumberFormatException e) {
            throw new ParseException("invalid number in JSON: " + e.getMessage());
        }
    }

    /** Writes a compact single-line JSON value. */
    static String write(Object value) {
        StringBuilder out = new StringBuilder();
        write(out, value);
        return out.toString();
    }

    /** Writes indented JSON with two spaces per level and no trailing newline. */
    static String writePretty(Object value) {
        StringBuilder out = new StringBuilder();
        pretty(out, value, 0);
        return out.toString();
    }

    private static void pretty(StringBuilder out, Object value, int indent) {
        if (value instanceof Map) {
            Map<?, ?> map = (Map<?, ?>) value;
            if (map.isEmpty()) {
                out.append("{}");
                return;
            }
            out.append("{\n");
            Iterator<? extends Map.Entry<?, ?>> it = map.entrySet().iterator();
            while (it.hasNext()) {
                Map.Entry<?, ?> entry = it.next();
                spaces(out, indent + 2);
                string(out, String.valueOf(entry.getKey()));
                out.append(": ");
                pretty(out, entry.getValue(), indent + 2);
                if (it.hasNext()) {
                    out.append(',');
                }
                out.append('\n');
            }
            spaces(out, indent);
            out.append('}');
        } else if (value instanceof List) {
            List<?> list = (List<?>) value;
            if (list.isEmpty()) {
                out.append("[]");
                return;
            }
            boolean scalar = true;
            for (Object item : list) {
                if (item instanceof Map || item instanceof List) {
                    scalar = false;
                    break;
                }
            }
            if (scalar) {
                write(out, list);
                return;
            }
            out.append("[\n");
            for (int i = 0; i < list.size(); i++) {
                spaces(out, indent + 2);
                pretty(out, list.get(i), indent + 2);
                if (i + 1 < list.size()) {
                    out.append(',');
                }
                out.append('\n');
            }
            spaces(out, indent);
            out.append(']');
        } else {
            write(out, value);
        }
    }

    private static void spaces(StringBuilder out, int count) {
        for (int i = 0; i < count; i++) {
            out.append(' ');
        }
    }

    private static void write(StringBuilder out, Object value) {
        if (value == null) {
            out.append("null");
        } else if (value instanceof String) {
            string(out, (String) value);
        } else if (value instanceof Number) {
            out.append(value);
        } else if (value instanceof java.lang.Number) {
            out.append(value);
        } else if (value instanceof Boolean) {
            out.append(value);
        } else if (value instanceof Map) {
            out.append('{');
            Iterator<? extends Map.Entry<?, ?>> it = ((Map<?, ?>) value).entrySet().iterator();
            while (it.hasNext()) {
                Map.Entry<?, ?> entry = it.next();
                string(out, String.valueOf(entry.getKey()));
                out.append(':');
                write(out, entry.getValue());
                if (it.hasNext()) {
                    out.append(',');
                }
            }
            out.append('}');
        } else if (value instanceof List) {
            out.append('[');
            Iterator<?> it = ((List<?>) value).iterator();
            while (it.hasNext()) {
                write(out, it.next());
                if (it.hasNext()) {
                    out.append(',');
                }
            }
            out.append(']');
        } else {
            string(out, value.toString());
        }
    }

    private static void string(StringBuilder out, String value) {
        out.append('"');
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '"': out.append("\\\""); break;
                case '\\': out.append("\\\\"); break;
                case '\b': out.append("\\b"); break;
                case '\f': out.append("\\f"); break;
                case '\n': out.append("\\n"); break;
                case '\r': out.append("\\r"); break;
                case '\t': out.append("\\t"); break;
                default:
                    if (c < 0x20) {
                        out.append(String.format("\\u%04x", (int) c));
                    } else {
                        out.append(c);
                    }
            }
        }
        out.append('"');
    }

    private Object value() {
        whitespace();
        if (index >= source.length()) {
            throw new ParseException("unexpected end of JSON");
        }
        char c = source.charAt(index);
        switch (c) {
            case '{':
            case '[':
                if (++depth > MAX_DEPTH) {
                    throw new ParseException("JSON nesting is deeper than " + MAX_DEPTH);
                }
                try {
                    return c == '{' ? object() : array();
                } finally {
                    depth--;
                }
            case '"':
                return string();
            case 't':
                expect("true");
                return Boolean.TRUE;
            case 'f':
                expect("false");
                return Boolean.FALSE;
            case 'n':
                expect("null");
                return null;
            default:
                return number();
        }
    }

    private Map<String, Object> object() {
        Map<String, Object> map = new LinkedHashMap<String, Object>();
        index++;
        whitespace();
        if (peek() == '}') {
            index++;
            return map;
        }
        while (true) {
            whitespace();
            String key = string();
            whitespace();
            if (source.charAt(index++) != ':') {
                throw new ParseException("expected ':'");
            }
            map.put(key, value());
            whitespace();
            char c = source.charAt(index++);
            if (c == '}') {
                return map;
            }
            if (c != ',') {
                throw new ParseException("expected ',' or '}'");
            }
        }
    }

    private List<Object> array() {
        List<Object> list = new ArrayList<Object>();
        index++;
        whitespace();
        if (peek() == ']') {
            index++;
            return list;
        }
        while (true) {
            list.add(value());
            whitespace();
            char c = source.charAt(index++);
            if (c == ']') {
                return list;
            }
            if (c != ',') {
                throw new ParseException("expected ',' or ']'");
            }
        }
    }

    private String string() {
        if (source.charAt(index) != '"') {
            throw new ParseException("expected string");
        }
        index++;
        StringBuilder out = new StringBuilder();
        while (true) {
            char c = source.charAt(index++);
            if (c == '"') {
                return out.toString();
            }
            if (c != '\\') {
                if (c < 0x20) {
                    throw new ParseException("unescaped control character in JSON string");
                }
                out.append(c);
                continue;
            }
            char escape = source.charAt(index++);
            switch (escape) {
                case '"': out.append('"'); break;
                case '\\': out.append('\\'); break;
                case '/': out.append('/'); break;
                case 'b': out.append('\b'); break;
                case 'f': out.append('\f'); break;
                case 'n': out.append('\n'); break;
                case 'r': out.append('\r'); break;
                case 't': out.append('\t'); break;
                case 'u':
                    if (index + 4 > source.length()) {
                        throw new ParseException("unexpected end in unicode escape");
                    }
                    String hex = source.substring(index, index + 4);
                    try {
                        out.append((char) Integer.parseInt(hex, 16));
                    } catch (NumberFormatException e) {
                        throw new ParseException("invalid unicode escape: \\u" + hex);
                    }
                    index += 4;
                    break;
                default:
                    throw new ParseException("invalid escape in JSON string: \\" + escape);
            }
        }
    }

    private Object number() {
        int start = index;
        while (index < source.length() && "+-0123456789.eE".indexOf(source.charAt(index)) >= 0) {
            index++;
        }
        String text = source.substring(start, index);
        if (text.isEmpty() || !NUMBER.matcher(text).matches()) {
            throw new ParseException("invalid JSON value");
        }
        return new Number(text);
    }

    private void expect(String literal) {
        if (!source.startsWith(literal, index)) {
            throw new ParseException("expected '" + literal + "'");
        }
        index += literal.length();
    }

    private char peek() {
        if (index >= source.length()) {
            throw new ParseException("unexpected end of JSON");
        }
        return source.charAt(index);
    }

    private void whitespace() {
        while (index < source.length()) {
            char c = source.charAt(index);
            if (c == ' ' || c == '\t' || c == '\n' || c == '\r') {
                index++;
            } else {
                return;
            }
        }
    }
}
