package tv.mooncast.receiver.media;

import tv.mooncast.receiver.airplay.PlaybackRequest;

/**
 * The held start: how long a video or a sound handed over by its address is kept as one
 * that still loads, however fast it loaded. Its sender is told "loading" and reads a video
 * that is not ready and has no length, as while a slow one loads, and the player stands
 * still; the hold over, the video is ready and plays, if it is loaded by then. The hold
 * never shortens a loading: a video that takes longer to load than the hold lasts starts
 * when it is loaded.
 *
 * <p>The rule: {@link #RULE_MS} from the request for what a web page hands over
 * ({@link PlaybackRequest#fromAWebPage}), whatever the sender reads meanwhile; no hold for
 * what an app hands over.
 *
 * <p>Why that long. An iPhone (iOS 27.2) handed over a file its page of Safari was
 * starting again from 0. "Playing" 0.14 s after the request, the file left the clock of
 * the page at 0 until the first move the viewer asked for: a "+10 s" then asked for the
 * position 10, and the video went back. The phone read a position that advanced all that
 * time. The same file kept on "loading" for 1.5 s, "playing" 1502 ms after "loading", and
 * the clock of the page followed from the start. That is the one hold a phone was tried
 * with, and the rule is that hold: nothing shorter is known to work.
 *
 * <p>Something shorter may well do. That day the phone also followed videos that took
 * 1372 ms (a file, handed over the same way) and 1015 and 1016 ms (a playlist started
 * again within its session) to load by themselves. Each differs from the file that froze
 * in more than the time it loaded for, so the threshold is only known to lie between
 * 0.14 s and 1.5 s. A trial sets another hold to look for it: see {@link #millis}.
 *
 * <p>Why a web page only. The clock that stood still was that of a page, and every video
 * the hold was tried with came from Safari, which names WebKit as the client that asks.
 * The apps an iPhone hands videos over from play them with players of their own, and were
 * seen to pay for the hold, not to need it. Held as a rule, the 25 videos of X a viewer
 * swiped through loaded in 283 to 439 ms and showed their first picture standing still
 * until 1.52 to 1.54 s after their request: 28 s of still pictures in 70 s. YouTube loaded
 * in 544 to 1351 ms and was held to 1.52 to 1.63 s; YouTube Music loads in more than a
 * second, which the hold barely lengthens.
 *
 * <p>Why not the readings of the sender. The phone reads the state within 0.14 s of its
 * request and once a second from there, and read the held file as loading twice. A hold
 * that ended on the second such reading would let that phone go about 1.1 s after its
 * request, 2 ms after it was answered "loading": a hold and an order of things no phone
 * was tried with. Nor does the count tell the videos the phone followed from the others.
 * By the pace of its requests it read as loading once the file that froze, loaded in
 * 136 ms, and once a playlist it followed, loaded in 1012 ms. The readings are counted
 * all the same, and written in the line of the log that ends the hold: the trial that
 * looks for the threshold will want them.
 */
public final class StartHold {
    /**
     * How long a video a web page hands over is held as a rule: the hold measured to work
     * with a phone. The receiver the bench runs on a JVM holds its clock for as long, under
     * a number of its own that changes with this one ({@code LoggingPlaybackSink.RULE_HOLD_MS}
     * of the harness, which the app cannot see).
     */
    public static final long RULE_MS = 1_500;
    /** What a trial that asks for no hold of its own passes: the rule holds. */
    public static final long BY_RULE = -1;

    private StartHold() {}

    /**
     * How long {@code request} is held when a trial asks for {@code trialMs}: exactly that
     * long, whoever hands the video over, shorter or longer than the rule, to look for the
     * threshold with a phone, and not at all for 0, which is the receiver as it was before
     * any video was held. Less than 0, {@link #BY_RULE}, is a trial that asks for nothing:
     * the rule, {@link #RULE_MS} for what a web page hands over and no hold for the rest.
     */
    public static long millis(long trialMs, PlaybackRequest request) {
        if (trialMs >= 0) return trialMs;
        return request.fromAWebPage() ? RULE_MS : 0;
    }
}
