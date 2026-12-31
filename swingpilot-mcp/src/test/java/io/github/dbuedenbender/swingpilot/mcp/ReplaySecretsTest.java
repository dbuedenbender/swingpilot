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

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.xml.parsers.DocumentBuilderFactory;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Secrets reach the application, and nothing else: not the console, not an error message, not the report. */
class ReplaySecretsTest {

    private static final String SECRET = "s3cr3t-Wert";
    private static final String LOGIN = "{\"secrets\":[\"pw\"],\"steps\":[{\"tool\":\"swing_set_text\","
            + "\"args\":{\"selector\":\"password\",\"text\":\"${pw}\"}}]}";

    @TempDir
    Path work;

    private StubEndpoint app;
    private Path report;
    /** Standard output and error of the last {@link #cli} call. */
    private String console;

    @BeforeEach
    void start() throws Exception {
        ToolCatalog.configure(ToolCatalog.Profile.ALL, true);
        app = new StubEndpoint();
        report = work.resolve("report.xml");
    }

    @AfterEach
    void stop() {
        app.close();
        ToolCatalog.configure(ToolCatalog.Profile.STANDARD, true);
    }

    private int cli(Map<String, String> env, String plan, String... options) throws Exception {
        Path file = work.resolve("plan.json");
        Files.writeString(file, plan, StandardCharsets.UTF_8);
        List<String> args = new ArrayList<>(List.of("--replay", file.toString(), "--port", String.valueOf(app.port()),
                "--delay", "0", "--report", report.toString()));
        args.addAll(Arrays.asList(options));
        PrintStream out = System.out;
        PrintStream err = System.err;
        ByteArrayOutputStream captured = new ByteArrayOutputStream();
        PrintStream both = new PrintStream(captured, true, StandardCharsets.UTF_8);
        System.setOut(both);
        System.setErr(both);
        try {
            return ReplayCli.replayMain(args.toArray(new String[0]), env::get);
        } finally {
            System.setOut(out);
            System.setErr(err);
            console = captured.toString(StandardCharsets.UTF_8);
        }
    }

    private String secretFile(String content) throws Exception {
        Path file = work.resolve("secret file.txt");
        Files.writeString(file, content, StandardCharsets.UTF_8);
        return "pw=" + file;
    }

    // ---- where values come from

    @Test
    void aVariableComesFromTheEnvironment() throws Exception {
        assertEquals(0, cli(Map.of("APP_PW", SECRET), LOGIN, "--var-env", "pw=APP_PW"), () -> console);
        assertTrue(app.posts.get(0).contains("text=" + SECRET), app.posts.get(0));
    }

    @Test
    void aVariableComesFromAFileWithoutExactlyOneLineEnd() throws Exception {
        for (String end : new String[]{"", "\n", "\r\n"}) {
            app.posts.clear();
            assertEquals(0, cli(Map.of(), LOGIN, "--var-file", secretFile(" pä=ss " + end)), () -> console);
            assertTrue(app.posts.get(0).endsWith("&op=setText") && app.posts.get(0).contains("text= pä=ss &"), app.posts.get(0));
        }
        app.posts.clear();
        assertEquals(0, cli(Map.of(), LOGIN, "--var-file", secretFile("x\n\n")), () -> console);
        assertTrue(app.posts.get(0).contains("text=x\n&"), "only one line end is removed: " + app.posts.get(0));
        app.posts.clear();
        assertEquals(0, cli(Map.of(), LOGIN, "--var-file", secretFile("\uFEFFx\r\n")), () -> console);
        assertTrue(app.posts.get(0).contains("text=x&"), "the BOM of Windows editors is no part of the value");
    }

    @Test
    void varStillWorks() throws Exception {
        assertEquals(0, cli(Map.of(), LOGIN, "--var", "pw=a=b"), () -> console);
        assertTrue(app.posts.get(0).contains("text=a=b&"), app.posts.get(0));
    }

    @Test
    void missingSourcesEndWithCodeTwoAndNameOnlyTheVariable() throws Exception {
        // the likely mistake is the value itself in the place of the source
        for (String option : new String[]{"--var-env", "--var-file"}) {
            assertEquals(2, cli(Map.of(), LOGIN, option, "pw=" + SECRET), option);
            assertTrue(console.contains("pw"), console);
            assertFalse(console.contains(SECRET), console);
            assertEquals(2, cli(Map.of(), LOGIN, option, SECRET), option);
            assertFalse(console.contains(SECRET), console);
            assertEquals(2, cli(Map.of(), LOGIN, option), option);
        }
        assertEquals(2, cli(Map.of("APP_PW", ""), LOGIN, "--var-env", "pw=APP_PW"),
                "CI systems pass an unknown secret as an empty variable");
        assertEquals(2, cli(Map.of(), LOGIN, "--var-file", "pw=" + work), "a directory");
        Path latin = work.resolve("latin1.txt");
        Files.write(latin, new byte[]{'p', (byte) 0xE4});
        assertEquals(2, cli(Map.of(), LOGIN, "--var-file", "pw=" + latin), "not UTF-8");
        assertEquals(0, app.posts.size());
    }

