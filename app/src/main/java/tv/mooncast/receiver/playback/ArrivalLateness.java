package tv.mooncast.receiver.playback;

/**
 * Watches how long after their sender time the pictures of a session are ready to be shown,
 * raises the playback delay when they keep being ready too late, and lets it be lowered
 * again when they have long been ready with time to spare.
 *
 * <p>A picture is shown on time when it has left the decoder by the lead the display wants
 * before its deadline. A Mac stamps its pictures 85 to 110 ms ahead of sending them, which
 * leaves that time. An iPhone that mirrors over Wi-Fi does not: its pictures were measured
 * to reach this device 2 to 94 ms after the instant they are stamped with, every one of
 * them. No decoder is slow then, and {@link DecodeLateness} rightly says nothing; yet each
 * picture is shown as it comes, late and at the uneven pace of the network. Only a longer
 * delay shows such pictures on time.
 *
 * <p>What is measured is the instant a picture leaves the decoder, counted from its sender
 * time: the way it came and the time the decoder took, together. That is what the delay must
 * cover, with the lead of the display and some room. As for the sound, time is counted and
 * not pictures ({@link DeliveryLag}): each tenth of a second in which pictures were ready
 * weighs the same, by the latest of them. A slice is late when one of its pictures is ready
 * later than the display wants it, with the delay in force then.
 *
 * <p>The delay is raised when 27 of the last 300 slices were late: 2.7 seconds of late
 * pictures in a row, or as many in pieces within thirty seconds. A burst is one such slice
 * or two, whatever it holds: the pictures a network or this device held back for a moment
 * and gave all at once, however late, do not raise the delay; nor do two seconds of late
 * pictures that do not come back. Pictures that are late one tenth of a second in five do,
 * within half a minute: that is the way they come, though most are in time.
 *
 * <p>It is raised to what all the slices remembered need but for the nine latest of them,
 * with the room: less than a second of what a burst, a freeze or a start may have added is
 * left aside, and of the slices remembered at most those nine are late for the new delay.
 * Slices that keep coming later than that are counted anew and raise it again. A raise to
 * the usual slice would leave late for good every slice later than it by more than the
 * room, as many as half of them, and they could never ask again.
 *
 * <p>Pictures that were late for longer than that raised the delay, and may be in time
 * again afterwards. The delay is then taken back as {@link SpareRoom} says, on what nine
 * in ten of the slices of the last three seconds stay within.
 *
 * <p>A picture that waited for the decoder to take it and is ready too late for the display
 * says nothing of the way the pictures come: the device is behind then, and showing pictures
 * later would not bring it back (see {@link DecodeLateness}). It only tells that the
 * pictures have no room to give back. But a picture that waited and is ready in time all
 * the same counts as any other. The time it is ready at is then no later than it would have
 * been without the wait, so it tells truly that the delay is long enough; and it is the
 * delay itself that makes pictures wait when it is far longer than they need: they come so
 * long before they are due that the decoder has no room left to hold them all, and every
 * one waits its turn. Left out, such pictures would keep for good a delay that serves
 * nothing any more.
 *
 * <p>A picture ready later than the maximum of the delay after its sender time says nothing
 * either: no delay shows it on time ({@link PlaybackDelay}), and counted, it would hide for
 * half a minute what the pictures after it need.
 *
 * <p>Used from one thread at a time, the one of the decoder.
 */
final class ArrivalLateness {
    /** What a look at the pictures did to the playback delay. */
    enum Move { NONE, RAISED, LOWERED }

    /** Slices remembered: thirty seconds of pictures that arrive. */
    static final int REMEMBERED_SLICES = 300;
    /** Late slices among those remembered that make the delay too short for the stream. */
    static final int LASTING_SLICES = 27;
    /** The latest slices a raise leaves aside: a burst, a freeze, under a second in all. */
    static final int ASIDE_SLICES = 9;
    /**
     * Slices of pictures after which the delay is told what they usually need: two seconds,
     * the time after which a slow decoder or late sound may raise it. The raise then covers
     * the pictures as well, and they have none to ask for a second later.
     */
    static final int TELLING_SLICES = 20;

    private final PlaybackDelay delay;
    private final long displayLeadNs;
    private final DeliveryLag lag = new DeliveryLag(0, REMEMBERED_SLICES);
    private final SpareRoom spare;
    /** By slice remembered, at its count modulo their number: whether it was late. */
    private final boolean[] late = new boolean[REMEMBERED_SLICES];
    private int lateSlices;
    /** The delay the late slices were late for, or a lower one it was taken back to. */
    private long judgedOnNs;
    /** The time after their sender time that the last raise made here was made for. */
    private long raisedForNs;

    /** @param displayLeadNs how long before its deadline the display wants a picture */
    ArrivalLateness(PlaybackDelay delay, long displayLeadNs) {
        this.delay = delay;
        this.displayLeadNs = displayLeadNs;
        spare = new SpareRoom(delay, PlaybackDelay.Medium.PICTURES);
    }

    /**
     * Takes one picture as it leaves the decoder.
     *
     * @param readyNs the {@link System#nanoTime()} at which it left the decoder
     * @param lagNs that instant minus the one its sender time stands for on this device
     * @param waitedNs how long it had waited for the decoder to take it, after it arrived
     */
    Move onReady(long readyNs, long lagNs, long waitedNs) {
        // Slices late for a delay that was raised since, for the sound or for a slow
        // decoder, were answered by that raise.
        long currentNs = delay.currentNs();
        if (currentNs > judgedOnNs) forgetLateSlices();
        judgedOnNs = currentNs;
        boolean lateForTheDisplay = lagNs + displayLeadNs > currentNs;
        if (lagNs > PlaybackDelay.MAXIMUM_NS
                || lateForTheDisplay && waitedNs > DecodeLateness.PROMPT_NS) {
            spare.none();
            return Move.NONE;
        }
        long slicesBefore = lag.slices();
        lag.add(readyNs, lagNs);
        int slice = (int) (lag.slices() % REMEMBERED_SLICES);
        if (lag.slices() != slicesBefore && late[slice]) {
            // The slice remembered here is thirty seconds of pictures old.
            late[slice] = false;
            lateSlices--;
        }
        if (lateForTheDisplay && !late[slice]) {
            late[slice] = true;
            lateSlices++;
        }
        if (lag.slices() >= TELLING_SLICES) delay.picturesUsuallyNeed(lag.usualNs(), displayLeadNs);
        if (lateSlices >= LASTING_SLICES) {
            long neededForNs = lag.allButNs(ASIDE_SLICES);
            if (delay.requireForLatePictures(neededForNs, displayLeadNs)) {
                raisedForNs = neededForNs;
                judgedOnNs = delay.currentNs();
                forgetLateSlices();
                return Move.RAISED;
            }
        }
        long neededNs = PlaybackDelay.forPictures(lag.highNs(), displayLeadNs);
        return spare.look(neededNs, lag.slices(), readyNs) ? Move.LOWERED : Move.NONE;
    }

    /**
     * How long after its sender time the pictures the last raise was made for were ready:
     * all but the latest few.
     */
    long raisedForNs() { return raisedForNs; }

    /** Forgets everything: the pictures that follow are those of another session. */
    void clear() {
        lag.clear();
        spare.forget();
        forgetLateSlices();
        delay.needUnknown(PlaybackDelay.Medium.PICTURES);
    }

    private void forgetLateSlices() {
        java.util.Arrays.fill(late, false);
        lateSlices = 0;
    }
}
