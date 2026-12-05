package tv.mooncast.receiver.media;

import java.io.IOException;
import java.util.Locale;
import tv.mooncast.receiver.airplay.MediaAddress;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.airplay.SenderRefusalException;
import tv.mooncast.receiver.airplay.SenderResource;
import tv.mooncast.receiver.airplay.SenderResources;

/**
 * Reads, for a {@link SenderRelay}, what one of its names stands for: from the sender or
 * from the web according to its address, going where the sender says it is when it says
 * it is elsewhere. It holds no lock of the relay and serves on the thread that asks,
 * which the relay interrupts when it closes.
 */
final class RelayFetch {
    private static final long CHANNEL_RETRY_MS = 200;

    /** What reading a resource came to: see {@link #read}. */
    static final class Found {
        /** The resource; null when the player is to fetch it by itself at {@link #at}. */
        final byte[] body;
        /** The type its sender named for it, or null. */
        final String type;
        /**
         * Where it was read, or where the player is sent: the address it was named by,
         * the last one its sender said it is at, or, read from the web, the one the
         * server of that address sent the fetch to.
         */
        final String at;
        final boolean throughSender;
        /** Read from the web at another address than the one asked: its server sent there. */
        final boolean whereItsServerSent;
        /**
         * Read through the sender at an address the sender gave in an answer, or at one
         * beside such an address ({@code besideWhereSent}): what it names is
         * beside one in its turn.
         */
        final boolean whereItsSenderSent;

        private Found(byte[] body, String type, String at, boolean throughSender,
                boolean whereItsServerSent, boolean whereItsSenderSent) {
            this.body = body;
            this.type = type;
            this.at = at;
            this.throughSender = throughSender;
            this.whereItsServerSent = whereItsServerSent;
            this.whereItsSenderSent = whereItsSenderSent;
        }
    }

    private final SenderResources sender;
    private final WebFetch web;
    private final ReceiverLog log;

    /** {@code sender} is null when no sender can be asked. */
    RelayFetch(SenderResources sender, WebFetch web, ReceiverLog log) {
        this.sender = sender;
        this.web = web;
        this.log = log;
    }

