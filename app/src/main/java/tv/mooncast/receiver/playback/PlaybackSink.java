package tv.mooncast.receiver.playback;

import java.util.function.Consumer;
import java.util.function.Supplier;

import tv.mooncast.receiver.airplay.AudioFormat;
import tv.mooncast.receiver.airplay.AudioFrame;
import tv.mooncast.receiver.airplay.MediaSink;
import tv.mooncast.receiver.airplay.MusicCommand;
import tv.mooncast.receiver.airplay.SenderClock;
import tv.mooncast.receiver.airplay.SessionInfo;
import tv.mooncast.receiver.airplay.TrackInfo;
import tv.mooncast.receiver.airplay.TrackPlaybackState;
import tv.mooncast.receiver.airplay.TrackProgress;
import tv.mooncast.receiver.airplay.VideoFormat;
import tv.mooncast.receiver.airplay.VideoFrame;

/**
 * The screen and the audio output of this device, as the receiver core sees them. It hands
 * each stream to its renderer and tells the host when a session takes or leaves the screen.
 */
public final class PlaybackSink implements MediaSink {
    public interface Host {
        /** Installs a source of immutable output observations, read safely by the host. */
        default void onAudioPosition(Supplier<AudioPosition.Snapshot> source) {}

        /** Installs the local held-seek gain, independent of pause and sender volume. */
        default void onSeekOutputGain(SeekOutputGain gain) {}

        /** Installs what is to be told each order of the viewer that the sender took. */
        default void onMusicOrders(Consumer<MusicCommand> taken) {}

        /** Called from a receiver thread. */
        void onSessionOpened(SessionInfo session);

        /** Called from a receiver thread. */
        void onSessionClosed();

        /** The session opened its sound stream. Called from a receiver thread, as the rest. */
        default void onSoundOpened() {}

        /** The session closed its sound stream; not told when the session itself closes. */
        default void onSoundClosed() {}

        /** What the sender says of the track it plays. */
        default void onTrackInfo(TrackInfo track) {}

        /** The cover of that track, an image file as the sender gave it; null for none. */
        default void onTrackArtwork(byte[] image) {}

        default void onTrackProgress(TrackProgress progress) {}

        default void onTrackPlaybackState(TrackPlaybackState state) {}

        /**
         * A video or a photo of the sender of the session covers it; with
         * {@code withSound}, its sound is not to be heard either. Told again when what
         * covers it changes. {@code cover} numbers each cover.
         */
        default void onSessionCovered(boolean withSound, long cover) {}

        /**
         * What covered the session is over: the screen and the sound are its own again,
         * unless {@code cover} is not the number of the last cover told
         * ({@link MediaSink#onSessionUncovered}).
         */
        default void onSessionUncovered(long cover) {}

        /** The sender set the volume of the session, in decibels as {@link MediaSink#onVolume}. */
        default void onVolume(double decibels) {}
    }

    /**
     * What the sink asks of the renderer of the pictures: {@link VideoRenderer} on the device,
     * which a test, without Android, puts one of its own in place of.
     */
    public interface Pictures {
        /** A session starts; its pictures are timed on {@code senderClock}. */
        void onSessionOpened(SenderClock senderClock);

        void onFormat(VideoFormat format);

        void onFrame(VideoFrame frame) throws InterruptedException;

        /** The stream of pictures ended; the session goes on. */
        void onClosed();

        /** The session ended, and its screen with it. */
        void onSessionClosed();

        void setCovered(boolean covered);
    }

    private final Pictures video;
    private final AudioRenderer audio;
    private final PlaybackDelay delay;
    private final PlaybackStats stats;
    private final Host host;
    private SessionInfo current;
    /** The number of what covers the session, 0 for nothing. */
    private long coveredBy;
    /** {@link System#nanoTime()} of the last audio frame received. */
    private volatile long lastSoundNs;

