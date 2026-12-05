package tv.mooncast.receiver.playback;

import android.media.MediaCodec;
import java.io.IOException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Opens a video decoder asking it to hold no picture back, and without asking when the
 * decoder refuses to be opened that way.
 *
 * <p>The request is optional, and most decoders ignore it when they cannot honour it. Some
 * do not: on Android 11 the platform's own layer for the older kind of decoder turns the
 * request it cannot pass on into a failed configuration ("decoder can not set low-latency",
 * seen with OMX.android.goldfish.h264.decoder), and the stream then had no decoder at all.
 * Such a decoder works; it is opened again as it would be without the request.
 *
 * <p>Nothing a failed configuration says names the request. So two things are kept apart.
 * A decoder is opened again, without the request, whenever its configuration fails in a
 * way that may be about the description it was given, of which the request is one line
 * ({@link Attempt#decoderFailed}, {@link Attempt#failed}): a stream is not left without a
 * decoder for a request it can do without. A decoder that could not be made, could not
 * start, or failed for a reason that passes (no resource left, taken back by the system)
 * says nothing of its description, and is not opened a second time.
 *
 * <p>But one such failure followed by an opening that succeeds does not show that the
 * request was refused: whatever else stood in the way of the first opening and was gone
 * by the second looks the same. The decoder is therefore asked again the next time, and
 * is held to refuse the request only once it has failed with it and opened without it
 * {@value #REFUSALS_TO_SETTLE} times in a row. From then on it is remembered by its name
 * for as long as the app runs: the next streams open it once, without the request. A
 * decoder that takes the request in between starts from nothing again. Whether a decoder
 * would refuse cannot be read from it beforehand: one that does not declare the feature
 * may still take the request and ignore it, which is what most do.
 */
final class LowLatencyRequest {
    /** How many times in a row a decoder fails with the request before it is no longer asked. */
    static final int REFUSALS_TO_SETTLE = 2;

    /** Opens one decoder, started, or throws; none is left behind. */
    interface Opening<T> {
        /**
         * @param attempt asked once, when the decoder is made and before it is configured,
         *     whether the request goes into its description; a failure of the configuration
         *     is thrown as the attempt says ({@link Attempt#decoderFailed},
         *     {@link Attempt#failed})
         * @throws Declined when the configuration that held the request was turned down
         */
        T open(Attempt attempt) throws IOException;
    }

    /** Hears, once per decoder opened without the request it failed with, a line for the log. */
    interface Told {
        void say(String line);
    }

    /** A configuration that held the request was turned down; the cause is what was said. */
    static final class Declined extends RuntimeException {
        Declined(RuntimeException said) {
            super(said.getMessage(), said);
        }

        RuntimeException said() {
            return (RuntimeException) getCause();
        }
    }

    /** One opening of a decoder: whether the request may be made, and whether it was. */
    final class Attempt {
        private final boolean allowed;
        private String decoder;
        private boolean asked;

        private Attempt(boolean allowed) {
            this.allowed = allowed;
        }

        /** Whether the decoder of this name is to be asked for low latency. */
        boolean asks(String decoder) {
            this.decoder = decoder;
            asked = allowed && !hasRefused(decoder);
            return asked;
        }

        /**
         * What to throw for a failure of the configuration that the decoder reported itself
         * (a {@code MediaCodec.CodecException}).
         *
         * @param passing whether the decoder calls the failure transient or recoverable
         * @param errorCode the error code of the exception
         * @return {@link Declined} when the description held the request and the failure
         *     may be about the description; else {@code said}: a failure that passes, or a
         *     lack of resources, is about the state of the device at that instant, and the
         *     same description may well be taken a moment later
         */
        RuntimeException decoderFailed(RuntimeException said, boolean passing, int errorCode) {
            boolean ofTheDevice = passing
                    || errorCode == MediaCodec.CodecException.ERROR_INSUFFICIENT_RESOURCE
                    || errorCode == MediaCodec.CodecException.ERROR_RECLAIMED;
            return asked && !ofTheDevice ? new Declined(said) : said;
        }

        /**
         * What to throw for any other failure of the configuration: {@link Declined} when
         * the description held the request and the platform found an argument unacceptable
         * (the description is one of them); else {@code said}.
         */
        RuntimeException failed(RuntimeException said) {
            return asked && said instanceof IllegalArgumentException ? new Declined(said) : said;
        }
    }

    private final Map<String, Integer> failedWithTheRequest = new HashMap<>();
    private final Set<String> refused = new HashSet<>();

    /**
     * @return the decoder opened with the request, or without it if it failed with the
     *     request now or refused it earlier
     * @throws RuntimeException what the decoder said if it cannot be opened; when it was
     *     tried without the request as well, what it said then, with the first failure
     *     attached
     */
    <T> T open(Opening<T> opening, Told told) throws IOException {
        Attempt first = new Attempt(true);
        RuntimeException said;
        try {
            T opened = opening.open(first);
            if (first.asked) tookTheRequest(first.decoder);
            return opened;
        } catch (Declined declined) {
            said = declined.said();
            if (!first.asked) throw said;
        }
        try {
            T opened = opening.open(new Attempt(false));
            if (failedWithTheRequestAgain(first.decoder)) {
                told.say("The video decoder " + first.decoder + " refuses to be asked for low"
                        + " latency (" + said.getMessage() + ", " + REFUSALS_TO_SETTLE
                        + " times in a row): opened without, and not asked again");
            } else {
                told.say("The video decoder " + first.decoder + " could not be configured"
                        + " when asked for low latency (" + said.getMessage()
                        + "): opened without, and asked again the next time");
            }
            return opened;
        } catch (Declined again) {
            // Nothing was asked this time: the description itself is what is turned down.
            throw with(again.said(), said);
        } catch (RuntimeException neither) {
            throw with(neither, said);
        } catch (IOException neither) {
            throw with(neither, said);
        }
    }

    /** The second failure, with the first attached unless it is the very same. */
    private static <E extends Exception> E with(E second, RuntimeException first) {
        if (second != first) second.addSuppressed(first);
        return second;
    }

    private synchronized boolean hasRefused(String decoder) {
        return refused.contains(decoder);
    }

    private synchronized void tookTheRequest(String decoder) {
        failedWithTheRequest.remove(decoder);
    }

    /** Counts one more failure with the request; true once the decoder is not asked again. */
    private synchronized boolean failedWithTheRequestAgain(String decoder) {
        int times = failedWithTheRequest.merge(decoder, 1, Integer::sum);
        if (times < REFUSALS_TO_SETTLE) return false;
        failedWithTheRequest.remove(decoder);
        refused.add(decoder);
        return true;
    }
}
