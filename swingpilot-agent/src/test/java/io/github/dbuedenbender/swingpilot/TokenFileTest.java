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
package io.github.dbuedenbender.swingpilot;

import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermission;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class TokenFileTest {

    @Rule
    public TemporaryFolder temp = new TemporaryFolder();

    @After
    public void clearProperty() {
        System.clearProperty("swingpilot.tokenDir");
    }

    @Test
    public void writesAtomicallyAndLeavesNoTempFile() throws Exception {
        Path dir = temp.newFolder("tokens").toPath();
        System.setProperty("swingpilot.tokenDir", dir.toString());
        Path file = TokenFile.write(12345, "secret-token");
        assertEquals("secret-token", new String(Files.readAllBytes(file), StandardCharsets.UTF_8));
        try (java.nio.file.DirectoryStream<Path> files = Files.newDirectoryStream(dir)) {
            for (Path p : files) {
                assertFalse(p.getFileName().toString().endsWith(".tmp"));
            }
        }
        if (Files.getFileStore(dir).supportsFileAttributeView("posix")) {
            Set<PosixFilePermission> permissions = Files.getPosixFilePermissions(file);
            assertTrue(permissions.contains(PosixFilePermission.OWNER_READ));
            assertFalse(permissions.contains(PosixFilePermission.GROUP_READ));
            assertFalse(permissions.contains(PosixFilePermission.OTHERS_READ));
        }
        TokenFile.delete(12345);
        assertFalse(Files.exists(file));
    }

    @Test
    public void deleteIfOwnedKeepsAFileWrittenByAnotherProcess() throws Exception {
        Path dir = temp.newFolder("tokens-other").toPath();
        System.setProperty("swingpilot.tokenDir", dir.toString());
        Path file = TokenFile.write(23456, "new-process-token");
        TokenFile.deleteIfOwned(23456, "old-process-token");
        assertTrue("another process's token must survive", Files.exists(file));
        assertEquals("new-process-token", new String(Files.readAllBytes(file), StandardCharsets.UTF_8));
    }

    @Test
    public void deleteWaitsForTheLockOfAnotherProcess() throws Exception {
        Path dir = temp.newFolder("tokens-lock").toPath();
        System.setProperty("swingpilot.tokenDir", dir.toString());
        Path file = TokenFile.write(45678, "old-token");
        Thread delete = deleteInBackground(45678, "old-token");
        try (FileChannel other = FileChannel.open(dir.resolve(".45678.token.lock"), StandardOpenOption.CREATE,
                StandardOpenOption.WRITE)) {
            other.lock();
            delete.start();
            Thread.sleep(500);
            assertTrue("the delete waits", Files.exists(file));
            Files.write(file, "new-token".getBytes(StandardCharsets.UTF_8));
        }
        delete.join(10000);
        assertEquals("new-token", new String(Files.readAllBytes(file), StandardCharsets.UTF_8));
    }

    @Test(timeout = 20000)
    public void aLockThatIsNeverReleasedDoesNotBlock() throws Exception {
        Path dir = temp.newFolder("tokens-stuck").toPath();
        System.setProperty("swingpilot.tokenDir", dir.toString());
        try (FileChannel other = FileChannel.open(dir.resolve(".45679.token.lock"), StandardOpenOption.CREATE,
                StandardOpenOption.WRITE)) {
            other.lock();
            Path file = TokenFile.write(45679, "token");
            assertEquals("token", new String(Files.readAllBytes(file), StandardCharsets.UTF_8));
        }
    }

    @Test
    public void aConcurrentDeleteOfTheOldTokenKeepsTheNewOne() throws Exception {
        Path dir = temp.newFolder("tokens-race").toPath();
        System.setProperty("swingpilot.tokenDir", dir.toString());
        for (int i = 0; i < 100; i++) {
            Path file = TokenFile.write(45680, "old-" + i);
            Thread delete = deleteInBackground(45680, "old-" + i);
            delete.start();
            TokenFile.write(45680, "new-" + i);
            delete.join(10000);
            assertEquals("new-" + i, new String(Files.readAllBytes(file), StandardCharsets.UTF_8));
        }
    }

    private static Thread deleteInBackground(final int port, final String token) {
        return new Thread(new Runnable() {
            @Override
            public void run() {
                TokenFile.deleteIfOwned(port, token);
            }
        });
    }

    @Test
    public void deleteIfOwnedDoesNotCreateAMissingDirectory() throws Exception {
        Path dir = temp.getRoot().toPath().resolve("missing");
        System.setProperty("swingpilot.tokenDir", dir.toString());
        TokenFile.deleteIfOwned(34567, "own-token");
        assertFalse(Files.exists(dir));
    }

    @Test
    public void deleteIfOwnedRemovesItsOwnTokenAndIgnoresAMissingFile() throws Exception {
        Path dir = temp.newFolder("tokens-own").toPath();
        System.setProperty("swingpilot.tokenDir", dir.toString());
        TokenFile.deleteIfOwned(34567, "own-token");
        Path file = TokenFile.write(34567, "own-token");
        TokenFile.deleteIfOwned(34567, "own-token");
        assertFalse(Files.exists(file));
    }
}
