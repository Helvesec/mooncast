package tv.mooncast.receiver.playback;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

public class LowLatencyRequestTest {
    private static final String GOLDFISH = "OMX.android.goldfish.h264.decoder";
    /** The error codes a decoder gives for a lack of resources (MediaCodec.CodecException). */
    private static final int INSUFFICIENT_RESOURCE = 1100;
    private static final int RECLAIMED = 1101;
    /** Any other error code of a decoder. */
    private static final int OTHER = 0;

    private final LowLatencyRequest request = new LowLatencyRequest();
    private final List<Boolean> asked = new ArrayList<>();
    private final List<String> told = new ArrayList<>();

    /** How the configuration of a decoder fails, as the renderer hands it to the attempt. */
    private interface Failure {
        RuntimeException of(LowLatencyRequest.Attempt attempt);
    }

    /** What the emulator's decoder of Android 11 answers to the request. */
    private static Failure refusal(RuntimeException said) {
        return attempt -> attempt.decoderFailed(said, false, OTHER);
    }

    /**
     * A decoder of that name, whose configuration fails that way when it is asked for low
     * latency (and, with {@code always}, when it is not asked as well).
     */
    private String open(String name, Failure failure, boolean always) throws IOException {
        return request.open(attempt -> {
            boolean lowLatency = attempt.asks(name);
            asked.add(lowLatency);
            if (failure != null && (lowLatency || always)) throw failure.of(attempt);
            return name;
        }, told::add);
    }

    private String open(String name, Failure failure) throws IOException {
        return open(name, failure, false);
    }

    @Test public void aDecoderThatTakesTheRequestIsOpenedOnce() throws Exception {
        assertEquals("c2.decoder", open("c2.decoder", null));
        assertEquals(List.of(true), asked);
        assertEquals(List.of(), told);
    }

    @Test public void aDecoderThatFailsWithTheRequestIsOpenedWithoutIt() throws Exception {
        // What Android 11 does with the emulator's decoder: configure fails with error -1010
        // because "decoder can not set low-latency to 1". The stream had no decoder then.
        assertEquals(GOLDFISH, open(GOLDFISH, refusal(new IllegalStateException("Error 0xfffffc0e"))));
        assertEquals(List.of(true, false), asked);
        assertEquals(List.of("The video decoder " + GOLDFISH + " could not be configured when"
                + " asked for low latency (Error 0xfffffc0e): opened without, and asked again"
                + " the next time"), told);
    }

    @Test public void aDecoderThatRefusedTwiceInARowIsOpenedOnceTheNextTimes() throws Exception {
        // Every session of a television whose decoder refuses opened two decoders, and its
        // first pictures were late by the time that took.
        Failure refusal = refusal(new IllegalStateException("Error 0xfffffc0e"));
        open(GOLDFISH, refusal);
        open(GOLDFISH, refusal);
        assertEquals(List.of(true, false, true, false), asked);
        assertEquals(2, told.size());
        assertEquals("The video decoder " + GOLDFISH + " refuses to be asked for low latency"
                + " (Error 0xfffffc0e, 2 times in a row): opened without, and not asked again",
                told.get(1));
        asked.clear();
        told.clear();
        assertEquals(GOLDFISH, open(GOLDFISH, refusal));
        assertEquals(GOLDFISH, open(GOLDFISH, refusal));
        assertEquals("opened once each time, without the request", List.of(false, false), asked);
        assertEquals("nothing more is told", List.of(), told);
    }

    @Test public void oneFailureFromElsewhereIsNotHeldAgainstTheDecoder() throws Exception {
        // The surface was not ready, say: the first opening fails as a refusal would, the
        // second succeeds because the cause is gone by then. The decoder was no longer
        // asked for as long as the app ran, and the log said it refused the request.
        Failure elsewhere = attempt -> attempt.failed(new IllegalArgumentException("surface"));
        open(GOLDFISH, elsewhere);
        assertEquals(List.of(true, false), asked);
        assertTrue(told.get(0), told.get(0).contains("asked again the next time"));
        asked.clear();
        told.clear();
        // The next time it is asked, and takes the request.
        open(GOLDFISH, null);
        assertEquals(List.of(true), asked);
        // That success clears it: a failure much later is the first again, not the second.
        asked.clear();
        open(GOLDFISH, elsewhere);
        open(GOLDFISH, null);
        assertEquals(List.of(true, false, true), asked);
        assertEquals("never said to refuse", 1, told.size());
        assertTrue(told.get(0), told.get(0).contains("asked again the next time"));
    }

