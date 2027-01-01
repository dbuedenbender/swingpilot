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

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

/**
 * HTTP/1.1 over a plain socket. The tests compile for Java 7 (no java.net.http), and HttpURLConnection does
 * not let callers set the Host header, which the DNS rebinding tests need.
 */
final class RawHttp {

    final int status;
    final String body;
    /** Exact response bytes, for binary responses such as PNG screenshots. */
    final byte[] raw;

    private RawHttp(int status, byte[] raw) {
        this.status = status;
        this.raw = raw;
        this.body = new String(raw, StandardCharsets.UTF_8);
    }

    static RawHttp get(String path, String... headers) throws Exception {
        return send("GET", path, null, headers);
    }

    static RawHttp post(String path, String body, String... headers) throws Exception {
        return send("POST", path, body, headers);
    }

    /** headers: "Name: value" lines; a Host line replaces the default 127.0.0.1:port. */
    static RawHttp send(String method, String path, String body, String... headers) throws Exception {
        int port = SwingPilotServer.port();
        StringBuilder request = new StringBuilder();
        request.append(method).append(' ').append(path).append(" HTTP/1.1\r\n");
        boolean hasHost = false;
        for (String h : headers) {
            hasHost |= h.toLowerCase().startsWith("host:");
            request.append(h).append("\r\n");
        }
        if (!hasHost) {
            request.append("Host: 127.0.0.1:").append(port).append("\r\n");
        }
        byte[] payload = body == null ? new byte[0] : body.getBytes(StandardCharsets.UTF_8);
        if (body != null) {
            request.append("Content-Type: application/x-www-form-urlencoded\r\n");
            request.append("Content-Length: ").append(payload.length).append("\r\n");
        }
        request.append("Connection: close\r\n\r\n");
        try (Socket socket = new Socket("127.0.0.1", port)) {
            socket.setSoTimeout(15000);
            OutputStream out = socket.getOutputStream();
            out.write(request.toString().getBytes(StandardCharsets.US_ASCII));
            out.write(payload);
            out.flush();
            byte[] response = readAll(socket.getInputStream());
            String head = new String(response, StandardCharsets.ISO_8859_1);
            int status = Integer.parseInt(head.substring(9, 12));
            int split = head.indexOf("\r\n\r\n");
            int offset = split < 0 ? response.length : split + 4;
            byte[] responseBody = new byte[response.length - offset];
            System.arraycopy(response, offset, responseBody, 0, responseBody.length);
            return new RawHttp(status, responseBody);
        }
    }

    private static byte[] readAll(InputStream in) throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int n;
        try {
            while ((n = in.read(buffer)) > 0) {
                bytes.write(buffer, 0, n);
            }
        } catch (java.net.SocketException e) {
            // the server may reset the connection after answering an oversized request; keep what arrived
        }
        return bytes.toByteArray();
    }

    boolean hasCode(String code) {
        return body.contains("\"code\":\"" + code + "\"");
    }

    @Override
    public String toString() {
        return status + " " + body;
    }
}
