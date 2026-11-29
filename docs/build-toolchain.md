# Building with a JDK 11 toolchain

The agent and the demo are compiled for Java 7 with `--release 7`. JDK 20 removed that target, so the normal
build runs on JDK 11-19. If only a newer JDK (21, 25, ...) is installed, Maven can still run on it while the
compiler uses a separate JDK 11 toolchain:

```text
Maven JVM        JDK 21 or newer
compiler         JDK 11 toolchain from ~/.m2/toolchains.xml
result           classes for Java 7 (agent, demo) and Java 11 (MCP server)
```

This is an opt-in profile. The main CI build and the release workflow keep building with JDK 11 directly; a
separate CI job validates the JDK 21 + JDK 11 toolchain path.

## Install JDK 11

Install a JDK 11, for example Eclipse Temurin 11. It does not need to be `JAVA_HOME`; the toolchain file points
at it.

## Declare the toolchain

Create `~/.m2/toolchains.xml` (`%USERPROFILE%\.m2\toolchains.xml` on Windows):

```xml
<?xml version="1.0" encoding="UTF-8"?>
<toolchains>
  <toolchain>
    <type>jdk</type>
    <provides>
      <version>11</version>
      <vendor>temurin</vendor>
    </provides>
    <configuration>
      <jdkHome>C:\Program Files\Eclipse Adoptium\jdk-11.0.xx</jdkHome>
      <!-- On Linux/macOS: /usr/lib/jvm/temurin-11-jdk -->
    </configuration>
  </toolchain>
</toolchains>
```

The important value is `<version>11</version>`; the profile asks Maven for exactly that version.

## Build

```bat
mvnw.cmd -Pjdk11-toolchain clean verify
```

```sh
./mvnw -Pjdk11-toolchain clean verify
```

To use a toolchains file outside `~/.m2`:

```bat
mvnw.cmd -Pjdk11-toolchain -t C:\path\to\toolchains.xml clean verify
```

The profile:

- skips the JDK 11-19 enforcer check on the Maven JVM;
- selects the JDK 11 toolchain for the compiler, jar and source plugins;
- skips javadoc generation, because the Maven JVM's javadoc does not accept the Java 7 target;
- runs tests on the Maven JVM (the test classes remain Java 7/11 bytecode).

The release workflow still uses `./mvnw -B -Psbom clean verify` on JDK 11; do not use this profile for a release
unless its output has been checked separately. The `jdk-toolchain` CI job runs this profile on JDK 21 with a
JDK 11 toolchain.

## Troubleshooting

### `Cannot find matching toolchain`

- Check the JDK 11 path in `toolchains.xml`.
- Check that the file is in `~/.m2/toolchains.xml` or passed with `-t`.
- Run `mvn -t ... toolchains:help` or `mvn -t ... validate -X` to see the selected toolchain.

### `Source option 7 is no longer supported`

The compiler did not use the toolchain. Confirm that the profile is active and that the XML contains
`<version>11</version>`. The enforcer is skipped by the profile; a build that still enforces the runtime JDK is
running without it.

### Javadoc jars are missing

Intentional: the profile sets `maven.javadoc.skip=true`. The normal JDK 11 build still creates them.