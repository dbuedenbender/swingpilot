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
package io.github.dbuedenbender.swingpilot.internal;

import org.junit.Test;

import java.util.Random;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.fail;

/** The JSON parser handles arbitrary text from the network; it must fail cleanly, never hang or crash. */
public class JsonFuzzTest {

    @Test
    public void randomTextEitherParsesOrThrowsAParseException() {
        Random random = new Random(42);
        char[] alphabet = "{}[],:\"'0123456789abcdefghijklmnopqrstuvwxyz \\/.-+_".toCharArray();
        for (int n = 0; n < 1000; n++) {
            StringBuilder text = new StringBuilder();
            int length = random.nextInt(80);
            for (int i = 0; i < length; i++) {
                text.append(alphabet[random.nextInt(alphabet.length)]);
            }
            try {
                Json.parse(text.toString());
            } catch (Json.ParseException expected) {
                // malformed input is allowed to fail, but only with a parse error
            } catch (RuntimeException e) {
                fail("unexpected exception for '" + text + "': " + e);
            }
        }
        assertNotNull(Json.write("ok"));
    }
}
