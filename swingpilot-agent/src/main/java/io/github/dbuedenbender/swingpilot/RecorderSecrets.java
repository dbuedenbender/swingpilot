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
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.WeakHashMap;
import javax.swing.JPasswordField;
import javax.swing.text.JTextComponent;

/**
 * Variable names for secrets. Keeps salted digests only, never the typed text. A digest ends with the length of the
 * text and 16 bits of a rolling hash, so {@link #replace} finds a secret inside another text without hashing every
 * part of it. The rules for what is replaced are those of the MCP server for its own recordings (SecretText).
 */
final class RecorderSecrets {

    static final String DEFAULT_NAME = "password";

    private static final int MIN_PART = 3;
    private static final int MAX_LENGTHS = 50;
    /** Arguments with a fixed vocabulary: a secret that happens to be the word "click" is not the value typed. */
    private static final Set<String> KEYWORD_ARGS = new HashSet<>(Arrays.asList("action", "button", "mode", "modifiers",
            "key", "order", "commit"));
    /** Arguments that are positions when they hold only digits. */
    private static final Set<String> POSITION_ARGS = new HashSet<>(Arrays.asList("nth", "index", "indices", "row", "column"));

    private static final SecureRandom RANDOM = new SecureRandom();

    private final byte[] salt = new byte[16];
    private final List<String> names = new ArrayList<>();
    private final Map<String, String> byDigest = new HashMap<>();
    private final Map<Component, Map<String, String>> byComponent = new WeakHashMap<>();
    /** Rolling hashes per length of the secret, longest first. */
    private final Map<Integer, Set<Long>> hashes = new TreeMap<>(Collections.<Integer>reverseOrder());
    private final long base = RANDOM.nextLong() | 1;
    private final String empty;
    private boolean overlapped;

    RecorderSecrets() {
        RANDOM.nextBytes(salt);
        empty = digest(new char[0]);
    }

    /** Digest of the field's text; the password array is wiped. */
    String digest(JTextComponent field) {
        return digest(field instanceof JPasswordField ? ((JPasswordField) field).getPassword()
                : field.getText().toCharArray());
    }

