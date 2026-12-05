package tv.mooncast.receiver.protocol;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * The senders that proved they knew a code shown on screen, each by the public key it then
 * handed over: what lets a sender come back without a new code. At most {@link #LIMIT} are
 * kept; the one that has not come for the longest goes first.
 *
 * <p>Kept in one small file when a directory is given, rewritten whole and swapped in at
 * each change. A file that is missing or cannot be read is an empty memory: every sender
 * then pairs again, which is the safe way to lose it.
 */
public final class PairedSenders {
    public static final int LIMIT = 32;
    private static final String FILE_NAME = "paired-senders.txt";
    private static final int KEY_BYTES = 32;

    /** Oldest first. */
    private final List<byte[]> keys = new ArrayList<>();
    private final File file;

    private PairedSenders(File file) {
        this.file = file;
    }

    /** A memory that lasts as long as the receiver runs. */
    public static PairedSenders inMemory() {
        return new PairedSenders(null);
    }

    /** A memory kept in {@code privateDirectory}, read now. */
    public static PairedSenders inDirectory(File privateDirectory) {
        PairedSenders senders = new PairedSenders(new File(privateDirectory, FILE_NAME));
        senders.load();
        return senders;
    }

    public synchronized int size() { return keys.size(); }

    public synchronized boolean contains(byte[] publicKey) {
        return indexOf(publicKey) >= 0;
    }

    /**
     * Remembers a sender, as the one that came last.
     *
     * @return false when it is remembered but could not be written down: it is then
     *         forgotten when the receiver stops
     */
    public synchronized boolean add(byte[] publicKey) {
        if (publicKey == null || publicKey.length != KEY_BYTES) {
            throw new IllegalArgumentException("A sender is known by a key of 32 bytes");
        }
        int known = indexOf(publicKey);
        if (known >= 0) keys.remove(known);
        keys.add(publicKey.clone());
        while (keys.size() > LIMIT) keys.remove(0);
        return save();
    }

    /**
     * A sender came back: when it is remembered, it becomes the one that came last.
     *
     * @return whether it is remembered
     */
    public synchronized boolean touch(byte[] publicKey) {
        int known = indexOf(publicKey);
        if (known < 0) return false;
        if (known != keys.size() - 1) {
            keys.add(keys.remove(known));
            save();
        }
        return true;
    }

    private int indexOf(byte[] publicKey) {
        for (int i = 0; i < keys.size(); i++) {
            if (Arrays.equals(keys.get(i), publicKey)) return i;
        }
        return -1;
    }

    private void load() {
        if (!file.isFile()) return;
        try {
            for (String line : Files.readAllLines(file.toPath(), StandardCharsets.US_ASCII)) {
                byte[] key = fromHex(line.trim());
                if (key != null && indexOf(key) < 0 && keys.size() < LIMIT) keys.add(key);
            }
        } catch (IOException | RuntimeException unreadable) {
            keys.clear();
        }
    }

    private boolean save() {
        if (file == null) return true;
        StringBuilder text = new StringBuilder();
        for (byte[] key : keys) {
            for (byte value : key) text.append(String.format("%02x", value & 0xff));
            text.append('\n');
        }
        File pending = new File(file.getPath() + ".new");
        try {
            File directory = file.getParentFile();
            if (directory != null && !directory.isDirectory() && !directory.mkdirs()) {
                return false;
            }
            Files.write(pending.toPath(), text.toString().getBytes(StandardCharsets.US_ASCII));
            Files.move(pending.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING);
            return true;
        } catch (IOException | RuntimeException failure) {
            return false;
        }
    }

    private static byte[] fromHex(String text) {
        if (text.length() != 2 * KEY_BYTES) return null;
        byte[] key = new byte[KEY_BYTES];
        for (int i = 0; i < KEY_BYTES; i++) {
            int high = Character.digit(text.charAt(2 * i), 16);
            int low = Character.digit(text.charAt(2 * i + 1), 16);
            if (high < 0 || low < 0) return null;
            key[i] = (byte) (high << 4 | low);
        }
        return key;
    }
}
