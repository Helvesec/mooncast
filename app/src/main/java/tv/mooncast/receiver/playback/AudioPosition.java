package tv.mooncast.receiver.playback;

import java.util.ArrayDeque;

/** Relates samples accepted by the output to positions it subsequently reports as played. */
public final class AudioPosition {
    static final long NO_POSITION = Long.MIN_VALUE;
    private static final int MAX_SPANS = 256;

    /** One immutable observation; safe to read on the main thread. */
    public static final class Snapshot {
        public final long samplePosition;
        public final int sampleRate;
        public final long atNanoTime;
        /** Changes whenever the output is emptied or replaced. */
        public final Object generation;

        public Snapshot(long samplePosition, int sampleRate, long atNanoTime,
                Object generation) {
            this.samplePosition = samplePosition;
            this.sampleRate = sampleRate;
            this.atNanoTime = atNanoTime;
            this.generation = generation;
        }
    }

    private static final class Span {
        final long first;
        long end;
        final long position;
        Span(long first, long end, long position) {
            this.first = first;
            this.end = end;
            this.position = position;
        }
    }

    private final int sampleRate;
    private final ArrayDeque<Span> spans = new ArrayDeque<>();
    private Object generation = new Object();
    private long lastFrame = -1;
    private volatile Snapshot snapshot;

    AudioPosition(int sampleRate) { this.sampleRate = sampleRate; }

    public Snapshot snapshot() { return snapshot; }

    /** Called only by the audio worker, with frames the output really accepted. */
    void written(long first, long frames, long position) {
        if (frames <= 0) return;
        Span last = spans.peekLast();
        boolean contiguous = last != null && last.end == first
                && (last.position == NO_POSITION && position == NO_POSITION
                || last.position != NO_POSITION && position == last.position + first - last.first);
        if (contiguous) {
            last.end += frames;
        } else {
            spans.add(new Span(first, first + frames, position));
            if (spans.size() > MAX_SPANS) spans.removeFirst();
        }
    }

    /** A report maps only to written sound; priming and alignment silence never move it. */
    void presented(long frame, long atNanoTime) {
        if (frame <= 0 || frame <= lastFrame) return;
        while (!spans.isEmpty() && spans.peek().end < frame) spans.remove();
        Span at = spans.peek();
        if (at == null || frame < at.first || frame > at.end) return;
        lastFrame = frame;
        if (at.position != NO_POSITION) {
            snapshot = new Snapshot(at.position + frame - at.first, sampleRate, atNanoTime,
                    generation);
        }
    }

    void reset() {
        spans.clear();
        generation = new Object();
        lastFrame = -1;
        snapshot = null;
    }
}
