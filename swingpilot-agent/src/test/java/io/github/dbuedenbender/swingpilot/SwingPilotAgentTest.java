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
package io.github.dbuedenbender.swingpilot;

import io.github.dbuedenbender.swingpilot.internal.Json;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * The agent entry points are normally loaded by the JVM through {@code -javaagent}; these tests call
 * them directly. {@code Instrumentation} is not used by the implementation, so {@code null} is enough.
 */
public class SwingPilotAgentTest {

    private static final String[] PROPERTIES = {"swingpilot.port", "swingpilot.token", "swingpilot.readonly",
            "swingpilot.dangerous", "swingpilot.strictSelectors", "swingpilot.clickMode", "swingpilot.hoverMode",
            "swingpilot.hotreload", "swingpilot.hotreloadFolders", "swingpilot.deny", "swingpilot.notes",
            "swingpilot.auditFile"};

    @Rule
    public TemporaryFolder temp = new TemporaryFolder();

    private final PrintStream originalErr = System.err;
    private final ByteArrayOutputStream err = new ByteArrayOutputStream();

    @Before
    public void captureErr() throws Exception {
        System.setErr(new PrintStream(err, true, "UTF-8"));
    }

    @After
    public void stop() {
        System.setErr(originalErr);
        SwingPilotServer.stop();
        for (String property : PROPERTIES) {
            System.clearProperty(property);
        }
    }

    private String err() throws Exception {
        return err.toString("UTF-8");
    }

    private static Map<?, ?> health() throws Exception {
        return (Map<?, ?>) Json.parse(RawHttp.get("/health").body);
    }

    private void refuses(String args, String... expected) throws Exception {
        err.reset();
        SwingPilotAgent.premain(args, null);
        assertFalse(args + " must not start the endpoint", SwingPilotServer.isRunning());
        for (String part : expected) {
            assertTrue(args + ": " + err(), err().contains(part));
        }
    }

    @Test
    public void startsEndpointFromAgentArguments() {
        SwingPilotAgent.premain("port = 0, token = secret", null);
        assertTrue(SwingPilotServer.isRunning());
        assertTrue(SwingPilotServer.port() > 0);
    }

    @Test
    public void fallsBackToThePortProperty() {
        System.setProperty("swingpilot.port", "0");
        System.setProperty("swingpilot.token", "none");
        SwingPilotAgent.agentmain(null, null);
        assertTrue(SwingPilotServer.isRunning());
    }

    @Test
    public void doesNotStartWithABlankPort() {
        SwingPilotAgent.premain("port= ", null);
        assertFalse(SwingPilotServer.isRunning());
    }

    @Test
    public void readonlyAsAnAgentArgumentIsEnforced() throws Exception {
        SwingPilotAgent.premain("port=0,token=none,readonly=true", null);
        assertEquals(true, health().get("readonly"));
        assertTrue(RawHttp.post("/click", "selector=x", "X-SwingPilot-Client: test").hasCode("READ_ONLY"));
    }

    @Test
    public void unknownArgumentsAndPartsWithoutAValuePreventTheStart() throws Exception {
        String allowed = "port, token, readonly, dangerous, strictSelectors";
        refuses("port=0,token=none,readOnly=true", "argument 3", allowed);
        refuses("port=0,token=none,readonly", "argument 3", allowed);
        refuses("port=0,token=none,", "argument 3", allowed);
        refuses("port=0,token=none,readonly=true,readonly=false", "readonly", "more than once");
        refuses("port=0,token=none,deny=a", "-Dswingpilot.deny");
        refuses("port=0,token=none,notes=a", "-Dswingpilot.notes");
    }

    @Test
    public void aTokenWithACommaIsRefusedWithoutPrintingIt() throws Exception {
        refuses("port=0,token=first,second", "argument 3", "comma");
        assertFalse(err(), err().contains("first") || err().contains("second"));
        refuses("port=0,token=first,sec=ond", "argument 3");
        assertFalse(err(), err().contains("first") || err().contains("sec=") || err().contains("ond"));
        SwingPilotAgent.premain("port=0,token=a=b=", null);
        assertEquals(200, RawHttp.get("/health", "X-SwingPilot-Token: a=b=").status);
    }

    @Test
    public void invalidSwitchValuesPreventTheStart() throws Exception {
        refuses("port=0,token=none,readonly=yes", "agent argument readonly", "'yes'", "true or false");
        refuses("port=0,token=none,dangerous=1", "agent argument dangerous", "'1'");
        refuses("port=0,token=none,strictSelectors=on", "agent argument strictSelectors", "'on'");
        refuses("port=0,token=none,hotreload=yes", "agent argument hotreload", "'yes'", "true or false");
        System.setProperty("swingpilot.readonly", "1");
        refuses("port=0,token=none,readonly=true", "system property swingpilot.readonly", "'1'");
    }

