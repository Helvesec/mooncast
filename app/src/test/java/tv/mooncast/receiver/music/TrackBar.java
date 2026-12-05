package tv.mooncast.receiver.music;

import java.util.function.Supplier;
import tv.mooncast.receiver.airplay.TrackPlaybackState;
import tv.mooncast.receiver.airplay.TrackProgress;
import tv.mooncast.receiver.playback.AudioPosition;

/** The position the bar of the music shows, for tests of what plays the sound. */
public final class TrackBar {
    private final TrackClock clock;

    public TrackBar(Supplier<AudioPosition.Snapshot> output) { clock = new TrackClock(output); }

    public void told(TrackProgress progress, long nowNs) { clock.told(progress, nowNs); }
    public void state(TrackPlaybackState state, long nowNs) { clock.state(state, nowNs, true); }
    public void tick(long nowNs) { clock.tick(nowNs, true); }
    public long positionMs() { return clock.positionMs(); }
}
