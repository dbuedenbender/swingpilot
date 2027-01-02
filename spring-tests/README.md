# Spring compatibility tests

SwingPilot finds Spring contexts, lists beans and opens screen beans by reflection only, with no Spring
dependency in the agent, the MCP server or the Maven plugin. Since reflection can break between Spring
releases without a compiler error, this directory contains a small Swing demo with a real Spring context
(XML and annotation configuration) and a runner that exercises it on each supported combination.

| Spring | Java | Profiles | Configurations |
|---|---|---|---|
| 3.2.18.RELEASE | 7 | `spring3` | XML and annotations |
| 4.3.30.RELEASE | 8 | `spring4` | XML and annotations |
| 5.3.39 | 8 | `spring5` | XML and annotations |
| 6.2.19 | 17 | `spring6` | XML and annotations |

For every combination the demo runs with the agent and the probe checks:

- context discovery through `GET /spring` and `GET /exec?op=springContext`
  (`found`, `springPresent`, the context type and active state, static-field source);
- bean listing through `GET /spring/beans` and `GET /exec?op=springBeans`
  (`greetingService`, the lazy `demoFrame` window and the lazy `demoPanel` panel, hidden Spring beans);
- opening a screen through `POST /screen/open`: `demoFrame` creates a window and is reused on a second call,
  `demoPanel` creates a frame around the panel; the bean listing marks both open afterwards;
- the endpoint runs on the expected Java major and Spring version (reported in the host window title).

Spring is not part of the Maven reactor. `pom.xml` in this directory is only used to download the transitive
runtime jars for the selected profile into a temporary directory, and the demo sources are compiled with the
target JDK. Nothing from here is installed, deployed or bundled into a published SwingPilot artifact.

## Running one combination

Needs a running Maven JDK 11–19 in `JAVA_HOME`, the target JDK passed as `--java-home` / `-JavaHome`, and a
display (Linux CI uses `xvfb-run`). The agent jar is built unless `--skip-build` / `-SkipBuild` is given.

Linux or macOS with a display:

```sh
JAVA_HOME=/path/to/jdk-11 bash spring-tests/run.sh \
    --spring-version 6.2.19 --profile spring6 --java-home /path/to/jdk-17
```

Windows desktop:

```powershell
$env:JAVA_HOME = 'C:\path\to\jdk-11'
powershell -File spring-tests\run.ps1 `
    -SpringVersion 6.2.19 -SpringProfile spring6 -JavaHome C:\path\to\jdk-17
```

CI runs the matrix in the `spring` job of `.github/workflows/build.yml`. Each combination is a separate job
named `Spring <version> on Java <major>`, so a failure identifies the affected Spring version at once.
