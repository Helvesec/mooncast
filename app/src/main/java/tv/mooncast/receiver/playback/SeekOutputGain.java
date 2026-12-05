package tv.mooncast.receiver.playback;

import java.util.concurrent.atomic.AtomicReference;
import tv.mooncast.receiver.airplay.TrackProgress;

/**
 * A local, temporary gain, independent of volume, pause and retained sound. Commands are
 * immutable and published without a lock; only an output's worker owns its sample envelope.
 */
public final class SeekOutputGain {
    static final int FADE_MS = 10;
    private static final int PACKETS_PER_BURST = 3;
    private static final long PACING_WINDOW_NS = 5_000_000_000L;
    /** Leave room for one measured packet of 352 samples at 44.1 kHz. */
    private static final long PROGRESS_MARGIN_MS = 8;
    private static final long NO_ANCHOR = -1;
    private static final long FIRST_POSITIONED_SAMPLE = -2;
    private record Written(long end, int sampleRate) {}
    private static final class Stream {
        volatile Input input;
        volatile Written written;
    }
    /** One network producer retains its own stream even after it has been replaced. */
    static final class Input {
        private record Pace(long end, long atNs) {
            long at(long nowNs, int rate) {
                return end + (nowNs - atNs) * rate / 1_000_000_000L;
            }
        }
        private record Received(long first, long end, long atNs, Pace recent, Pace earlier) {}
        private final int sampleRate;
        private final int packetSamples;
        private final int burstSamples;
        private final long interruptionNs;
        private final AtomicReference<Received> received = new AtomicReference<>();

        Input(int sampleRate, int samplesPerPacket) {
            this.sampleRate = sampleRate;
            packetSamples = samplesPerPacket;
            burstSamples = PACKETS_PER_BURST * samplesPerPacket;
            interruptionNs = 3_000_000_000L * burstSamples / sampleRate;
        }

        void received(long position) { received(position, Long.MIN_VALUE); }

        void received(long position, long atNs) {
            received.updateAndGet(before -> next(before, position, atNs));
        }

        private Received next(Received before, long position, long atNs) {
            if (before == null) {
                long end = position & 0xffffffffL;
                return new Received(end - packetSamples, end, atNs,
                        atNs == Long.MIN_VALUE ? null : new Pace(end, atNs), null);
            }
            int advance = (int) (position - before.end);
            if (advance <= 0) return before;
            long end = before.end + advance;
            Pace recent = before.recent, earlier = before.earlier;
            if (atNs != Long.MIN_VALUE) {
                if (interrupted(before, atNs)) {
                    recent = new Pace(end, atNs);
                    earlier = null;
                } else if (window(atNs) > window(recent.atNs)) {
                    earlier = recent;
                    recent = new Pace(end, atNs);
                } else if (end >= recent.at(atNs, sampleRate)) {
                    recent = new Pace(end, atNs);
                }
            }
            return new Received(before.first, end, atNs, recent, earlier);
        }

        private static long window(long atNs) { return Math.floorDiv(atNs, PACING_WINDOW_NS); }

        private boolean interrupted(Received snapshot, long atNs) {
            return snapshot.atNs == Long.MIN_VALUE || atNs - snapshot.atNs >= interruptionNs;
        }

        private long edgeAt(Received snapshot, long atNs) {
            if (interrupted(snapshot, atNs)) return snapshot.end + burstSamples;
            // A delayed burst does not move the sender's clock. Use the fastest deliveries
            // in the last two windows to estimate how far it has already sent.
            long estimated = Math.max(pacedEdgeAt(snapshot.recent, atNs),
                    pacedEdgeAt(snapshot.earlier, atNs));
            return Math.max(snapshot.end, estimated) + burstSamples;
        }

        private long pacedEdgeAt(Pace pace, long atNs) {
            return pace != null && Math.abs(atNs - pace.atNs) < 2 * PACING_WINDOW_NS
                    ? pace.at(atNs, sampleRate) : Long.MIN_VALUE;
        }
    }

    /** A progress message freezes the audio edge on the control thread. */
    public static final class Anchor {
        private final Stream stream;
        private final TrackProgress progress;
        private final long first, edge, timestamp;

        private Anchor(Stream stream, TrackProgress progress, long first, long edge, long advanceMs) {
            this.stream = stream;
            this.progress = progress;
            this.first = first;
            this.edge = edge;
            long boundary = Math.max(first, edge - advanceMs * progress.sampleRate / 1000);
            timestamp = edge != AudioPosition.NO_POSITION
                    && (int) (boundary - progress.streamTimestamp) > 0
                    ? boundary & 0xffffffffL : progress.streamTimestamp;
        }

