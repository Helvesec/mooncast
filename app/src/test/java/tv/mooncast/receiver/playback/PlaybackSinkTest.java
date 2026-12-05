package tv.mooncast.receiver.playback;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.airplay.TrackPlaybackState;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.airplay.SenderClock;
import tv.mooncast.receiver.airplay.SessionInfo;
import tv.mooncast.receiver.airplay.TestSessions;
import tv.mooncast.receiver.airplay.VideoFormat;
import tv.mooncast.receiver.airplay.VideoFrame;

/** What the sink of the session tells its host; the renderers have their own tests. */
public class PlaybackSinkTest {
    /** A renderer of pictures that shows nothing: the sink is looked at, not the pictures. */
    private static final class NoPictures implements PlaybackSink.Pictures {
        @Override public void onSessionOpened(SenderClock senderClock) {}
        @Override public void onFormat(VideoFormat format) {}
        @Override public void onFrame(VideoFrame frame) {}
        @Override public void onClosed() {}
        @Override public void onSessionClosed() {}
        @Override public void setCovered(boolean covered) {}
    }

    private final PlaybackDelay delay = new PlaybackDelay();
    private final PlaybackStats stats = new PlaybackStats(false);

    private PlaybackSink sink(PlaybackSink.Host host) {
        return new PlaybackSink(new NoPictures(),
                new AudioRenderer(delay, stats, ReceiverLog.NONE), delay, stats, host);
    }

    private static PlaybackSink.Host quietHost() {
        return new PlaybackSink.Host() {
            @Override public void onSessionOpened(SessionInfo session) {}

            @Override public void onSessionClosed() {}
        };
    }

    /**
     * The volume the sender sets on its session is heard through the audio renderer, and the
     * host is told it as well, for the screen to show it. No picture is involved.
     */
    @Test public void theHostIsToldEachVolumeTheSenderSets() {
        List<Double> told = new ArrayList<>();
        PlaybackSink sink = sink(new PlaybackSink.Host() {
            @Override public void onSessionOpened(SessionInfo session) {}

            @Override public void onSessionClosed() {}

            @Override public void onVolume(double decibels) { told.add(decibels); }
        });

        sink.onVolume(-1.875);
        sink.onVolume(-144);

        assertEquals(List.of(-1.875, -144.0), told);
    }

    @Test public void playerStatesReachTheHost() {
        List<TrackPlaybackState> told = new ArrayList<>();
        PlaybackSink sink = sink(new PlaybackSink.Host() {
            @Override public void onSessionOpened(SessionInfo session) {}
            @Override public void onSessionClosed() {}
            @Override public void onTrackPlaybackState(TrackPlaybackState state) { told.add(state); }
        });
        for (TrackPlaybackState state : TrackPlaybackState.values()) sink.onTrackPlaybackState(state);
        assertEquals(List.of(TrackPlaybackState.values()), told);
    }

    /**
     * The sound of a session keeps to the rule of pictures, 60 ms, from the moment its
     * pictures are announced; music alone is caught up by its speed. A new session starts
     * as sound alone again.
     */
    @Test public void theSoundOfASessionKeepsToTheRuleOfPicturesOnceItsPicturesAreAnnounced() {
        PlaybackSink sink = sink(quietHost());
        sink.onSessionOpened(TestSessions.of("Phone"));
        assertFalse(delay.hasPictures());

        sink.onVideoFormat(null);
        assertTrue(delay.hasPictures());

        sink.onSessionOpened(TestSessions.of("Phone"));
        assertFalse(delay.hasPictures());
    }

    /**
     * Pictures that stop in the middle of a session leave its sound to the rule of pictures
     * until the session ends: they may come back, with lips to keep up with.
     */
    @Test public void picturesClosedInTheMiddleOfASessionKeepItsSoundToTheirRule() {
        PlaybackSink sink = sink(quietHost());
        sink.onSessionOpened(TestSessions.of("Phone"));
        sink.onVideoFormat(null);

        sink.onVideoClosed();

        assertTrue(delay.hasPictures());
    }
}
