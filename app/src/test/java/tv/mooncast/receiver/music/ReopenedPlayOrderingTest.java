package tv.mooncast.receiver.music;

import static org.junit.Assert.*;

import org.junit.Test;
import tv.mooncast.receiver.airplay.MusicCommand;
import tv.mooncast.receiver.airplay.TrackInfo;
import tv.mooncast.receiver.airplay.TrackPlaybackState;
import tv.mooncast.receiver.playback.AudioPosition;

/** PLAY requested while paused may receive SETUP before its successful response. */
public final class ReopenedPlayOrderingTest {
    private static final long MS = 1_000_000L;

    @Test public void setupBeforeThePlayResponseStillWaitsForTheFirstHeardSample() {
        Rig one = new Rig();
        MusicCommand request = one.requestAt(5_000);
        one.setupAt(5_038);
        one.acceptAt(request, 5_050);
        assertTrue(one.track.knownPaused());
        assertEquals(MusicCommand.PLAY, one.requestAt(5_550));
        one.acceptAt(MusicCommand.PLAY, 5_560);
        assertEquals(MusicCommand.PLAY, one.requestAt(6_050));
        one.heardAt(6_100, one.position + 1);
        assertFalse(one.track.knownPaused());
        assertEquals(MusicCommand.PAUSE, one.requestAt(6_200));
    }

    @Test public void setupBeforeTheResponseAlsoKeepsTheShortClosedWindowWithoutAKnownPause() {
        Rig one = new Rig(false);
        assertFalse(one.track.pauseSaid());
        MusicCommand request = one.track.toggle(true, 3_600 * MS);
        assertEquals(MusicCommand.PLAY, request);
        one.setupAt(3_638);
        one.acceptAt(request, 3_650);
        assertTrue(one.track.knownPaused());
        assertEquals(MusicCommand.PLAY, one.requestAt(4_150));
        one.heardAt(4_200, one.position + 1);
        assertFalse(one.track.knownPaused());
        assertEquals(MusicCommand.PAUSE, one.requestAt(4_300));
    }

    @Test public void aNewTimestampOnTheOldOutputDoesNotEndTheWait() {
        Rig one = new Rig();
        MusicCommand request = one.requestAt(5_000);
        one.setupAt(5_038);
        one.heardAt(5_040, one.position);
        one.acceptAt(request, 5_050);
        assertEquals(MusicCommand.PLAY, one.requestAt(5_550));
        one.heardAt(5_600, one.position);
        assertTrue(one.track.knownPaused());
    }

    @Test public void outputAlreadyHeardBeforeTheResponseAddsNoNewWaitingPeriod() {
        Rig one = new Rig();
        MusicCommand request = one.requestAt(5_000);
        one.setupAt(5_038);
        one.heardAt(5_040, one.position + 1);
        one.acceptAt(request, 5_050);
        assertFalse(one.track.knownPaused());
        assertEquals(MusicCommand.PAUSE, one.requestAt(5_550));
    }

    @Test public void reopeningFromThePhoneWithoutAnAcceptedPlayKeepsTheSendersState() {
        Rig one = new Rig();
        one.setupAt(5_038);
        assertFalse(one.track.knownPaused());
        assertEquals(MusicCommand.PAUSE, one.requestAt(5_550));
    }

    @Test public void aLaterOrdinaryPlayOnTheOpenStreamKeepsTheUsualToggle() {
        Rig one = new Rig();
        one.setupAt(5_038);
        one.heardAt(5_100, one.position + 1);
        one.acceptAt(MusicCommand.PAUSE, 7_000);
        one.stateAt(TrackPlaybackState.PAUSED, 7_300);
        one.acceptAt(MusicCommand.PLAY, 8_000);
        assertEquals(MusicCommand.PAUSE, one.requestAt(8_500));
    }

    @Test public void sessionEndForgetsAnUnheardOpening() {
        Rig one = new Rig();
        one.setupAt(5_038);
        one.track.forget();
        one.track.track(new TrackInfo("\u25a1", "", ""), 6_000 * MS);
        one.setupAt(6_100);
        one.acceptAt(MusicCommand.PLAY, 6_200);
        assertFalse(one.track.knownPaused());
        assertEquals(MusicCommand.PAUSE, one.requestAt(6_700));
    }

    private static final class Rig {
        final long position = 100_000;
        final Object generation = new Object();
        long nowNs;
        AudioPosition.Snapshot output;
        final SaidTrack<String> track = new SaidTrack<>((task, delay) -> {}, () -> {},
                () -> output, () -> nowNs);
        Rig() { this(true); }
        Rig(boolean acceptedPause) {
            track.track(new TrackInfo("\u25a1", "", ""), 0);
            track.soundOpened();
            stateAt(TrackPlaybackState.PLAYING, 0);
            heardAt(1_000, position);
            if (acceptedPause) acceptAt(MusicCommand.PAUSE, 1_100);
            stateAt(TrackPlaybackState.PAUSED, 1_450);
            stateAt(TrackPlaybackState.PLAYING, 1_474);
            nowNs = 3_500 * MS;
            track.soundClosed();
            assertEquals(acceptedPause, track.knownPaused());
        }
        MusicCommand requestAt(long ms) {
            nowNs = ms * MS;
            return track.toggle(false, nowNs);
        }
        void setupAt(long ms) {
            nowNs = ms * MS;
            track.soundOpened();
            stateAt(TrackPlaybackState.PLAYING, ms);
        }
        void acceptAt(MusicCommand command, long ms) {
            nowNs = ms * MS;
            track.accepted(command, nowNs);
        }
        void stateAt(TrackPlaybackState state, long ms) {
            nowNs = ms * MS;
            track.state(state, nowNs, true);
        }
        void heardAt(long ms, long at) {
            nowNs = ms * MS;
            output = new AudioPosition.Snapshot(at, 44_100, nowNs, generation);
            track.tick(nowNs, true);
        }
    }
}
