package tv.mooncast.receiver.harness;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import tv.mooncast.receiver.airplay.AudioFormat;
import tv.mooncast.receiver.airplay.AudioFrame;
import tv.mooncast.receiver.airplay.MediaSink;
import tv.mooncast.receiver.airplay.SessionInfo;
import tv.mooncast.receiver.airplay.TrackPlaybackState;
import tv.mooncast.receiver.airplay.TrackInfo;
import tv.mooncast.receiver.airplay.TrackProgress;
import tv.mooncast.receiver.airplay.VideoFormat;
import tv.mooncast.receiver.airplay.VideoFrame;

/**
 * A sink that keeps everything it is given, in the order it was given, and lets a test wait
 * for a state instead of sleeping.
 */
final class CollectingSink implements MediaSink {
    /** Runs on the video thread before a frame is recorded; a test blocks here to play a busy decoder. */
    interface VideoHook {
        void beforeFrame(int index, VideoFrame frame) throws InterruptedException;
    }

    /** Session and stream events, without the frames: {@code "opened Name"}, {@code "videoClosed"}... */
    private final List<String> events = new ArrayList<>();
    private final List<VideoFormat> videoFormats = new ArrayList<>();
    private final List<VideoFrame> videoFrames = new ArrayList<>();
    private final List<AudioFrame> audioFrames = new ArrayList<>();
    /** For each FLUSH the listener was told of, how many frames of sound came before it. */
    private final List<Integer> audioFramesBeforeFlushes = new ArrayList<>();
    private final List<SessionInfo> sessions = new ArrayList<>();
    private final List<Double> volumes = new ArrayList<>();
    private final List<TrackInfo> tracks = new ArrayList<>();
    private final List<byte[]> artworks = new ArrayList<>();
    private final List<TrackProgress> progresses = new ArrayList<>();
    private volatile VideoHook videoHook;
    /** Runs on the thread that hands a frame of sound over, before the frame is recorded. */
    private volatile Runnable audioHook;
    private boolean keepVideoFrames = true;
    private int videoFrameCount;
    /** What this host answers when the sender of a session covers it; no, as a rule. */
    private boolean keepsSessionsUnder;
    private boolean covered;
    /** The number of the last cover heard: the end of another gives nothing back. */
    private long lastCover;
    /** Runs before an end of cover is recorded, outside the monitor: a test holds it here. */
    private volatile Runnable uncoverHook;
    private int videoFramesUnder;
    private int audioFramesUnder;

    void videoHook(VideoHook hook) { videoHook = hook; }

    void audioHook(Runnable hook) { audioHook = hook; }

    /** For long streams checked on the fly through the hook: count the frames, keep none. */
    synchronized void discardVideoFrames() { keepVideoFrames = false; }

    @Override public synchronized void onSessionOpened(SessionInfo session) {
        sessions.add(session);
        record("opened " + session.senderName);
    }

    @Override public synchronized void onVideoFormat(VideoFormat format) {
        videoFormats.add(format);
        record("videoFormat " + format.width + "x" + format.height);
    }

    @Override public void onVideoFrame(VideoFrame frame) throws InterruptedException {
        VideoHook hook = videoHook;
        int index;
        synchronized (this) {
            index = videoFrameCount;
        }
        if (hook != null) hook.beforeFrame(index, frame);
        synchronized (this) {
            if (keepVideoFrames) videoFrames.add(frame);
            videoFrameCount++;
            if (covered) videoFramesUnder++;
            notifyAll();
        }
    }

    @Override public synchronized void onVideoClosed() { record("videoClosed" + interrupt()); }

    @Override public synchronized void onAudioFormat(AudioFormat format) {
        record("audioFormat " + format.codec + " " + format.sampleRate + " "
                + format.samplesPerFrame);
    }

    @Override public synchronized void onAudioFrame(AudioFrame frame) {
        Runnable hook = audioHook;
        if (hook != null) hook.run();
        audioFrames.add(frame);
        if (covered) audioFramesUnder++;
        notifyAll();
    }

    @Override public synchronized void onAudioFlush() {
        audioFramesBeforeFlushes.add(audioFrames.size());
        record("audioFlush");
    }

    @Override public synchronized void onAudioClosed() { record("audioClosed" + interrupt()); }

    @Override public synchronized void onVolume(double decibels) {
        volumes.add(decibels);
        record("volume");
    }

    @Override public synchronized void onTrackInfo(TrackInfo track) {
        tracks.add(track);
        record("track");
    }

    @Override public synchronized void onTrackArtwork(byte[] image) {
        artworks.add(image);
        record(image == null ? "noArtwork" : "artwork");
    }

