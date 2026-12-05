package tv.mooncast.receiver.music;

import java.util.function.Consumer;
import tv.mooncast.receiver.airplay.MusicCommand;
import tv.mooncast.receiver.playback.AudioPosition;
import tv.mooncast.receiver.playback.SeekOutputGain;

/** What the screen and the card of the music ask of the app, for {@link NowPlaying}. */
public interface MusicHost {
    /** The most recent position actually played by the sound output, or null. */
    default AudioPosition.Snapshot audioPosition() { return null; }

    default SeekOutputGain seekOutputGain() { return null; }

    /** A remote order is the viewer's only while Android says the device is awake. */
    default boolean musicDeviceAwake() { return true; }

    /** Enqueues an order for this sender; completion is delivered on the main thread. */
    default void musicCommand(MusicCommand command,
            Consumer<MusicCommand.Result> completed) {
        completed.accept(MusicCommand.Result.UNAVAILABLE);
    }

    /** A position was confirmed, or acknowledged after movement on this stream was proved. */
    default void musicMoveConfirmed(MusicCommand command) { }

    /** Fixed vocabulary and numeric diagnostics only; never sender metadata. */
    default void musicAimLog(String line) { }

    /** Reports an unavailable order; muteFallback is true only when local silence changed. */
    default void onMusicCommandUnavailable(MusicCommand.Result reason, boolean muteFallback) { }

    /** Opens the screen, which then attaches itself. */
    void openMusicScreen();

    /**
     * Lays the card of the music over what is in front: a window of its own that takes
     * no focus, so that the remote stays with what is under it. It is taken away by
     * {@link NowPlaying.Screen#onMusicEnded}, as the screen is closed.
     *
     * @return the card, or null when none can be laid: the app may not display over
     *         other apps
     */
    default NowPlaying.Screen layMusicCard() { return null; }

    /** Retains focus for a kept presentation, or asks again when that presentation returns. */
    default void onMusicPresentationKept(boolean kept) {}

    /** A card was really laid, after its presentation was reported. */
    default void onMusicCardLaid() {}

    /** Monotonic time on the same scale as the sender facts received by the service. */
    default long nanoTime() { return System.nanoTime(); }

    /** Runs {@code task} on the main thread after {@code delayMs}. */
    void later(Runnable task, long delayMs);

    /** The viewer turned the sound of this device off, or back on. */
    void onViewerSilenced(boolean silenced);
}
