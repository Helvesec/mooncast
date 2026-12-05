package tv.mooncast.receiver;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

/**
 * What the trials with random inputs rest on: the same inputs each time, and a failure
 * that names its input.
 */
public final class RandomInputsTest {
    private static final byte[] SAMPLE = "SETUP rtsp://192.0.2.7/1 RTSP/1.0\r\n\r\n".getBytes();

    private static List<byte[]> fedTo(RandomInputs.Reader reader) throws InterruptedException {
        List<byte[]> inputs = new ArrayList<>();
        RandomInputs.feed("a trial of the trials", 50, RandomInputs.from(SAMPLE),
                IOException.class, input -> {
                    inputs.add(input.clone());
                    reader.read(input);
                });
        return inputs;
    }

    @Test public void aTrialRunTwiceFeedsTheSameInputsInTheSameOrder() throws Exception {
        List<byte[]> first = fedTo(input -> { });
        List<byte[]> second = fedTo(input -> { });

        assertEquals(first.size(), second.size());
        for (int i = 0; i < first.size(); i++) {
            assertArrayEquals("input " + i, first.get(i), second.get(i));
        }
        assertTrue("the seeds do not all make the same inputs",
                first.stream().map(java.util.Arrays::toString).distinct().count() > 50);
    }

    /**
     * From one run of the suite to the next as well: the inputs of the first seed are those
     * they were when this was written. A trial whose samples changed with the run, a
     * dictionary written in the order of the day, fed inputs nobody could feed again.
     */
    @Test public void theInputsOfASeedAreTheSameAtEveryRun() throws Exception {
        java.util.zip.CRC32 sum = new java.util.zip.CRC32();
        for (byte[] input : fedTo(input -> { }).subList(0, 50)) sum.update(input);
        assertEquals(3_342_824_053L, sum.getValue());
    }

    @Test public void theRefusalAReaderSaysIsCountedAndAnythingElseFailsWithItsSeedAndInput()
            throws Exception {
        RandomInputs.Fed fed = RandomInputs.feed("a reader that refuses", 50,
                RandomInputs.from(SAMPLE), IOException.class, input -> {
                    if (input.length % 2 == 0) throw new java.io.EOFException("refused");
                });
        assertTrue(fed.toString(), fed.refused > 0 && fed.refused < fed.inputs);

        byte[] seventh = fedTo(input -> { }).get(7);
        int[] read = new int[1];
        AssertionError failure = assertThrows(AssertionError.class, () -> RandomInputs.feed(
                "a reader with a fault", 50, RandomInputs.from(SAMPLE), IOException.class,
                input -> {
                    if (read[0]++ == 7) throw new IndexOutOfBoundsException("past the end");
                }));
        StringBuilder hex = new StringBuilder();
        for (byte value : seventh) hex.append(String.format("%02x", value));
        assertEquals("a reader with a fault: seed 20261115, input 7 (" + seventh.length
                + " bytes: " + hex + ") brought out java.lang.IndexOutOfBoundsException: past the"
                + " end, which is not IOException", failure.getMessage());

        AssertionError unsaid = assertThrows(AssertionError.class, () -> RandomInputs.feed(
                "a reader that refuses with nothing", 50, RandomInputs.from(SAMPLE), null,
                input -> { throw new IOException("refused"); }));
        assertTrue(unsaid.getMessage(), unsaid.getMessage().endsWith(
                "brought out java.io.IOException: refused, where nothing is thrown"));
    }
}
