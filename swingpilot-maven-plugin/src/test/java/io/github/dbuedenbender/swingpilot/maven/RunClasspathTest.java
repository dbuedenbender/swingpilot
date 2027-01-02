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
package io.github.dbuedenbender.swingpilot.maven;

import org.apache.maven.artifact.Artifact;
import org.apache.maven.artifact.DefaultArtifact;
import org.apache.maven.artifact.handler.DefaultArtifactHandler;
import org.apache.maven.execution.MavenSession;
import org.apache.maven.model.Build;
import org.apache.maven.project.MavenProject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.jar.Attributes;
import java.util.jar.JarFile;
import java.util.jar.Manifest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SuppressWarnings("deprecation")
class RunClasspathTest {

    private static MavenProject project(String artifactId, String outputDirectory) {
        MavenProject project = new MavenProject();
        project.setGroupId("test");
        project.setArtifactId(artifactId);
        project.setVersion("1.0");
        Build build = new Build();
        build.setOutputDirectory(outputDirectory);
        build.setDirectory(new File(outputDirectory).getParent());
        project.setBuild(build);
        return project;
    }

    private static Artifact artifact(String artifactId, String scope, File file) {
        DefaultArtifact artifact = new DefaultArtifact("test", artifactId, "1.0", scope, "jar", null,
                new DefaultArtifactHandler("jar"));
        artifact.setFile(file);
        return artifact;
    }

    @Test
    void putsOwnAndReactorOutputFoldersBeforeJars() {
        MavenProject app = project("app", "/work/app/target/classes");
        MavenProject lib = project("lib", "/work/lib/target/classes");
        MavenProject unused = project("unused", "/work/unused/target/classes");
        Set<Artifact> artifacts = new LinkedHashSet<Artifact>();
        artifacts.add(artifact("lib", Artifact.SCOPE_COMPILE, new File("/m2/lib-1.0.jar")));
        artifacts.add(artifact("other", Artifact.SCOPE_RUNTIME, new File("/m2/other-2.0.jar")));
        artifacts.add(artifact("test-lib", Artifact.SCOPE_TEST, new File("/m2/test-lib.jar")));
        artifacts.add(artifact("provided-lib", Artifact.SCOPE_PROVIDED, new File("/m2/provided-lib.jar")));
        app.setArtifacts(artifacts);

        MavenSession session = new MavenSession(null, (org.eclipse.aether.RepositorySystemSession) null, new org.apache.maven.execution.DefaultMavenExecutionRequest(), new org.apache.maven.execution.DefaultMavenExecutionResult());
        session.setProjects(Arrays.asList(app, lib, unused));

        List<String> entries = RunClasspath.entries(app, session);
        String libJar = new File("/m2/lib-1.0.jar").getAbsolutePath();
        String otherJar = new File("/m2/other-2.0.jar").getAbsolutePath();
        assertEquals(Arrays.asList("/work/app/target/classes", "/work/lib/target/classes", libJar, otherJar),
                entries);
        assertTrue(entries.indexOf("/work/lib/target/classes") < entries.indexOf(libJar));
        assertFalse(entries.contains("/work/unused/target/classes"));
    }

    @Test
    void handlesMissingSessionAndArtifactsWithoutDuplicates() {
        String appClasses = new File("/work/app/target/classes").getAbsolutePath();
        MavenProject app = project("app", appClasses);
        assertEquals(Arrays.asList(appClasses), RunClasspath.entries(app, null));

        Set<Artifact> artifacts = new LinkedHashSet<Artifact>();
        artifacts.add(artifact("same", Artifact.SCOPE_COMPILE, new File(appClasses)));
        app.setArtifacts(artifacts);
        assertEquals(Arrays.asList(appClasses), RunClasspath.entries(app, null));

        String dirClasses = new File("/work/dir/target/classes").getAbsolutePath();
        MavenProject consumer = project("consumer", appClasses);
        Set<Artifact> directoryArtifacts = new LinkedHashSet<Artifact>();
        directoryArtifacts.add(artifact("dir", Artifact.SCOPE_COMPILE, new File(dirClasses)));
        consumer.setArtifacts(directoryArtifacts);
        MavenProject directoryDependency = project("dir", dirClasses);
        MavenSession session = new MavenSession(null, (org.eclipse.aether.RepositorySystemSession) null, new org.apache.maven.execution.DefaultMavenExecutionRequest(), new org.apache.maven.execution.DefaultMavenExecutionResult());
        session.setProjects(Arrays.asList(consumer, directoryDependency));
        List<String> entries = RunClasspath.entries(consumer, session);
        assertEquals(Arrays.asList(appClasses, dirClasses), entries);
    }

    @Test
    void joinsWithThePlatformSeparatorAndUsesPathingJarOnlyOnLongWindowsPaths() {
        List<String> entries = new ArrayList<String>(Arrays.asList("a", "b"));
        assertEquals("a" + File.pathSeparator + "b", RunClasspath.join(entries, File.pathSeparator));
        assertFalse(RunClasspath.needsPathingJar(true, "short"));
        assertFalse(RunClasspath.needsPathingJar(false, repeat('x', RunClasspath.WINDOWS_CLASSPATH_LIMIT + 10)));
        assertTrue(RunClasspath.needsPathingJar(true, repeat('x', RunClasspath.WINDOWS_CLASSPATH_LIMIT + 1)));
    }

    private static String repeat(char c, int count) {
        StringBuilder out = new StringBuilder(count);
        for (int i = 0; i < count; i++) {
            out.append(c);
        }
        return out.toString();
    }

    @Test
    void writesAPathingJarWithClassPathUrlsInOrder(@TempDir Path temp) throws Exception {
        Path classes = Files.createDirectories(temp.resolve("classes with space"));
        Path jar = temp.resolve("library.jar");
        Files.write(jar, new byte[]{1});
        Path pathingJar = temp.resolve("nested/classpath.jar");
        RunClasspath.writePathingJar(pathingJar, Arrays.asList(classes.toString(), jar.toString()));

        assertTrue(Files.isRegularFile(pathingJar));
        JarFile file = new JarFile(pathingJar.toFile());
        try {
            Manifest manifest = file.getManifest();
            String classPath = manifest.getMainAttributes().getValue(Attributes.Name.CLASS_PATH);
            String[] urls = classPath.split(" ");
            assertEquals(2, urls.length);
            assertTrue(urls[0].endsWith("/"), urls[0]);
            assertTrue(urls[0].contains("classes%20with%20space"), urls[0]);
            assertTrue(urls[1].endsWith("library.jar"), urls[1]);
            assertFalse(urls[1].endsWith("/"), urls[1]);
        } finally {
            file.close();
        }
    }
}
