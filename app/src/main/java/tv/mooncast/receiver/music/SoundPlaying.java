package tv.mooncast.receiver.music;

/**
 * Whether the sound of a session plays, as the screen and the card of the music say it and
 * keep the device awake for it. Sound that still arrives over the stream of a track its
 * sender paused does not play: an iPhone playing Spotify sends frames for a moment after it
 * answered a pause, and contradicts its "paused" with "playing" before its stream closes
 * ({@link HeldPause}); the music then said it played until that stream closed, and the next
 * OK paused it again in the viewer's eyes. Knows nothing of Android.
 */
public final class SoundPlaying {
    private SoundPlaying() { }

    /**
     * @param clipUnseenUnpaused a music clip plays, loads or awaits its next clip, unpaused,
     *        unseen
     * @param streamPaused the sound output holds the stream paused
     * @param awaited the sound of the session is on its way ({@link AwaitedSound})
     * @param arrives the stream is open and sound arrived over it a moment ago
     * @param knownPaused the track is explicitly paused ({@link NowPlaying#knownPaused})
     */
    public static boolean of(boolean clipUnseenUnpaused, boolean streamPaused, boolean awaited,
            boolean arrives, boolean knownPaused) {
        return clipUnseenUnpaused || (!streamPaused && (awaited || (arrives && !knownPaused)));
    }
}
