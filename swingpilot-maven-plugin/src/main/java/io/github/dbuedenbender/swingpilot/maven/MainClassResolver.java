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

import org.apache.maven.model.Plugin;
import org.apache.maven.model.PluginExecution;
import org.apache.maven.project.MavenProject;
import org.codehaus.plexus.util.xml.Xpp3Dom;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.jar.JarFile;
import java.util.jar.Manifest;

/**
 * Finds the application's main class from the configured jar, assembly or exec plugin, from an existing jar
 * manifest, or from an explicit override. The first non-blank value wins.
 */
final class MainClassResolver {

    static final String JAR_PLUGIN = "org.apache.maven.plugins:maven-jar-plugin";
    static final String ASSEMBLY_PLUGIN = "org.apache.maven.plugins:maven-assembly-plugin";
    static final String EXEC_PLUGIN = "org.codehaus.mojo:exec-maven-plugin";

    private MainClassResolver() {
    }

    /** Returns the configured main class, or null when none can be found. */
    static String resolve(MavenProject project, String override) {
        String explicit = trimToNull(override);
        if (explicit != null) {
            return explicit;
        }
        String fromJarPlugin = fromPlugin(project, JAR_PLUGIN, true);
        if (fromJarPlugin != null) {
            return fromJarPlugin;
        }
        String fromAssemblyPlugin = fromPlugin(project, ASSEMBLY_PLUGIN, true);
        if (fromAssemblyPlugin != null) {
            return fromAssemblyPlugin;
        }
        String fromExecPlugin = fromPlugin(project, EXEC_PLUGIN, false);
        if (fromExecPlugin != null) {
            return fromExecPlugin;
        }
        return fromBuiltJar(project);
    }

    private static String fromPlugin(MavenProject project, String pluginKey, boolean archivePaths) {
        Plugin plugin = project.getPlugin(pluginKey);
        if (plugin == null) {
            return null;
        }
        List<Object> configurations = new ArrayList<Object>();
        if (plugin.getExecutions() != null) {
            for (PluginExecution execution : plugin.getExecutions()) {
                if (execution != null) {
                    configurations.add(execution.getConfiguration());
                }
            }
        }
        configurations.add(plugin.getConfiguration());
        for (Object configuration : configurations) {
            if (!(configuration instanceof Xpp3Dom)) {
                continue;
            }
            Xpp3Dom dom = (Xpp3Dom) configuration;
            String value = null;
            if (archivePaths) {
                value = childValue(dom, "archive", "manifest", "mainClass");
                if (value == null) {
                    value = childValue(dom, "archive", "manifestEntries", "Main-Class");
                }
                if (value == null) {
                    value = childValue(dom, "archive", "manifestEntries", "mainClass");
                }
            }
            if (value == null) {
                value = childValue(dom, "mainClass");
            }
            if (value != null) {
                return value;
            }
        }
        return null;
    }

    private static String fromBuiltJar(MavenProject project) {
        List<File> candidates = new ArrayList<File>();
        if (project.getArtifact() != null && project.getArtifact().getFile() != null) {
            candidates.add(project.getArtifact().getFile());
        }
        if (project.getBuild() != null && project.getBuild().getDirectory() != null
                && project.getBuild().getFinalName() != null) {
            candidates.add(new File(project.getBuild().getDirectory(),
                    project.getBuild().getFinalName() + ".jar"));
        }
        for (File candidate : candidates) {
            String main = manifestMainClass(candidate);
            if (main != null) {
                return main;
            }
        }
        return null;
    }

    private static String manifestMainClass(File jar) {
        if (jar == null || !jar.isFile()) {
            return null;
        }
        try {
            JarFile file = new JarFile(jar);
            try {
                Manifest manifest = file.getManifest();
                if (manifest == null) {
                    return null;
                }
                return trimToNull(manifest.getMainAttributes().getValue("Main-Class"));
            } finally {
                file.close();
            }
        } catch (IOException | RuntimeException ignored) {
            return null;
        }
    }

    private static String childValue(Xpp3Dom dom, String... path) {
        Xpp3Dom current = dom;
        for (String name : path) {
            if (current == null) {
                return null;
            }
            current = current.getChild(name);
        }
        if (current == null || current.getValue() == null) {
            return null;
        }
        return trimToNull(current.getValue());
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