    /**
     * Fetches what the name {@code number} stands for, from whoever can read its
     * {@code address}, and goes where its sender says it is when the sender says it is
     * elsewhere: to the sender
     * again for an address only the sender reads; to the web for a playlist, or for the
     * video itself, which is read as one; nowhere for a piece that is on the web, which
     * its player fetches by itself, and what is found then has no body. A server of the
     * web may send the fetch elsewhere in its turn: what was read says where it was read.
     *
     * <p>The sender is asked for an address it gave, and for one named beside such an
     * address, in the way that keeps it out of the log
     * ({@link SenderResources#fetchWhereSent}).
     *
     * <p>{@code kind} is what the playlist that names it names it for, null for the video
     * itself; {@code besideWhereSent} says it was named beside an address the sender gave;
     * {@code first} that it is the video itself, asked for before the player is given it.
     */
    Found read(int number, String address, HlsPlaylist.Kind kind, boolean besideWhereSent,
            boolean first) throws RelayFailure {
        String what = first ? "the video" : "resource " + number;
        String at = address;
        long giveUpAt = 0;
        for (int turns = 0; ; turns++) {
            MediaAddress.Reach reach = MediaAddress.reach(at);
            if (reach == MediaAddress.Reach.NOBODY) {
                // With why, which says nothing of the address: a trial reads it.
                throw new RelayFailure(404, (turns == 0 ? "a playlist names an address nobody can "
                        + "read (" : "its sender says " + what + " is at an address nobody "
                        + "can read (") + MediaAddress.refusal(at) + ")");
            }
            if (reach == MediaAddress.Reach.PLAYER) {
                if (turns > 0 && kind == HlsPlaylist.Kind.PART) {
                    if (!writable(at)) {
                        throw new RelayFailure(502, "its sender says " + what + " is at an "
                                + "address that cannot be written to its player");
                    }
                    return new Found(null, null, at, false, false, false);
                }
                try {
                    WebFetch.Fetched read = web.get(at, SenderRelay.MAX_PLAYLIST_BYTES);
                    return new Found(read.body, null, read.address, false,
                            !read.address.equals(at), false);
                } catch (WebFetch.AnsweredException answered) {
                    throw new RelayFailure(502, what + " is not there: its address answers "
                            + answered.status, FailureCause.answered(answered.status),
                            answered.saysNotThere());
                } catch (IOException unread) {
                    throw new RelayFailure(502, what + " cannot be fetched from the web: "
                            + unread.getClass().getSimpleName(),
                            Failures.ofFetch(unread, System.currentTimeMillis()), false);
                }
            }
            long waitMs = turns == 0 ? SenderRelay.WAIT_MS
                    : Math.max(1, (giveUpAt - System.nanoTime()) / 1_000_000L);
            boolean sentThere = turns > 0 || besideWhereSent;
            SenderResource given = ask(at, what, first && turns == 0, sentThere, waitMs);
            if (turns == 0) giveUpAt = System.nanoTime() + SenderRelay.WAIT_MS * 1_000_000L;
            if (given.isThere()) {
                return new Found(given.data, given.header("Content-Type"), at, true, false,
                        sentThere);
            }
            String elsewhere = given.header("Location");
            if (!saysElsewhere(given.status)) {
                throw new RelayFailure(given.status >= 400 && given.status <= 599
                        ? given.status : 502,
                        "its sender answered " + given.status + " for " + what);
            }
            if (elsewhere == null || elsewhere.trim().isEmpty()) {
                throw new RelayFailure(502, "its sender answered " + given.status + " for " + what
                        + " without saying where it is");
            }
            if (turns == SenderRelay.MAX_TURNS) {
                throw new RelayFailure(502, "its sender said more than " + SenderRelay.MAX_TURNS
                        + " times in a row that " + what + " is elsewhere");
            }
            at = HlsPlaylist.resolve(at, elsewhere.trim());
            MediaAddress.Reach next = MediaAddress.reach(at);
            log.info("Relay: " + what + " is elsewhere, says its sender (" + given.status
                    + "): "
                    + (next == MediaAddress.Reach.SENDER ? "its sender is asked for that one"
                            : next == MediaAddress.Reach.NOBODY ? "nobody can read that"
                            : kind != HlsPlaylist.Kind.PART ? "it is read there"
                            : writable(at) ? "its player is sent there"
                            : "it cannot be written to its player"));
            log.info("Relay: where its sender says " + what + " is: "
                    + RequestShapes.address(at));
        }
    }

    /** True for the statuses of HTTP that say a resource is at another address. */
    private static boolean saysElsewhere(int status) {
        return status == 301 || status == 302 || status == 303 || status == 307
                || status == 308;
    }

    /**
     * True when {@code address} can be a line of the head of an answer: made of the
     * characters an address is written with and no other. A line break in it would end
     * that line and start one of its sender's making.
     */
    private static boolean writable(String address) {
        for (int i = 0; i < address.length(); i++) {
            char c = address.charAt(i);
            if (c <= 0x20 || c >= 0x7f) return false;
        }
        return true;
    }

    /**
     * Asks the sender for what is at {@code at}, for {@code waitMs} at the most. A sender
     * that has not turned a connection around yet is waited for, for the video itself.
     */
    private SenderResource ask(String at, String what, boolean mayOpenItsChannelYet,
            boolean sentThere, long waitMs) throws RelayFailure {
        try {
            if (sender == null) throw new RelayFailure(502, "no sender can be asked");
            long giveUpAt = System.nanoTime() + SenderRelay.CHANNEL_WAIT_MS * 1_000_000L;
            while (true) {
                try {
                    return sentThere ? sender.fetchWhereSent(at, waitMs)
                            : sender.fetch(at, waitMs);
                } catch (SenderRefusalException refused) {
                    if (!mayOpenItsChannelYet || System.nanoTime() > giveUpAt
                            || refused.reason() != SenderRefusalException.Reason.NO_CHANNEL) {
                        throw refused;
                    }
                    Thread.sleep(CHANNEL_RETRY_MS);
                }
            }
        } catch (SenderRefusalException refused) {
            throw new RelayFailure(502, "its sender did not give " + what + " ("
                    + refused.reason().name().toLowerCase(Locale.ROOT).replace('_', ' ')
                    + ")", Failures.ofSender(refused.reason()), false);
        } catch (InterruptedException over) {
            Thread.currentThread().interrupt();
            throw new RelayFailure(502, "the relay is closed");
        }
    }
}
