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
import org.apache.maven.execution.MavenSession;
import org.apache.maven.project.MavenProject;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.jar.Attributes;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;

/**
 * Runtime class path of a Maven project: the project's own output folder first, then the output folders of
 * other reactor modules before their jars, then the resolved runtime artifacts. On Windows a long class path is
 * written to a pathing jar so the command line stays below the platform limit.
 */
final class RunClasspath {

    /** Threshold at which the Windows command line is replaced by a pathing jar. */
    static final int WINDOWS_CLASSPATH_LIMIT = 8000;

    private RunClasspath() {
    }

    /** Class path entries in launch order, without duplicates. */
    static List<String> entries(MavenProject project, MavenSession session) {
        LinkedHashSet<String> entries = new LinkedHashSet<String>();
        if (project.getBuild() != null) {
            add(entries, project.getBuild().getOutputDirectory());
        }
        List<Artifact> artifacts = runtimeArtifacts(project);
        Set<String> artifactKeys = new HashSet<String>();
        for (Artifact artifact : artifacts) {
            artifactKeys.add(artifact.getGroupId() + ":" + artifact.getArtifactId());
        }
        if (session != null && session.getProjects() != null) {
            for (MavenProject reactorProject : session.getProjects()) {
                if (reactorProject == null || reactorProject == project) {
                    continue;
                }
                String key = reactorProject.getGroupId() + ":" + reactorProject.getArtifactId();
                if (artifactKeys.contains(key) && reactorProject.getBuild() != null) {
                    add(entries, reactorProject.getBuild().getOutputDirectory());
                }
            }
        }
        for (Artifact artifact : artifacts) {
            if (artifact.getFile() != null) {
                add(entries, artifact.getFile().getAbsolutePath());
            }
        }
        return new ArrayList<String>(entries);
    }

    private static List<Artifact> runtimeArtifacts(MavenProject project) {
        List<Artifact> artifacts = new ArrayList<Artifact>();
        if (project.getArtifacts() == null) {
            return artifacts;
        }
        for (Artifact artifact : project.getArtifacts()) {
            if (artifact == null || !isRuntimeScope(artifact.getScope())) {
                continue;
            }
            artifacts.add(artifact);
        }
        return artifacts;
    }

    private static boolean isRuntimeScope(String scope) {
        return scope == null || Artifact.SCOPE_COMPILE.equals(scope) || Artifact.SCOPE_RUNTIME.equals(scope)
                || Artifact.SCOPE_SYSTEM.equals(scope);
    }

    private static void add(LinkedHashSet<String> entries, String entry) {
        if (entry == null) {
            return;
        }
        String trimmed = entry.trim();
        if (!trimmed.isEmpty()) {
            entries.add(trimmed);
        }
    }

    static String join(List<String> entries, String separator) {
        StringBuilder out = new StringBuilder();
        for (String entry : entries) {
            if (out.length() > 0) {
                out.append(separator);
            }
            out.append(entry);
        }
        return out.toString();
    }

    static boolean needsPathingJar(boolean windows, String classpath) {
        return windows && classpath.length() > WINDOWS_CLASSPATH_LIMIT;
    }

    /** Writes a jar with a {@code Class-Path} manifest attribute pointing at all entries in order. */
    static Path writePathingJar(Path target, List<String> entries) throws IOException {
        Path parent = target.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Manifest manifest = new Manifest();
        manifest.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
        StringBuilder classPath = new StringBuilder();
        for (String entry : entries) {
            if (classPath.length() > 0) {
                classPath.append(' ');
            }
            classPath.append(toClasspathUrl(Paths.get(entry)));
        }
        manifest.getMainAttributes().putValue("Class-Path", classPath.toString());
        OutputStream out = Files.newOutputStream(target);
        try {
            JarOutputStream jar = new JarOutputStream(out, manifest);
            jar.close();
        } finally {
            out.close();
        }
        return target;
    }

    static String toClasspathUrl(Path entry) {
        Path absolute = entry.toAbsolutePath().normalize();
        String url = absolute.toUri().toASCIIString();
        if (Files.isDirectory(absolute) && !url.endsWith("/")) {
            url = url + "/";
        }
        return url;
    }
}
