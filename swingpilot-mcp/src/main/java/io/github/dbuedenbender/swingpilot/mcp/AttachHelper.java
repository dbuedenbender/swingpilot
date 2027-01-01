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

/**
 * Runs the Attach API in a JDK process when the MCP server itself runs on a JRE without the {@code jdk.attach}
 * module. Usage: {@code AttachHelper <pid> <agent-jar> <agent-args>}.
 */
public final class AttachHelper {

    private AttachHelper() {
    }

    public static void main(String[] args) {
        if (args.length != 3) {
            System.out.println("ERROR\tjava.lang.IllegalArgumentException\tusage: AttachHelper <pid> <jar> <args>");
            System.exit(2);
        }
        try {
            AttachApi.load(Long.parseLong(args[0]), args[1], args[2]);
        } catch (Throwable e) {
            String message = e.getMessage() == null ? "" : e.getMessage().replace('\t', ' ').replace('\n', ' ');
            System.out.println("ERROR\t" + e.getClass().getName() + "\t" + message);
            System.exit(1);
        }
    }
}
