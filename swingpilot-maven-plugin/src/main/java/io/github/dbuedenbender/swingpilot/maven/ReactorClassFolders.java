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

import org.apache.maven.execution.MavenSession;
import org.apache.maven.model.Build;
import org.apache.maven.model.Model;
import org.apache.maven.model.io.xpp3.MavenXpp3Reader;
import org.apache.maven.project.MavenProject;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;

/**
 * Finds the compiled class folders of all modules in a Maven reactor for hot reload. The current project's output
 * folder comes first, followed by the other reactor projects and the sibling modules declared in the parent POM.
 * The parent lookup makes the sibling folders available when Maven only builds one module (for example with
 * {@code -pl} or {@code -f app/pom.xml}). POM-packaging modules have no class folder.
 */
final class ReactorClassFolders {

    private ReactorClassFolders() {
    }

    /** Class folders of the current project, all reactor projects and the sibling modules of the parent POM. */
    static List<File> resolve(MavenProject project, MavenSession session) {
        LinkedHashSet<File> folders = new LinkedHashSet<File>();
        if (project == null) {
            return new ArrayList<File>();
        }
        List<MavenProject> known = collectKnownProjects(project, session);
        Map<String, MavenProject> projectsByPom = new LinkedHashMap<String, MavenProject>();
        for (MavenProject candidate : known) {
            addProjectOutput(folders, candidate);
            File pom = candidate.getFile();
            if (pom == null && candidate.getBasedir() != null) {
                pom = new File(candidate.getBasedir(), "pom.xml");
            }
            if (pom != null) {
                projectsByPom.put(canonical(pom).getPath(), candidate);
            }
        }
        File parentPom = findParentPom(project);
        if (parentPom != null && parentPom.isFile()) {
            collectPom(parentPom, projectsByPom, folders, new HashSet<String>());
        }
        return new ArrayList<File>(folders);
    }

    private static List<MavenProject> collectKnownProjects(MavenProject project, MavenSession session) {
        LinkedHashSet<MavenProject> known = new LinkedHashSet<MavenProject>();
        addProject(known, project);
        if (session != null) {
            addProjects(known, session.getProjects());
            addProjects(known, session.getAllProjects());
            addProject(known, session.getCurrentProject());
            addProject(known, session.getTopLevelProject());
        }
        MavenProject current = project;
        Set<MavenProject> visited = new HashSet<MavenProject>();
        while (current != null && visited.add(current)) {
            MavenProject parent = current.getParent();
            if (parent != null) {
                addProject(known, parent);
                addProjects(known, parent.getCollectedProjects());
            }
            current = parent;
        }
        return new ArrayList<MavenProject>(known);
    }

    private static void addProjects(Set<MavenProject> known, List<MavenProject> projects) {
        if (projects == null) {
            return;
        }
        for (MavenProject candidate : projects) {
            addProject(known, candidate);
        }
    }

    private static void addProject(Set<MavenProject> known, MavenProject project) {
        if (project != null) {
            known.add(project);
        }
    }

    private static void addProjectOutput(Set<File> folders, MavenProject project) {
        if (project == null || "pom".equals(project.getPackaging())) {
            return;
        }
        File basedir = project.getBasedir();
        String output = project.getBuild() == null ? null : project.getBuild().getOutputDirectory();
        if (isBlank(output)) {
            if (basedir == null) {
                return;
            }
            addFolder(folders, new File(basedir, "target/classes"));
        } else {
            addFolder(folders, resolveAgainst(basedir, output));
        }
    }

    private static File findParentPom(MavenProject project) {
        File parentFile = project.getParentFile();
        if (parentFile != null && parentFile.isFile()) {
            return parentFile;
        }
        MavenProject parent = project.getParent();
        if (parent != null) {
            File file = parent.getFile();
            if (file == null && parent.getBasedir() != null) {
                file = new File(parent.getBasedir(), "pom.xml");
            }
            if (file != null && file.isFile()) {
                return file;
            }
        }
        File basedir = project.getBasedir();
        if (basedir != null && project.getModel() != null && project.getModel().getParent() != null) {
            String relative = project.getModel().getParent().getRelativePath();
            if (isBlank(relative)) {
                relative = "../pom.xml";
            }
            File candidate = new File(relative.trim());
            if (!candidate.isAbsolute()) {
                candidate = new File(basedir, relative.trim());
            }
            if (candidate.isDirectory()) {
                candidate = new File(candidate, "pom.xml");
            }
            if (candidate.isFile()) {
                return candidate;
            }
        }
        return null;
    }

