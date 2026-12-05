package tv.mooncast.receiver.media;

import static org.junit.Assert.*;
import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.airplay.PlaybackStatus;
import tv.mooncast.receiver.media.DirectMusicClipTest.Fixture;

public class ClipGapOrdersTest {
    @Test public void theSendersStartupRatesOverrideTheGapPauseAndLogItOnce() {
        for (boolean music : new boolean[] {false, true}) {
            for (boolean prepared : new boolean[] {false, true}) {
                try (Fixture f = new Fixture()) {
                    f.music = music;
                    gap(f);
                    f.media.onViewer(ViewerCommand.PAUSE);
                    f.statuses.clear();
                    f.synchronousSound = prepared;
                    NotingPlayer next = f.play();
                    assertFalse(next.running);
                    assertEquals(0, f.media.playbackState().rate, 0);
                    f.main.pass(70);
                    f.media.onRate(1);
                    f.main.pass(0);
                    assertEquals(prepared, next.running);
                    assertEquals(prepared ? 1 : 0, f.media.playbackState().rate, 0);
                    if (!prepared) {
                        f.main.pass(430);
                        f.prepare(next);
                    }
                    assertTrue(next.running);
                    assertEquals(1, f.media.playbackState().rate, 0);
                    assertEquals(prepared
                            ? List.of(PlaybackStatus.LOADING, PlaybackStatus.PAUSED, PlaybackStatus.PLAYING)
                            : List.of(PlaybackStatus.LOADING, PlaybackStatus.PLAYING), f.statuses);
                    f.main.pass(prepared ? 1_930 : 1_500);
                    f.media.onRate(1);
                    f.main.pass(0);
                    assertTrue(next.running);
                    assertEquals(1, f.media.playbackState().rate, 0);
                    assertEquals(List.of("Player: sender rate 1.0 cancels the pause kept between clips,"
                            + " 70 ms after play (prepared=" + prepared + ")"), gapRateLines(f));
                }
            }
        }
    }

    @Test public void aLaterViewerOrderOrReplacementDoesNotLogAnOldGapPause() {
        for (int scenario = 0; scenario < 4; scenario++) {
            try (Fixture f = new Fixture()) {
                gap(f);
                f.media.onViewer(ViewerCommand.PAUSE);
                if (scenario == 0) f.media.onViewer(ViewerCommand.PLAY);
                if (scenario == 3) f.main.pass(MusicClips.FOLLOW_MS);
                NotingPlayer next = f.play(DirectMusicClipTest.MUSIC,
                        scenario == 2 ? "sender-b" : "sender-a");
                if (scenario == 1) f.media.onViewer(ViewerCommand.PAUSE);
                f.main.pass(70);
                f.media.onRate(1);
                f.main.pass(0);
                assertEquals(List.of(), gapRateLines(f));
                assertFalse(next.released);
            }
        }
    }

    private List<String> gapRateLines(Fixture f) {
        return f.lines.stream().filter(line -> line.startsWith("Player: sender rate ")).toList();
    }

    private void gap(Fixture f) {
        NotingPlayer first = f.play();
        f.attach();
        f.prepare(first);
        f.leave(false);
        first.reports.onEnd();
        f.main.pass(500);
    }

    @Test public void aPauseInTheGapAppliesBeforeLoadingAndIsReadByTheSender() {
        for (boolean music : new boolean[] {false, true}) {
            for (ViewerCommand order : new ViewerCommand[] {ViewerCommand.PAUSE, ViewerCommand.PLAY_PAUSE}) {
                try (Fixture f = new Fixture()) {
                    f.music = music;
                    gap(f);
                    f.media.onSessionOrder(order, true);
                    assertFalse(f.media.unseenUnpaused());
                    assertEquals(PlaybackStatus.PAUSED, f.latest.status);
                    if (!music) assertEquals(SoundFace.Sign.PLAY, SoundFace.of(f.card().now).sign);
                    f.synchronousSound = true;
                    NotingPlayer next = f.play();
                    assertEquals("even synchronous loading must not start a paused clip", 0, next.starts);
                    assertFalse(next.running);
                    assertEquals(0, f.media.playbackState().rate, 0);
                    assertEquals(PlaybackStatus.PAUSED, f.statuses.get(f.statuses.size() - 1));
                    f.media.onViewer(ViewerCommand.PLAY);
                    assertTrue(next.running);
                    assertEquals(1, f.media.playbackState().rate, 0);
                }
            }
        }
    }

    @Test public void playOrAnotherToggleInTheGapResumesTheFollowingClip() {
        for (ViewerCommand resume : new ViewerCommand[] {ViewerCommand.PLAY, ViewerCommand.PLAY_PAUSE}) {
            try (Fixture f = new Fixture()) {
                gap(f);
                f.media.onViewer(ViewerCommand.PAUSE);
                f.media.onViewer(resume);
                assertTrue(f.media.unseenUnpaused());
                NotingPlayer next = f.play();
                f.prepare(next);
                assertTrue(next.running);
                assertEquals(1, f.media.playbackState().rate, 0);
            }
        }
    }

    @Test public void regainingFocusDoesNotUndoAPauseGivenBetweenClips() {
        for (boolean music : new boolean[] {false, true}) {
            try (Fixture f = new Fixture()) {
                f.music = music;
                gap(f);
                f.focus.onLostForAMoment();
                f.media.onViewer(ViewerCommand.PAUSE);
                NotingPlayer next = f.play();
                f.prepare(next);
                f.focus.onRegained();
                assertFalse(next.running);
                assertEquals(0, f.media.playbackState().rate, 0);
                assertEquals(PlaybackStatus.PAUSED, f.latest.status);
            }
        }
    }

    @Test public void aGapOrderBelongsOnlyToItsRecognizedSuccessor() {
        for (int replacement = 0; replacement < 3; replacement++) {
            try (Fixture f = new Fixture()) {
                gap(f);
                f.media.onViewer(ViewerCommand.PAUSE);
                if (replacement == 2) f.main.pass(MusicClips.FOLLOW_MS);
                NotingPlayer next = f.play(replacement == 0 ? "com.google.ios.youtube"
                        : DirectMusicClipTest.MUSIC, replacement == 1 ? "sender-b" : "sender-a");
                f.attach();
                f.prepare(next);
                assertTrue(next.running);
                assertEquals(1, f.media.playbackState().rate, 0);
            }
        }
    }
}
