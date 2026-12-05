package tv.mooncast.receiver.media;

import java.io.IOException;
import tv.mooncast.receiver.airplay.PlaybackRequest;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.airplay.SenderResources;

/**
 * The relay of one video, between its player and its sender: opened at once for a video
 * whose address only its sender reads, or taken once to look at the playlists of a video of
 * the web that the player does not load ({@link SenderRelay}). It decides when and from
 * where such a video is loaded through its sender, and has its player
 * ({@link LinkPlayer}) load it, or fail.
 *
 * <p>Used from the main thread only, where the relay also reports.
 */
final class PlayerRelay implements Relays.Host {
    /** The player of the video, as the relay drives it. */
    interface Player {
        /** Whether the player has loaded the video. */
        boolean prepared();

        /** Replaces the player by one that has nothing loaded; may throw a refusal. */
        void freshPlayer();

        /**
         * Loads the video from the relay at {@code localAddress}; {@code looked} when the
         * relay found it by a look, after the player had tried by itself.
         */
        void loadFromRelay(String localAddress, boolean looked) throws IOException;

        /** Whether the player keeps a loaded video through a failure of its relay. */
        boolean keepsThrough(FailureCause cause, String why);

        /** Gives the video up: it cannot be played. */
        void fail(FailureCause cause, String why, Throwable thrown);
    }

    private final PlaybackRequest request;
    /** What asks the sender of this video for its resources; null when nothing can. */
    private final SenderResources sender;
    private final Relays relays;
    private final MainThread main;
    private final ReceiverLog log;
    private final Player player;
    private final Runnable lookDue = this::onLookDue;
    /** What the player loads from when it cannot fetch the video by itself, or null. */
    private Relays.Relay relay;
    /** Why the player gave up a video of the web whose playlists are looked at, or null. */
    private String firstFailure;
    private FailureCause firstCause;
    /** Whether the relay looks, or has looked, at the playlists of a video of the web. */
    private Look look = Look.NOT_YET;

    private enum Look { NOT_YET, UNDERWAY, DONE }

    /** Set once the relay is closed with its player: nothing it reports counts any more. */
    private boolean closed;

    PlayerRelay(PlaybackRequest request, SenderResources sender, Relays relays,
            MainThread main, ReceiverLog log, Player player) {
        this.request = request;
        this.sender = sender;
        this.relays = relays;
        this.main = main;
        this.log = log;
        this.player = player;
    }

    /** Whether something can ask the sender of the video for its resources. */
    boolean asksSender() {
        return sender != null;
    }

    /** Opens the relay of a video whose address only its sender reads. */
    void open() {
        log.info("Player: only its sender reads its address; its playlists are "
                + "asked from the sender");
        relay = relays.open(request.location, sender, this);
    }

    /** Has the relay look at a video of the web that is still loading after a while. */
    void lookLater() {
        if (sender != null) main.postDelayed(lookDue, LoadLimits.LOOK_AFTER_MS);
    }

    /** Ends the relay with its player: nothing more is asked, looked at or loaded. */
    void close() {
        closed = true;
        main.removeCallbacks(lookDue);
        if (relay != null) relay.close();
    }

    // ---- Reports of the relay ----

    @Override public void onRelayReady(String localAddress) {
        if (closed || relay == null) return;
        try {
            boolean looked = look == Look.UNDERWAY;
            if (looked) {
                look = Look.DONE;
                if (player.prepared()) {
                    // The player loaded the video by itself while the relay looked.
                    dropRelay();
                    return;
                }
                log.info("Player: the relay gives what the player could not load by "
                        + "itself; a new player loads it through the relay");
            }
            player.loadFromRelay(localAddress, looked);
        } catch (IOException | RuntimeException refused) {
            player.fail(FailureCause.OTHER, "the player refused the address of the relay",
                    refused);
        }
    }

    @Override public void onRelayFailed(FailureCause cause, String why) {
        if (closed || relay == null) return;
        if (look == Look.UNDERWAY) {
            // The look found nothing: the video is where its player left it, loading
            // still or given up.
            look = Look.DONE;
            dropRelay();
            if (firstFailure != null) player.fail(firstCause, firstFailure, null);
            return;
        }
        if (!player.keepsThrough(cause, why)) player.fail(cause, why, null);
    }

    /**
     * The look found that the address of the video answers that nothing is there. The
     * player of the platform does not say so: measured on the bench, it went on asking
     * an address that answers 404 until the 30 s a video is given to load were over, its
     * sender on "loading" and the screen black all that time.
     */
    @Override public void onNotOnTheWeb(FailureCause cause, String why) {
        if (closed || relay == null) return;
        look = Look.DONE;
        dropRelay();
        // Loaded all the same: whatever the web answered the relay, the player has it.
        if (player.prepared()) return;
        player.fail(cause, why, null);
    }

    private void dropRelay() {
        relay.close();
        relay = null;
    }

    private void onLookDue() {
        if (!closed && !player.prepared()) look(null, null);
    }

    /**
     * Has the relay look, once, whether a video of the web is one the relay can give the
     * player though the player cannot load it by itself: its playlists name what only
     * its sender reads, or it is a playlist under an address that does not say so; if
     * it is, a new player loads the video through the relay. Called when the video is slow to
     * load, the player still at it ({@code why} null), and when the player gave it up
     * before it was loaded. False when there is no such look to take or to wait for: a
     * video the player gave up then fails.
     */
    boolean look(FailureCause cause, String why) {
        if (sender == null || request.readBySender() || player.prepared()
                || look == Look.DONE) {
            return false;
        }
        if (why != null) {
            firstFailure = why;
            firstCause = cause;
            try {
                // The player that broke takes no further order; the next one is made
                // now, so that what the sender asks meanwhile has a player to reach.
                player.freshPlayer();
            } catch (RuntimeException refused) {
                return false;
            }
        }
        if (look == Look.NOT_YET) {
            look = Look.UNDERWAY;
            log.info("Player: " + (why == null
                    ? "not loaded after " + LoadLimits.LOOK_AFTER_MS + " ms"
                    : why + " before the video was loaded") + "; looking whether its "
                    + "playlists name what only its sender reads");
            relay = relays.look(request.location, sender, this);
        }
        return true;
    }
}
