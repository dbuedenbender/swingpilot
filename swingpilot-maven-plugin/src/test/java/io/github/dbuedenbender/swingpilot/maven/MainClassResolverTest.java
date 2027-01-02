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

import org.apache.maven.model.Build;
import org.apache.maven.model.Plugin;
import org.apache.maven.model.PluginExecution;
import org.apache.maven.project.MavenProject;
import org.codehaus.plexus.util.xml.Xpp3Dom;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.jar.Attributes;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class MainClassResolverTest {

    private static MavenProject project(Build build) {
        MavenProject project = new MavenProject();
        project.setGroupId("test");
        project.setArtifactId("app");
        project.setVersion("1.0");
        project.setPackaging("jar");
        project.setBuild(build);
        return project;
    }

    private static Build build() {
        Build build = new Build();
        build.setDirectory("target");
        build.setFinalName("app-1.0");
        return build;
    }

    private static Plugin plugin(String groupId, String artifactId, Xpp3Dom configuration) {
        Plugin plugin = new Plugin();
        plugin.setGroupId(groupId);
        plugin.setArtifactId(artifactId);
        plugin.setConfiguration(configuration);
        return plugin;
    }

    private static Xpp3Dom child(Xpp3Dom parent, String name, String value) {
        Xpp3Dom child = new Xpp3Dom(name);
        if (value != null) {
            child.setValue(value);
        }
        parent.addChild(child);
        return child;
    }

    @Test
    void explicitOverrideWinsOverEverySetting() {
        Build build = build();
        Xpp3Dom configuration = new Xpp3Dom("configuration");
        child(configuration, "mainClass", "from.plugin.Main");
        build.addPlugin(plugin("org.codehaus.mojo", "exec-maven-plugin", configuration));
        MavenProject project = project(build);
        assertEquals("explicit.Main", MainClassResolver.resolve(project, " explicit.Main "));
        assertEquals("from.plugin.Main", MainClassResolver.resolve(project, "  "));
    }

    @Test
    void readsTheJarPluginManifestEntries() {
        Build build = build();
        Xpp3Dom configuration = new Xpp3Dom("configuration");
        Xpp3Dom archive = child(configuration, "archive", null);
        Xpp3Dom entries = child(archive, "manifestEntries", null);
        child(entries, "Main-Class", "demo.JarEntries");
        build.addPlugin(plugin("org.apache.maven.plugins", "maven-jar-plugin", configuration));
        assertEquals("demo.JarEntries", MainClassResolver.resolve(project(build), null));
    }

    @Test
    void readsTheJarPluginArchiveManifestMainClass() {
        Build build = build();
        Xpp3Dom configuration = new Xpp3Dom("configuration");
        Xpp3Dom archive = child(configuration, "archive", null);
        Xpp3Dom manifest = child(archive, "manifest", null);
        child(manifest, "mainClass", "demo.JarManifest");
        build.addPlugin(plugin("org.apache.maven.plugins", "maven-jar-plugin", configuration));
        assertEquals("demo.JarManifest", MainClassResolver.resolve(project(build), null));
    }

    @Test
    void readsExecutionConfigurationOfTheAssemblyPlugin() {
        Build build = build();
        Xpp3Dom executionConfig = new Xpp3Dom("configuration");
        child(executionConfig, "mainClass", "demo.AssemblyExecution");
        Plugin plugin = plugin("org.apache.maven.plugins", "maven-assembly-plugin", null);
        PluginExecution execution = new PluginExecution();
        execution.setId("make-assembly");
        execution.setConfiguration(executionConfig);
        plugin.addExecution(execution);
        build.addPlugin(plugin);
        assertEquals("demo.AssemblyExecution", MainClassResolver.resolve(project(build), null));
    }

    @Test
    void readsAssemblyManifestAndExecPluginMainClass() {
        Build build = build();
        Xpp3Dom assembly = new Xpp3Dom("configuration");
        Xpp3Dom archive = child(assembly, "archive", null);
        Xpp3Dom manifest = child(archive, "manifest", null);
        child(manifest, "mainClass", "demo.AssemblyManifest");
        build.addPlugin(plugin("org.apache.maven.plugins", "maven-assembly-plugin", assembly));

        Build execBuild = build();
        Xpp3Dom exec = new Xpp3Dom("configuration");
        child(exec, "mainClass", "demo.Exec");
        execBuild.addPlugin(plugin("org.codehaus.mojo", "exec-maven-plugin", exec));
        assertEquals("demo.Exec", MainClassResolver.resolve(project(execBuild), null));
    }

    @Test
    void readsAnExistingJarManifestWhenNoPluginConfiguresIt(@TempDir Path temp) throws Exception {
        Build build = build();
        build.setDirectory(temp.toString());
        build.setFinalName("built");
        Path jar = temp.resolve("built.jar");
        Manifest manifest = new Manifest();
        manifest.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
        manifest.getMainAttributes().put(Attributes.Name.MAIN_CLASS, "demo.BuiltJar");
        OutputStream out = Files.newOutputStream(jar);
        try {
            new JarOutputStream(out, manifest).close();
        } finally {
            out.close();
        }
        assertEquals("demo.BuiltJar", MainClassResolver.resolve(project(build), null));
    }

    @Test
    void returnsNullWithoutAnyMainClass() {
        assertNull(MainClassResolver.resolve(project(build()), null));
    }
}
