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

import java.util.Map;

/**
 * Configuration lookup: a system property first, then the environment variable. Kept apart from
 * {@link SwingPilotServer} so the rest of the endpoint does not depend on the HTTP layer.
 */
final class Config {

    private Config() {
    }

    static String get(String property, String env) {
        String v = System.getProperty(property);
        return v != null ? v : System.getenv(env);
    }

    static boolean isBlank(String s) {
        return s == null || s.trim().isEmpty();
    }

    /**
     * One on/off switch: the agent argument wins over the system property, which wins over the environment
     * variable. With {@code trueWins}, true from any of them wins, so a lock cannot be lifted by accident.
     *
     * @throws IllegalArgumentException if any of the three has a value other than true, false or blank
     */
    static boolean flag(Map<String, String> agentArgs, String name, String env, boolean trueWins) {
        String property = "swingpilot." + name;
        return flag(trueWins, "agent argument " + name, agentArgs.get(name),
                "system property " + property, System.getProperty(property),
                "environment variable " + env, System.getenv(env));
    }

    /** Pairs of source name and raw value, strongest first. A blank value means the default (false). */
    static boolean flag(boolean trueWins, String... sources) {
        Boolean first = null;
        boolean any = false;
        for (int i = 0; i < sources.length; i += 2) {
            String raw = sources[i + 1];
            if (raw == null) {
                continue;
            }
            String v = raw.trim();
            boolean value = "true".equalsIgnoreCase(v);
            if (!value && !v.isEmpty() && !"false".equalsIgnoreCase(v)) {
                throw new IllegalArgumentException(sources[i] + " must be true or false, not '" + raw + "'");
            }
            any |= value;
            if (first == null) {
                first = value;
            }
        }
        return trueWins && any || first != null && first;
    }

    static boolean strictSelectors(Map<String, String> agentArgs) {
        return flag(agentArgs, "strictSelectors", "SWINGPILOT_STRICT", false);
    }
}
