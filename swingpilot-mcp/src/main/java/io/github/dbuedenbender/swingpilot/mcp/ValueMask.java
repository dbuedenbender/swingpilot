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
package io.github.dbuedenbender.swingpilot.mcp;

import io.github.dbuedenbender.swingpilot.internal.Json;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Replaces the values of plan variables by {@code ${name}} in texts that leave a replay. The endpoint quotes
 * what it was given in many error messages, so a password would otherwise end up in a CI log.
 *
 * <p>Secret values are always replaced. Other values are replaced from {@link #MIN_ORDINARY_LENGTH} characters
 * on, because not every plan declares its secrets; shorter ones would only garble numbers in the message.
 */
final class ValueMask {

    static final int MIN_ORDINARY_LENGTH = 4;

    private final Map<String, String> names = new HashMap<>();
    private final Pattern pattern;

    ValueMask(Map<String, Object> variables, Set<String> secrets) {
        for (Map.Entry<String, Object> e : variables.entrySet()) {
            String value = String.valueOf(e.getValue());
            if (!secrets.contains(e.getKey()) && value.trim().length() < MIN_ORDINARY_LENGTH) {
                continue;
            }
            for (String form : List.of(value, value.trim())) {
                add(form, e.getKey());
                String json = Json.write(form);
                add(json.substring(1, json.length() - 1), e.getKey());
                add(URLEncoder.encode(form, StandardCharsets.UTF_8), e.getKey());
            }
        }
        // the longest form first, so no rest of a value stays when another one is a part of it
        List<String> forms = new ArrayList<>(names.keySet());
        forms.sort((x, y) -> y.length() - x.length());
        StringBuilder alternatives = new StringBuilder();
        for (String form : forms) {
            alternatives.append(alternatives.length() == 0 ? "" : "|").append(Pattern.quote(form));
        }
        pattern = forms.isEmpty() ? null : Pattern.compile(alternatives.toString());
    }

    private void add(String form, String name) {
        if (!form.isEmpty()) {
            names.putIfAbsent(form, name);
        }
    }

    String apply(String text) {
        if (pattern == null || text == null) {
            return text;
        }
        Matcher m = pattern.matcher(text);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            m.appendReplacement(out, Matcher.quoteReplacement("${" + names.get(m.group()) + "}"));
        }
        return m.appendTail(out).toString();
    }
}
