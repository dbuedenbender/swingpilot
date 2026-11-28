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

import java.util.Random;

import static org.junit.Assert.fail;

/** Arbitrary selector text must be accepted or rejected with a SwingPilotException, never an internal error. */
public class SelectorsFuzzTest {

    @Test
    public void randomSelectorsFailCleanly() {
        Random random = new Random(7);
        char[] alphabet = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789=*_.- /[]".toCharArray();
        for (int n = 0; n < 1000; n++) {
            StringBuilder text = new StringBuilder();
            int length = random.nextInt(60);
            for (int i = 0; i < length; i++) {
                text.append(alphabet[random.nextInt(alphabet.length)]);
            }
            try {
                Selectors.normalize(text.toString());
            } catch (SwingPilotException expected) {
                // invalid selectors are expected; they carry a stable code
            } catch (RuntimeException e) {
                fail("unexpected exception for '" + text + "': " + e);
            }
        }
    }
}