        /** A late report describes music already made past this order's chosen place. */
        public Anchor forTarget(long positionMs) {
            long advanceMs = Math.max(0, progress.positionMs - positionMs - PROGRESS_MARGIN_MS);
            return advanceMs > 0 && edge != AudioPosition.NO_POSITION
                    ? new Anchor(stream, progress, first, edge, advanceMs) : this;
        }
    }
    private record Completion(Object gesture, Object stream, String reason, long audibleNs) {}
    private record Request(Object gesture, boolean muted, long anchor, int sampleRate,
            Stream stream, long deadlineNs, Completion completion) {
        boolean anchored() {
            return anchor != NO_ANCHOR || completion != null && completion.reason.equals("anchor");
        }
    }
    private final AtomicReference<Request> request = new AtomicReference<>(
            new Request(null, false, NO_ANCHOR, 0, new Stream(), Long.MAX_VALUE, null));

    Input input(int sampleRate, int samplesPerPacket) {
        Input input = new Input(sampleRate, samplesPerPacket);
        request.get().stream.input = input;
        return input;
    }

    public Anchor capture(TrackProgress progress) {
        if (progress == null || progress.streamTimestamp < 0 || progress.sampleRate <= 0) return null;
        Stream stream = request.get().stream;
        Input input = stream.input;
        Input.Received snapshot = input != null && input.sampleRate == progress.sampleRate
                ? input.received.get() : null;
        long edge = snapshot == null ? AudioPosition.NO_POSITION : input.edgeAt(snapshot, progress.atNanoTime);
        return new Anchor(stream, progress, snapshot == null ? edge : snapshot.first, edge, 0);
    }

    public void mute(Object gesture) {
        request.updateAndGet(before -> new Request(gesture, true, NO_ANCHOR, 0,
                before.stream, Long.MAX_VALUE, null));
    }

    /** Neither a past progress nor already received music can identify the new sound alone. */
    public void at(Object gesture, TrackProgress progress) {
        arm(gesture, capture(progress));
    }

    /** Returns the original progress's lead over written sound, for numeric diagnostics. */
    public long arm(Object gesture, Anchor anchor) {
        if (anchor == null) return Long.MIN_VALUE;
        Request before = request.get();
        Written written = before.stream.written;
        if (before.gesture != gesture || !before.muted || before.stream != anchor.stream)
            return Long.MIN_VALUE;
        if (!request.compareAndSet(before, new Request(gesture, true,
                    anchor.timestamp, anchor.progress.sampleRate, before.stream,
                    before.deadlineNs, null))) return Long.MIN_VALUE;
        return written == null || written.sampleRate != anchor.progress.sampleRate ? Long.MIN_VALUE
                : (int) (anchor.progress.streamTimestamp - written.end) * 1000L
                    / anchor.progress.sampleRate;
    }

    /** The output itself enforces this deadline, even when the main thread is delayed. */
    public void deadline(Object gesture, long atMs) {
        request.updateAndGet(before -> before.gesture == gesture && before.muted
                ? new Request(gesture, true, before.anchor, before.sampleRate, before.stream,
                    atMs == Long.MAX_VALUE ? Long.MAX_VALUE : atMs * 1_000_000L, null) : before);
    }

    public void release(Object gesture) {
        request.updateAndGet(before -> before.gesture == gesture ? stopped(before) : before);
    }

    /** A confirmed final move opens on the new stream's own audio, without its old RTP clock. */
    void streamOpened(long nowNs) {
        Stream next = new Stream();
        request.updateAndGet(before -> {
            Completion done = before.completion;
            boolean heard = done != null && done.stream == before.stream && nowNs >= done.audibleNs;
            Object active = heard ? null : before.gesture;
            Completion completed = heard ? new Completion(done.gesture, next, done.reason,
                    done.audibleNs) : null;
            long anchor = active != null && before.anchored() ? FIRST_POSITIONED_SAMPLE : NO_ANCHOR;
            return new Request(active, active != null, anchor, 0, next,
                    heard ? Long.MAX_VALUE : before.deadlineNs, completed);
        });
    }

    /** SETUP may replace the stream between receiving and arming a final confirmation. */
    public void rearmAfterStreamOpened(Object gesture, Anchor previous) {
        request.updateAndGet(before -> before.gesture == gesture && before.muted
                && before.anchor == NO_ANCHOR && before.stream != previous.stream
                ? new Request(gesture, true, FIRST_POSITIONED_SAMPLE, 0, before.stream,
                        before.deadlineNs, null) : before);
    }

