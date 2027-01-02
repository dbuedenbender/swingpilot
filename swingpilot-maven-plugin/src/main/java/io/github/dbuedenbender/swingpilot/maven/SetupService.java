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

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Plans and applies {@code swingpilot:setup} and {@code swingpilot:uninstall} without prompting. */
final class SetupService {

    static final class SetupPlan {
        final List<ClientConfig.Plan> clients;
        final boolean copyJar;
        final boolean jarExists;
        final SetupState state;
        final ClientEntry entry;
        private final byte[] jarBytes;

        SetupPlan(List<ClientConfig.Plan> clients, boolean copyJar, boolean jarExists, SetupState state,
                  ClientEntry entry, byte[] jarBytes) {
            this.clients = clients;
            this.copyJar = copyJar;
            this.jarExists = jarExists;
            this.state = state;
            this.entry = entry;
            this.jarBytes = jarBytes;
        }

        boolean hasChanges() {
            if (copyJar) {
                return true;
            }
            for (ClientConfig.Plan plan : clients) {
                if (plan.changes()) {
                    return true;
                }
            }
            return false;
        }
    }

    static final class UninstallPlan {
        final List<ClientConfig.Plan> clients;
        final boolean deleteJar;
        final boolean jarExists;
        final boolean stateCleanup;
        final SetupState state;

        UninstallPlan(List<ClientConfig.Plan> clients, boolean deleteJar, boolean jarExists, boolean stateCleanup,
                      SetupState state) {
            this.clients = clients;
            this.deleteJar = deleteJar;
            this.jarExists = jarExists;
            this.stateCleanup = stateCleanup;
            this.state = state;
        }

        boolean hasChanges() {
            if (deleteJar || stateCleanup) {
                return true;
            }
            for (ClientConfig.Plan plan : clients) {
                if (plan.changes()) {
                    return true;
                }
            }
            return false;
        }
    }

    private final SetupPaths paths;

    SetupService(SetupPaths paths) {
        this.paths = paths;
    }

    SetupPaths paths() {
        return paths;
    }

    SetupPlan planSetup(List<MavenClient> clients, ClientEntry entry) throws IOException {
        SetupState state = SetupState.load(paths.stateFile());
        Path jar = paths.jarPath();
        boolean jarExists = Files.isRegularFile(jar);
        byte[] bundled = readBundledMcp();
        boolean copyJar = !jarExists || !sameBytes(jar, bundled);
        List<ClientConfig.Plan> plans = new ArrayList<ClientConfig.Plan>();
        for (MavenClient client : clients) {
            plans.add(ClientConfig.planSetup(client, paths.configPath(client), entry));
        }
        return new SetupPlan(plans, copyJar, jarExists, state, entry, bundled);
    }

    void applySetup(SetupPlan plan) throws IOException {
        SetupState state = plan.state;
        boolean stateDirty = false;
        Path jar = paths.jarPath();
        if (plan.copyJar) {
            stateDirty |= createMissingDirectories(jar.getParent(), state);
            FileOps.writeBytes(jar, plan.jarBytes);
        }
        for (ClientConfig.Plan clientPlan : plan.clients) {
            if (!clientPlan.changes()) {
                continue;
            }
            stateDirty |= createMissingDirectories(clientPlan.path.getParent(), state);
            FileOps.writeWithBackup(clientPlan.path, clientPlan.content);
            if (clientPlan.kind == ClientConfig.Kind.CREATE) {
                state.markCreatedFile(clientPlan.client, clientPlan.path);
                stateDirty = true;
            }
        }
        if (stateDirty) {
            if (state.isEmpty()) {
                Files.deleteIfExists(paths.stateFile());
            } else {
                state.save(paths.stateFile());
            }
        }
    }

