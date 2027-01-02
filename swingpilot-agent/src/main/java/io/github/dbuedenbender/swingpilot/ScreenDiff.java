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
package io.github.dbuedenbender.swingpilot;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Compares two compact text snapshots ({@link TextView#formatAll}) and reports new, removed and changed
 * entries. Components and windows have a stable {@code uid}, so a changed line is paired with the same
 * component before and after. Window headers and the {@code focused} state are part of the snapshot, so new
 * windows, dialogs and a changed focus are part of the difference.
 */
final class ScreenDiff {

    private ScreenDiff() {
    }

    /** {@code new}, {@code added} (same list), {@code removed} and {@code changed} entries, each in screen order. */
    static Map<String, Object> diff(String before, String after) {
        Map<String, Entry> old = entries(before == null ? "" : before);
        Map<String, Entry> now = entries(after == null ? "" : after);
        List<Object> added = new ArrayList<>();
        List<Object> removed = new ArrayList<>();
        List<Object> changed = new ArrayList<>();
        for (Entry e : now.values()) {
            Entry was = old.get(e.key);
            if (was == null) {
                added.add(e.text);
            } else if (e.uid != null && !was.text.equals(e.text)) {
                Map<String, Object> pair = new LinkedHashMap<>();
                pair.put("before", was.text);
                pair.put("after", e.text);
                changed.add(pair);
            }
        }
        for (Entry e : old.values()) {
            if (!now.containsKey(e.key)) {
                removed.add(e.text);
            }
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("new", added);
        out.put("added", added);
        out.put("removed", removed);
        out.put("changed", changed);
        return out;
    }

    private static final class Entry {
        final String key;
        final String uid;
        final String text;
        final int indent;

        Entry(String key, String uid, String text, int indent) {
            this.key = key;
            this.uid = uid;
            this.text = text;
            this.indent = indent;
        }
    }

    private static Map<String, Entry> entries(String snapshot) {
        Map<String, Entry> out = new LinkedHashMap<>();
        Map<String, Integer> occurrences = new HashMap<>();
        List<Entry> parents = new ArrayList<>();
        String[] lines = snapshot.split("\n");
        for (String raw : lines) {
            if (raw.trim().isEmpty()) {
                continue;
            }
            int indent = 0;
            while (indent < raw.length() && raw.charAt(indent) == ' ') {
                indent++;
            }
            String text = raw.trim();
            while (!parents.isEmpty() && parents.get(parents.size() - 1).indent >= indent) {
                parents.remove(parents.size() - 1);
            }
            String parent = parents.isEmpty() ? "" : parents.get(parents.size() - 1).key;
            String uid = uidOf(text);
            String base = uid != null ? "uid:" + uid : "line:" + parent + '\u0001' + text;
            Integer count = occurrences.get(base);
            int n = count == null ? 0 : count;
            occurrences.put(base, n + 1);
            String key = n == 0 ? base : base + "#" + n;
            Entry entry = new Entry(key, uid, text, indent);
            out.put(key, entry);
            parents.add(entry);
        }
        return out;
    }

    /** The value of {@code uid=...} outside quoted text, or null. */
    private static String uidOf(String line) {
        boolean quoted = false;
        for (int i = 0; i + 4 < line.length(); i++) {
            char c = line.charAt(i);
            if (quoted) {
                if (c == '\\') {
                    i++;
                } else if (c == '"') {
                    quoted = false;
                }
                continue;
            }
            if (c == '"') {
                quoted = true;
                continue;
            }
            if (line.startsWith("uid=", i) && (i == 0 || line.charAt(i - 1) == ' ')) {
                int end = i + 4;
                while (end < line.length()) {
                    char v = line.charAt(end);
                    if (v == ' ' || v == ')' || v == ':' || v == ',') {
                        break;
                    }
                    end++;
                }
                if (end > i + 4) {
                    return line.substring(i + 4, end);
                }
            }
        }
        return null;
    }
}