    @Test
    void mistypedOptionsDoNotEchoValues() throws Exception {
        assertEquals(2, cli(Map.of(), LOGIN, "--var=pw=" + SECRET));
        assertFalse(console.contains(SECRET), console);
        assertTrue(console.contains("--var"), console);
        assertEquals(2, cli(Map.of(), LOGIN, "--var", "pw=my", SECRET), "an unquoted blank in the value");
        assertFalse(console.contains(SECRET), console);
        assertEquals(2, cli(Map.of(), LOGIN, "--var", SECRET));
        assertFalse(console.contains(SECRET), console);
    }

    @Test
    void theHintForAMissingPasswordShowsTheSafeWay() throws Exception {
        assertEquals(1, cli(Map.of(), LOGIN));
        assertTrue(console.contains("--var-env pw="), console);
    }

    // ---- where values must not go

    private void assertNowhere(String... forms) throws Exception {
        String xml = Files.readString(report, StandardCharsets.UTF_8);
        String message = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(report.toFile())
                .getElementsByTagName("failure").item(0).getAttributes().getNamedItem("message").getNodeValue();
        for (String form : forms) {
            assertFalse(console.contains(form), "console: " + console);
            assertFalse(xml.contains(form) || message.contains(form), "report: " + message);
        }
        assertTrue(console.contains("${pw}") && message.contains("${pw}"), "shows which variable it was: " + message);
    }

    @Test
    void valuesEchoedByTheEndpointAreMasked() throws Exception {
        app.action(400, StubEndpoint.error("INVALID_VALUE", "'" + SECRET + "' is not valid for this field"));
        assertEquals(1, cli(Map.of("APP_PW", SECRET), LOGIN, "--var-env", "pw=APP_PW"));
        assertNowhere(SECRET);
        assertEquals(1, cli(Map.of(), LOGIN, "--var-file", secretFile(SECRET + "\n")));
        assertNowhere(SECRET);
        assertEquals(1, cli(Map.of(), LOGIN, "--var", "pw=" + SECRET));
        assertNowhere(SECRET);
    }

    @Test
    void escapedAndTrimmedFormsAreMaskedToo() throws Exception {
        String odd = " a\"b\\c<d>&e ";
        app.action(400, StubEndpoint.error("INVALID_VALUE", "raw ' a\\\"b\\\\c<d>&e ' trimmed 'a\\\"b\\\\c<d>&e'"));
        assertEquals(1, cli(Map.of("APP_PW", odd), LOGIN, "--var-env", "pw=APP_PW"));
        assertNowhere("a\"b\\c", "c<d>", "c&lt;d");

        // a failed assert quotes the JSON body as it is
        String plan = "{\"steps\":[{\"tool\":\"swing_assert\",\"args\":{\"selector\":\"x\",\"text\":\"${pw}\"}}]}";
        app.node(500, StubEndpoint.error("INTERNAL_ERROR", "a\\\"b\\\\c<d>&e"));
        assertEquals(1, cli(Map.of("APP_PW", odd), plan, "--var-env", "pw=APP_PW"));
        assertNowhere("a\\\"b", "c<d>", "c&lt;d");
    }

    @Test
    void aFailedAssertOnASecretIsMasked() throws Exception {
        app.node(200, "{\"text\":\"other\"}");
        String plan = "{\"steps\":[{\"tool\":\"swing_assert\",\"args\":{\"selector\":\"x\",\"text\":\"${pw}\"}}]}";
        assertEquals(1, cli(Map.of("APP_PW", SECRET), plan, "--var-env", "pw=APP_PW"));
        assertNowhere(SECRET);
    }

    @Test
    void shortSecretsAreMaskedButShortOrdinaryValuesStayReadable() throws Exception {
        app.action(400, StubEndpoint.error("INVALID_VALUE", "'x7' rejected in row 3"));
        assertEquals(1, cli(Map.of(), LOGIN, "--var", "pw=x7", "--var", "row=3"));
        assertNowhere("x7");
        assertTrue(console.contains("in row 3"), console);

        String sensitive = "{\"steps\":[{\"tool\":\"swing_set_text\",\"args\":{\"selector\":\"custom\",\"text\":\"${pw}\","
                + "\"sensitive\":true}}]}";
        assertEquals(1, cli(Map.of(), sensitive, "--var", "pw=x7"));
        assertNowhere("x7");
    }

    @Test
    void theStructuredResultForAnMcpClientIsMasked() throws Exception {
        app.action(400, StubEndpoint.error("INVALID_VALUE", "'" + SECRET + "' rejected"));
        Path plan = work.resolve("mcp.json");
        Files.writeString(plan, LOGIN, StandardCharsets.UTF_8);
        Map<String, Object> a = new LinkedHashMap<>();
        a.put("file", plan.toString());
        a.put("port", app.port());
        a.put("variables", Map.of("pw", SECRET));
        Map<String, Object> r = Replayer.replay(a);
        assertEquals(true, r.get("isError"));
        assertFalse(r.toString().contains(SECRET), r.toString());
    }
}
