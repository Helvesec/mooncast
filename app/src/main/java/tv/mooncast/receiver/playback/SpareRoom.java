package tv.mooncast.receiver.playback;

/**
 * Tells the playback delay when one medium has had more time than it needs for so long that
 * a step of the delay may be taken back, and when it has not.
 *
 * <p>The delay was raised because a medium kept coming too late. When the cause is over (a
 * network that was busy for a minute, a decoder that was slow while the device started) the
 * delay it left behind serves nothing. But the room must be the stream's and not a
 * moment's, as the need was: it is counted in slices of the medium coming in
 * ({@link DeliveryLag}), and must have been there at every look for ten seconds of them. A
 * still screen, or a sound that pauses, tells nothing meanwhile and gives nothing back.
 *
 * <p>Ten seconds at first. When the delay had to be raised again after steps were taken
 * back, the room must last twice as long from then on, and twice again the next time
 * ({@link PlaybackDelay#patience}): room that is there between two busy moments of a
 * network is not the stream's.
 *
 * <p>Used from the thread of its medium.
 */
final class SpareRoom {
    /** Slices in a row in which the medium must have had room to spare at first: ten seconds. */
    static final int LASTING_SLICES = 100;

    private final PlaybackDelay delay;
    private final PlaybackDelay.Medium medium;
    /** The count of slices when the medium was first found to have room, or -1. */
    private long sinceSlice = -1;

    SpareRoom(PlaybackDelay delay, PlaybackDelay.Medium medium) {
        this.delay = delay;
        this.medium = medium;
    }

    /**
     * Takes one look at the medium.
     *
     * @param neededNs the delay the medium needs, by the latest it came in the slices kept
     * @param slices how many slices of time the medium came in so far
     * @param nowNs the current {@link System#nanoTime()}
     * @return true when the delay was lowered by a step
     */
    boolean look(long neededNs, long slices, long nowNs) {
        if (!delay.hasRoomToSpare(neededNs)) {
            none();
            return false;
        }
        if (sinceSlice < 0) sinceSlice = slices;
        if (slices - sinceSlice < (long) LASTING_SLICES * delay.patience()) {
            delay.keep(medium);
            return false;
        }
        return delay.giveBack(medium, neededNs, nowNs);
    }

    /** The medium has no room now: what it told before holds no longer. */
    void none() {
        sinceSlice = -1;
        delay.keep(medium);
    }

    /** The slices are counted afresh: the room must be shown again from the first. */
    void forget() {
        sinceSlice = -1;
    }
}
