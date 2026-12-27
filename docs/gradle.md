# Gradle

SwingPilot is not in a public Maven repository, so Gradle uses a local copy of `swingpilot-agent.jar` from the
[GitHub release](https://github.com/dbuedenbender/swingpilot/releases) or from a source build. The examples assume
that the build applies the `application` plugin and runs the application with the task `run`.

## Java agent, no change to the application

The path of the agent jar comes from the command line or from `gradle.properties` in your user profile
(`~/.gradle/gradle.properties`), so the build stays unchanged for everyone else. Without the property, `run` starts
the application without SwingPilot. In `gradle.properties` write the path with forward slashes
(`swingpilotAgent=C:/path/to/swingpilot-agent.jar`), because a backslash is an escape character there.

Kotlin DSL (`build.gradle.kts`):

```kotlin
tasks.named<JavaExec>("run") {
    providers.gradleProperty("swingpilotAgent").orNull?.let { agent ->
        jvmArgs("-javaagent:${file(agent)}=port=8766,token=auto", "-Dswingpilot.readonly=true")
    }
}
```

Groovy DSL (`build.gradle`):

```groovy
tasks.named('run', JavaExec) {
    def agent = providers.gradleProperty('swingpilotAgent').orNull
    if (agent) {
        jvmArgs "-javaagent:${file(agent)}=port=8766,token=auto", '-Dswingpilot.readonly=true'
    }
}
```

Start it:

```bat
gradlew run -PswingpilotAgent=C:\path\to\swingpilot-agent.jar
```

`readonly=true` allows reading only. Remove it when the AI agent may act. A relative path is resolved against the
project directory.

## Library mode

If the application calls `SwingPilotServer.startIfEnabled()` itself, put the jar into the project, for example into
`libs`, and add it as a file dependency:

```kotlin
dependencies {
    implementation(files("libs/swingpilot-agent.jar"))
}

tasks.named<JavaExec>("run") {
    providers.gradleProperty("swingpilotPort").orNull?.let { systemProperty("swingpilot.port", it) }
}
```

```bat
gradlew run -PswingpilotPort=8766
```

The endpoint stays off without the port. `implementation` also puts the jar into the distribution of your
application; use the Java agent if you do not want that.

The agent runs on Java 7 or newer. If `run` uses a Java toolchain, that toolchain decides which JVM loads the agent.
