package tv.mooncast.receiver.playback;

import android.media.MediaCodec;
import android.media.MediaFormat;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Process;
import android.view.Surface;
import java.io.IOException;
import java.nio.Buffer;
import java.nio.ByteBuffer;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.airplay.SenderClock;
import tv.mooncast.receiver.airplay.VideoFormat;
import tv.mooncast.receiver.airplay.VideoFrame;

/**
 * Shows the screen stream of a session on a {@link Surface}.
 *
 * <p>Every compressed picture goes to the decoder, in the order it arrived: one left out would
 * spoil every picture after it until the next key frame. When the decoder is busy the pictures
 * wait in a bounded queue, and when that is full {@link #onFrame} blocks, which slows the
 * sender down through its connection. Whether a picture is shown is decided only once it is
 * decoded, by {@link VideoReleasePolicy}. While a video of its own sender covers the session,
 * the pictures are decoded all the same and shown to nobody: see {@link PictureScreen}.
 *
 * <p>The decoder works in asynchronous mode. Its callbacks and the timed release of decoded
 * pictures run on one thread owned by this class; everything is guarded by one lock, so the
 * network thread, the main thread and that thread can all come in.
 */
public final class VideoRenderer implements PlaybackSink.Pictures {
    public interface Host {
        /** Size of the pictures to come; the screen is laid out for it. Called from any thread. */
        void onPictureSize(int width, int height);

        /** The stream cannot be shown any more: the session must end. Called from any thread. */
        void onVideoFailure(VideoPlaybackException failure);
    }

    private interface Step {
        void run() throws VideoPlaybackException;
    }

    /**
     * Pictures that may wait here for the decoder: a tenth of a second at 60 per second,
     * enough for the moment the decoder takes to hand an input buffer back. A longer queue
     * buys nothing. When the device is behind, the pictures wait either here or at the
     * sender, and what waits here is shown that much later: with sixty of them the emulator
     * settled a second further behind than it had to.
     */
    private static final int MAX_WAITING_PICTURES = 6;
    /** How long pictures wait for the screen to open before the session is given up. */
    private static final long SCREEN_WAIT_NS = 10_000_000_000L;
    /** A decoder that takes nothing for this long while pictures wait is stuck. */
    private static final long STALL_LIMIT_NS = 5_000_000_000L;
    /** How long the last pictures of a format get to be shown before the next format starts. */
    private static final long DRAIN_LIMIT_NS = 1_000_000_000L;
    private static final int MAX_TRACKED_PICTURES = 128;
    private static final long UNTIMED = Long.MIN_VALUE;

    private final ReentrantLock lock = new ReentrantLock();
    private final Condition changed = lock.newCondition();
    private final PlaybackDelay delay;
    private final PlaybackStats stats;
    private final VideoReleasePolicy policy;
    /** What the pictures do to the playback delay; guarded by the lock, as the decoder is. */
    private final PictureDelayRules delayRules;
    private final Host host;
    private final ReceiverLog log;
    /** Which decoders refused to be asked for low latency; lives as long as this renderer. */
    private final LowLatencyRequest lowLatency = new LowLatencyRequest();
    private final HandlerThread thread;
    private final Handler handler;
    /** Stops the decoders of the formats the stream left, away from the stream. */
    private final RetiringDecoders retiring;

    private SenderClock clock;
    /** The screen of the session, or the surface its pictures are decoded to while covered. */
    private final PictureScreen<Surface> screen =
            new PictureScreen<>(new ParkingSurface(), SCREEN_WAIT_NS);
    private VideoFormat format;
    private Decoder decoder;
    private boolean streaming;
    private boolean failed;

    public VideoRenderer(PlaybackDelay delay, PlaybackStats stats, VideoReleasePolicy policy,
            Host host, ReceiverLog log) {
        this.delay = delay;
        this.stats = stats;
        this.policy = policy;
        delayRules = new PictureDelayRules(delay, policy.leadNs(), log);
        this.host = host;
        this.log = log;
        thread = new HandlerThread("video-decoder", Process.THREAD_PRIORITY_DISPLAY);
        thread.start();
        handler = new Handler(thread.getLooper());
        retiring = new RetiringDecoders(log);
    }

