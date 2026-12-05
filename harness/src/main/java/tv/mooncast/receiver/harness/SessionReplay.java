package tv.mooncast.receiver.harness;

import java.io.IOException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Replays a window of a recorded session through a test sender: the pictures on one thread
 * and the sound on another, as a sender has them, both on one timeline so that they keep
 * the distance they had.
 *
 * <p>In order: {@link #options} for the sender to create, {@link #open} to take it to the
 * point where streaming starts, {@link #start}, then {@link #awaitFinished}.
 */
public final class SessionReplay {
    private final RecordedSession session;
    private final ReplayWindow window;
    private final double speed;
    private final SenderAudioFormat audioFormat;
    private final int audioSampleRate;
    private final ReplayTimeline.Time time;
    private final CountDownLatch finished = new CountDownLatch(2);
    /** Released once the pictures that lead up to the window are sent, or will not be. */
    private final CountDownLatch primed = new CountDownLatch(1);
    private ReplayTimeline timeline;
    private VideoReplay video;
    private AudioReplay audio;
    private ScreenSender screen;
    private AudioSender audioSender;
    private volatile IOException failure;

    /**
     * @param speed 1 keeps the recorded pace. At another speed the sound is due faster or
     *        slower than its samples last, which an output that plays it cannot follow:
     *        such a replay is for what decodes, not for what plays.
     */
    public SessionReplay(RecordedSession session, ReplayWindow window, double speed)
            throws RecordingFormatException {
        this(session, window, speed, ReplayTimeline.Time.MACHINE);
    }

    /** As the other constructor, for a replay that waits on {@code time} instead of the machine's. */
    SessionReplay(RecordedSession session, ReplayWindow window, double speed,
            ReplayTimeline.Time time) throws RecordingFormatException {
        if (!(speed > 0)) throw new IllegalArgumentException("A replay speed is positive");
        this.session = session;
        this.window = window;
        this.speed = speed;
        this.time = time;
        this.audioFormat = window.audioFrames.isEmpty() ? null : announced(session.audio());
        this.audioSampleRate = audioFormat == null ? AudioTone.SAMPLE_RATE
                : session.audio().sampleRate();
    }

    /** Sets {@code options} to announce the sound in the encoding and at the rate it was recorded in. */
    public FakeSender.Options options(FakeSender.Options options) {
        if (audioFormat != null) {
            options.audioFormat(audioFormat).audioSampleRate(audioSampleRate);
        }
        return options;
    }

    /** Takes a sender made with {@link #options} through every step up to RECORD. */
    public void open(FakeSender sender) throws IOException {
        sender.connect();
        sender.info();
        sender.pair();
        sender.setupSession();
        if (!window.pictures.isEmpty()) sender.setupScreen();
        if (!window.audioFrames.isEmpty()) sender.setupAudio();
        sender.record();
    }

    /**
     * Starts sending: first the pictures that lead up to the window, as fast as the
     * receiver takes them, then the first picture or frame of the window at once.
     */
    public synchronized void start(FakeSender sender) {
        if (timeline != null) throw new IllegalStateException("Replay already started");
        timeline = new ReplayTimeline(sender.clock(), window.originMs, speed, time);
        ReplayStamps stamps = ReplayStamps.of(window);
        screen = window.pictures.isEmpty() ? null : sender.screen();
        audioSender = window.audioFrames.isEmpty() ? null : sender.audio();
        if (screen != null) {
            video = new VideoReplay(session.video(), window.primer, window.pictures, screen,
                    timeline, stamps);
        }
        if (audioSender != null) {
            audio = new AudioReplay(session.audio(), window.audioFrames, audioSender, timeline,
                    stamps);
        }
        timeline.start();
        if (video == null) primed.countDown();
        run("replay-screen", video == null ? null : this::primeThenSendPictures);
        run("replay-audio", audio == null ? null : this::sendSoundOncePrimed);
    }

    /** The window starts, for the pictures and for the sound, when the primer is with the receiver. */
    private void primeThenSendPictures() throws IOException {
        try {
            video.prime();
            timeline.start();
        } catch (IOException broken) {
            // Before the sound is let go: it has nobody to go to.
            broke(broken);
            throw broken;
        } finally {
            primed.countDown();
        }
        video.run();
    }

    private void sendSoundOncePrimed() throws IOException {
        try {
            primed.await();
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
            return;
        }
        audio.run();
    }

    /** Waits until everything is sent, the replay was stopped or a stream broke; false on timeout. */
    public boolean awaitFinished(long timeoutMs) throws InterruptedException {
        return finished.await(timeoutMs, TimeUnit.MILLISECONDS);
    }

    /** Why sending stopped early, or null. */
    public IOException failure() { return failure; }

    /** Stops sending where it is. */
    public synchronized void stop() {
        if (timeline != null) timeline.stop();
    }

    /** Pictures handed to the connection so far, those that lead up to the window included. */
    public long picturesSent() { return screen == null ? 0 : screen.framesSent(); }

    /** Pictures sent ahead of the window so far. */
    public long picturesPrimed() { return video == null ? 0 : video.primed(); }

    /** Announcements of a format sent so far. */
    public long formatsSent() { return video == null ? 0 : video.formatsSent(); }

    public long audioFramesSent() { return audioSender == null ? 0 : audioSender.framesSent(); }

    /** Places of frames the recording receiver never got, left out as they were. */
    public long audioFramesWithheld() { return audio == null ? 0 : audio.framesWithheld(); }

    public long syncsSent() { return audio == null ? 0 : audio.syncsSent(); }

    /** The longest a picture left after its instant, in milliseconds. */
    public double maxPictureLateMs() { return video == null ? 0 : video.maxLateNs() / 1e6; }

    /**
     * How long after its instant each picture of the window was handed to the connection,
     * in milliseconds, once the replay has finished: what the replayer itself added to the
     * recorded gaps, apart from anything the network or the receiver adds.
     */
    public double[] pictureLateMs() {
        long[] lateNs = video == null ? new long[0] : video.lateNs();
        double[] lateMs = new double[lateNs.length];
        for (int i = 0; i < lateMs.length; i++) lateMs[i] = lateNs[i] / 1e6;
        return lateMs;
    }

    /** The longest an audio frame left after its instant, in milliseconds. */
    public double maxAudioLateMs() { return audio == null ? 0 : audio.maxLateNs() / 1e6; }

    /**
     * How long after the last thing is sent the last thing is due, in milliseconds: what a
     * caller waits before it closes the streams, so that the end is played.
     */
    public long tailMs() {
        double tail = 0;
        if (!window.pictures.isEmpty()) {
            tail = Math.max(tail, window.pictures.get(window.pictures.size() - 1).leadMs);
        }
        if (!window.audioFrames.isEmpty()) {
            tail = Math.max(tail, window.audioFrames.get(window.audioFrames.size() - 1).leadMs);
        }
        return (long) Math.min(tail, 5_000);
    }

    private interface Stream {
        void run() throws IOException;
    }

    private void run(String name, Stream stream) {
        if (stream == null) {
            finished.countDown();
            return;
        }
        Thread thread = new Thread(() -> {
            try {
                stream.run();
            } catch (IOException broken) {
                broke(broken);
            } finally {
                finished.countDown();
            }
        }, name);
        thread.setDaemon(true);
        thread.start();
    }

    /** A stream broke: the other one has nobody to go to either. */
    private synchronized void broke(IOException broken) {
        if (!timeline.stopped()) failure = broken;
        timeline.stop();
    }

    /** The encoding the test sender announces for a recorded audio stream. */
    private static SenderAudioFormat announced(RecordedAudio audio)
            throws RecordingFormatException {
        SenderAudioFormat format;
        try {
            format = SenderAudioFormat.valueOf(audio.codec());
        } catch (IllegalArgumentException unknown) {
            throw new RecordingFormatException("The test sender cannot announce sound recorded as "
                    + audio.codec());
        }
        if (!SenderAudioFormat.announces(audio.sampleRate())
                || audio.samplesPerFrame() != format.samplesPerFrame) {
            throw new RecordingFormatException("The test sender announces " + format
                    + " at 44100 or 48000 Hz in frames of " + format.samplesPerFrame
                    + " samples, not at " + audio.sampleRate() + " Hz in frames of "
                    + audio.samplesPerFrame());
        }
        return format;
    }
}