    /** Overwrites {@code text}. */
    String digest(char[] text) {
        byte[] bytes = new byte[text.length * 2];
        long rolling = 0;
        for (int i = 0; i < text.length; i++) {
            rolling = rolling * base + text[i] + 1;
            bytes[2 * i] = (byte) (text[i] >> 8);
            bytes[2 * i + 1] = (byte) text[i];
        }
        Arrays.fill(text, '\0');
        try {
            MessageDigest sha = MessageDigest.getInstance("SHA-256");
            sha.update(salt);
            byte[] hash = sha.digest(bytes);
            StringBuilder sb = new StringBuilder();
            for (byte b : hash) {
                sb.append(Character.forDigit(b >> 4 & 15, 16)).append(Character.forDigit(b & 15, 16));
            }
            return sb.append('/').append(text.length).append('/').append(rolling >>> 48).toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e); // every JVM has SHA-256
        } finally {
            Arrays.fill(bytes, (byte) 0);
        }
    }

    boolean isEmpty(String digest) {
        return empty.equals(digest);
    }

    /** The same component and text reuse their variable; another text gets the next free name. */
    String variable(Component c, String name, String digest) {
        Map<String, String> known = byComponent.get(c);
        if (known == null) {
            known = new HashMap<>();
            byComponent.put(c, known);
        }
        String variable = known.get(digest);
        if (variable == null && names.size() >= RecorderLog.MAX_STEPS) {
            return DEFAULT_NAME; // no step is written any more
        }
        if (variable == null) {
            String start = name != null && name.length() <= 80 && name.matches("[A-Za-z0-9_.\\-]+") ? name : DEFAULT_NAME;
            variable = newName(start);
            known.put(digest, variable);
            remember(digest);
            byDigest.put(digest, variable);
        }
        return variable;
    }

    private String newName(String start) {
        String variable = start;
        for (int i = 2; names.contains(variable); i++) {
            variable = start + i;
        }
        names.add(variable);
        return variable;
    }

    /** A secret that is in no step yet; it gets a variable when {@link #replace} finds it in one. */
    void remember(String digest) {
        String[] parts = digest.split("/");
        if (parts.length != 3 || isEmpty(digest) || byDigest.containsKey(digest) || byDigest.size() >= RecorderLog.MAX_STEPS) {
            return;
        }
        byDigest.put(digest, null);
        int length = Integer.parseInt(parts[1]);
        Set<Long> known = hashes.get(length);
        if (known == null && length >= MIN_PART && hashes.size() < MAX_LENGTHS) {
            known = new HashSet<>();
            hashes.put(length, known);
        }
        if (known != null) {
            known.add(Long.valueOf(parts[2]));
        }
    }

    /**
     * Replaces known secrets by {@code ${variable}}: from 6 characters everywhere unless they are only letters or only
     * digits, from 4 where they stand alone, with 3 as the whole text or the whole value behind {@code =}.
     */
    String replace(String text) {
        return replace(text, null);
    }

    /** Whether the last {@link #replace} met secrets that overlap, so that no variable stands for the whole part. */
    boolean overlapped() {
        return overlapped;
    }

    private String replace(String text, String mask) {
        overlapped = false;
        String[] digests = new String[text.length()];
        int[] lengths = new int[text.length()];
        for (Map.Entry<Integer, Set<Long>> e : hashes.entrySet()) {
            int length = e.getKey();
            if (length > text.length()) {
                continue;
            }
            long first = 1;
            for (int i = 0; i < length; i++) {
                first *= base;
            }
            long rolling = 0;
            for (int end = 1; end <= text.length(); end++) {
                rolling = rolling * base + text.charAt(end - 1) + 1;
                int start = end - length;
                if (start > 0) {
                    rolling -= first * (text.charAt(start - 1) + 1);
                }
                if (start < 0 || lengths[start] != 0 || !e.getValue().contains(rolling >>> 48) || !isWhole(text, start, end)) {
                    continue;
                }
                String digest = digest(text.substring(start, end).toCharArray());
                if (byDigest.containsKey(digest)) {
                    lengths[start] = length;
                    digests[start] = digest;
                }
            }
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < text.length(); ) {
            if (lengths[i] == 0) {
                sb.append(text.charAt(i++));
                continue;
            }
            int end = i + lengths[i];
            for (int k = i + 1; k < end; k++) {
                if (k + lengths[k] > end) {
                    end = k + lengths[k];
                    overlapped = true;
                }
            }
            if (mask != null) {
                sb.append(mask);
                i = end;
                continue;
            }
            String variable = byDigest.get(digests[i]);
            if (variable == null) {
                variable = newName(DEFAULT_NAME);
                byDigest.put(digests[i], variable);
            }
            sb.append("${").append(variable).append('}');
            i = end;
        }
        return sb.toString();
    }

    private static boolean isWhole(String text, int start, int end) {
        int length = end - start;
        if (length == text.length()) {
            return true;
        }
        if (length == MIN_PART) {
            return start > 0 && text.charAt(start - 1) == '=' && (end == text.length() || text.charAt(end) == ';');
        }
        boolean letters = true;
        boolean digits = true;
        for (int i = start; i < end; i++) {
            letters &= Character.isLetter(text.charAt(i));
            digits &= Character.isDigit(text.charAt(i));
        }
        return length >= 6 && !letters && !digits
                || !(isWord(text, start) && isWord(text, start - 1)) && !(isWord(text, end - 1) && isWord(text, end));
    }

    private static boolean isWord(String text, int i) {
        return i >= 0 && i < text.length() && (Character.isLetterOrDigit(text.charAt(i)) || text.charAt(i) == '_');
    }

    /** Also for steps recorded before the secret was typed. */
    void replaceIn(RecorderLog.Step s) {
        for (Map.Entry<String, Object> arg : s.args.entrySet()) {
            String name = arg.getKey();
            boolean content = "text".equals(name) || "value".equals(name);
            if (!(arg.getValue() instanceof String) || KEYWORD_ARGS.contains(name) || s.variable && content
                    || POSITION_ARGS.contains(name) && ((String) arg.getValue()).matches("[\\d,\\s]*")) {
                continue;
            }
            String text = (String) arg.getValue();
            if (("selector".equals(name) || "within".equals(name)) && isNameOfSecret(text)) {
                continue;
            }
            arg.setValue(replace(text));
            if (overlapped) {
                s.warn("two typed secrets overlap in '" + name + "', so its variable does not give the same text");
            }
        }
        for (int i = 0; i < s.warnings.size(); i++) {
            s.warnings.set(i, replace(s.warnings.get(i)));
        }
    }

    /** A component name that is spelled like a secret comes from the program, not from the person. */
    private boolean isNameOfSecret(String selector) {
        String name = selector.startsWith("name=") ? selector.substring(5) : selector;
        return byDigest.containsKey(digest(name.toCharArray()));
    }

    /** Copies of skipped actions or warnings with a mask, because a replay does not need their variables. */
    List<Map<String, Object>> replaced(List<Map<String, Object>> entries) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> entry : entries) {
            Map<String, Object> copy = new LinkedHashMap<>(entry);
            for (String key : new String[]{"reason", "target"}) {
                if (copy.get(key) != null) {
                    copy.put(key, replace(String.valueOf(copy.get(key)), CellText.MASK));
                }
            }
            out.add(copy);
        }
        return out;
    }

    /** The variable of a secret that appears again in an ordinary field ("show password"), or null. */
    String known(String text) {
        return byDigest.isEmpty() || text.isEmpty() ? null : byDigest.get(digest(text.toCharArray()));
    }

    List<String> names() {
        return new ArrayList<>(names);
    }
}
