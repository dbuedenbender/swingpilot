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
import io.github.dbuedenbender.swingpilot.internal.Json;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * HTTP probe for one Spring compatibility combination. Waits for the demo started with the agent, then checks
 * context discovery, bean listing and opening a window and a panel bean. Run with Java 11+ and the agent jar on
 * the class path for {@code internal.Json}:
 *
 * <pre>java -cp swingpilot-agent.jar SpringProbe.java &lt;port&gt; &lt;token&gt; &lt;mode&gt; &lt;spring-version&gt; &lt;java-major&gt;</pre>
 */
public final class SpringProbe {

    private static final String PACKAGE = "io.github.dbuedenbender.swingpilot.springdemo.";
    private static final String HOST_TITLE_PREFIX = "SwingPilot Spring Demo (Spring ";

    private final String base;
    private final String token;
    private final String mode;
    private final String springVersion;
    private final String expectedJavaMajor;
    private final HttpClient http;

    private SpringProbe(String port, String token, String mode, String springVersion, String expectedJavaMajor) {
        this.base = "http://127.0.0.1:" + port;
        this.token = token;
        this.mode = mode;
        this.springVersion = springVersion;
        this.expectedJavaMajor = expectedJavaMajor;
        this.http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
    }

    public static void main(String[] args) {
        if (args.length != 5) {
            System.err.println("usage: SpringProbe <port> <token> <xml|annotation> <spring-version> <java-major>");
            System.exit(2);
        }
        try {
            new SpringProbe(args[0], args[1], args[2], args[3], args[4]).run();
            System.out.println("PASS: Spring " + args[3] + " on Java " + args[4] + " (" + args[2] + ")");
        } catch (Throwable error) {
            String message = error.getMessage();
            if (message == null || message.isEmpty()) {
                message = error.toString();
            }
            System.out.println("FAIL: " + message);
            System.exit(1);
        }
    }

