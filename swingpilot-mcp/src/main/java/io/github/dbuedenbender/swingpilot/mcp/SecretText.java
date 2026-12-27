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

import io.github.dbuedenbender.swingpilot.internal.Json;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Replaces known secret values by their {@code ${variable}}.
 *
 * <p>In a plan the replacement must not hit unrelated text, so it depends on the value:
 * <ul>
 * <li>1 or 2 characters: never replaced, they occur everywhere;
 * <li>3 characters: only as a whole argument or as a whole value behind {@code =}, as in {@code text=abc};
 * <li>4 characters and more: where it stands alone, not as a part of a longer word or number;
 * <li>6 characters and more that are neither only letters nor only digits: everywhere.
 * </ul>
 * In output nothing is executed, so there 4 characters and more are replaced everywhere, shorter values where they
 * stand alone.
 */
final class SecretText {

    private static final String VARIABLE = "\\$\\{[^}]+\\}";
    private static final String WORD = "[\\p{L}\\p{N}_]";
    private static final int MIN_IN_PLAN = 3;

    /** Arguments with a fixed vocabulary: a secret that happens to be the word "click" is not the value typed. */
    private static final Set<String> KEYWORD_ARGS = Set.of("op", "action", "button", "mode", "modifiers", "keys",
            "orientation", "order", "commit");
    /** Arguments that are positions when they hold only digits. */
    private static final Set<String> POSITION_ARGS = Set.of("nth", "targetNth", "index", "indices", "row", "rows",
            "column", "window");
    private static final Set<String> TEXT_ARGS = Set.of("text", "value");

    private final Map<String, String> variables;
    private final Pattern pattern;

    private SecretText(Map<String, String> variables, List<String> alternatives) {
        this.variables = variables;
        // behind the values, so that a value "password" does not break an existing ${password}
        alternatives.add(VARIABLE);
        this.pattern = Pattern.compile(String.join("|", alternatives));
    }

    /** For the arguments of a plan. {@code variables}: variable name per secret value. */
    static SecretText forPlan(Map<String, String> variables) {
        Map<String, String> used = new LinkedHashMap<>();
        List<String> alternatives = new ArrayList<>();
        for (String value : longestFirst(variables)) {
            if (value.length() < MIN_IN_PLAN || value.matches(VARIABLE)) {
                continue;
            }
            used.put(value, variables.get(value));
            if (value.length() == MIN_IN_PLAN) {
                alternatives.add("(?<==)" + Pattern.quote(value) + "(?=$|;)");
            } else if (value.length() >= 6 && !value.matches("\\p{L}+|\\p{N}+")) {
                alternatives.add(Pattern.quote(value));
            } else {
                alternatives.add(alone(value));
            }
        }
        return new SecretText(used, alternatives);
    }

    /** For messages and reports, where a value can also be escaped as JSON or in a URL, or trimmed. */
    static SecretText forOutput(Map<String, String> variables) {
        Map<String, String> forms = new LinkedHashMap<>();
        for (Map.Entry<String, String> e : variables.entrySet()) {
            String value = e.getKey();
            String json = Json.write(value);
            String url = URLEncoder.encode(value, StandardCharsets.UTF_8);
            for (String form : List.of(value, value.trim(), json.substring(1, json.length() - 1), url, url.replace("+", "%20"))) {
                if (!form.isEmpty()) {
                    forms.putIfAbsent(form, e.getValue());
                }
            }
        }
        List<String> alternatives = new ArrayList<>();
        for (String form : longestFirst(forms)) {
            alternatives.add(form.length() >= 4 ? Pattern.quote(form) : alone(form));
        }
        return new SecretText(forms, alternatives);
    }

    private static List<String> longestFirst(Map<String, String> variables) {
        List<String> values = new ArrayList<>(variables.keySet());
        values.sort((a, b) -> b.length() - a.length());
        return values;
    }

    private static String alone(String value) {
        boolean wordStart = value.substring(0, 1).matches(WORD);
        boolean wordEnd = value.substring(value.length() - 1).matches(WORD);
        return (wordStart ? "(?<!" + WORD + ")" : "") + Pattern.quote(value) + (wordEnd ? "(?!" + WORD + ")" : "");
    }

    String replace(String text) {
        if (text == null || variables.isEmpty()) {
            return text;
        }
        Matcher m = pattern.matcher(text);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            String variable = variables.get(m.group());
            m.appendReplacement(out, Matcher.quoteReplacement(variable == null ? m.group() : placeholder(variable)));
        }
        return m.appendTail(out).toString();
    }

    /** A copy of recorded arguments without the known values, also in nested objects and lists. */
    Map<String, Object> replaceArgs(Map<String, Object> args) {
        Map<String, Object> copy = new LinkedHashMap<>();
        for (Map.Entry<String, Object> e : args.entrySet()) {
            copy.put(e.getKey(), replaceArg(e.getKey(), e.getValue()));
        }
        return copy;
    }

    private Object replaceArg(String name, Object value) {
        if (value instanceof Map) {
            return replaceArgs(Results.asMap(value));
        }
        if (value instanceof List) {
            List<Object> copy = new ArrayList<>();
            for (Object item : (List<?>) value) {
                copy.add(replaceArg(name, item));
            }
            return copy;
        }
        if (value instanceof Number && TEXT_ARGS.contains(name)) {
            String variable = variables.get(textOf(value));
            return variable == null ? value : placeholder(variable);
        }
        if (!(value instanceof String) || KEYWORD_ARGS.contains(name)
                || POSITION_ARGS.contains(name) && ((String) value).matches("[\\d,\\s]*")) {
            return value;
        }
        String variable = variables.get(value);
        return variable == null ? replace((String) value) : placeholder(variable);
    }

    static String placeholder(String variable) {
        return "${" + variable + "}";
    }

    /** The text that the endpoint gets for an argument: whole numbers without a decimal point. */
    static String textOf(Object value) {
        return value instanceof Double && (Double) value == Math.rint((Double) value)
                ? String.valueOf(((Double) value).longValue()) : String.valueOf(value);
    }
}
