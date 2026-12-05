package tv.mooncast.receiver.protocol;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public final class PairedSendersTest {
    @Rule public final TemporaryFolder folder = new TemporaryFolder();

    @Test public void aSenderIsRememberedByItsKeyAndNoOther() {
        PairedSenders senders = PairedSenders.inMemory();
        assertFalse(senders.contains(key(1)));
        assertTrue(senders.add(key(1)));
        assertTrue(senders.contains(key(1)));
        assertFalse(senders.contains(key(2)));
        assertThrows(IllegalArgumentException.class, () -> senders.add(new byte[31]));
        assertFalse(senders.contains(new byte[31]));
    }

    @Test public void theMemoryIsBoundedAndForgetsTheOneThatCameLongestAgo() {
        PairedSenders senders = PairedSenders.inMemory();
        for (int i = 0; i < PairedSenders.LIMIT; i++) senders.add(key(i));
        assertTrue("the first came back", senders.touch(key(0)));
        senders.add(key(100));
        assertEquals(PairedSenders.LIMIT, senders.size());
        assertTrue(senders.contains(key(0)));
        assertFalse("the second was the oldest", senders.contains(key(1)));
        assertTrue(senders.contains(key(100)));
        assertFalse(senders.touch(key(1)));
        // Pairing again a sender that is remembered does not take a second place.
        senders.add(key(100));
        assertEquals(PairedSenders.LIMIT, senders.size());
    }

    @Test public void theMemorySurvivesTheReceiver() throws Exception {
        File directory = folder.newFolder();
        PairedSenders first = PairedSenders.inDirectory(directory);
        assertTrue(first.add(key(1)));
        assertTrue(first.add(key(2)));
        first.touch(key(1));
        PairedSenders second = PairedSenders.inDirectory(directory);
        assertEquals(2, second.size());
        assertTrue(second.contains(key(1)));
        assertTrue(second.contains(key(2)));
        // The order came back too: the one touched last is the last to go.
        for (int i = 10; i < 10 + PairedSenders.LIMIT - 1; i++) second.add(key(i));
        assertTrue(second.contains(key(1)));
        assertFalse(second.contains(key(2)));
        assertEquals(PairedSenders.LIMIT,
                Files.readAllLines(new File(directory, "paired-senders.txt").toPath()).size());
    }

    @Test public void aMemoryThatCannotBeReadIsAnEmptyOne() throws Exception {
        File directory = folder.newFolder();
        Files.write(new File(directory, "paired-senders.txt").toPath(),
                ("zz\n" + "0".repeat(63) + "\n\n" + "ab".repeat(32) + "\n" + "ab".repeat(32)
                        + "\n" + "g".repeat(64) + "\n").getBytes(StandardCharsets.US_ASCII));
        PairedSenders senders = PairedSenders.inDirectory(directory);
        assertEquals("the one line that is a key, once", 1, senders.size());
        assertEquals(0, PairedSenders.inDirectory(new File(directory, "absent")).size());
    }

    @Test public void aMemoryThatCannotBeWrittenStillServesUntilTheReceiverStops()
            throws Exception {
        File notADirectory = folder.newFile();
        PairedSenders senders = PairedSenders.inDirectory(notADirectory);
        assertFalse(senders.add(key(1)));
        assertTrue(senders.contains(key(1)));
    }

    private static byte[] key(int number) {
        byte[] key = new byte[32];
        key[0] = (byte) number;
        key[1] = (byte) (number >> 8);
        key[31] = 7;
        return key;
    }
}
