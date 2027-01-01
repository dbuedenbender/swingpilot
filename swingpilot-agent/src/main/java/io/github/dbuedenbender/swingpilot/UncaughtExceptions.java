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
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Wraps the JVM's default uncaught exception handler while the endpoint runs, so exceptions from
 * {@code invokeLater} and worker threads reach the next action answer. The wrapped handler always receives the
 * original exception too, so the application's own error handling does not change.
 */
final class UncaughtExceptions {

    static final int MAX_EXCEPTIONS = 20;
    static final int MAX_SENSITIVE_VALUES = 50;
    static final int MAX_STACK_FRAMES = 8;

    private static final Thread.UncaughtExceptionHandler WRAPPER = new Thread.UncaughtExceptionHandler() {
        @Override
        public void uncaughtException(Thread thread, Throwable failure) {
            record(thread, failure);
        }
    };

    private static Thread.UncaughtExceptionHandler previous;
    private static boolean installed;
    private static final List<Map<String, Object>> EXCEPTIONS = new ArrayList<>();
    private static final Set<String> SENSITIVE = new LinkedHashSet<>();

    private UncaughtExceptions() {
    }

    /** Wraps the handler that is set now; an already installed wrapper is kept. */
    static synchronized void install() {
        if (installed) {
            return;
        }
        previous = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler(WRAPPER);
        installed = true;
        EXCEPTIONS.clear();
        SENSITIVE.clear();
    }

    /** Restores the handler that was set before {@link #install()}. */
    static synchronized void uninstall() {
        if (!installed) {
            return;
        }
        if (Thread.getDefaultUncaughtExceptionHandler() == WRAPPER) {
            Thread.setDefaultUncaughtExceptionHandler(previous);
        }
        previous = null;
        installed = false;
        EXCEPTIONS.clear();
        SENSITIVE.clear();
    }

    private static void record(Thread thread, Throwable failure) {
        Thread.UncaughtExceptionHandler original;
        try {
            synchronized (UncaughtExceptions.class) {
                original = previous;
                if (installed) {
                    remember(failure);
                }
            }
        } catch (RuntimeException ignored) {
            // recording an exception must never stop it from reaching the original handler
            original = previous;
        }
        if (original != null) {
            original.uncaughtException(thread, failure);
        } else {
            System.err.print("Exception in thread \"" + thread.getName() + "\" ");
            failure.printStackTrace();
        }
    }

    private static void remember(Throwable failure) {
        if (EXCEPTIONS.size() >= MAX_EXCEPTIONS) {
            EXCEPTIONS.remove(0);
        }
        Map<String, Object> entry = new LinkedHashMap<>();
        entry.put("type", mask(String.valueOf(failure.getClass().getName())));
        entry.put("message", failure.getMessage() == null ? null : mask(failure.getMessage()));
        entry.put("stackTrace", mask(shortStackTrace(failure)));
        EXCEPTIONS.add(entry);
    }

    private static String shortStackTrace(Throwable failure) {
        StackTraceElement[] frames = failure.getStackTrace();
        StringBuilder trace = new StringBuilder();
        int shown = Math.min(frames.length, MAX_STACK_FRAMES);
        for (int i = 0; i < shown; i++) {
            if (i > 0) {
                trace.append('\n');
            }
            trace.append("at ").append(frames[i].toString());
        }
        if (frames.length > shown) {
            if (trace.length() > 0) {
                trace.append('\n');
            }
            trace.append("... ").append(frames.length - shown).append(" more");
        }
        return trace.toString();
    }

    /** Remembers a value that must not appear in an exception report, such as a password from a request. */
    static synchronized void rememberSensitive(String value) {
        if (value == null || value.isEmpty()) {
            return;
        }
        rememberSensitiveValue(value);
        String trimmed = value.trim();
        if (!trimmed.isEmpty() && !trimmed.equals(value)) {
            rememberSensitiveValue(trimmed);
        }
    }

    private static void rememberSensitiveValue(String value) {
        if (SENSITIVE.contains(value)) {
            return;
        }
        if (SENSITIVE.size() >= MAX_SENSITIVE_VALUES) {
            Iterator<String> it = SENSITIVE.iterator();
            it.next();
            it.remove();
        }
        SENSITIVE.add(value);
    }

    private static String mask(String text) {
        if (text == null || SENSITIVE.isEmpty()) {
            return text;
        }
        List<String> values = new ArrayList<>(SENSITIVE);
        // longest first, so a shorter value cannot leave part of a longer one behind
        for (int i = 0; i < values.size(); i++) {
            for (int j = i + 1; j < values.size(); j++) {
                if (values.get(j).length() > values.get(i).length()) {
                    String longer = values.get(j);
                    values.set(j, values.get(i));
                    values.set(i, longer);
                }
            }
        }
        String out = text;
        for (String value : values) {
            out = out.replace(value, CellText.MASK);
        }
        return out;
    }

    /** Takes the recorded exceptions since the last drain; each one is reported exactly once. */
    static synchronized List<Map<String, Object>> drain() {
        List<Map<String, Object>> out = new ArrayList<>(EXCEPTIONS);
        EXCEPTIONS.clear();
        return out;
    }

    /** Adds the pending exceptions to an action answer, if there are any. */
    static Map<String, Object> attach(Map<String, Object> answer) {
        List<Map<String, Object>> exceptions = drain();
        if (exceptions.isEmpty()) {
            return answer;
        }
        Map<String, Object> copy = new LinkedHashMap<>(answer);
        copy.put("uncaughtExceptions", exceptions);
        return copy;
    }

    static synchronized int pendingCount() {
        return EXCEPTIONS.size();
    }
}
