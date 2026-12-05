package tv.mooncast.receiver.media;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.function.Predicate;
import okhttp3.Call;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;
import tv.mooncast.receiver.airplay.MediaAddress;

/**
 * Fetches a playlist from the web for the relay of a video read through its sender: the
 * playlists such a video names under ordinary web addresses are read by the relay too, since
 * each may name in its turn what only the sender reads. The pieces of the video are never
 * fetched here: the player does that.
 */
interface WebFetch {
    /**
     * The playlist at {@code address}, of {@code maxBytes} at the most, with the address
     * it was read at.
     *
     * @throws IOException when it cannot be had, is larger, or is no playlist
     */
    Fetched get(String address, int maxBytes) throws IOException;

    /**
     * What a fetch read, and where: the address asked for, or the one its server sent
     * the fetch to. What a playlist names is beside the address it was read at.
     */
    final class Fetched {
        final String address;
        final byte[] body;

        Fetched(String address, byte[] body) {
            this.address = address;
            this.body = body;
        }
    }

    /** The web answered, and not with what was asked for: the status it gave instead. */
    final class AnsweredException extends IOException {
        private static final long serialVersionUID = 1L;
        final int status;

        AnsweredException(int status) {
            super("Answered " + status);
            this.status = status;
        }

        /**
         * True when the answer says that what was asked for is not there for whoever
         * asks: it is gone, it never was, or it is not to be given. Asking again does
         * not change such an answer, unlike one that says "later" (408, 429) or that
         * the server is in trouble (500 and above).
         */
        boolean saysNotThere() {
            return status >= 400 && status <= 499 && status != 408 && status != 429;
        }
    }

    /** The fetch of the app: plain HTTP requests, bounded in time, in size and in turns. */
    final class OverHttp implements WebFetch {
        private static final int MAX_TURNS = 5;
        /** How much of an answer is read before it must look like a playlist. */
        private static final int START_BYTES = 64;

        private final Predicate<String> allowed;
        private final Call.Factory calls;

        /** Fetches what a player may open and nothing else: see {@link MediaAddress}. */
        OverHttp() {
            this(address -> MediaAddress.reach(address) == MediaAddress.Reach.PLAYER,
                    PlayerWeb.relay());
        }

        /** With the addresses that may be fetched given: those of the app, or of a test. */
        OverHttp(Predicate<String> allowed) {
            this(allowed, PlayerWeb.forTests());
        }

        private OverHttp(Predicate<String> allowed, OkHttpClient calls) {
            this.allowed = allowed;
            this.calls = calls;
        }

        @Override public Fetched get(String address, int maxBytes) throws IOException {
            String at = address;
            // A server may send elsewhere; each place it names is looked at as the first
            // was, so that none leads to this device itself or to a link-local address.
            for (int turn = 0; turn <= MAX_TURNS; turn++) {
                if (!allowed.test(at)) throw new IOException("Not an address of the web");
                Request request;
                try {
                    request = new Request.Builder().url(at).build();
                } catch (IllegalArgumentException malformed) {
                    throw new IOException("Not an address of the web", malformed);
                }
                try (Response response = calls.newCall(request).execute()) {
                    int status = response.code();
                    if (status >= 300 && status <= 399) {
                        String elsewhere = response.header("Location");
                        if (elsewhere == null) throw new AnsweredException(status);
                        at = HlsPlaylist.resolve(at, elsewhere);
                        continue;
                    }
                    if (status != 200) throw new AnsweredException(status);
                    ResponseBody responseBody = response.body();
                    if (responseBody == null) throw new IOException("An answer without a body");
                    try (InputStream in = responseBody.byteStream()) {
                        ByteArrayOutputStream body = new ByteArrayOutputStream();
                        byte[] block = new byte[16 * 1024];
                        boolean told = false;
                        for (int count = in.read(block); count >= 0; count = in.read(block)) {
                            body.write(block, 0, count);
                            // A film is not read to its end to learn that it is no playlist.
                            if (!told && body.size() >= START_BYTES) {
                                told = true;
                                if (!HlsPlaylist.looksLikeOne(body.toByteArray())) {
                                    throw new IOException("Not a playlist");
                                }
                            }
                            if (body.size() > maxBytes) {
                                throw new IOException("Larger than " + maxBytes + " bytes");
                            }
                        }
                        if (!HlsPlaylist.looksLikeOne(body.toByteArray())) {
                            throw new IOException("Not a playlist");
                        }
                        return new Fetched(at, body.toByteArray());
                    }
                }
            }
            throw new IOException("Sent elsewhere more than " + MAX_TURNS + " times");
        }
    }
}
