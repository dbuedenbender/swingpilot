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
package io.github.dbuedenbender.swingpilot.contract;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.net.http.HttpResponse;

import static io.github.dbuedenbender.swingpilot.contract.Target.q;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The direct action endpoints are aliases of /exec. Both paths must report the same status and stable code,
 * otherwise adding an operation in one place silently breaks the other.
 */
class AliasContractTest {

    private static Target t;

    @BeforeAll
    static void target() throws Exception {
        t = Target.main();
    }

    @Test
    void directActionEndpointsMatchTheExecOperation() throws Exception {
        String missing = "selector=" + q("name=doesNotExist") + "&waitMs=0";
        String[][] cases = {
            {"/click", "click", missing},
            {"/drag", "drag", "source=" + q("name=doesNotExist") + "&dx=10&waitMs=0"},
            {"/hover", "hover", missing},
            {"/setText", "setText", missing + "&text=x"},
            {"/type", "type", missing + "&text=x"},
            {"/key", "pressKey", missing + "&key=SPACE"},
            {"/select", "select", missing + "&value=x"},
            {"/value", "value", missing + "&value=x"},
            {"/check", "check", missing + "&checked=true"},
            {"/expand", "expand", missing},
            {"/menu", "menu", "path=" + q("Nope > Nope") + "&waitMs=0"},
            {"/robotClick", "robotClick", ""},
            {"/robotDrag", "robotDrag", ""}
        };
        for (String[] c : cases) {
            HttpResponse<String> direct = t.post(c[0], c[2]);
            HttpResponse<String> exec = t.post("/exec", "op=" + c[1] + (c[2].isEmpty() ? "" : "&" + c[2]));
            assertEquals(direct.statusCode(), exec.statusCode(), c[0] + " vs /exec?op=" + c[1]);
            assertEquals(code(direct), code(exec), c[0] + " vs /exec?op=" + c[1]);
        }
    }

    private static String code(HttpResponse<String> response) {
        String body = response.body();
        int start = body.indexOf("\"code\":\"");
        if (start < 0) {
            return "";
        }
        start += 8;
        int end = body.indexOf('"', start);
        return body.substring(start, end);
    }
}