    @Override public synchronized void onTrackPlaybackState(TrackPlaybackState state) {
        events.add("state " + state);
    }

    @Override public synchronized void onTrackProgress(TrackProgress progress) {
        progresses.add(progress);
        record("progress");
    }

    /** A host that keeps a session open under what its own sender hands over, or not. */
    synchronized void keepSessionsUnder(boolean keeps) { keepsSessionsUnder = keeps; }

    void uncoverHook(Runnable hook) { uncoverHook = hook; }

    @Override public synchronized boolean onSessionCovered(SessionInfo session,
            boolean withSound, long cover) {
        if (!keepsSessionsUnder) return false;
        covered = true;
        lastCover = cover;
        record("covered " + session.senderName + (withSound ? " with its sound" : ""));
        return true;
    }

    /** As a host does: the end of a cover that is not the last one heard is not given back. */
    @Override public void onSessionUncovered(SessionInfo session, long cover) {
        Runnable hook = uncoverHook;
        if (hook != null) hook.run();
        synchronized (this) {
            if (cover != lastCover) {
                record("uncovered " + session.senderName + ", late: cover " + cover
                        + " after cover " + lastCover);
                return;
            }
            covered = false;
            record("uncovered " + session.senderName);
        }
    }

    /** True while the session is covered, as far as this host heard. */
    synchronized boolean covered() { return covered; }

    /** The pictures and the frames of sound that came while the session was covered. */
    synchronized int videoFramesUnder() { return videoFramesUnder; }
    synchronized int audioFramesUnder() { return audioFramesUnder; }

    @Override public synchronized void onSessionClosed(SessionInfo session) {
        covered = false;
        record("closed " + session.senderName + interrupt());
    }

    /**
     * Marks an end told on a thread whose interrupt is pending. A real sink waits there for
     * its decoder or its output to stop, and that wait would fail at once.
     */
    private static String interrupt() {
        return Thread.currentThread().isInterrupted() ? " (interrupt pending)" : "";
    }

    /**
     * Adds an event that came by another way than this sink, such as a call to the playback
     * sink of the same receiver: one journal tells in which order the two were called.
     */
    synchronized void note(String event) { record(event); }

    private void record(String event) {
        events.add(event);
        notifyAll();
    }

    synchronized List<String> events() { return new ArrayList<>(events); }

    /** Waits, for {@code timeoutMs} at most, until {@code count} events are there; returns them all. */
    List<String> awaitEvents(int count, long timeoutMs) throws InterruptedException {
        long deadline = System.nanoTime() + timeoutMs * 1_000_000L;
        while (events().size() < count && System.nanoTime() < deadline) Thread.sleep(5);
        return events();
    }
    synchronized List<VideoFormat> videoFormats() { return new ArrayList<>(videoFormats); }
    synchronized List<VideoFrame> videoFrames() { return new ArrayList<>(videoFrames); }
    synchronized List<AudioFrame> audioFrames() { return new ArrayList<>(audioFrames); }
    /** For each FLUSH told, in order, the number of frames of sound handed over before it. */
    synchronized List<Integer> audioFramesBeforeFlushes() {
        return new ArrayList<>(audioFramesBeforeFlushes);
    }
    synchronized List<SessionInfo> sessions() { return new ArrayList<>(sessions); }
    synchronized List<Double> volumes() { return new ArrayList<>(volumes); }
    synchronized List<TrackInfo> tracks() { return new ArrayList<>(tracks); }
    /** The covers told, in order; null where the sender said there was none. */
    synchronized List<byte[]> artworks() { return new ArrayList<>(artworks); }
    synchronized List<TrackProgress> progresses() { return new ArrayList<>(progresses); }
    synchronized int videoFrameCount() { return videoFrameCount; }
    synchronized int audioFrameCount() { return audioFrames.size(); }
    synchronized boolean saw(String event) { return events.contains(event); }

    /**
     * Waits until {@code condition}, evaluated under the sink's lock after each thing the sink
     * receives, holds. Returns false if it still does not after {@code timeoutMs}.
     */
    synchronized boolean await(BooleanSupplier condition, long timeoutMs)
            throws InterruptedException {
        long deadline = System.nanoTime() + timeoutMs * 1_000_000L;
        while (!condition.getAsBoolean()) {
            long leftMs = (deadline - System.nanoTime()) / 1_000_000L;
            if (leftMs <= 0) return false;
            wait(leftMs);
        }
        return true;
    }

    boolean awaitEvent(String event, long timeoutMs) throws InterruptedException {
        return await(() -> events.contains(event), timeoutMs);
    }
}
