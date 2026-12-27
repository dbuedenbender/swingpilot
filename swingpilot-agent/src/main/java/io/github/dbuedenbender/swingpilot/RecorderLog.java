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

import java.awt.Component;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** The recorded steps with their limits: a forgotten recording must not fill the application's memory. */
final class RecorderLog {

    static final int MAX_STEPS = 2000;
    static final int MAX_ENTRIES = 200;
    static final int MAX_CHARS = 4000000;
    static final int MAX_INTERNAL = 10;
    private static final int MAX_REASON = 500;

    /** One replayable call. The latest step can still change, e.g. from a click to a double click. */
    static final class Step {
        final String action;
        final String tool;
        final Map<String, Object> args = new LinkedHashMap<>();
        final List<String> warnings = new ArrayList<>(1);
        final WeakReference<Component> component;
        int gesture;
        boolean keyboard;
        /** Steps of one component with the same key replace each other within a gesture. */
        String merge;
        /** Row and column of a table step, for the edit that replaces its click. */
        String cell;
        /** The value is a {@code ${variable}} written by the recorder. */
        boolean variable;
        /** The text edit in progress goes on after this step. */
        boolean keepsEdit;

        Step(String action, String tool, Component component) {
            this.action = action;
            this.tool = tool;
            this.component = new WeakReference<>(component);
        }

        Step with(String name, Object value) {
            args.put(name, value);
            return this;
        }

        Step warn(String warning) {
            if (warning != null) {
                warnings.add(warning);
            }
            return this;
        }

        int chars() {
            int n = 0;
            for (Object value : args.values()) {
                n += value instanceof String ? ((String) value).length() : 0;
            }
            return n;
        }

        Object target() {
            return args.get("selector");
        }
    }

    private final List<Step> steps = new ArrayList<>();
    private final List<Map<String, Object>> skipped = new ArrayList<>();
    private int chars;
    private int dropped;
    private int internal;

    /** Once a step is dropped no later one is written: a plan may end early, but must not have holes. */
    boolean add(Step s) {
        int size = s.chars();
        if (dropped > 0 || steps.size() >= MAX_STEPS || chars + size > MAX_CHARS) {
            dropped++;
            return false;
        }
        steps.add(s);
        chars += size;
        return true;
    }

    /** The latest step, or null when there is none or later ones were dropped. */
    Step last() {
        return steps.isEmpty() || dropped > 0 ? null : steps.get(steps.size() - 1);
    }

    void removeLast() {
        chars -= steps.remove(steps.size() - 1).chars();
    }

    /** By identity; the number of steps when it is not in the log (any more). */
    int position(Step s) {
        for (int i = steps.size() - 1; i >= 0; i--) {
            if (steps.get(i) == s) {
                return i;
            }
        }
        return steps.size();
    }

    Step at(int position) {
        return position < 0 || position >= steps.size() ? null : steps.get(position);
    }

    void remove(int position) {
        chars -= steps.remove(position).chars();
    }

    /** Without room the later steps are dropped too, because a plan must not have holes. */
    void insert(int position, Step s) {
        int size = s.chars();
        if (steps.size() < MAX_STEPS && chars + size <= MAX_CHARS) {
            steps.add(position, s);
            chars += size;
            return;
        }
        while (steps.size() > position) {
            remove(steps.size() - 1);
            dropped++;
        }
        dropped++;
    }

    boolean hasGesture(int gesture) {
        for (int i = steps.size() - 1; i >= 0 && steps.get(i).gesture >= gesture; i--) {
            if (steps.get(i).gesture == gesture) {
                return true;
            }
        }
        return false;
    }

    void skip(String action, String reason, String target) {
        entry(skipped, action, reason, target, 0);
    }

    /** Only the class name: an exception message could contain text from the application. */
    void internal(Throwable t) {
        if (internal++ < MAX_INTERNAL) {
            skip("internal", t.getClass().getName(), null);
        }
    }

    int size() {
        return steps.size();
    }

    int dropped() {
        return dropped;
    }

    List<Map<String, Object>> skipped() {
        return new ArrayList<>(skipped);
    }

    List<Map<String, Object>> warnings() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (int i = 0; i < steps.size(); i++) {
            Step s = steps.get(i);
            for (String warning : s.warnings) {
                entry(out, s.action, warning, s.target() == null ? null : String.valueOf(s.target()), i + 1);
            }
        }
        return out;
    }

    List<Map<String, Object>> steps() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Step s : steps) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("tool", s.tool);
            m.put("args", new LinkedHashMap<>(s.args));
            out.add(m);
        }
        return out;
    }

    /** Before the digests are dropped; what leaves the application afterwards is free of the typed secrets. */
    void replaceSecrets(RecorderSecrets secrets) {
        for (Step s : steps) {
            secrets.replaceIn(s);
        }
        List<Map<String, Object>> clean = secrets.replaced(skipped);
        skipped.clear();
        skipped.addAll(clean);
    }

    /** The given variables that a step uses. */
    List<String> used(List<String> variables) {
        List<String> out = new ArrayList<>();
        for (String variable : variables) {
            String placeholder = "${" + variable + "}";
            boolean found = false;
            for (int i = 0; !found && i < steps.size(); i++) {
                for (Object value : steps.get(i).args.values()) {
                    found |= value instanceof String && ((String) value).contains(placeholder);
                }
            }
            if (found) {
                out.add(variable);
            }
        }
        return out;
    }

    private static void entry(List<Map<String, Object>> list, String action, String reason, String target, int step) {
        if (list.size() >= MAX_ENTRIES) {
            return;
        }
        Map<String, Object> m = new LinkedHashMap<>();
        if (list.size() == MAX_ENTRIES - 1) {
            m.put("action", "internal");
            m.put("reason", "more entries omitted");
        } else {
            m.put("action", action);
            m.put("reason", reason.length() > MAX_REASON ? reason.substring(0, MAX_REASON) + " ..." : reason);
            if (target != null) {
                m.put("target", target);
            }
            if (step > 0) {
                m.put("step", step);
            }
        }
        list.add(m);
    }
}