    private static void collectPom(File pomFile, Map<String, MavenProject> projectsByPom,
                                   Set<File> folders, Set<String> visited) {
        String key = canonical(pomFile).getPath();
        if (!visited.add(key)) {
            return;
        }
        Model model = readModel(pomFile);
        if (model == null) {
            return;
        }
        File basedir = pomFile.getParentFile();
        MavenProject known = projectsByPom.get(key);
        boolean pomPackaging = "pom".equals(model.getPackaging())
                || known != null && "pom".equals(known.getPackaging());
        if (!pomPackaging) {
            if (known != null) {
                addProjectOutput(folders, known);
            } else if (basedir != null) {
                addFolder(folders, outputDirectory(model, basedir));
            }
        }
        if (model.getModules() == null) {
            return;
        }
        for (String module : model.getModules()) {
            File modulePom = resolveModulePom(basedir, module);
            if (modulePom != null && modulePom.isFile()) {
                collectPom(modulePom, projectsByPom, folders, visited);
            }
        }
    }

    private static Model readModel(File pomFile) {
        InputStream in = null;
        try {
            in = Files.newInputStream(pomFile.toPath());
            return new MavenXpp3Reader().read(in);
        } catch (Exception e) {
            return null;
        } finally {
            if (in != null) {
                try {
                    in.close();
                } catch (IOException ignored) {
                    // nothing to close
                }
            }
        }
    }

    private static File resolveModulePom(File parentBasedir, String module) {
        if (parentBasedir == null || isBlank(module)) {
            return null;
        }
        String value = module.trim();
        File candidate = new File(value);
        if (!candidate.isAbsolute()) {
            candidate = new File(parentBasedir, value);
        }
        if (candidate.isFile()) {
            return candidate;
        }
        if (candidate.isDirectory()) {
            return new File(candidate, "pom.xml");
        }
        if (value.endsWith(".xml")) {
            return candidate;
        }
        return new File(candidate, "pom.xml");
    }

    private static File outputDirectory(Model model, File moduleDir) {
        Build build = model.getBuild();
        Map<String, String> properties = new LinkedHashMap<String, String>();
        Properties modelProperties = model.getProperties();
        if (modelProperties != null) {
            for (String name : modelProperties.stringPropertyNames()) {
                properties.put(name, modelProperties.getProperty(name));
            }
        }
        properties.put("project.basedir", moduleDir.getAbsolutePath());
        properties.put("basedir", moduleDir.getAbsolutePath());
        File buildDirectory = new File(moduleDir, "target");
        if (build != null && !isBlank(build.getDirectory())) {
            String resolvedDirectory = interpolate(build.getDirectory(), moduleDir, properties);
            if (!resolvedDirectory.contains("${")) {
                buildDirectory = resolveAgainst(moduleDir, resolvedDirectory);
            }
        }
        properties.put("project.build.directory", buildDirectory.getAbsolutePath());
        String output = build == null ? null : build.getOutputDirectory();
        if (isBlank(output)) {
            return new File(buildDirectory, "classes");
        }
        String resolved = interpolate(output, moduleDir, properties);
        if (resolved.contains("${")) {
            return new File(buildDirectory, "classes");
        }
        return resolveAgainst(moduleDir, resolved);
    }

    private static String interpolate(String value, File basedir, Map<String, String> properties) {
        String current = value;
        for (int round = 0; round < 10; round++) {
            String next = current;
            for (Map.Entry<String, String> entry : properties.entrySet()) {
                if (entry.getKey() != null && entry.getValue() != null) {
                    next = next.replace("${" + entry.getKey() + "}", entry.getValue());
                }
            }
            if (next.equals(current)) {
                break;
            }
            current = next;
        }
        return current;
    }

    private static File resolveAgainst(File basedir, String path) {
        File file = new File(path);
        if (!file.isAbsolute() && basedir != null) {
            file = new File(basedir, path);
        }
        return file;
    }

    private static void addFolder(Set<File> folders, File folder) {
        if (folder == null) {
            return;
        }
        folders.add(folder.toPath().toAbsolutePath().normalize().toFile());
    }

    private static File canonical(File file) {
        try {
            return file.getCanonicalFile();
        } catch (IOException e) {
            return file.getAbsoluteFile();
        }
    }

    private static boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }
}