    UninstallPlan planUninstall(List<MavenClient> clients) throws IOException {
        SetupState state = SetupState.load(paths.stateFile());
        List<ClientConfig.Plan> plans = new ArrayList<ClientConfig.Plan>();
        boolean stateCleanup = false;
        for (MavenClient client : clients) {
            Path path = paths.configPath(client);
            boolean created = state.wasCreated(client, path);
            if (state.hasRecordFor(client)) {
                stateCleanup = true;
            }
            plans.add(ClientConfig.planUninstall(client, path, created));
        }
        Set<MavenClient> selected = new LinkedHashSet<MavenClient>(clients);
        boolean remainingEntry = false;
        for (MavenClient client : MavenClient.all()) {
            if (selected.contains(client)) {
                continue;
            }
            if (hasEntrySafely(client, paths.configPath(client))) {
                remainingEntry = true;
            }
        }
        boolean jarExists = Files.isRegularFile(paths.jarPath());
        boolean deleteJar = jarExists && !remainingEntry;
        return new UninstallPlan(plans, deleteJar, jarExists, stateCleanup, state);
    }

    void applyUninstall(UninstallPlan plan) throws IOException {
        SetupState state = plan.state;
        for (ClientConfig.Plan clientPlan : plan.clients) {
            if (clientPlan.kind == ClientConfig.Kind.DELETE) {
                FileOps.deleteIfExists(clientPlan.path);
            } else if (clientPlan.kind == ClientConfig.Kind.REMOVE) {
                FileOps.writeWithBackup(clientPlan.path, clientPlan.content);
            }
            state.removeCreatedFile(clientPlan.client);
        }
        if (plan.deleteJar) {
            FileOps.deleteIfExists(paths.jarPath());
        }
        Path stateFile = paths.stateFile();
        if (!state.hasCreatedFiles()) {
            cleanupCreatedDirectories(state, stateFile, true);
            Files.deleteIfExists(stateFile);
            cleanupCreatedDirectories(state, stateFile, true);
            if (state.isEmpty()) {
                Files.deleteIfExists(stateFile);
            } else {
                state.save(stateFile);
            }
        } else {
            cleanupCreatedDirectories(state, stateFile, false);
            state.save(stateFile);
        }
    }

    private static void cleanupCreatedDirectories(SetupState state, Path stateFile, boolean dropNonEmpty) {
        List<Path> directories = state.createdDirectories();
        Collections.sort(directories, FileOps.deepestFirst());
        for (Path directory : directories) {
            if (!Files.exists(directory)) {
                state.removeCreatedDirectory(directory);
                continue;
            }
            if (!Files.isDirectory(directory)) {
                state.removeCreatedDirectory(directory);
                continue;
            }
            if (Files.exists(stateFile) && contains(stateFile, directory)) {
                continue;
            }
            if (FileOps.isEmptyDirectory(directory)) {
                try {
                    Files.deleteIfExists(directory);
                    state.removeCreatedDirectory(directory);
                    continue;
                } catch (IOException ignored) {
                    // keep it tracked when the directory cannot be removed
                }
            }
            if (dropNonEmpty) {
                state.removeCreatedDirectory(directory);
            }
        }
    }

    private static boolean contains(Path file, Path directory) {
        return file.toAbsolutePath().normalize().startsWith(directory.toAbsolutePath().normalize());
    }

    private boolean createMissingDirectories(Path directory, SetupState state) throws IOException {
        if (directory == null) {
            return false;
        }
        List<Path> missing = FileOps.missingDirectories(directory);
        if (missing.isEmpty()) {
            return false;
        }
        Files.createDirectories(directory);
        boolean changed = false;
        Path home = paths.userHome();
        for (Path path : missing) {
            if (!path.toAbsolutePath().normalize().equals(home)) {
                state.addCreatedDirectory(path);
                changed = true;
            }
        }
        return changed;
    }

    private static boolean hasEntrySafely(MavenClient client, Path path) {
        if (!Files.exists(path)) {
            return false;
        }
        try {
            return ClientConfig.hasEntry(client, path);
        } catch (IOException | RuntimeException e) {
            // An unreadable or malformed unselected configuration might still use the jar; keep it.
            return true;
        }
    }

    private static boolean sameBytes(Path file, byte[] expected) throws IOException {
        return Arrays.equals(Files.readAllBytes(file), expected);
    }

    private static byte[] readBundledMcp() throws IOException {
        InputStream in = BundledArtifacts.openMcp();
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) >= 0) {
                out.write(buffer, 0, read);
            }
            return out.toByteArray();
        } finally {
            in.close();
        }
    }
}