    private void run() throws Exception {
        Map<?, ?> health = waitForHealth();
        check(health.get("status").equals("ok"), "/health status: " + health);
        check(javaMatches(String.valueOf(health.get("java"))),
                "expected Java " + expectedJavaMajor + " but /health reports " + health.get("java"));

        String expectedContext = "xml".equals(mode)
                ? "org.springframework.context.support.ClassPathXmlApplicationContext"
                : "org.springframework.context.annotation.AnnotationConfigApplicationContext";
        for (String path : new String[]{"/spring", "/exec?op=springContext"}) {
            Map<?, ?> context = getJson(path);
            check(context.get("found").equals(Boolean.TRUE), path + " did not find the context: " + context);
            check(context.get("springPresent").equals(Boolean.TRUE), path + " springPresent: " + context);
            check(((Number) context.get("count")).intValue() >= 1, path + " count: " + context);
            Map<?, ?> chosen = map(context.get("chosen"), path + " chosen");
            check(chosen.get("chosen").equals(Boolean.TRUE), path + " chosen flag: " + chosen);
            check(expectedContext.equals(chosen.get("type")), path + " context type: " + chosen);
            check("static-field".equals(chosen.get("source")), path + " context source: " + chosen);
            check(chosen.get("active").equals(Boolean.TRUE), path + " context active: " + chosen);
            check(!context.containsKey("error"), path + " returned an error: " + context);
            check(!context.get("message").toString().isEmpty(), path + " message is empty");
        }

        for (String path : new String[]{"/spring/beans", "/exec?op=springBeans"}) {
            Map<?, ?> beans = getJson(path);
            check(beans.get("found").equals(Boolean.TRUE), path + " found: " + beans);
            check(beans.get("springPresent").equals(Boolean.TRUE), path + " springPresent: " + beans);
            check(beans.get("readable").equals(Boolean.TRUE), path + " readable: " + beans);
            check(beans.get("truncated").equals(Boolean.FALSE), path + " truncated: " + beans);
            check(((Number) beans.get("total")).intValue() >= 3, path + " total: " + beans);
            if ("annotation".equals(mode)) {
                check(((Number) beans.get("springBeansHidden")).intValue() > 0, path + " hidden: " + beans);
            }
            Map<?, ?> frame = findBean(list(beans.get("windows"), path + " windows"), "demoFrame");
            check("singleton".equals(frame.get("scope")), path + " demoFrame scope: " + frame);
            check((PACKAGE + "DemoFrame").equals(frame.get("type")), path + " demoFrame type: " + frame);
            check(frame.get("open").equals(Boolean.FALSE), path + " demoFrame open before opening: " + frame);
            Map<?, ?> panel = findBean(list(beans.get("panels"), path + " panels"), "demoPanel");
            check("singleton".equals(panel.get("scope")), path + " demoPanel scope: " + panel);
            check((PACKAGE + "DemoPanel").equals(panel.get("type")), path + " demoPanel type: " + panel);
            check(panel.get("open").equals(Boolean.FALSE), path + " demoPanel open before opening: " + panel);
            Map<?, ?> service = findBean(list(beans.get("beans"), path + " beans"), "greetingService");
            check("singleton".equals(service.get("scope")), path + " greetingService scope: " + service);
            check((PACKAGE + "GreetingService").equals(service.get("type")), path + " greetingService type: " + service);
        }

        Map<?, ?> opened = postJson("/screen/open", "bean=demoFrame");
        check("done".equals(opened.get("status")), "open window status: " + opened);
        check(opened.get("created").equals(Boolean.TRUE), "open window created: " + opened);
        check(opened.get("reused").equals(Boolean.FALSE), "open window reused: " + opened);
        check("spring".equals(opened.get("source")), "open window source: " + opened);
        check("demoFrame".equals(opened.get("bean")), "open window bean: " + opened);
        Map<?, ?> window = map(opened.get("window"), "open window result");
        check("SwingPilot Spring Screen".equals(window.get("title")), "window title: " + window);
        String frameUid = String.valueOf(opened.get("uid"));
        check(!frameUid.isEmpty() && !"null".equals(frameUid), "window uid: " + opened);
        check(windowTitles().contains("SwingPilot Spring Screen"), "open window not in /windows: " + windowTitles());
        Map<?, ?> openedBeans = getJson("/spring/beans");
        Map<?, ?> openFrame = findBean(list(openedBeans.get("windows"), "windows after open"), "demoFrame");
        check(openFrame.get("open").equals(Boolean.TRUE), "demoFrame not marked open: " + openFrame);

        Map<?, ?> again = postJson("/screen/open", "bean=demoFrame");
        check(again.get("reused").equals(Boolean.TRUE), "second open window not reused: " + again);
        check(again.get("created").equals(Boolean.FALSE), "second open window created: " + again);
        check(frameUid.equals(String.valueOf(again.get("uid"))), "second open window uid: " + again);

        Map<?, ?> openedPanel = postJson("/screen/open", "bean=demoPanel");
        check("done".equals(openedPanel.get("status")), "open panel status: " + openedPanel);
        check(openedPanel.get("created").equals(Boolean.TRUE), "open panel created: " + openedPanel);
        check(openedPanel.get("reused").equals(Boolean.FALSE), "open panel reused: " + openedPanel);
        check("spring".equals(openedPanel.get("source")), "open panel source: " + openedPanel);
        check("demoPanel".equals(openedPanel.get("bean")), "open panel bean: " + openedPanel);
        Map<?, ?> panelWindow = map(openedPanel.get("window"), "open panel window");
        check("demoPanel".equals(panelWindow.get("title")), "panel frame title: " + panelWindow);
        check(windowTitles().contains("demoPanel"), "panel frame not in /windows: " + windowTitles());
        Map<?, ?> panelBeans = getJson("/spring/beans");
        Map<?, ?> openPanel = findBean(list(panelBeans.get("panels"), "panels after open"), "demoPanel");
        check(openPanel.get("open").equals(Boolean.TRUE), "demoPanel not marked open: " + openPanel);

        Map<?, ?> panelAgain = postJson("/screen/open", "bean=demoPanel");
        check(panelAgain.get("reused").equals(Boolean.TRUE), "second open panel not reused: " + panelAgain);
        check(panelAgain.get("created").equals(Boolean.FALSE), "second open panel created: " + panelAgain);
    }