    @Test public void anotherDecoderIsStillAsked() throws Exception {
        Failure refusal = refusal(new IllegalStateException("Error 0xfffffc0e"));
        open(GOLDFISH, refusal);
        open(GOLDFISH, refusal);
        asked.clear();
        assertEquals("c2.decoder", open("c2.decoder", null));
        assertEquals(List.of(true), asked);
    }

    /** Opens once a decoder whose configuration fails that way, and gives what is thrown. */
    private RuntimeException failsWith(Failure failure) {
        return assertThrows(RuntimeException.class, () -> open(GOLDFISH, failure, true));
    }

    @Test public void aFailureOfTheDeviceIsNotAnsweredByASecondOpening() {
        // A decoder that cannot be configured for want of a resource, or whose failure
        // passes: opened again without the request it may well work, and the stream would
        // go on without low latency, the log blaming a decoder that never refused it.
        IllegalStateException said = new IllegalStateException("no resource left");
        for (Failure passing : List.<Failure>of(
                attempt -> attempt.decoderFailed(said, false, INSUFFICIENT_RESOURCE),
                attempt -> attempt.decoderFailed(said, false, RECLAIMED),
                attempt -> attempt.decoderFailed(said, true, OTHER),
                attempt -> attempt.failed(said))) {
            asked.clear();
            assertSame(said, failsWith(passing));
            assertEquals("opened once", List.of(true), asked);
            assertEquals(List.of(), told);
        }
        // And nothing is counted against the decoder: it is asked the next time.
        asked.clear();
        failsWith(attempt -> attempt.decoderFailed(said, true, OTHER));
        assertEquals(List.of(true), asked);
    }

    @Test public void aFailureOfTheDescriptionIsAnsweredByASecondOpening() {
        // What the decoder says of its description, or an argument the platform will not
        // take: the request is one line of it, so the decoder is tried without.
        IllegalStateException decoder = new IllegalStateException("Error 0xfffffc0e");
        assertSame(decoder, failsWith(attempt -> attempt.decoderFailed(decoder, false, OTHER)));
        assertEquals(List.of(true, false), asked);
        asked.clear();
        IllegalArgumentException platform = new IllegalArgumentException("format");
        assertSame(platform, failsWith(attempt -> attempt.failed(platform)));
        assertEquals(List.of(true, false), asked);
    }

    @Test public void aFailureWithoutTheRequestIsNeverARefusal() throws Exception {
        // Once the decoder is no longer asked, nothing it says is about the request.
        Failure refusal = refusal(new IllegalStateException("Error 0xfffffc0e"));
        open(GOLDFISH, refusal);
        open(GOLDFISH, refusal);
        asked.clear();
        IllegalStateException said = new IllegalStateException("Error 0xfffffc0e");
        assertSame(said, failsWith(attempt -> attempt.decoderFailed(said, false, OTHER)));
        assertEquals("opened once", List.of(false), asked);
    }

    @Test public void aDecoderThatOpensNeitherWayFailsWithBothReasons() {
        IllegalStateException first = new IllegalStateException("with the request");
        IllegalArgumentException second = new IllegalArgumentException("without it");
        RuntimeException failure = assertThrows(RuntimeException.class,
                () -> request.open(attempt -> {
                    boolean lowLatency = attempt.asks(GOLDFISH);
                    asked.add(lowLatency);
                    throw lowLatency ? attempt.decoderFailed(first, false, OTHER)
                            : attempt.failed(second);
                }, told::add));
        assertSame(second, failure);
        assertArrayEquals(new Throwable[] {first}, failure.getSuppressed());
        assertEquals(List.of(true, false), asked);
        assertEquals("nothing was opened: nothing to tell", List.of(), told);
        asked.clear();
        // Nothing was learnt of the request either: the decoder is asked the next times.
        failsWith(attempt -> attempt.failed(second));
        failsWith(attempt -> attempt.failed(second));
        assertEquals(List.of(true, false, true, false), asked);
    }

    @Test public void noDecoderAtAllIsNotTriedTwice() {
        // createDecoderByType found nothing: the request has no part in that.
        IOException none = new IOException("no decoder for video/avc");
        int[] openings = {0};
        IOException failure = assertThrows(IOException.class,
                () -> request.open(attempt -> {
                    openings[0]++;
                    throw none;
                }, told::add));
        assertSame(none, failure);
        assertEquals(1, openings[0]);
    }
}
