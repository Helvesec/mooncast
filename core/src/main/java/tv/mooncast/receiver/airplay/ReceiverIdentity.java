package tv.mooncast.receiver.airplay;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.OpenOption;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.Set;
import tv.mooncast.receiver.protocol.AirPlayPublicIdentity;
import tv.mooncast.receiver.protocol.LegacyPairingIdentity;

/**
 * The long-lived identity of one installed receiver: an Ed25519 key pair, and the device
 * identifier and pairing identifier derived from its public half. Senders remember a receiver
 * by these values, so they are created once and kept in private storage.
 */
public final class ReceiverIdentity {
    private static final String FILE_NAME = "receiver-identity.key";

    /**
     * Where the one-argument {@link #loadOrCreate(File)} reports: standard error, which
     * Android sends to logcat. What happens to the identity is never kept silent.
     */
    private static final ReceiverLog STANDARD_ERROR = new ReceiverLog() {
        @Override public void info(String message) {
            System.err.println(message);
        }

        @Override public void warn(String message, Throwable cause) {
            System.err.println(cause == null ? message : message + ": " + cause);
        }
    };

    /**
     * What a new identity asks of the disk of this machine: a file that nobody else reads,
     * then the two moments at which it is forced. They stand apart from the rest so that a
     * test can cut the power around them, and watch what the disk is really asked.
     */
    static class Disk {
        static final Disk REAL = new Disk();

        /**
         * Creates the file a new identity is written to and opens it for writing. Its owner
         * alone may read it, from the moment it exists: a file that is closed to the others
         * once it is written is theirs to read in between.
         */
        FileChannel create(File pending) throws IOException {
            Set<OpenOption> anew =
                    Set.of(StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
            try {
                return FileChannel.open(pending.toPath(), anew, PosixFilePermissions
                        .asFileAttribute(EnumSet.of(PosixFilePermission.OWNER_READ)));
            } catch (UnsupportedOperationException withoutSuchRights) {
                // No file is born with rights here: it is closed before anything is written.
                FileChannel created = FileChannel.open(pending.toPath(), anew);
                pending.setReadable(false, false);
                pending.setReadable(true, true);
                pending.setWritable(false, false);
                return created;
            }
        }

        /** Returns once what was written to {@code file} would survive a power cut. */
        void force(FileChannel file) throws IOException {
            file.force(true);
        }

        /** Returns once the names in {@code directory} would survive a power cut. */
        void forceDirectory(File directory) throws IOException {
            try (FileChannel names = FileChannel.open(directory.toPath(),
                    StandardOpenOption.READ)) {
                force(names);
            }
        }
    }

    /**
     * Held by the one start that reads or creates an identity in this process. Two starts
     * that found none at the same time each wrote one under the same pending name: one of
     * them failed, and the other could hand out an identity that is not the one kept. The
     * start that waits finds the identity the first one kept. Two processes that share one
     * directory are not held apart: they would be two receivers under one identity.
     */
    private static final Object ONE_START = new Object();

    private final LegacyPairingIdentity pairing;
    private final AirPlayPublicIdentity published;

    private ReceiverIdentity(LegacyPairingIdentity pairing) {
        this.pairing = pairing;
        this.published = new AirPlayPublicIdentity(pairing.publicKey());
    }

    public static ReceiverIdentity generate() {
        return new ReceiverIdentity(LegacyPairingIdentity.generate(new SecureRandom()));
    }

    /**
     * Loads the identity kept in {@code privateDirectory}, creating it on first use, and
     * reports on standard error.
     */
    public static ReceiverIdentity loadOrCreate(File privateDirectory) throws IOException {
        return loadOrCreate(privateDirectory, STANDARD_ERROR);
    }

