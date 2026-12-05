package tv.mooncast.receiver.playback;

import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.airplay.SenderClock;

/**
 * The rules by which the pictures of a session move the playback delay, given each picture
 * as it leaves the decoder, and what they say in the log when it moves.
 *
 * <p>The sender's own margin is all the time the decoder has. When the decoder is given its
 * pictures in time and still keeps giving them back after their deadline, the delay grows by
 * what they were late by ({@link DecodeLateness}). A sender that leaves no margin of its
 * own, or a network that takes it all, has its pictures ready too late to be shown on time
 * with no fault of the decoder: the delay grows to what such pictures need, and is taken
 * back once they have long been ready with time to spare ({@link ArrivalLateness}). The
 * sound follows the delay in both cases.
 *
 * <p>The first rule speaks before the second has told the delay what the pictures need as
 * they come, so that its raise covers that as well and a second one does not follow it.
 *
 * <p>Kept apart from {@link VideoRenderer} so that it runs without a decoder. Used from one
 * thread at a time.
 */
final class PictureDelayRules {
    private final PlaybackDelay delay;
    private final long displayLeadNs;
    private final ReceiverLog log;
    private final ArrivalLateness arrivals;
    private DecodeLateness lateness = new DecodeLateness();

    /** @param displayLeadNs how long before its deadline the display wants a picture */
    PictureDelayRules(PlaybackDelay delay, long displayLeadNs, ReceiverLog log) {
        this.delay = delay;
        this.displayLeadNs = displayLeadNs;
        this.log = log;
        arrivals = new ArrivalLateness(delay, displayLeadNs);
    }

    /** A session starts: what the pictures of the one before told is forgotten. */
    void onSessionOpened() {
        arrivals.clear();
    }

    /** A decoder was set up afresh: the time it takes is measured from its first picture. */
    void onDecoderStarted() {
        lateness = new DecodeLateness();
    }

    /**
     * Takes one picture as it leaves the decoder. All instants are {@link System#nanoTime()}
     * values.
     *
     * @param clock the clock of the sender, which {@code senderTimeNs} is read on
     * @param givenNs when the decoder was given the picture
     * @param waitedNs how long it had waited for the decoder to take it, after it arrived
     * @param nowNs the instant it left the decoder
     */
    void onDecoded(SenderClock clock, long senderTimeNs, long givenNs, long waitedNs,
            long nowNs) {
        long senderTimeHereNs = clock.toLocalNanoTime(senderTimeNs);
        long typicalNs = lateness.onDecoded(senderTimeHereNs + delay.currentNs(), givenNs,
                waitedNs, nowNs);
        if (typicalNs > 0 && delay.requireForVideo(typicalNs)) {
            log.info("Playback delay raised to " + delay.currentNs() / 1_000_000L
                    + " ms: pictures left the decoder " + typicalNs / 1_000_000L
                    + " ms after their deadline");
        }
        // A sender time means nothing here until the clock of the sender is known.
        if (!clock.known()) return;
        ArrivalLateness.Move move = arrivals.onReady(nowNs, nowNs - senderTimeHereNs, waitedNs);
        if (move == ArrivalLateness.Move.RAISED) {
            log.info("Playback delay raised to " + delay.currentNs() / 1_000_000L
                    + " ms: pictures are ready " + arrivals.raisedForNs() / 1_000_000L
                    + " ms from their sender time and the display wants them "
                    + displayLeadNs / 1_000_000L + " ms ahead");
        } else if (move == ArrivalLateness.Move.LOWERED) {
            log.info("Playback delay lowered to " + delay.currentNs() / 1_000_000L
                    + " ms: pictures have long been ready with time to spare");
        }
    }

    /** The stream of pictures ended: they hold the delay no longer. */
    void onStreamClosed() {
        delay.left(PlaybackDelay.Medium.PICTURES);
    }
}
