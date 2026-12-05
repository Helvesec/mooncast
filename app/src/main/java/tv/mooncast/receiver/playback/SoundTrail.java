package tv.mooncast.receiver.playback;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * The sound given to the output that it has not taken yet, kept so that it can be told when
 * the output is emptied: as long as the output holds, which it is asked to keep short but may
 * make longer. Sound left out before it was written is not in it.
 *
 * <p>The samples are those the decoder gave, not copied until they are asked for. Used from
 * the thread of {@link AudioPlayer}.
 */
final class SoundTrail {
    /** No more than a pause ever holds of it: see {@link HeldSound#MOST_MS}. */
    static final long MOST_MS = HeldSound.MOST_MS;

    private static final class Written {
        final short[] samples;
        final int offset;
        final int frames;
        final long position;
        /** The frame of the output its first sample was written at. */
        final long outputFrame;
        final boolean resumeJoin;
        final MusicJoinPreparation preparation;
        final long preparationPosition;

        Written(short[] samples, int offset, int frames, long position, long outputFrame,
                boolean resumeJoin, MusicJoinPreparation preparation, long preparationPosition) {
            this.samples = samples;
            this.offset = offset;
            this.frames = frames;
            this.position = position;
            this.outputFrame = outputFrame;
            this.resumeJoin = resumeJoin;
            this.preparation = preparation;
            this.preparationPosition = preparationPosition;
        }
    }

    private final ArrayDeque<Written> written = new ArrayDeque<>();
    private final int channels;
    private final long most;
    private long kept;
    /** The output frame up to which sound was let go before the output took it. */
    private long notKeptUpTo;

    SoundTrail(int channels, int sampleRate) {
        this.channels = channels;
        most = MOST_MS * sampleRate / 1000;
    }

    /**
     * Sound was given to the output from its frame {@code outputFrame} on, whether the
     * output took all of it or the write was stopped on the way.
     */
    void add(short[] samples, int offset, int count, long position, long outputFrame) {
        add(samples, offset, count, position, outputFrame, false);
    }

    void add(short[] samples, int offset, int count, long position, long outputFrame,
            boolean resumeJoin) {
        add(samples, offset, count, position, outputFrame, resumeJoin, null, position);
    }

    void add(short[] samples, int offset, int count, long position, long outputFrame,
            boolean resumeJoin, MusicJoinPreparation preparation, long preparationPosition) {
        if (position == AudioPosition.NO_POSITION || count <= 0) return;
        Written last = new Written(samples, offset, count / channels, position, outputFrame,
                resumeJoin, preparation, preparationPosition);
        written.add(last);
        kept += last.frames;
        while (kept - written.peek().frames >= most) {
            Written gone = written.poll();
            kept -= gone.frames;
            notKeptUpTo = Math.max(notKeptUpTo, gone.outputFrame + gone.frames);
        }
    }

    /** The output took {@code consumed} frames so far: what it took need not be kept. */
    void taken(long consumed) {
        while (!written.isEmpty()
                && written.peek().outputFrame + written.peek().frames <= consumed) {
            kept -= written.poll().frames;
        }
    }

    /** The output was emptied or replaced. */
    void clear() {
        written.clear();
        kept = 0;
        notKeptUpTo = 0;
    }

    /** How many frames the output had not taken, of {@code consumed}, that were let go. */
    long notKept(long consumed) {
        return Math.max(0, notKeptUpTo - consumed);
    }

    /** What the output, which took {@code consumed} frames, has not taken, oldest first. */
    List<SoundPiece> beyond(long consumed) {
        List<SoundPiece> left = new ArrayList<>();
        for (Written part : written) {
            int from = (int) Math.max(0, Math.min(part.frames, consumed - part.outputFrame));
            if (from == part.frames) continue;
            SoundPiece piece = new SoundPiece(part.position + from, part.frames - from,
                    Arrays.copyOfRange(part.samples, part.offset + from * channels,
                            part.offset + part.frames * channels),
                    Long.MIN_VALUE, Long.MIN_VALUE);
            if (part.preparation != null) piece = piece.prepared(part.preparation,
                    part.preparationPosition + from);
            left.add(part.resumeJoin && from == 0 ? piece.atResumeJoin() : piece);
        }
        return left;
    }
}