    private Map<?, ?> waitForHealth() throws Exception {
        String expectedTitle = HOST_TITLE_PREFIX + springVersion + ")";
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        Exception last = null;
        String lastBody = "";
        while (System.nanoTime() < deadline) {
            try {
                HttpResponse<String> response = send(request("/health").GET().build());
                lastBody = response.body();
                if (response.statusCode() == 200) {
                    Map<?, ?> health = map(Json.parse(response.body()), "/health");
                    List<?> titles = list(health.get("titles"), "/health titles");
                    if ("ok".equals(health.get("status")) && titles.contains(expectedTitle)) {
                        return health;
                    }
                }
            } catch (Exception error) {
                last = error;
            }
            Thread.sleep(250);
        }
        throw new AssertionError("endpoint did not become ready with title '" + expectedTitle + "'"
                + (lastBody.isEmpty() ? "" : "; last /health: " + lastBody)
                + (last == null ? "" : "; last error: " + last));
    }

    private boolean javaMatches(String java) {
        if ("7".equals(expectedJavaMajor)) {
            return java.startsWith("1.7");
        }
        if ("8".equals(expectedJavaMajor)) {
            return java.startsWith("1.8");
        }
        return java.startsWith(expectedJavaMajor + ".") || java.equals(expectedJavaMajor);
    }

    private List<String> windowTitles() throws Exception {
        java.util.List<String> titles = new java.util.ArrayList<>();
        for (Object item : list(getJsonRaw("/windows"), "/windows")) {
            Map<?, ?> window = map(item, "/windows entry");
            if (window.get("title") != null) {
                titles.add(String.valueOf(window.get("title")));
            }
        }
        return titles;
    }

    private Map<?, ?> getJson(String path) throws Exception {
        return map(getJsonRaw(path), path);
    }

    private Object getJsonRaw(String path) throws Exception {
        HttpResponse<String> response = send(request(path).GET().build());
        check(response.statusCode() == 200, path + " -> HTTP " + response.statusCode() + ": " + response.body());
        Object parsed = Json.parse(response.body());
        if (parsed instanceof Map<?, ?>) {
            check(!((Map<?, ?>) parsed).containsKey("error"), path + " returned an error: " + response.body());
        }
        return parsed;
    }

    private Map<?, ?> postJson(String path, String form) throws Exception {
        HttpRequest request = request(path)
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(form, StandardCharsets.UTF_8))
                .build();
        HttpResponse<String> response = send(request);
        check(response.statusCode() == 200, path + " -> HTTP " + response.statusCode() + ": " + response.body());
        Map<?, ?> body = map(Json.parse(response.body()), path);
        check(!body.containsKey("error"), path + " returned an error: " + response.body());
        return body;
    }

    private HttpRequest.Builder request(String path) {
        return HttpRequest.newBuilder(URI.create(base + path))
                .timeout(Duration.ofSeconds(15))
                .header("X-SwingPilot-Client", "spring-matrix")
                .header("X-SwingPilot-Token", token);
    }

    private HttpResponse<String> send(HttpRequest request) throws Exception {
        return http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private static Map<?, ?> map(Object value, String label) {
        check(value instanceof Map<?, ?>, label + " is not a JSON object: " + value);
        return (Map<?, ?>) value;
    }

    private static List<?> list(Object value, String label) {
        check(value instanceof List<?>, label + " is not a JSON array: " + value);
        return (List<?>) value;
    }

    private static Map<?, ?> findBean(List<?> beans, String name) {
        for (Object item : beans) {
            Map<?, ?> bean = map(item, "bean entry");
            if (name.equals(bean.get("name"))) {
                return bean;
            }
        }
        throw new AssertionError("bean '" + name + "' not found in " + beans);
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