    @Test
    public void userInputIsTheDefaultAndTheOldDefaultsRemainAvailable() throws Exception {
        SwingPilotAgent.premain("port=0,token=none,readonly=false", null);
        assertTrue(err(), err().contains("clickMode=user hoverMode=user"));
        Map<?, ?> health = health();
        assertEquals("user", health.get("clickMode"));
        assertEquals("user", health.get("hoverMode"));
        SwingPilotServer.stop();

        System.setProperty("swingpilot.clickMode", "fire");
        SwingPilotAgent.premain("port=0,token=none,readonly=false,hoverMode=MOUSE", null);
        health = health();
        assertEquals("fire", health.get("clickMode"));
        assertEquals("mouse", health.get("hoverMode"));
        assertTrue(err(), err().contains("clickMode=fire hoverMode=mouse"));
        SwingPilotServer.stop();

        System.clearProperty("swingpilot.clickMode");
        refuses("port=0,token=none,clickMode=drag", "agent argument clickMode", "'drag'", "user");
        refuses("port=0,token=none,hoverMode=fire", "agent argument hoverMode", "'fire'");
    }

    @Test
    public void hotReloadIsOffByDefaultAndShownInHealthAndStartup() throws Exception {
        SwingPilotAgent.premain("port=0,token=none,readonly=false", null);
        assertTrue(err(), err().contains("hotreload=false hotreloadFolders=0 structuralChanges=false"));
        Map<?, ?> health = health();
        assertEquals(false, health.get("hotreload"));
        assertEquals(java.util.Arrays.asList(), health.get("hotreloadFolders"));
        assertEquals(false, health.get("structuralChanges"));
    }

    @Test
    public void hotReloadNeedsTheSwitchAndIsRejectedInReadOnlyMode() throws Exception {
        Path folder = temp.newFolder("classes").toPath();
        SwingPilotAgent.premain("port=0,token=none,readonly=true,hotreload=true,hotreloadFolders=" + folder, null);
        assertTrue(err(), err().contains("readonly=true dangerous=false strictSelectors=false token=false "
                + "denyPatterns=0 hotreload=false hotreloadFolders=1"));
        assertTrue(err(), err().contains("rejected in read-only mode"));
        Map<?, ?> health = health();
        assertEquals("hotreload is off in the default read-only mode", false, health.get("hotreload"));
        assertEquals(java.util.Arrays.asList(folder.toAbsolutePath().normalize().toString()),
                health.get("hotreloadFolders"));
        try {
            HotReload.readClass("example.Allowed");
            fail();
        } catch (SwingPilotException e) {
            assertEquals(Codes.READ_ONLY, e.code);
        }
        SwingPilotServer.stop();

        SwingPilotAgent.premain("port=0,token=none,readonly=false,hotreload=true,hotreloadFolders=" + folder, null);
        assertTrue(err(), err().contains("hotreload=true hotreloadFolders=1"));
        assertTrue(err(), err().contains("WARNING: hot reload is enabled"));
        assertEquals(true, health().get("hotreload"));
    }

    @Test
    public void hotReloadWithoutFoldersWarnsAtStartup() throws Exception {
        SwingPilotAgent.premain("port=0,token=none,readonly=false,hotreload=true", null);
        assertTrue(err(), err().contains("no class folders are configured"));
        assertEquals(true, health().get("hotreload"));
    }

    @Test
    public void anAgentArgumentWinsOverThePropertyExceptForReadonly() throws Exception {
        System.setProperty("swingpilot.dangerous", "true");
        System.setProperty("swingpilot.strictSelectors", "true");
        System.setProperty("swingpilot.readonly", "true");
        SwingPilotAgent.premain("port=0,token=none,dangerous=false,strictSelectors=false,readonly=false", null);
        Map<?, ?> health = health();
        assertEquals(false, health.get("dangerous"));
        assertEquals(false, health.get("strictSelectors"));
        assertEquals("a lock from any source holds", true, health.get("readonly"));
    }