    /**
     * Loads the identity kept in {@code privateDirectory}, creating it on first use. A new
     * identity is on the disk before this returns: the receiver announces it right after, and
     * senders must not remember an identity that a power cut then takes away.
     *
     * <p>A file that was read and holds no identity (empty, cut short, only zeros) is treated
     * as if there were none: a receiver that refuses to start for ever is worse than one that
     * senders have to find again. The file is set aside, not removed, and {@code log} is told,
     * because the new identity makes the receiver a stranger to every sender that remembered
     * the old one.
     *
     * <p>A file that cannot be read is another matter: it may hold the identity, whole. It is
     * left as it is and this start fails, so that the next one finds it.
     */
    public static ReceiverIdentity loadOrCreate(File privateDirectory, ReceiverLog log)
            throws IOException {
        return loadOrCreate(privateDirectory, log, Disk.REAL);
    }

    static ReceiverIdentity loadOrCreate(File privateDirectory, ReceiverLog log, Disk disk)
            throws IOException {
        synchronized (ONE_START) {
            return loadOrCreateAlone(privateDirectory, log, disk);
        }
    }

    private static ReceiverIdentity loadOrCreateAlone(File privateDirectory, ReceiverLog log,
            Disk disk) throws IOException {
        File file = new File(privateDirectory, FILE_NAME);
        UnusableFileException unusable = null;
        if (privateDirectory.isDirectory()) {
            try {
                ReceiverIdentity kept = read(file);
                if (kept != null) {
                    return kept;
                }
            } catch (UnusableFileException found) {
                unusable = found;
            }
        } else if (!privateDirectory.mkdirs()) {
            throw new IOException("The directory of the receiver identity, " + privateDirectory
                    + ", does not exist and cannot be created");
        }
        ReceiverIdentity created = generate();
        byte[] seed = created.pairing.privateSeedForStorage();
        File aside;
        try {
            aside = keep(seed, privateDirectory, file, unusable, disk);
        } finally {
            Arrays.fill(seed, (byte) 0);
        }
        if (aside != null) {
            // Said by the start that replaced the identity, once it has: a start that fails
            // before replaces nothing, and the next one goes the same way and says it.
            log.warn("The receiver identity kept in " + FILE_NAME + " could not be used ("
                    + unusable.getMessage() + "): the file was set aside as " + aside.getName()
                    + " and a new identity was created. Senders that remembered this receiver,"
                    + " paired ones included, do not recognize it any more and have to pair"
                    + " again", null);
        }
        try {
            disk.forceDirectory(privateDirectory);
        } catch (IOException failure) {
            log.warn("The directory that holds the receiver identity could not be forced to"
                    + " the disk: a power cut may still lose this identity, and the senders"
                    + " that remembered the receiver by it would not recognize it any more",
                    failure);
        }
        return created;
    }

    /**
     * The error of a write that {@code directory} refused. The file system names a file and
     * nothing else when the directory is read-only; this names the directory and says it.
     */
    private static IOException refused(String what, File directory, IOException failure) {
        String why = directory.canWrite() ? failure.toString() : "the directory is not writable";
        return new IOException(what + " in " + directory + ": " + why, failure);
    }

    /**
     * The identity {@code file} holds, or {@code null} when there is no such file. Nothing of
     * its content is reported.
     *
     * <p>Only what the file system answered tells that a file holds no identity: its kind, its
     * size, its bytes. A question that failed tells nothing, least of all that the identity is
     * gone, and what failed once may pass at the next start.
     */
    private static ReceiverIdentity read(File file) throws UnusableFileException, IOException {
        byte[] seed;
        try {
            BasicFileAttributes found =
                    Files.readAttributes(file.toPath(), BasicFileAttributes.class);
            if (!found.isRegularFile()) {
                throw new UnusableFileException("it is not a file");
            }
            if (found.size() != LegacyPairingIdentity.SEED_BYTES) {
                throw new UnusableFileException("it holds " + found.size() + " bytes where an"
                        + " identity holds " + LegacyPairingIdentity.SEED_BYTES);
            }
            seed = Files.readAllBytes(file.toPath());
        } catch (NoSuchFileException absent) {
            return null;
        } catch (IOException failure) {
            throw new IOException("The receiver identity cannot be read (" + failure + "). The"
                    + " file is left as it is: it may hold the identity that senders remember"
                    + " this receiver by, and this start fails rather than replace it", failure);
        }
        try {
            if (seed.length != LegacyPairingIdentity.SEED_BYTES) {
                throw new UnusableFileException("its size changed while it was read");
            }
            if (Arrays.equals(seed, new byte[LegacyPairingIdentity.SEED_BYTES])) {
                // Never what the random source gave, and a key that anybody knows.
                throw new UnusableFileException("it holds only zeros");
            }
            return new ReceiverIdentity(LegacyPairingIdentity.fromPrivateSeed(seed));
        } finally {
            Arrays.fill(seed, (byte) 0);
        }
    }

