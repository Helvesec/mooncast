package tv.mooncast.receiver.music;

import java.util.function.Supplier;
import tv.mooncast.receiver.airplay.MusicCommand;
import tv.mooncast.receiver.playback.AudioPosition;

/** A closed stream's accepted play stays pending until the output really advances. */
final class ResumingSound {
    private final Supplier<AudioPosition.Snapshot> output;
    private AudioPosition.Snapshot before;
    private boolean pending;
    private boolean waiting;
    private long acceptedNs;
    /** SETUP can precede the response to the PLAY that reopened a paused stream. */
    private boolean openedPaused;
    private boolean closed;
    private AudioPosition.Snapshot beforeOpening;
    private long openedNs;

    ResumingSound(Supplier<AudioPosition.Snapshot> output) { this.output = output; }

    void accepted(MusicCommand command, long nowNs, boolean paused, boolean soundOpen) {
        if (command.movesPosition()) return;
        if (command == MusicCommand.PLAY) {
            heard();
            if (pending) return;
            boolean unheardOpening = openedPaused
                    && !advanced(beforeOpening, output.get(), openedNs);
            if (!paused && !unheardOpening) return;
            pending = true;
            waiting = !soundOpen || unheardOpening;
            acceptedNs = unheardOpening ? openedNs : nowNs;
            before = unheardOpening ? beforeOpening : output.get();
        } else if (command != MusicCommand.PAUSE || !waiting) {
            forget();
        }
    }

    /** Preserve the old output before SETUP clears the previous stream's pause. */
    void opened(boolean paused, long nowNs) {
        openedPaused = paused || closed;
        closed = false;
        beforeOpening = openedPaused ? output.get() : null;
        openedNs = nowNs;
    }

    /** A stream may close just after accepting PLAY, before any retained sound was heard. */
    void closed() {
        heard();
        closed = true;
        openedPaused = false;
        beforeOpening = null;
        if (pending) waiting = true;
    }

    /** An unchanged observation of the paused output does not complete the resume. */
    boolean heard() {
        if (!pending) return false;
        if (!advanced(before, output.get(), acceptedNs)) return false;
        forget();
        return true;
    }

    private static boolean advanced(AudioPosition.Snapshot before, AudioPosition.Snapshot after,
            long sinceNs) {
        return after != null && after.atNanoTime >= sinceNs
                && (before == null || before.generation != after.generation
                || before.samplePosition != after.samplePosition);
    }

    boolean waiting() {
        heard();
        return waiting;
    }

    void forget() {
        pending = false;
        waiting = false;
        before = null;
        openedPaused = false;
        closed = false;
        beforeOpening = null;
    }
}