    /** A session starts; its pictures are timed on {@code senderClock}. */
    public void onSessionOpened(SenderClock senderClock) {
        lock.lock();
        try {
            clock = senderClock;
            failed = false;
            // Nothing covers a session that opens.
            screen.lend(false, System.nanoTime());
            delayRules.onSessionOpened();
        } finally {
            lock.unlock();
        }
    }

    /**
     * Shows the old format's remaining pictures before switching to the announced format.
     * Its decoder leaves the screen and stops away from the stream ({@link RetiringDecoders}).
     */
    public void onFormat(VideoFormat announced) {
        lock.lock();
        try {
            if (decoder != null && !decoder.decodes(announced)) {
                long since = System.nanoTime();
                Decoder draining = decoder;
                draining.drain();
                // The wait lets a failure or closure release this decoder and end the stream.
                if (decoder != draining) return;
                retiring.retire(decoder, System.nanoTime() - since);
                decoder = null;
                stats.videoQueueDepth(0);
            }
            format = announced;
            streaming = true;
            changed.signalAll();
        } finally {
            lock.unlock();
        }
        host.onPictureSize(announced.width, announced.height);
    }

    /** Takes one picture; blocks while the decoder is busy and the queue is full. */
    public void onFrame(VideoFrame frame) throws InterruptedException {
        stats.videoReceived();
        VideoPlaybackException failure = null;
        lock.lockInterruptibly();
        try {
            if (!awaitScreen()) return;
            if (decoder == null) {
                decoder = retiring.make(() -> new Decoder(format, screen.target()));
            }
            decoder.submit(frame);
        } catch (VideoPlaybackException | RuntimeException broken) {
            failure = fail(broken);
        } finally {
            lock.unlock();
        }
        if (failure != null) host.onVideoFailure(failure);
    }

    /** The stream ended. */
    public void onClosed() {
        lock.lock();
        try {
            streaming = false;
            format = null;
            releaseDecoder();
            delayRules.onStreamClosed();
            changed.signalAll();
        } finally {
            lock.unlock();
        }
    }

    /**
     * The session ended, and its screen with it: that screen is closing, so a session that
     * opens next waits for a screen of its own rather than draw on this one.
     */
    public void onSessionClosed() {
        lock.lock();
        try {
            onClosed();
            screen.sessionChanged();
        } finally {
            lock.unlock();
        }
    }

    /** The screen is ready to be drawn on. */
    public void setSurface(Surface ready) {
        follow(() -> screen.up(ready));
    }

    /**
     * A video or a photo of the sender of the session covers it, or the screen is the
     * session's again. Covered, its pictures are decoded and shown to nobody; given back,
     * they are shown from the next one on, as soon as the screen of the session is up.
     */
    public void setCovered(boolean covered) {
        follow(() -> screen.lend(covered, System.nanoTime()));
    }

    /** Makes a change of where the pictures go, and has the decoder at work follow it. */
    private void follow(Runnable change) {
        VideoPlaybackException failure = null;
        lock.lock();
        try {
            change.run();
            if (decoder != null) decoder.moveTo(screen.target());
            changed.signalAll();
        } catch (VideoPlaybackException | RuntimeException broken) {
            failure = fail(broken);
        } finally {
            lock.unlock();
        }
        if (failure != null) host.onVideoFailure(failure);
    }

    /**
     * A screen went away. Returns once the decoder no longer draws on it. A stream that was
     * being shown on it cannot go on: the pictures decoded so far are lost with the decoder.
     * This holds even when another screen has been announced since: the decoder stays on the
     * surface it was created with.
     */
    public void clearSurface(Surface lost) {
        VideoPlaybackException failure = null;
        lock.lock();
        try {
            screen.gone(lost);
            if (decoder != null && decoder.drawsOn(lost)) {
                failure = fail(new VideoPlaybackException(
                        "The screen went away during the session", null));
            }
        } finally {
            lock.unlock();
        }
        if (failure != null) host.onVideoFailure(failure);
    }

    /** Ends everything; the renderer cannot be used afterwards. */
    public void shutdown() {
        onClosed();
        retiring.close();
        thread.quitSafely();
    }