    /**
     * Moves an identity file that cannot be used to the first free
     * {@code receiver-identity.key.damaged-N} name. It is kept for whoever investigates, and
     * for whoever can still recover from it the identity that senders remembered.
     */
    private static File setAside(File file, File directory) throws IOException {
        for (int number = 1; ; number++) {
            File aside = new File(directory, FILE_NAME + ".damaged-" + number);
            if (!aside.exists()) {
                Files.move(file.toPath(), aside.toPath(), StandardCopyOption.ATOMIC_MOVE);
                return aside;
            }
        }
    }

    /**
     * Why the identity file, once read, gives no identity; the message never holds any of its
     * content.
     */
    private static final class UnusableFileException extends Exception {
        UnusableFileException(String why) {
            super(why);
        }
    }

    /**
     * Writes {@code seed} under a pending name, forces it to the disk, then gives it the name
     * it is loaded by. Renamed before it is forced, the file can be found empty after a power
     * cut: the name reaches the disk before the content does.
     *
     * <p>The file that held no identity, when {@code unusable} tells of one, leaves its name
     * only once the new identity is on the disk: a write that fails leaves it where the next
     * start finds it. Returns the name it was set aside under, or {@code null}.
     */
    private static File keep(byte[] seed, File directory, File file,
            UnusableFileException unusable, Disk disk) throws IOException {
        File pending = new File(directory, FILE_NAME + ".new");
        String refused = unusable == null
                ? "The receiver identity cannot be kept"
                : "The receiver identity file cannot be used (" + unusable.getMessage()
                        + ") and cannot be replaced";
        try {
            discard(pending);
            try (FileChannel out = disk.create(pending)) {
                ByteBuffer content = ByteBuffer.wrap(seed);
                while (content.hasRemaining()) {
                    out.write(content);
                }
                disk.force(out);
            }
            File aside = null;
            if (unusable != null) {
                aside = setAside(file, directory);
                // No file is left under the name: the next start creates an identity without
                // a word, so this error is where the senders are spoken of.
                refused = "The receiver identity file could not be used ("
                        + unusable.getMessage() + ") and was set aside as " + aside.getName()
                        + ": the next start creates an identity, and senders that remembered"
                        + " this receiver, paired ones included, will have to pair again. This"
                        + " start could not keep one";
            }
            Files.move(pending.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE);
            return aside;
        } catch (IOException | RuntimeException failure) {
            try {
                discard(pending);
            } catch (IOException left) {
                failure.addSuppressed(left);
            }
            if (failure instanceof IOException) {
                throw refused(refused, directory, (IOException) failure);
            }
            throw failure;
        }
    }

    /**
     * Removes what a write left under the pending name when it was interrupted. It never was
     * the identity of this receiver: nothing was announced with it, and nothing says that its
     * content reached the disk whole. The file is read-only, so it cannot be written over.
     */
    private static void discard(File pending) throws IOException {
        Files.deleteIfExists(pending.toPath());
    }

    public LegacyPairingIdentity pairingIdentity() { return pairing; }
    public byte[] publicKey() { return published.publicKey(); }
    public String publicKeyHex() { return published.publicKeyHex(); }
    /** Colon-separated, like a MAC address. */
    public String deviceId() { return published.deviceId(); }
    public String pairingId() { return published.pairingId(); }
}
