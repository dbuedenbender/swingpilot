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

import io.github.dbuedenbender.swingpilot.internal.Json;
import io.github.dbuedenbender.swingpilot.internal.TokenFiles;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.Socket;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * A running agent under test: its base URL from a system property and, for an endpoint started with
 * {@code token=auto}, the token from its token file. Without the property every contract test is skipped.
 */
final class Target {

    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    final String url;
    final int port;
    final String token;

    private Target(String url) throws Exception {
        this.url = url.replaceAll("/+$", "");
        this.port = URI.create(this.url).getPort();
        Path file = TokenFiles.file(port);
        this.token = Files.isReadable(file) ? Files.readString(file, StandardCharsets.UTF_8).trim() : "";
    }

    /** The main target (token=auto, deny list); skips the calling test class when it is not configured. */
    static Target main() throws Exception {
        return of("swingpilot.contract.url");
    }

    /** A second instance started with swingpilot.readonly=true. */
    static Target readOnly() throws Exception {
        return of("swingpilot.contract.readonlyUrl");
    }

    private static Target of(String property) throws Exception {
        String url = System.getProperty(property, "");
        assumeTrue(!url.isBlank(), property + " is not set; start the demo with contract-tests/run.ps1 or run.sh");
        return new Target(url);
    }

    /** A target at an explicit URL; used by the hot reload tests for each configured Java runtime. */
    static Target fromUrl(String url) throws Exception {
        return new Target(url);
    }

    static String q(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8);
    }

    HttpResponse<String> get(String pathAndQuery) throws Exception {
        return send(builder(pathAndQuery).GET());
    }

    HttpResponse<String> post(String path, String form) throws Exception {
        return send(builder(path).header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(form)));
    }

    /** With the client header but without the token. */
    HttpResponse<String> getWithoutToken(String path) throws Exception {
        return HTTP.send(HttpRequest.newBuilder(URI.create(url + path)).timeout(Duration.ofSeconds(15))
                .header("X-SwingPilot-Client", "contract").GET().build(), HttpResponse.BodyHandlers.ofString());
    }

    HttpResponse<String> getWithToken(String path, String token) throws Exception {
        return HTTP.send(HttpRequest.newBuilder(URI.create(url + path)).timeout(Duration.ofSeconds(15))
                .header("X-SwingPilot-Client", "contract").header("X-SwingPilot-Token", token).GET().build(),
                HttpResponse.BodyHandlers.ofString());
    }

    HttpResponse<String> send(HttpRequest.Builder b) throws Exception {
        return HTTP.send(b.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    HttpRequest.Builder builder(String path) {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(url + path)).timeout(Duration.ofSeconds(15))
                .header("X-SwingPilot-Client", "contract");
        if (!token.isEmpty()) {
            b.header("X-SwingPilot-Token", token);
        }
        return b;
    }

    /** POST that must succeed; returns the parsed JSON object. */
    Map<?, ?> ok(String path, String form) throws Exception {
        HttpResponse<String> r = post(path, form);
        assertEquals(200, r.statusCode(), path + " " + form + " -> " + r.body());
        return (Map<?, ?>) Json.parse(r.body());
    }

    /** GET that must succeed; returns the parsed JSON. */
    Object read(String pathAndQuery) throws Exception {
        HttpResponse<String> r = get(pathAndQuery);
        assertEquals(200, r.statusCode(), pathAndQuery + " -> " + r.body());
        return Json.parse(r.body());
    }

    static void assertError(HttpResponse<String> r, int status, String code) {
        assertEquals(status, r.statusCode(), r.body());
        assertTrue(r.body().contains("\"code\":\"" + code + "\""), r.body());
    }

    /** Raw HTTP/1.1, because HttpClient does not let callers set the Host header. Returns the status line. */
    String raw(String request) throws Exception {
        try (Socket socket = new Socket("127.0.0.1", port)) {
            socket.setSoTimeout(15000);
            socket.getOutputStream().write(request.getBytes(StandardCharsets.US_ASCII));
            socket.getOutputStream().flush();
            BufferedReader in = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
            StringBuilder response = new StringBuilder();
            String line;
            while ((line = in.readLine()) != null) {
                response.append(line).append('\n');
            }
            return response.toString();
        }
    }

    /** Text of the demo's status label. */
    String status() throws Exception {
        return String.valueOf(((Map<?, ?>) read("/node?selector=status")).get("text"));
    }
}
