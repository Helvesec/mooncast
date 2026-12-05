package tv.mooncast.receiver.music;

/**
 * Which orders given to the media session of the music card are the viewer's, and may
 * command playback through {@link NowPlaying#onViewerKey} or {@link NowPlaying#onViewerCommand}.
 * A key of the remote is the viewer's while
 * Android says the device is awake ({@link SilenceKeys#fromViewer}). An order with no key, play
 * or pause as an app sends them, is not the viewer's either for {@link #AFTER_SLEEP_MS} after an
 * order that came while the device was not awake: the assistant of Google TV orders a pause in
 * bursts, at each time the output of the sound is opened anew while the device sleeps, and the
 * end of a burst may come 2 to 23 ms after Android says the device woke up. Each such order
 * turned the sound: in six wakes out of eighteen the bench let one, two or four through, and
 * twice the viewer found the music silent, the card saying "Sound off on the TV", having
 * touched nothing. The times are of the
 * clock of the uptime, which a sleep of the processor does not move. Computed without Android;
 * used from the main thread only.
 */
public final class CardOrders {
    /**
     * How long, after an order given while the device was not awake, an order with no key is
     * still not the viewer's. On the bench, an order of a burst came 15 to 1,060 ms after the
     * last order given in the sleep: one period of the reopening of the output, and some room.
     */
    public static final long AFTER_SLEEP_MS = 1_500;

    private boolean orderedAsleep;
    private long lastOrderAsleepMs;

    /**
     * Whether the order that comes now is the viewer's.
     *
     * @param deviceAwake Android says, as the order comes, that the device is awake
     * @param key the order is a key of the remote, not a play or a pause sent by an app
     * @param nowMs the clock of the uptime, in ms
     */
    public boolean fromViewer(boolean deviceAwake, boolean key, long nowMs) {
        if (!SilenceKeys.fromViewer(deviceAwake)) {
            orderedAsleep = true;
            lastOrderAsleepMs = nowMs;
            return false;
        }
        return key || !orderedAsleep || nowMs - lastOrderAsleepMs > AFTER_SLEEP_MS;
    }
}
