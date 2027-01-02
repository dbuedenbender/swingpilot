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

import org.apache.maven.execution.DefaultMavenExecutionRequest;
import org.apache.maven.execution.DefaultMavenExecutionResult;
import org.apache.maven.execution.MavenSession;
import org.apache.maven.model.Build;
import org.apache.maven.model.Model;
import org.apache.maven.model.Parent;
import org.apache.maven.project.MavenProject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

@SuppressWarnings("deprecation")
class ReactorClassFoldersTest {

    private static void write(Path file, String text) throws Exception {
        Files.createDirectories(file.getParent());
        Files.write(file, text.getBytes(StandardCharsets.UTF_8));
    }

    private static MavenProject project(String artifactId, String packaging, Path basedir) {
        MavenProject project = new MavenProject();
        project.setGroupId("test");
        project.setArtifactId(artifactId);
        project.setVersion("1.0");
        project.setPackaging(packaging);
        project.setFile(basedir.resolve("pom.xml").toFile());
        Build build = new Build();
        build.setDirectory(basedir.resolve("target").toString());
        build.setOutputDirectory(basedir.resolve("target/classes").toString());
        project.setBuild(build);
        return project;
    }

    private static MavenSession session(MavenProject... projects) {
        MavenSession session = new MavenSession(null, null, new DefaultMavenExecutionRequest(),
                new DefaultMavenExecutionResult());
        session.setProjects(Arrays.asList(projects));
        return session;
    }

    private static String path(Path path) {
        return path.toAbsolutePath().normalize().toString();
    }

    private static List<String> paths(List<File> files) {
        List<String> result = new ArrayList<String>();
        for (File file : files) {
            result.add(file.getPath());
        }
        return result;
    }

    @Test
    void discoversSiblingModulesThroughTheParentPomWhenOnlyOneModuleIsBuilt(@TempDir Path temp) throws Exception {
        String parentPom = "<project xmlns=\"http://maven.apache.org/POM/4.0.0\">"
                + "<modelVersion>4.0.0</modelVersion>"
                + "<groupId>test</groupId><artifactId>parent</artifactId><version>1.0</version>"
                + "<packaging>pom</packaging>"
                + "<modules><module>lib</module><module>app</module><module>bom</module>"
                + "<module>custom</module></modules></project>";
        write(temp.resolve("pom.xml"), parentPom);
        write(temp.resolve("lib/pom.xml"), "<project xmlns=\"http://maven.apache.org/POM/4.0.0\">"
                + "<modelVersion>4.0.0</modelVersion><groupId>test</groupId><artifactId>lib</artifactId>"
                + "<version>1.0</version></project>");
        write(temp.resolve("app/pom.xml"), "<project xmlns=\"http://maven.apache.org/POM/4.0.0\">"
                + "<modelVersion>4.0.0</modelVersion>"
                + "<parent><groupId>test</groupId><artifactId>parent</artifactId><version>1.0</version></parent>"
                + "<artifactId>app</artifactId></project>");
        write(temp.resolve("bom/pom.xml"), "<project xmlns=\"http://maven.apache.org/POM/4.0.0\">"
                + "<modelVersion>4.0.0</modelVersion><groupId>test</groupId><artifactId>bom</artifactId>"
                + "<version>1.0</version><packaging>pom</packaging>"
                + "<modules><module>../nested</module></modules></project>");
        write(temp.resolve("nested/pom.xml"), "<project xmlns=\"http://maven.apache.org/POM/4.0.0\">"
                + "<modelVersion>4.0.0</modelVersion><groupId>test</groupId><artifactId>nested</artifactId>"
                + "<version>1.0</version></project>");
        write(temp.resolve("custom/pom.xml"), "<project xmlns=\"http://maven.apache.org/POM/4.0.0\">"
                + "<modelVersion>4.0.0</modelVersion><groupId>test</groupId><artifactId>custom</artifactId>"
                + "<version>1.0</version><properties><out>build/classes</out></properties>"
                + "<build><outputDirectory>${project.basedir}/${out}</outputDirectory></build></project>");

        MavenProject app = project("app", "jar", temp.resolve("app"));
        Parent parent = new Parent();
        parent.setGroupId("test");
        parent.setArtifactId("parent");
        parent.setVersion("1.0");
        app.getModel().setParent(parent);

        List<String> folders = paths(ReactorClassFolders.resolve(app, session(app)));
        assertEquals(Arrays.asList(path(temp.resolve("app/target/classes")),
                path(temp.resolve("lib/target/classes")),
                path(temp.resolve("nested/target/classes")),
                path(temp.resolve("custom/build/classes"))), folders);
    }

    @Test
    void includesAllReactorProjectsAndAttachedParentModulesWithoutDuplicates(@TempDir Path temp) throws Exception {
        write(temp.resolve("pom.xml"), "<project xmlns=\"http://maven.apache.org/POM/4.0.0\">"
                + "<modelVersion>4.0.0</modelVersion><groupId>test</groupId><artifactId>parent</artifactId>"
                + "<version>1.0</version><packaging>pom</packaging>"
                + "<modules><module>lib</module><module>app</module><module>extra</module></modules></project>");
        write(temp.resolve("lib/pom.xml"), "<project xmlns=\"http://maven.apache.org/POM/4.0.0\">"
                + "<modelVersion>4.0.0</modelVersion><groupId>test</groupId><artifactId>lib</artifactId>"
                + "<version>1.0</version></project>");
        write(temp.resolve("extra/pom.xml"), "<project xmlns=\"http://maven.apache.org/POM/4.0.0\">"
                + "<modelVersion>4.0.0</modelVersion><groupId>test</groupId><artifactId>extra</artifactId>"
                + "<version>1.0</version></project>");
        MavenProject parent = project("parent", "pom", temp);
        MavenProject app = project("app", "jar", temp.resolve("app"));
        app.setParent(parent);
        MavenProject lib = project("lib", "jar", temp.resolve("lib"));
        MavenProject unrelated = project("unrelated", "jar", temp.resolve("unrelated"));
        MavenSession session = session(app);
        session.setAllProjects(Arrays.asList(parent, lib, unrelated, app));

        List<String> folders = paths(ReactorClassFolders.resolve(app, session));
        assertEquals(Arrays.asList(path(temp.resolve("app/target/classes")),
                path(temp.resolve("lib/target/classes")),
                path(temp.resolve("unrelated/target/classes")),
                path(temp.resolve("extra/target/classes"))), folders);
    }
}
