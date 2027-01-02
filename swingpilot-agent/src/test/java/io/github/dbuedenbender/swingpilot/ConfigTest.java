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

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** The switch rules with given source values, because a test cannot set environment variables. */
public class ConfigTest {

    private static boolean flag(boolean trueWins, String arg, String property, String env) {
        return Config.flag(trueWins, "arg", arg, "property", property, "env", env);
    }

    @Test
    public void theFirstSourceThatIsSetDecides() {
        assertFalse(flag(false, null, null, null));
        assertTrue(flag(false, null, null, "true "));
        assertFalse(flag(false, null, "false", "true"));
        assertTrue(flag(false, "TRUE", "false", "false"));
        assertFalse("blank means the default", flag(false, null, " ", "true"));
    }

    @Test
    public void aLockFromAnySourceWins() {
        assertTrue(flag(true, "false", "false", "true"));
        assertTrue(flag(true, "false", "true", null));
        assertTrue(flag(true, null, "", "true"));
        assertFalse(flag(true, "false", null, " "));
    }

    @Test
    public void modeTakesTheFirstNonBlankSourceAndRejectsUnknownValues() {
        assertEquals("user", Config.mode(java.util.Collections.<String, String>emptyMap(), "clickMode",
                "SWINGPILOT_CLICK_MODE", "user", "user", "fire", "mouse"));
        java.util.Map<String, String> args = new java.util.HashMap<String, String>();
        args.put("clickMode", " FIRE ");
        assertEquals("fire", Config.mode(args, "clickMode", "SWINGPILOT_CLICK_MODE", "user",
                "user", "fire", "mouse"));
        args.put("clickMode", " ");
        assertEquals("user", Config.mode(args, "clickMode", "SWINGPILOT_CLICK_MODE", "user",
                "user", "fire", "mouse"));
        args.put("clickMode", "drag");
        try {
            Config.mode(args, "clickMode", "SWINGPILOT_CLICK_MODE", "user", "user", "fire", "mouse");
            fail("unknown mode");
        } catch (IllegalArgumentException e) {
            assertEquals("agent argument clickMode must be user, fire or mouse, not 'drag'", e.getMessage());
        }
    }

    @Test
    public void anInvalidValueInAnySourceIsAnError() {
        for (String bad : new String[]{"yes", "1", "0", "on", "tru e"}) {
            for (boolean trueWins : new boolean[]{true, false}) {
                try {
                    flag(trueWins, "true", "true", bad);
                } catch (IllegalArgumentException e) {
                    assertEquals("env must be true or false, not '" + bad + "'", e.getMessage());
                    continue;
                }
                fail(bad);
            }
        }
    }
}
