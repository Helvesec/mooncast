package tv.mooncast.receiver.music;

import java.util.ArrayList;
import java.util.List;

/** Measures display handoff steps within one millisecond through both real clocks. */
final class BarAimDisplayTrace {
    record Sample(long elapsedMs, long shownMs, long clockMs) { }
    private final BarAimMusicRig rig;
    private final long startedAt;
    private final List<Sample> samples = new ArrayList<>();

    BarAimDisplayTrace(BarAimMusicRig rig) {
        this.rig = rig;
        startedAt = rig.nowMs;
        sample();
    }

    void advance(long durationMs) {
        long remaining = durationMs;
        while (remaining > 0) {
            long step = Math.min(1, remaining);
            rig.advance(step);
            sample();
            remaining -= step;
        }
    }

    void sample() {
        samples.add(new Sample(rig.nowMs - startedAt, rig.music.barAim().shownPositionMs(),
                rig.music.positionMs()));
    }

    long largestRewindMs() {
        long result = 0;
        for (int i = 1; i < samples.size(); i++)
            result = Math.max(result, samples.get(i - 1).shownMs() - samples.get(i).shownMs());
        return result;
    }

    String describe(String path, long anchorOffsetMs) {
        return "display path=" + path + " anchor_ms=" + anchorOffsetMs
                + " largest_rewind_ms=" + largestRewindMs() + " samples=" + samples;
    }
}