    @Test
    public void agentArgumentsDoNotAffectALaterStart() throws Exception {
        Path folder = temp.newFolder("classes").toPath();
        SwingPilotAgent.premain("port=0,token=none,readonly=false,dangerous=true,strictSelectors=true,"
                + "hotreload=true,hotreloadFolders=" + folder, null);
        Map<?, ?> health = health();
        assertEquals(false, health.get("readonly"));
        assertEquals(true, health.get("dangerous"));
        assertEquals(true, health.get("strictSelectors"));
        assertEquals(true, health.get("hotreload"));
        assertTrue(Edt.strictSelectors());
        SwingPilotServer.stop();
        SwingPilotServer.start(0, "none");
        health = health();
        assertEquals(false, health.get("readonly"));
        assertEquals(false, health.get("dangerous"));
        assertEquals(false, health.get("strictSelectors"));
        assertEquals(false, health.get("hotreload"));
        assertEquals(java.util.Arrays.asList(), health.get("hotreloadFolders"));
        assertFalse(Edt.strictSelectors());
        assertFalse(Policy.hotReloadAllowed());
    }

    @Test
    public void agentArgumentsDoNotLiftReadOnlyForHotReload() throws Exception {
        Path folder = temp.newFolder("classes").toPath();
        SwingPilotAgent.premain("port=0,token=none,readonly=true,hotreload=true,hotreloadFolders=" + folder, null);
        Map<?, ?> health = health();
        assertEquals(true, health.get("readonly"));
        assertEquals(false, health.get("hotreload"));
    }

    @Test
    public void printsTheEffectiveSwitchesButNeverTheToken() throws Exception {
        System.setProperty("swingpilot.deny", "postButton,text=Exit");
        SwingPilotAgent.premain("port=0,token=s3cr3t,readonly= TRUE ", null);
        assertTrue(err(), err().contains("readonly=true dangerous=false strictSelectors=false token=true denyPatterns=2"));
        assertFalse(err(), err().contains("s3cr3t"));
    }

    @Test
    public void rejectsAnInvalidPort() {
        SwingPilotAgent.premain("port=not-a-number", null);
        assertFalse(SwingPilotServer.isRunning());
    }

    @Test
    public void configFileAppliesAttachSettingsAndIsDeleted() throws Exception {
        Path audit = temp.newFile("audit.jsonl").toPath();
        Path config = temp.newFile("attach.json").toPath();
        String json = "{\"readonly\":true,\"dangerous\":false,\"strictSelectors\":true,"
                + "\"deny\":\"text=Exit,postButton\",\"notes\":\"Attached read only\","
                + "\"auditFile\":\"" + audit.toString().replace("\\", "\\\\") + "\"}";
        Files.write(config, json.getBytes(StandardCharsets.UTF_8));
        SwingPilotAgent.premain("port=0,token=none,config=" + config, null);
        assertFalse("config file must be deleted after reading", Files.exists(config));
        assertTrue(SwingPilotServer.isRunning());
        assertFalse(DenyList.isEmpty());
        Map<?, ?> health = health();
        assertEquals(true, health.get("readonly"));
        assertEquals(false, health.get("dangerous"));
        assertEquals(true, health.get("strictSelectors"));
        assertEquals("Attached read only", health.get("notes"));
        assertEquals(true, health.get("audit"));
    }

    @Test
    public void configFileCarriesHotReloadAndItsClassFolders() throws Exception {
        Path folder = temp.newFolder("classes").toPath();
        Path config = temp.newFile("attach-hotreload.json").toPath();
        String json = "{\"readonly\":false,\"hotreload\":true,\"hotreloadFolders\":\""
                + folder.toString().replace("\\", "\\\\") + "\"}";
        Files.write(config, json.getBytes(StandardCharsets.UTF_8));
        SwingPilotAgent.premain("port=0,token=none,config=" + config, null);
        assertFalse("config file must be deleted after reading", Files.exists(config));
        Map<?, ?> health = health();
        assertEquals(false, health.get("readonly"));
        assertEquals(true, health.get("hotreload"));
        assertEquals(java.util.Arrays.asList(folder.toAbsolutePath().normalize().toString()),
                health.get("hotreloadFolders"));
    }

    @Test
    public void invalidAttachConfigKeepsTheEndpointOffAndIsDeleted() throws Exception {
        String[] bad = {"{\"readonly\":\"yes\"}", "{\"hotreload\":\"yes\"}", "{\"deny\":\"text=\"}",
                "{\"unknown\":\"value\"}", "{\"readonly\":"};
        for (String json : bad) {
            Path config = temp.newFile().toPath();
            Files.write(config, json.getBytes(StandardCharsets.UTF_8));
            SwingPilotAgent.premain("port=0,token=none,config=" + config, null);
            assertFalse(json + " must not start the endpoint", SwingPilotServer.isRunning());
            assertFalse(json + ": config file must be deleted", Files.exists(config));
            assertTrue(err(), err().contains("[swingpilot] endpoint not started") || err().contains("could not start"));
            SwingPilotServer.stop();
        }
    }
}