    public PlaybackSink(Pictures video, AudioRenderer audio, PlaybackDelay delay,
            PlaybackStats stats, Host host) {
        this.video = video;
        this.audio = audio;
        this.delay = delay;
        this.stats = stats;
        this.host = host;
        host.onAudioPosition(audio::position);
        host.onSeekOutputGain(audio.seekGain());
        host.onMusicOrders(audio::onOrderTaken);
    }

    /**
     * A sender that takes the screen over from another is announced here without the previous
     * session being reported closed; its streams were closed, and that is all there is to undo.
     *
     * <p>The opening of a session and the end of another come from two threads. Each is
     * handled as a whole, so that the host hears of them in the order they took effect here.
     */
    @Override public synchronized void onSessionOpened(SessionInfo session) {
        current = session;
        lastSoundNs = 0;
        coveredBy = 0;
        delay.reset();
        stats.reset();
        video.onSessionOpened(session.clock);
        audio.onSessionOpened(session.clock);
        host.onSessionOpened(session);
    }

    @Override public void onVideoOpened() {
        audio.onPictures();
    }

    @Override public void onVideoFormat(VideoFormat format) {
        // Before the first picture: the sound keeps to the rules of pictures from now on.
        delay.picturesOpened();
        audio.onPictures();
        video.onFormat(format);
    }

    @Override public void onVideoFrame(VideoFrame frame) throws InterruptedException {
        video.onFrame(frame);
    }

    @Override public void onVideoClosed() {
        // The sound keeps to the rules of pictures until the session ends: a mirrored screen
        // whose pictures stop for a while still has lips to keep up with when they come back.
        video.onClosed();
    }

    @Override public void onAudioFormat(AudioFormat format) {
        audio.onFormat(format);
        host.onSoundOpened();
    }

    @Override public void onAudioFrame(AudioFrame frame) {
        audio.onFrame(frame);
        lastSoundNs = System.nanoTime();
    }

    /**
     * True when sound arrived within {@code withinNs} and its stream is not paused.
     */
    public boolean soundArrives(long withinNs) {
        long last = lastSoundNs;
        return !soundPaused() && last != 0 && System.nanoTime() - last < withinNs;
    }

    /** The effective music pause; a session with a screen stream is never paused this way. */
    public boolean soundPaused() { return audio.trackPaused(); }

    @Override public void onAudioFlush() {
        audio.onFlush();
    }

    @Override public void onAudioClosed() {
        audio.onClosed();
        host.onSoundClosed();
    }

    @Override public void onVolume(double decibels) {
        audio.onVolume(decibels);
        host.onVolume(decibels);
    }

    @Override public void onTrackInfo(TrackInfo track) {
        audio.onTrackTitle(track.title);
        host.onTrackInfo(track);
    }

    @Override public void onTrackArtwork(byte[] image) {
        host.onTrackArtwork(image);
    }

    @Override public void onTrackPlaybackState(TrackPlaybackState state) {
        audio.onTrackPlaybackState(state);
        host.onTrackPlaybackState(state);
    }

    @Override public void onTrackProgress(TrackProgress progress) {
        host.onTrackProgress(progress);
        audio.onTrackProgress(progress);
    }

    /**
     * The session stays open under what its own sender hands over. Its pictures stop
     * being shown here and now, before the screen of what covers it comes up and takes the
     * surface of the session away; the host sees to the rest, and to giving the screen
     * back.
     */
    @Override public synchronized boolean onSessionCovered(SessionInfo session,
            boolean withSound, long cover) {
        if (current != session) return false;
        video.setCovered(true);
        coveredBy = cover;
        audio.onCovered(true);
        host.onSessionCovered(withSound, cover);
        return true;
    }

    @Override public synchronized void onSessionUncovered(SessionInfo session, long cover) {
        if (current != session) return;
        if (cover == coveredBy) audio.onCovered(false);
        host.onSessionUncovered(cover);
    }

    /**
     * The end of a session may be reported after the next one has opened, when one sender
     * leaves just as another arrives; it must then not close what the new session set up.
     */
    @Override public synchronized void onSessionClosed(SessionInfo session) {
        if (current != session) return;
        current = null;
        video.onSessionClosed();
        audio.onClosed();
        host.onSessionClosed();
    }
}