    /** Returns false when there is nothing to show the stream on, or no stream any more. */
    private boolean awaitScreen() throws VideoPlaybackException, InterruptedException {
        long since = System.nanoTime();
        while (streaming && !failed) {
            long now = System.nanoTime();
            PictureScreen.Step step = screen.next(decoder != null, now);
            if (step == PictureScreen.Step.DECODE) break;
            long left = SCREEN_WAIT_NS - (now - since);
            if (step == PictureScreen.Step.GIVE_UP || left <= 0) {
                throw new VideoPlaybackException("The mirror screen did not "
                        + (step == PictureScreen.Step.GIVE_UP ? "come back" : "open")
                        + " within " + SCREEN_WAIT_NS / 1_000_000_000L + " s", null);
            }
            changed.awaitNanos(left);
        }
        return streaming && !failed && format != null;
    }

    private VideoPlaybackException fail(Throwable broken) {
        failed = true;
        releaseDecoder();
        changed.signalAll();
        return VideoPlaybackException.forSession(broken, clock);
    }

    private void releaseDecoder() {
        if (decoder != null) {
            decoder.release();
            decoder = null;
            stats.videoQueueDepth(0);
        }
    }

    /** One configured decoder and the pictures in it. Its state is guarded by the outer lock. */
    private final class Decoder extends MediaCodec.Callback
            implements MediaCodec.OnFrameRenderedListener, RetiringDecoders.Leaving {
        private final VideoFormat configuredFor;
        /** The surface the decoder draws on; it changes when the session is covered. */
        private Surface target;
        private final MediaCodec codec;
        private final ArrayDeque<VideoFrame> waiting = new ArrayDeque<>();
        private final ArrayDeque<Integer> freeInputs = new ArrayDeque<>();
        private final ArrayDeque<Picture> inDecoder = new ArrayDeque<>();
        private final ArrayDeque<Picture> decoded = new ArrayDeque<>();
        private final ArrayDeque<Picture> handedToDisplay = new ArrayDeque<>();
        private final Runnable wake = () -> onDecoderThread(this::releaseDuePictures);
        private long firstSenderTimeNs = UNTIMED;
        private long lastTimeUs = -1;
        private boolean released;
        private boolean draining;
        private boolean endQueued;
        private boolean endReached;
        /** Where it draws once it left the screen ({@link #leave}): nothing shows it. */
        private ParkingSurface away;

        Decoder(VideoFormat format, Surface target) throws VideoPlaybackException {
            configuredFor = format;
            this.target = target;
            try {
                codec = lowLatency.open(attempt -> ScreenCodec.open(format, target, attempt,
                        this, this, handler), log::info);
            } catch (IOException | RuntimeException refused) {
                throw new VideoPlaybackException("No decoder for a screen stream of "
                        + format.width + "x" + format.height, refused);
            }
            delayRules.onDecoderStarted();
        }

        boolean drawsOn(Surface candidate) {
            return target == candidate;
        }

        /**
         * Draws on {@code next} from here on, and keeps what it has decoded: the pictures
         * that follow need it. Those that waited for their deadline go with the screen
         * they were for.
         */
        void moveTo(Surface next) throws VideoPlaybackException {
            if (next == target) return;
            try {
                codec.setOutputSurface(next);
            } catch (RuntimeException refused) {
                throw new VideoPlaybackException("The video decoder could not change screens",
                        refused);
            }
            target = next;
            releaseDuePictures();
        }

        boolean decodes(VideoFormat other) {
            return Arrays.equals(configuredFor.sps, other.sps)
                    && Arrays.equals(configuredFor.pps, other.pps);
        }

        void submit(VideoFrame frame) throws VideoPlaybackException, InterruptedException {
            long since = System.nanoTime();
            while (!released && waiting.size() >= MAX_WAITING_PICTURES) {
                long left = STALL_LIMIT_NS - (System.nanoTime() - since);
                if (left <= 0) {
                    throw new VideoPlaybackException("The video decoder took no picture for "
                            + STALL_LIMIT_NS / 1_000_000_000L + " s", null);
                }
                changed.awaitNanos(left);
            }
            if (released) return;
            waiting.add(frame);
            feed();
        }

        /** Lets the pictures already submitted be decoded and shown, within a time limit. */
        void drain() {
            draining = true;
            try {
                feed();
                long since = System.nanoTime();
                while (!released && !(endReached && decoded.isEmpty())) {
                    long left = DRAIN_LIMIT_NS - (System.nanoTime() - since);
                    if (left <= 0) break;
                    changed.awaitNanos(left);
                }
            } catch (VideoPlaybackException | RuntimeException broken) {
                // The decoder is released next whatever state it is in.
            } catch (InterruptedException stopping) {
                Thread.currentThread().interrupt();
            }
        }

        void release() {
            released = true;
            handler.removeCallbacks(wake);
            stop();
        }

        @Override public boolean leave() {
            released = true;
            handler.removeCallbacks(wake);
            away = new ParkingSurface();
            try {
                codec.setOutputSurface(away.surface());
                return true;
            } catch (RuntimeException refused) {
                return false;
            }
        }

        @Override public void stop() {
            ScreenCodec.close(codec);
            if (away != null) away.release();
        }

        @Override public void onInputBufferAvailable(MediaCodec source, int index) {
            onDecoderThread(() -> {
                freeInputs.add(index);
                feed();
            });
        }

        @Override public void onOutputBufferAvailable(MediaCodec source, int index,
                MediaCodec.BufferInfo info) {
            long timeUs = info.presentationTimeUs;
            int flags = info.flags;
            onDecoderThread(() -> {
                if ((flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                    codec.releaseOutputBuffer(index, false);
                    endReached = true;
                    changed.signalAll();
                    return;
                }
                if ((flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) {
                    codec.releaseOutputBuffer(index, false);
                    return;
                }
                Picture picture = takeFromDecoder(timeUs);
                picture.outputIndex = index;
                decoded.add(picture);
                stats.videoDecoded();
                if (picture.senderTimeNs != UNTIMED && clock != null) {
                    delayRules.onDecoded(clock, picture.senderTimeNs, picture.givenNs,
                            picture.waitedNs, System.nanoTime());
                }
                releaseDuePictures();
            });
        }

        @Override public void onError(MediaCodec source, MediaCodec.CodecException error) {
            onDecoderThread(() -> {
                throw new VideoPlaybackException("The video decoder stopped", error);
            });
        }

        @Override public void onOutputFormatChanged(MediaCodec source, MediaFormat output) {
            int width = output.getInteger(MediaFormat.KEY_WIDTH);
            int height = output.getInteger(MediaFormat.KEY_HEIGHT);
            // The decoder works on whole blocks; the visible part is given as a crop.
            if (output.containsKey("crop-left") && output.containsKey("crop-right")) {
                width = output.getInteger("crop-right") - output.getInteger("crop-left") + 1;
            }
            if (output.containsKey("crop-top") && output.containsKey("crop-bottom")) {
                height = output.getInteger("crop-bottom") - output.getInteger("crop-top") + 1;
            }
            lock.lock();
            try {
                if (released) return;
            } finally {
                lock.unlock();
            }
            host.onPictureSize(width, height);
        }

        @Override public void onFrameRendered(MediaCodec source, long timeUs, long nanoTime) {
            lock.lock();
            try {
                if (released) return;
                // Reports come in display order, possibly several at once, not always for
                // every picture: the ones passed over are simply not measured.
                Picture shown;
                while ((shown = handedToDisplay.poll()) != null) {
                    if (shown.timeUs == timeUs) {
                        stats.videoLateness(nanoTime - shown.deadlineNs);
                        return;
                    }
                    if (shown.timeUs > timeUs) {
                        handedToDisplay.addFirst(shown);
                        return;
                    }
                }
            } finally {
                lock.unlock();
            }
        }

        /** Runs a step for this decoder on its thread; a failure ends the stream. */
        private void onDecoderThread(Step step) {
            VideoPlaybackException failure = null;
            lock.lock();
            try {
                if (released) return;
                step.run();
            } catch (VideoPlaybackException | RuntimeException broken) {
                failure = fail(broken);
            } finally {
                lock.unlock();
            }
            if (failure != null) host.onVideoFailure(failure);
        }

        private void feed() throws VideoPlaybackException {
            while (!waiting.isEmpty() && !freeInputs.isEmpty()) {
                VideoFrame frame = waiting.poll();
                int index = freeInputs.poll();
                ByteBuffer buffer = codec.getInputBuffer(index);
                if (buffer == null || buffer.capacity() < frame.annexB.length) {
                    throw new VideoPlaybackException("A picture of " + frame.annexB.length
                            + " bytes does not fit the decoder input", null);
                }
                // Through Buffer: the ByteBuffer override of clear() does not exist on the
                // Android versions this runs on.
                ((Buffer) buffer).clear();
                buffer.put(frame.annexB);
                long now = System.nanoTime();
                Picture picture = new Picture(nextTimeUs(frame.senderTimeNs),
                        frame.senderTimeNs, now, now - frame.arrivalNanoTime);
                inDecoder.add(picture);
                codec.queueInputBuffer(index, 0, frame.annexB.length, picture.timeUs,
                        frame.keyFrame ? MediaCodec.BUFFER_FLAG_KEY_FRAME : 0);
            }
            if (draining && !endQueued && waiting.isEmpty() && !freeInputs.isEmpty()) {
                codec.queueInputBuffer(freeInputs.poll(), 0, 0, lastTimeUs + 1,
                        MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                endQueued = true;
            }
            stats.videoQueueDepth(waiting.size());
            changed.signalAll();
        }

        /**
         * The time a picture is given to the decoder with. It only serves to recognise the
         * picture when it comes out: sender times are used so that the decoder sees a
         * plausible rhythm, made strictly increasing because nothing is assumed about them
         * beyond the order of the pictures.
         */
        private long nextTimeUs(long senderTimeNs) {
            if (firstSenderTimeNs == UNTIMED) firstSenderTimeNs = senderTimeNs;
            lastTimeUs = Math.max((senderTimeNs - firstSenderTimeNs) / 1_000, lastTimeUs + 1);
            return lastTimeUs;
        }

        private Picture takeFromDecoder(long timeUs) {
            boolean known = false;
            for (Picture candidate : inDecoder) {
                if (candidate.timeUs == timeUs) {
                    known = true;
                    break;
                }
            }
            // A picture the decoder relabelled cannot be timed; it is shown as it comes.
            if (!known) return new Picture(timeUs, UNTIMED, 0, 0);
            Picture picture;
            do {
                picture = inDecoder.poll();
            } while (picture.timeUs != timeUs);
            return picture;
        }

        private void releaseDuePictures() {
            handler.removeCallbacks(wake);
            // Decoded for the pictures that follow, and shown to nobody: none waits.
            while (!screen.shows(target) && !decoded.isEmpty()) {
                codec.releaseOutputBuffer(decoded.poll().outputIndex, false);
                stats.videoUnseen();
            }
            while (!decoded.isEmpty()) {
                Picture next = decoded.peek();
                long now = System.nanoTime();
                // Computed at the last moment: the clock and the delay may have been corrected.
                long deadline = next.senderTimeNs == UNTIMED || clock == null ? now
                        : clock.toLocalNanoTime(next.senderTimeNs) + delay.currentNs();
                VideoReleasePolicy.Decision decision =
                        policy.decide(now, deadline, decoded.size() > 1);
                if (decision.action == VideoReleasePolicy.Action.WAIT) {
                    long waitMs = (decision.timeNs - now + 999_999) / 1_000_000;
                    handler.postDelayed(wake, Math.max(1, waitMs));
                    return;
                }
                decoded.poll();
                if (decision.action == VideoReleasePolicy.Action.RENDER) {
                    // Measured here because the render times the decoder reports later are
                    // not, on every Android version, the times pictures reach the screen.
                    if (next.senderTimeNs != UNTIMED && clock != null) {
                        stats.videoHandOver(now - deadline);
                    }
                    next.deadlineNs = deadline;
                    handedToDisplay.add(next);
                    if (handedToDisplay.size() > MAX_TRACKED_PICTURES) handedToDisplay.poll();
                    codec.releaseOutputBuffer(next.outputIndex, decision.timeNs);
                    stats.videoShown();
                    long back = screen.shownSinceReturn(now);
                    if (back >= 0) {
                        log.info("The session shows a picture again " + back / 1_000_000L
                                + " ms after the screen was given back to it");
                    }
                } else {
                    codec.releaseOutputBuffer(next.outputIndex, false);
                    stats.videoSkipped();
                }
            }
            changed.signalAll();
        }
    }
}
