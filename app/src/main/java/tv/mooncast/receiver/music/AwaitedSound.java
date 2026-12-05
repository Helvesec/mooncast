package tv.mooncast.receiver.music;

/**
 * Whether the sound of a session is on its way, so that the card of the music does not say
 * "En pause" meanwhile: the music plays on at the sender, and only its stream is missing for
 * a moment. An iPhone that goes from the cover of its track to its clip closes its sound
 * under the clip, and opens a new one 0.35 to 0.44 s after it took its clip back: the large
 * card said "En pause", with the triangle, at each of the sixteen returns of the trial of
 * 18 November 2026, and the small card did the same with the viewer elsewhere.
 *
 * <p>The sound is awaited:
 * <ul>
 *   <li>while the screen of the session is lent to the video of its own sender, its clip,
 *       and that clip is not heard alone: heard alone under the card of the music, the
 *       player says whether it plays or loads to, and a clip paused by its viewer or its
 *       sender says so;
 *   <li>once the screen is given back, until a sound opens or {@link NowPlaying#CLOSE_DELAY_MS}
 *       has passed, unless an identified track is explicitly paused or the
 *       viewer stopped the video here, which tells its sender "stopped": the sender then
 *       opens no sound again, as at the trial, and the pause is true;
 *   <li>for {@link #FIRST_FRAME_MS} after a sound opened, before its first frame.
 * </ul>
 * A sound that opened and sends nothing for longer, or that closed with nothing lent, is a
 * pause, and is said.
 *
 * <p>Knows nothing of Android; used from the main thread only.
 */
public final class AwaitedSound {
    /** Runs a task on the main thread after a delay. */
    public interface Later {
        void after(Runnable task, long delayMs);
    }

    /**
     * How long a sound that opened is awaited without a frame: as long as a sender that
     * plays may go without sending any (the gap the service reads it by).
     */
    public static final long FIRST_FRAME_MS = 2_000;

    private final Later later;
    /** The screen of the session is lent to the video of its own sender. */
    private boolean lent;
    /** That video plays on for its sound alone, under the card of the music. */
    private boolean heardAlone;
    /** The viewer stopped that video here: its sender was told "stopped". */
    private boolean stoppedHere;
    /** The screen was given back by the sender or the end of its video: see the class. */
    private boolean returned;
    /** A sound opened a moment ago: see the class. */
    private boolean opened;
    /** Counts the returns, so that the end of an earlier one does nothing. */
    private int returns;
    /** Counts the sounds that open, so that the end of an earlier one does nothing. */
    private int sounds;

    public AwaitedSound(Later later) {
        this.later = later;
    }

    /** The screen of the session is lent to the video or the photo of its own sender. */
    public void onScreenLent() {
        lent = true;
        heardAlone = false;
        stoppedHere = false;
        returned = false;
        returns++;
    }

    /** The video over the music plays on for its sound alone, or is seen again. */
    public void onClipHeardAlone(boolean alone) {
        if (lent) heardAlone = alone;
    }

    /** The viewer stopped what was shown here, and its sender is told so. */
    public void onStoppedHere() {
        if (lent) stoppedHere = true;
    }

    /**
     * The screen of the session is given back.
     *
     * @param soundOpen the sound of the session is open already
     */
    public void onScreenReturned(boolean soundOpen) {
        boolean bySender = lent && !stoppedHere;
        lent = false;
        heardAlone = false;
        stoppedHere = false;
        returned = bySender && !soundOpen;
        int now = ++returns;
        if (!returned) return;
        later.after(() -> {
            if (now == returns) returned = false;
        }, NowPlaying.CLOSE_DELAY_MS);
    }

    public void onSoundOpened() {
        returned = false;
        returns++;
        opened = true;
        int now = ++sounds;
        later.after(() -> {
            if (now == sounds) opened = false;
        }, FIRST_FRAME_MS);
    }

    public void onSoundClosed() {
        opened = false;
        sounds++;
    }

    /** A session opened or closed: nothing is awaited from the one before. */
    public void forget() {
        lent = false;
        heardAlone = false;
        stoppedHere = false;
        returned = false;
        opened = false;
        returns++;
        sounds++;
    }

    /** A known pause takes precedence over both the return and first-frame grace. */
    public boolean awaited(boolean knownPaused) {
        return (lent && !heardAlone) || (!knownPaused && (returned || opened));
    }
}