    public boolean anchored(Object gesture) {
        Request state = request.get();
        return state.gesture == gesture && state.anchored();
    }

    /** A non-music presentation or a session ending cannot retain this gain. */
    public void clear() { request.updateAndGet(SeekOutputGain::stopped); }

    public boolean reached(Object gesture) {
        Request state = request.get();
        Completion done = state.completion;
        return done != null && done.gesture == gesture && done.stream == state.stream;
    }

    /** A write is not yet audible; diagnostics wait for its unchanged presentation date. */
    public String completed(Object gesture, long nowMs) {
        Request state = request.get();
        Completion done = state.completion;
        return done != null && done.gesture == gesture && done.stream == state.stream
                && nowMs * 1_000_000L >= done.audibleNs ? done.reason : null;
    }

    private static Request stopped(Request before) {
        return new Request(null, false, NO_ANCHOR, 0, before.stream, Long.MAX_VALUE, null);
    }

    private static Request opened(Request before, Completion completion) {
        return new Request(before.gesture, false, NO_ANCHOR, 0, before.stream,
                before.deadlineNs, completion);
    }

    Output output(int sampleRate, int channels) { return new Output(sampleRate, channels); }

    /** Sample processing belongs to one output, including partial and refused writes. */
    final class Output {
        private final int sampleRate;
        private final int channels;
        private final double slope;
        private final Stream ownStream = request.get().stream;
        private double gain = request.get().muted ? 0 : 1;
        private int channel;
        private short[] scaled = new short[0];
        private double[] gains = new double[0];

        Output(int sampleRate, int channels) {
            this.sampleRate = sampleRate;
            this.channels = channels;
            slope = 1.0 / Math.max(1, sampleRate * FADE_MS / 1000);
        }

        int write(PcmOutput output, short[] samples, int offset, int count, long position,
                long presentationNs, boolean sourceHeld) throws AudioOutputException {
            Request wanted = request.get();
            if (!wanted.muted && gain == 1) {
                int taken = output.write(samples, offset, count);
                written(position, taken);
                channel = (channel + Math.max(0, taken)) % channels;
                return taken;
            }
            if (scaled.length < count) scaled = new short[count];
            if (gains.length < count) gains = new double[count];
            double next = gain;
            int openingAt = -1;
            long openingNs = 0;
            String reason = null;
            for (int i = 0; i < count; i++) {
                int frame = (channel + i) / channels;
                if ((channel + i) % channels == 0) {
                    boolean positionedAnchor = wanted.anchor >= 0 && wanted.sampleRate == sampleRate
                            && (int) (position + frame - wanted.anchor) >= 0;
                    boolean firstFreshSample = wanted.anchor == FIRST_POSITIONED_SAMPLE && !sourceHeld;
                    boolean anchor = wanted.muted && wanted.stream == ownStream
                            && position != AudioPosition.NO_POSITION
                            && (firstFreshSample || positionedAnchor);
                    long atNs = presentationNs + frame * 1_000_000_000L / sampleRate;
                    boolean timeout = wanted.deadlineNs != Long.MAX_VALUE
                            && atNs >= wanted.deadlineNs - FADE_MS * 1_000_000L;
                    boolean open = !wanted.muted || anchor || timeout;
                    if ((anchor || timeout) && openingAt < 0) {
                        openingAt = i;
                        openingNs = atNs;
                        reason = anchor ? "anchor" : "release_timeout";
                    }
                    next = open ? Math.min(1, next + slope) : Math.max(0, next - slope);
                    // Exact endpoints make all sound outside the two ramps bit-identical.
                    if (next < 1e-12) next = 0;
                    if (1 - next < 1e-12) next = 1;
                }
                gains[i] = next;
                scaled[i] = next == 1 ? samples[offset + i]
                        : (short) Math.round(samples[offset + i] * next);
            }
            int taken = output.write(scaled, 0, count);
            int accepted = Math.max(0, taken);
            written(position, accepted);
            if (accepted > 0) gain = gains[accepted - 1];
            channel = (channel + accepted) % channels;
            if (openingAt >= 0 && accepted > openingAt) {
                Completion done = new Completion(wanted.gesture, ownStream, reason,
                        openingNs + FADE_MS * 1_000_000L);
                request.compareAndSet(wanted, opened(wanted, done));
            }
            return taken;
        }

        private void written(long position, int accepted) {
            if (accepted > 0 && position != AudioPosition.NO_POSITION)
                ownStream.written = new Written(position + (channel + accepted) / channels, sampleRate);
        }
    }
}
