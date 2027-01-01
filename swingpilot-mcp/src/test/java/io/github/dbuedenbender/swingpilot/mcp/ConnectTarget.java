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

/** Tiny target process for {@code swing_connect_app} tests; stays alive until the test ends it. */
public final class ConnectTarget {

    private ConnectTarget() {
    }

    public static void main(String[] args) throws Exception {
        for (String arg : args) {
            if ("--fail".equals(arg)) {
                System.out.println("boot line 1");
                System.err.println("boot failed for test");
                System.exit(2);
            }
        }
        Thread.sleep(120_000L);
    }
}
