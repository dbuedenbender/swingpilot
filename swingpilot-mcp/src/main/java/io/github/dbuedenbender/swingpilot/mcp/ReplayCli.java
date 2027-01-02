/*
 * Copyright 2026 SwingPilot contributors
 * Derived from FxPilot 1.1.1 (https://github.com/dbuedenbender/fxpilot), Copyright 2026 FxPilot contributors.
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

import java.io.IOException;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.UnaryOperator;

/** {@code java -jar swingpilot.jar --replay plan.json [options]}. */
final class ReplayCli {

    private ReplayCli() {
    }

    static int replayMain(String[] args) throws Exception {
        return replayMain(args, System::getenv);
    }

    static int replayMain(String[] args, UnaryOperator<String> env) throws Exception {
        Replayer.cliMode = true;
        try {
            return replayCli(args, env);
        } finally {
            Replayer.cliMode = false;
        }
    }

    private static int replayCli(String[] args, UnaryOperator<String> env) throws Exception {
        if (args.length < 2) {
            System.err.println("Usage: java -jar swingpilot.jar --replay <plan.json> "
                    + "[--port <n>] [--delay <ms>] [--continue-on-error] [--retry <n>] "
                    + "[--screenshot-on-failure] [--screenshot-dir <dir>] [--report <xml>] [--var name=value] "
                    + "[--var-env name=ENVIRONMENT_VARIABLE] [--var-file name=path] [--dry-run] [--list-steps]");
            System.err.println("Use --var-env or --var-file for secrets; a --var value shows up in the process list.");
            return 2;
        }
        Map<String, Object> a = new LinkedHashMap<>();
        a.put("file", args[1]);
        Map<String, Object> variables = new LinkedHashMap<>();
        Set<String> secretNames = new LinkedHashSet<>();
        try {
            for (int i = 2; i < args.length; i++) {
                switch (args[i]) {
                    case "--port":
                        a.put("port", Integer.parseInt(args[++i]));
                        break;
                    case "--delay":
                        a.put("delayMs", Long.parseLong(args[++i]));
                        break;
                    case "--continue-on-error":
                        a.put("stopOnError", false);
                        break;
                    case "--retry":
                        a.put("retries", Integer.parseInt(args[++i]));
                        break;
                    case "--screenshot-on-failure":
                        a.put("screenshotOnFailure", true);
                        break;
                    case "--screenshot-dir":
                        a.put("screenshotDir", args[++i]);
                        break;
                    case "--dry-run":
                        a.put("dryRun", true);
                        break;
                    case "--list-steps":
                        a.put("listSteps", true);
                        break;
                    case "--report":
                        a.put("junitReport", args[++i]);
                        break;
                    case "--var":
                    case "--var-env":
                    case "--var-file": {
                        String option = args[i];
                        String assignment = args[++i];
                        int eq = assignment.indexOf('=');
                        if (eq <= 0) {
                            throw new ToolError("Invalid " + option + ", use " + option + " name="
                                    + ("--var".equals(option) ? "value" : "--var-env".equals(option)
                                    ? "ENVIRONMENT_VARIABLE" : "path"));
                        }
                        String name = assignment.substring(0, eq);
                        String source = assignment.substring(eq + 1);
                        if ("--var".equals(option)) {
                            variables.put(name, source);
                        } else {
                            variables.put(name, "--var-env".equals(option) ? fromEnvironment(name, env.apply(source))
                                    : fromFile(name, source));
                            secretNames.add(name);
                        }
                        break;
                    }
                    default:
                        // a typo such as --prot must not silently replay against the default port
                        throw new ToolError(unknown(args[i], i));
                }
            }
        } catch (ToolError e) {
            System.err.println(e.getMessage());
            return 2;
        } catch (ArrayIndexOutOfBoundsException | NumberFormatException e) {
            System.err.println("Invalid argument: " + e.getMessage());
            return 2;
        }
        if (!variables.isEmpty()) {
            a.put("variables", variables);
            a.put(Replayer.SECRET_NAMES, secretNames);
        }
        Map<String, Object> result;
        try {
            result = Replayer.replay(a);
        } catch (ToolError e) {
            System.err.println(e.getMessage());
            return 2;
        } catch (Exception e) {
            // Malformed plan JSON/structure and I/O errors should be a clean CLI error, not a stack trace.
            System.err.println("Replay failed: " + e.getMessage());
            return 2;
        }
        System.out.println(Results.textOf(result));
        return Boolean.TRUE.equals(result.get("isError")) ? 1 : 0;
    }

    /**
     * The messages below name the variable but not its source: the likely mistake is to pass the secret itself
     * where the name of the environment variable or the path belongs.
     */
    private static String fromEnvironment(String name, String value) {
        if (value == null || value.isEmpty()) {
            throw new ToolError("--var-env " + name + ": the environment variable is not set or empty");
        }
        return value;
    }

    /** The UTF-8 content without exactly one line end, which editors and echo append. */
    private static String fromFile(String name, String path) {
        String text;
        try {
            text = Plan.read(Path.of(path));
        } catch (IOException | InvalidPathException e) {
            throw new ToolError("--var-file " + name + ": the file cannot be read as UTF-8 text ("
                    + e.getClass().getSimpleName() + ")");
        }
        if (text.endsWith("\r\n")) {
            return text.substring(0, text.length() - 2);
        }
        return text.endsWith("\n") ? text.substring(0, text.length() - 1) : text;
    }

    /** Shows the option name only; the rest may be a value, such as --var=pw=secret or one with a blank. */
    private static String unknown(String arg, int position) {
        String option = arg.indexOf('=') < 0 ? arg : arg.substring(0, arg.indexOf('='));
        return option.matches("--[a-z-]+") ? "Unknown option: " + option
                : "Unexpected argument at position " + (position + 1) + " (quote values that contain blanks)";
    }
}
