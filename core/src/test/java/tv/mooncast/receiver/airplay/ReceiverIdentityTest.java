package tv.mooncast.receiver.airplay;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeFalse;
import static org.junit.Assume.assumeTrue;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.ByteBuffer;
import java.nio.MappedByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.ReadableByteChannel;
import java.nio.channels.WritableByteChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public final class ReceiverIdentityTest {
    private static final String FILE_NAME = "receiver-identity.key";

    @Rule public final TemporaryFolder folder = new TemporaryFolder();

    private final Journal journal = new Journal();

    @Test public void theIdentityCreatedOnFirstUseIsTheOneLoadedLater() throws Exception {
        File directory = new File(folder.getRoot(), "state/receiver");
        ReceiverIdentity created = ReceiverIdentity.loadOrCreate(directory);
        ReceiverIdentity loaded = ReceiverIdentity.loadOrCreate(directory);

        assertArrayEquals(created.publicKey(), loaded.publicKey());
        assertEquals(created.publicKeyHex(), loaded.publicKeyHex());
        assertEquals(created.deviceId(), loaded.deviceId());
        assertEquals(created.pairingId(), loaded.pairingId());
        assertArrayEquals(created.pairingIdentity().publicKey(),
                loaded.pairingIdentity().publicKey());
        assertEquals(32, created.publicKey().length);
    }

    @Test public void theStoredSeedIsPrivateAndNothingElseIsLeftBehind() throws Exception {
        File directory = folder.newFolder();
        ReceiverIdentity.loadOrCreate(directory);

        File[] files = directory.listFiles();
        assertEquals(1, files.length);
        assertEquals("receiver-identity.key", files[0].getName());
        assertEquals(32, files[0].length());
        assertTrue(files[0].canRead());
        assertFalse(files[0].canWrite());
        if (files[0].toPath().getFileSystem().supportedFileAttributeViews().contains("posix")) {
            assertEquals("[OWNER_READ]", Files.getPosixFilePermissions(files[0].toPath()).toString());
        }
    }

    @Test public void theFileIsClosedToTheOthersBeforeTheSeedIsWrittenToIt() throws Exception {
        File directory = folder.newFolder();
        assumeTrue("rights are read where files have POSIX attributes",
                directory.toPath().getFileSystem().supportedFileAttributeViews().contains("posix"));
        List<String> born = new ArrayList<>();
        ReceiverIdentity.Disk watched = new ReceiverIdentity.Disk() {
            @Override FileChannel create(File pending) throws IOException {
                FileChannel empty = super.create(pending);
                born.add(pending.getName() + ", " + pending.length() + " bytes, "
                        + Files.getPosixFilePermissions(pending.toPath()));
                return empty;
            }
        };

        ReceiverIdentity.loadOrCreate(directory, journal, watched);

        assertEquals(List.of(FILE_NAME + ".new, 0 bytes, [OWNER_READ]"), born);
        File kept = new File(directory, FILE_NAME);
        assertEquals(32, kept.length());
        assertEquals("[OWNER_READ]", Files.getPosixFilePermissions(kept.toPath()).toString());
    }

    @Test public void twoInstallationsAreTwoReceivers() throws Exception {
        ReceiverIdentity first = ReceiverIdentity.loadOrCreate(folder.newFolder());
        ReceiverIdentity second = ReceiverIdentity.loadOrCreate(folder.newFolder());
        assertNotEquals(first.publicKeyHex(), second.publicKeyHex());
        assertNotEquals(first.deviceId(), second.deviceId());
        assertNotEquals(ReceiverIdentity.generate().pairingId(), first.pairingId());
    }

    // ---- A file that holds no identity ----

    @Test public void aFileThatHoldsNoIdentityIsSetAsideAndTheReceiverStartsWithANewOne()
            throws Exception {
        byte[] text = "not an identity: a text much longer than a key is".getBytes(
                StandardCharsets.US_ASCII);
        for (byte[] damaged : new byte[][] {new byte[0], {1, 2, 3, 4, 5, 6, 7}, text,
                new byte[32]}) {
            String label = damaged.length + " bytes";
            File directory = folder.newFolder();
            Files.write(new File(directory, FILE_NAME).toPath(), damaged);
            Journal said = new Journal();

            ReceiverIdentity created = ReceiverIdentity.loadOrCreate(directory, said);

            assertEquals(label, 32, new File(directory, FILE_NAME).length());
            assertArrayEquals(label, damaged,
                    Files.readAllBytes(new File(directory, FILE_NAME + ".damaged-1").toPath()));
            assertEquals(label, 2, directory.list().length);
            assertEquals(label, 1, said.warnings.size());
            String warning = said.warnings.get(0);
            assertTrue(warning, warning.contains(FILE_NAME + ".damaged-1"));
            assertTrue(warning, warning.contains("a new identity was created"));
            assertTrue(warning, warning.contains("have to pair again"));

            ReceiverIdentity loaded = ReceiverIdentity.loadOrCreate(directory, said);
            assertEquals(label, created.publicKeyHex(), loaded.publicKeyHex());
            assertEquals(label + ": said once", 1, said.warnings.size());
        }
    }

    @Test public void theWarningSaysWhyTheFileHoldsNoIdentity() throws Exception {
        File empty = folder.newFolder();
        Files.write(new File(empty, FILE_NAME).toPath(), new byte[0]);
        ReceiverIdentity.loadOrCreate(empty, journal);
        File zeros = folder.newFolder();
        Files.write(new File(zeros, FILE_NAME).toPath(), new byte[32]);
        ReceiverIdentity.loadOrCreate(zeros, journal);

        assertTrue(journal.warnings.get(0),
                journal.warnings.get(0).contains("it holds 0 bytes where an identity holds 32"));
        assertTrue(journal.warnings.get(1), journal.warnings.get(1).contains("only zeros"));
    }

    // ---- A file that cannot be read: nothing shows that it holds no identity ----

    @Test public void anIdentityFileThatCannotBeReadIsLeftAndIsTheIdentityOnceItCanBeRead()
            throws Exception {
        File directory = folder.newFolder();
        ReceiverIdentity created = ReceiverIdentity.loadOrCreate(directory, journal);
        File file = new File(directory, FILE_NAME);
        assertTrue(file.setReadable(false, false));
        assumeFalse("this user reads every file", file.canRead());

        IOException failure = assertThrows(IOException.class,
                () -> ReceiverIdentity.loadOrCreate(directory, journal));

        assertTrue(failure.getMessage(),
                failure.getMessage().startsWith("The receiver identity cannot be read ("));
        assertTrue(failure.getMessage(), failure.getMessage().contains("AccessDeniedException"));
        assertTrue(failure.getMessage(), failure.getMessage().contains("left as it is"));
        assertArrayEquals("the file is neither set aside nor replaced", new String[] {FILE_NAME},
                directory.list());
        assertTrue(file.setReadable(true, true));
        assertEquals("the start that is tried again once the file can be read",
                created.publicKeyHex(),
                ReceiverIdentity.loadOrCreate(directory, journal).publicKeyHex());
        assertEquals(List.of(), journal.warnings);
    }

    @Test public void anIdentityFileThatCannotBeReachedIsNotTakenForAbsent() throws Exception {
        File directory = folder.newFolder();
        ReceiverIdentity created = ReceiverIdentity.loadOrCreate(directory, journal);
        assertTrue(directory.setExecutable(false, false));
        try {
            assumeFalse("this user enters every directory", directory.canExecute());

            IOException failure = assertThrows(IOException.class,
                    () -> ReceiverIdentity.loadOrCreate(directory, journal));

            assertTrue(failure.getMessage(),
                    failure.getMessage().startsWith("The receiver identity cannot be read ("));
        } finally {
            directory.setExecutable(true, true);
        }
        assertArrayEquals(new String[] {FILE_NAME}, directory.list());
        assertEquals(created.publicKeyHex(),
                ReceiverIdentity.loadOrCreate(directory, journal).publicKeyHex());
        assertEquals(List.of(), journal.warnings);
    }

    @Test public void aDirectoryWhereTheIdentityFileShouldBeIsSetAside() throws Exception {
        File directory = folder.newFolder();
        assertTrue(new File(directory, FILE_NAME + "/inside").mkdirs());

        ReceiverIdentity created = ReceiverIdentity.loadOrCreate(directory, journal);

        assertTrue(new File(directory, FILE_NAME + ".damaged-1/inside").isDirectory());
        assertEquals(created.publicKeyHex(),
                ReceiverIdentity.loadOrCreate(directory, journal).publicKeyHex());
        assertEquals(1, journal.warnings.size());
    }

    @Test public void everyDamagedFileIsKeptNotOnlyTheLast() throws Exception {
        File directory = folder.newFolder();
        File file = new File(directory, FILE_NAME);
        Files.write(file.toPath(), new byte[] {1});
        ReceiverIdentity.loadOrCreate(directory, journal);
        Files.delete(file.toPath());
        Files.write(file.toPath(), new byte[] {2, 2});

        ReceiverIdentity.loadOrCreate(directory, journal);

        assertEquals(1, new File(directory, FILE_NAME + ".damaged-1").length());
        assertEquals(2, new File(directory, FILE_NAME + ".damaged-2").length());
        assertEquals(32, file.length());
        assertTrue(journal.warnings.get(1), journal.warnings.get(1).contains(".damaged-2"));
    }

    @Test public void withoutALogTheReplacementIsSaidOnStandardError() throws Exception {
        File directory = folder.newFolder();
        Files.write(new File(directory, FILE_NAME).toPath(), new byte[0]);
        PrintStream standardError = System.err;
        ByteArrayOutputStream said = new ByteArrayOutputStream();
        System.setErr(new PrintStream(said, true, "UTF-8"));
        try {
            ReceiverIdentity.loadOrCreate(directory);
        } finally {
            System.setErr(standardError);
        }

        assertTrue(said.toString("UTF-8"), said.toString("UTF-8").contains("have to pair again"));
    }

    // ---- A directory that refuses ----

    @Test public void aDirectoryThatIsNotWritableGivesAnErrorThatSaysSo() throws Exception {
        File directory = readOnly(folder.newFolder());
        try {
            IOException failure = assertThrows(IOException.class,
                    () -> ReceiverIdentity.loadOrCreate(directory, journal));

            assertEquals("The receiver identity cannot be kept in " + directory
                    + ": the directory is not writable", failure.getMessage());
            assertTrue(failure.getCause() instanceof IOException);
        } finally {
            directory.setWritable(true, true);
        }
        assertEquals("the start that is tried again once the directory is writable", 32,
                ReceiverIdentity.loadOrCreate(directory, journal).publicKey().length);
        assertEquals(List.of(), journal.warnings);
    }

    @Test public void aDamagedFileThatCannotBeReplacedIsLeftAndTheErrorSaysWhy()
            throws Exception {
        File directory = folder.newFolder();
        File file = new File(directory, FILE_NAME);
        Files.write(file.toPath(), new byte[] {1, 2, 3});
        readOnly(directory);
        try {
            IOException failure = assertThrows(IOException.class,
                    () -> ReceiverIdentity.loadOrCreate(directory, journal));

            assertEquals("The receiver identity file cannot be used (it holds 3 bytes where an"
                    + " identity holds 32) and cannot be replaced in " + directory
                    + ": the directory is not writable", failure.getMessage());
            assertArrayEquals(new byte[] {1, 2, 3}, Files.readAllBytes(file.toPath()));
            assertEquals("no new identity was announced as created", List.of(),
                    journal.warnings);
        } finally {
            directory.setWritable(true, true);
        }
    }

    @Test public void theReplacementIsSaidByTheStartThatMakesItNotByOneThatFails()
            throws Exception {
        File directory = folder.newFolder();
        File file = new File(directory, FILE_NAME);
        Files.write(file.toPath(), new byte[0]);
        ReceiverIdentity.Disk failing = new ReceiverIdentity.Disk() {
            @Override public void force(FileChannel written) throws IOException {
                throw new IOException("the disk does not answer");
            }

            @Override public void forceDirectory(File names) {
                throw new AssertionError("nothing took a name");
            }
        };

        IOException failure = assertThrows(IOException.class,
                () -> ReceiverIdentity.loadOrCreate(directory, journal, failing));

        assertTrue(failure.getMessage(), failure.getMessage().startsWith("The receiver identity"
                + " file cannot be used (it holds 0 bytes where an identity holds 32) and cannot"
                + " be replaced in " + directory));
        assertTrue(failure.getMessage(),
                failure.getMessage().contains("the disk does not answer"));
        assertEquals("no identity was created: nothing says that one was", List.of(),
                journal.warnings);
        assertArrayEquals("the file waits under its name for the start that replaces it",
                new String[] {FILE_NAME}, directory.list());

        ReceiverIdentity created = ReceiverIdentity.loadOrCreate(directory, journal);

        assertEquals(1, journal.warnings.size());
        assertTrue(journal.warnings.get(0),
                journal.warnings.get(0).contains(FILE_NAME + ".damaged-1"));
        assertTrue(journal.warnings.get(0),
                journal.warnings.get(0).contains("a new identity was created"));
        assertEquals(created.publicKeyHex(),
                ReceiverIdentity.loadOrCreate(directory, journal).publicKeyHex());
    }

    @Test public void aStartThatFailsOnceTheFileIsSetAsideSaysWhereTheFileWent()
            throws Exception {
        File directory = folder.newFolder();
        Files.write(new File(directory, FILE_NAME).toPath(), new byte[] {1, 2, 3});
        ReceiverIdentity.Disk losing = new ReceiverIdentity.Disk() {
            @Override public void force(FileChannel written) throws IOException {
                Files.delete(new File(directory, FILE_NAME + ".new").toPath());
            }

            @Override public void forceDirectory(File names) {
                throw new AssertionError("nothing took a name");
            }
        };

        IOException failure = assertThrows(IOException.class,
                () -> ReceiverIdentity.loadOrCreate(directory, journal, losing));

        assertTrue(failure.getMessage(), failure.getMessage().startsWith("The receiver identity"
                + " file could not be used (it holds 3 bytes where an identity holds 32) and was"
                + " set aside as " + FILE_NAME + ".damaged-1: the next start creates an"
                + " identity"));
        assertTrue(failure.getMessage(), failure.getMessage().contains("have to pair again"));
        assertTrue(failure.getMessage(),
                failure.getMessage().contains("This start could not keep one in " + directory));
        assertArrayEquals(new String[] {FILE_NAME + ".damaged-1"}, directory.list());
        assertEquals(List.of(), journal.warnings);
    }

    @Test public void anIdentityIsLoadedFromADirectoryThatIsNotWritable() throws Exception {
        File directory = folder.newFolder();
        ReceiverIdentity created = ReceiverIdentity.loadOrCreate(directory, journal);
        readOnly(directory);
        try {
            assertEquals(created.publicKeyHex(),
                    ReceiverIdentity.loadOrCreate(directory, journal).publicKeyHex());
        } finally {
            directory.setWritable(true, true);
        }
    }

    @Test public void aDirectoryThatCannotBeCreatedIsNamed() throws Exception {
        File inTheWay = folder.newFile();
        File directory = new File(inTheWay, "state");

        IOException failure = assertThrows(IOException.class,
                () -> ReceiverIdentity.loadOrCreate(directory, journal));

        assertEquals("The directory of the receiver identity, " + directory
                + ", does not exist and cannot be created", failure.getMessage());
    }

    private static File readOnly(File directory) {
        assertTrue(directory.setWritable(false, false));
        assumeFalse("this user writes in every directory", directory.canWrite());
        return directory;
    }

    // ---- What a power cut leaves ----

    @Test public void anIdentityThatWasHandedOutSurvivesAPowerCut() throws Exception {
        File directory = folder.newFolder();
        DiskThatLosesPower disk = new DiskThatLosesPower(directory);
        ReceiverIdentity created = ReceiverIdentity.loadOrCreate(directory, journal, disk);

        disk.cutPower();

        assertEquals("the content was forced before the file took its name, and the name after",
                32, new File(directory, FILE_NAME).length());
        ReceiverIdentity loaded = ReceiverIdentity.loadOrCreate(directory, journal);
        assertEquals(created.publicKeyHex(), loaded.publicKeyHex());
        assertEquals(created.deviceId(), loaded.deviceId());
        assertEquals(List.of(), journal.warnings);
    }

    @Test public void anIdentityThatCouldNotBeForcedToTheDiskIsNotHandedOut() throws Exception {
        File directory = folder.newFolder();
        ReceiverIdentity.Disk failing = new ReceiverIdentity.Disk() {
            @Override public void force(FileChannel file) throws IOException {
                throw new IOException("the disk does not answer");
            }

            @Override public void forceDirectory(File names) {
                throw new AssertionError("nothing took a name");
            }
        };

        IOException failure = assertThrows(IOException.class,
                () -> ReceiverIdentity.loadOrCreate(directory, journal, failing));

        assertTrue(failure.toString(), failure.toString().contains("the disk does not answer"));
        assertFalse(new File(directory, FILE_NAME).exists());
        assertArrayEquals("no key is left under the pending name", new String[0],
                directory.list());
    }

    @Test public void whatAnInterruptedWriteLeftDoesNotStopTheNextStart() throws Exception {
        for (byte[] left : new byte[][] {
                new byte[0], new byte[7], ReceiverIdentity.generate().pairingIdentity()
                        .privateSeedForStorage()}) {
            File directory = folder.newFolder();
            leavePending(directory, left);

            ReceiverIdentity created = ReceiverIdentity.loadOrCreate(directory, journal);

            assertArrayEquals(left.length + " bytes were left", new String[] {FILE_NAME},
                    directory.list());
            assertEquals(created.publicKeyHex(),
                    ReceiverIdentity.loadOrCreate(directory, journal).publicKeyHex());
        }
        assertEquals(List.of(), journal.warnings);
    }

    @Test public void aWholeKeyLeftUnderThePendingNameIsNotTakenForTheIdentity()
            throws Exception {
        File directory = folder.newFolder();
        ReceiverIdentity neverAnnounced = ReceiverIdentity.generate();
        leavePending(directory, neverAnnounced.pairingIdentity().privateSeedForStorage());

        ReceiverIdentity created = ReceiverIdentity.loadOrCreate(directory, journal);

        assertNotEquals(neverAnnounced.publicKeyHex(), created.publicKeyHex());
    }

    /** Leaves the pending file as a write leaves it when it stops before the rename. */
    private static void leavePending(File directory, byte[] content) throws IOException {
        File pending = new File(directory, FILE_NAME + ".new");
        Files.write(pending.toPath(), content);
        pending.setReadable(false, false);
        pending.setReadable(true, true);
        pending.setWritable(false, false);
    }

    @Test public void aDirectoryThatCannotBeForcedIsSaidAndDoesNotStopTheReceiver()
            throws Exception {
        File directory = folder.newFolder();
        ReceiverIdentity.Disk withoutDirectories = new ReceiverIdentity.Disk() {
            @Override public void force(FileChannel file) throws IOException {
                ReceiverIdentity.Disk.REAL.force(file);
            }

            @Override public void forceDirectory(File names) throws IOException {
                throw new IOException("directories cannot be forced here");
            }
        };

        ReceiverIdentity created =
                ReceiverIdentity.loadOrCreate(directory, journal, withoutDirectories);

        assertEquals(1, journal.warnings.size());
        assertTrue(journal.warnings.get(0), journal.warnings.get(0).contains("power cut"));
        assertTrue(journal.warnings.get(0),
                journal.warnings.get(0).contains("directories cannot be forced here"));
        assertEquals(created.publicKeyHex(),
                ReceiverIdentity.loadOrCreate(directory, journal).publicKeyHex());
    }

    @Test public void theDiskOfThisMachineForcesAFileAndItsDirectory() throws Exception {
        File directory = folder.newFolder();
        assumeTrue("directories are forced where files have POSIX attributes",
                directory.toPath().getFileSystem().supportedFileAttributeViews().contains("posix"));

        ReceiverIdentity.loadOrCreate(directory, journal);

        assertEquals(List.of(), journal.warnings);
    }

    // ---- Two starts at once ----

    @Test public void twoStartsAtOnceGetTheIdentityThatIsKept() throws Exception {
        File directory = folder.newFolder();
        CountDownLatch release = new CountDownLatch(1);
        AtomicInteger writing = new AtomicInteger();
        ReceiverIdentity.Disk held = new ReceiverIdentity.Disk() {
            @Override void force(FileChannel written) throws IOException {
                super.force(written);
                writing.incrementAndGet();
                try {
                    release.await();
                } catch (InterruptedException interrupted) {
                    throw new IOException(interrupted);
                }
            }
        };
        AtomicReference<Thread> second = new AtomicReference<>();
        ExecutorService starts = Executors.newFixedThreadPool(2);
        try {
            Future<ReceiverIdentity> one =
                    starts.submit(() -> ReceiverIdentity.loadOrCreate(directory, journal, held));
            // The first start has written its identity under the pending name, no more.
            await(() -> writing.get() == 1);
            Future<ReceiverIdentity> other = starts.submit(() -> {
                second.set(Thread.currentThread());
                return ReceiverIdentity.loadOrCreate(directory, journal, held);
            });
            // The second one has written over it, or waits for the first to be done.
            await(() -> writing.get() == 2 || second.get() != null
                    && (second.get().getState() == Thread.State.BLOCKED
                            || second.get().getState() == Thread.State.WAITING));
            release.countDown();

            String kept = one.get().publicKeyHex();
            assertEquals("both starts announce the same receiver", kept,
                    other.get().publicKeyHex());
            assertEquals("and it is the one the next start finds", kept,
                    ReceiverIdentity.loadOrCreate(directory, journal).publicKeyHex());
            assertArrayEquals(new String[] {FILE_NAME}, directory.list());
            assertEquals(List.of(), journal.warnings);
        } finally {
            release.countDown();
            starts.shutdownNow();
        }
    }

    private static void await(BooleanSupplier reached) throws InterruptedException {
        long deadline = System.nanoTime() + 10_000_000_000L;
        while (!reached.getAsBoolean()) {
            assertTrue("not reached in ten seconds", System.nanoTime() < deadline);
            Thread.sleep(1);
        }
    }

    // ---- What the disk of this machine is really asked ----

    @Test public void forcingAFileAsksItsChannelForTheContentAndTheSize() throws Exception {
        WatchedChannel written = new WatchedChannel();

        ReceiverIdentity.Disk.REAL.force(written);

        assertEquals("forced once, size included: a content without its size is an empty file",
                List.of(true), written.forced);
    }

    @Test public void forcingADirectoryForcesAChannelOpenOnIt() throws Exception {
        File directory = folder.newFolder();
        assumeTrue("directories are forced where files have POSIX attributes",
                directory.toPath().getFileSystem().supportedFileAttributeViews().contains("posix"));
        List<Boolean> forcedWhileOpen = new ArrayList<>();
        ReceiverIdentity.Disk watched = new ReceiverIdentity.Disk() {
            @Override void force(FileChannel names) throws IOException {
                super.force(names);
                forcedWhileOpen.add(names.isOpen());
            }
        };

        watched.forceDirectory(directory);

        assertEquals(List.of(true), forcedWhileOpen);
        File missing = new File(directory, "missing");
        NoSuchFileException failure = assertThrows(NoSuchFileException.class,
                () -> ReceiverIdentity.Disk.REAL.forceDirectory(missing));
        assertEquals("the channel is opened on the directory that was named", missing.getPath(),
                failure.getFile());
    }

    /** A channel that only notes how it was forced. */
    private static final class WatchedChannel extends FileChannel {
        final List<Boolean> forced = new ArrayList<>();

        @Override public void force(boolean metaData) {
            forced.add(metaData);
        }

        @Override protected void implCloseChannel() {}

        @Override public int read(ByteBuffer into) {
            throw new UnsupportedOperationException();
        }

        @Override public long read(ByteBuffer[] into, int offset, int length) {
            throw new UnsupportedOperationException();
        }

        @Override public int read(ByteBuffer into, long position) {
            throw new UnsupportedOperationException();
        }

        @Override public int write(ByteBuffer from) {
            throw new UnsupportedOperationException();
        }

        @Override public long write(ByteBuffer[] from, int offset, int length) {
            throw new UnsupportedOperationException();
        }

        @Override public int write(ByteBuffer from, long position) {
            throw new UnsupportedOperationException();
        }

        @Override public long position() {
            throw new UnsupportedOperationException();
        }

        @Override public FileChannel position(long newPosition) {
            throw new UnsupportedOperationException();
        }

        @Override public long size() {
            throw new UnsupportedOperationException();
        }

        @Override public FileChannel truncate(long size) {
            throw new UnsupportedOperationException();
        }

        @Override public long transferTo(long position, long count, WritableByteChannel target) {
            throw new UnsupportedOperationException();
        }

        @Override public long transferFrom(ReadableByteChannel source, long position,
                long count) {
            throw new UnsupportedOperationException();
        }

        @Override public MappedByteBuffer map(MapMode mode, long position, long size) {
            throw new UnsupportedOperationException();
        }

        @Override public FileLock lock(long position, long size, boolean shared) {
            throw new UnsupportedOperationException();
        }

        @Override public FileLock tryLock(long position, long size, boolean shared) {
            throw new UnsupportedOperationException();
        }
    }

    /** What the receiver reported, warnings with their cause. */
    private static final class Journal implements ReceiverLog {
        final List<String> warnings = new ArrayList<>();

        @Override public void info(String message) {}

        @Override public void warn(String message, Throwable cause) {
            warnings.add(cause == null ? message : message + " <" + cause + ">");
        }
    }

    /**
     * A disk that keeps, when the power is cut, only what it was asked to force. A file that
     * took its name before its content was forced is found empty: this is what the bench found
     * on the 15th of November 2026. A name the directory was not forced after is not found.
     */
    private static final class DiskThatLosesPower extends ReceiverIdentity.Disk {
        private final File file;
        private final File pending;
        private byte[] forcedContent = new byte[0];
        private boolean nameForced;

        DiskThatLosesPower(File directory) {
            file = new File(directory, FILE_NAME);
            pending = new File(directory, FILE_NAME + ".new");
        }

        @Override public void force(FileChannel written) throws IOException {
            REAL.force(written);
            if (!file.exists()) {
                forcedContent = Files.readAllBytes(pending.toPath());
            }
        }

        @Override public void forceDirectory(File directory) throws IOException {
            REAL.forceDirectory(directory);
            nameForced = file.exists();
        }

        void cutPower() throws IOException {
            Files.deleteIfExists(file.toPath());
            if (nameForced) {
                Files.write(file.toPath(), forcedContent);
            }
        }
    }
}
