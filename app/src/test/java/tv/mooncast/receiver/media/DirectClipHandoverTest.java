package tv.mooncast.receiver.media;

import static org.junit.Assert.*;

import org.junit.Test;
import tv.mooncast.receiver.airplay.PlaybackStatus;
import tv.mooncast.receiver.media.DirectMusicClipTest.Fixture;

/** The gap has a card and a device presence, but no decoder. */
public class DirectClipHandoverTest {
    private NotingPlayer bubble(Fixture f) {
        NotingPlayer first = f.play();
        f.attach();
        f.prepare(first);
        first.reports.onTitle("First clip");
        f.leave(false);
        f.main.pass(250);
        return first;
    }

    private void stop(Fixture f, NotingPlayer first, boolean natural) {
        if (natural) first.reports.onEnd();
        else { f.media.onTakenBack(); f.main.pass(0); }
    }

    @Test public void noSuccessorReleasesExactlyAtTheDeadlineWithoutAnExtraStop() {
        for (boolean natural : new boolean[] {false, true}) {
            try (Fixture f = new Fixture()) {
                NotingPlayer first = bubble(f);
                stop(f, first, natural);
                assertTrue(first.released);
                assertEquals(PlaybackStatus.LOADING, f.latest.status);
                assertEquals("First clip", f.latest.title);
                assertEquals(0, f.latest.speed, 0);
                assertEquals(SoundFace.Sign.WAIT, SoundFace.of(f.card().now).sign);
                f.main.pass(1_000);
                f.media.onTakenBack();
                f.main.pass(499);
                assertFalse(f.card().lifted);
                assertEquals(0, f.abandoned);
                assertEquals(0, f.sessionCloses);
                f.main.pass(1);
                assertTrue(f.card().lifted);
                assertEquals(1, f.abandoned);
                assertEquals(1, f.sessionCloses);
                assertFalse(f.media.showing());
                assertTrue(f.failures.isEmpty());
                assertEquals(0, f.viewerLeft);
            }
        }
    }

    @Test public void lossOrSleepOrStopDuringTheGapEndsThePresenceAndForgetsTheChoice() {
        for (int reason = 0; reason < 4; reason++) {
            try (Fixture f = new Fixture()) {
                stop(f, bubble(f), true);
                f.main.pass(500);
                if (reason == 0) f.focus.onLost();
                if (reason == 1) f.media.onDeviceAsleep();
                if (reason == 2) f.media.onSessionOrder(ViewerCommand.PAUSE, false);
                if (reason == 3) f.media.onViewer(ViewerCommand.STOP);
                assertTrue(f.card().lifted);
                assertEquals(1, f.sessionCloses);
                assertEquals(reason == 0 ? 1 : 0, f.yielded);
                assertEquals(reason == 1 || reason == 2 ? 1 : 0, f.asleep);
                assertEquals(reason == 0 ? 0 : 1, f.viewerLeft);
                assertTrue(f.failures.isEmpty());
                NotingPlayer next = f.play();
                assertTrue(next.picturesAtLoad);
                assertEquals(2, f.screens);
            }
        }
    }

    @Test public void aTemporaryLossDuringTheGapPausesTheSuccessorUntilFocusReturns() {
        try (Fixture f = new Fixture()) {
            stop(f, bubble(f), false);
            f.focus.onLostForAMoment();
            NotingPlayer next = f.play();
            f.prepare(next);
            assertFalse(next.running);
            assertFalse(next.picturesAtLoad);
            assertEquals(1, f.requests);
            f.focus.onRegained();
            assertTrue(next.running);
            f.assertBubble(next);
        }
    }

    @Test public void anotherAppDeviceOrLatePlayGetsNoCardOrFocusInheritance() {
        for (int kind = 0; kind < 3; kind++) {
            try (Fixture f = new Fixture()) {
                stop(f, bubble(f), false);
                if (kind == 2) f.main.elapseWithoutRunning(MusicClips.FOLLOW_MS);
                NotingPlayer next = f.play(kind == 0 ? "com.google.ios.youtube"
                        : DirectMusicClipTest.MUSIC, kind == 1 ? "sender-b" : "sender-a");
                assertTrue(next.picturesAtLoad);
                assertEquals(2, f.screens);
                assertEquals(2, f.initial.size());
                assertEquals(2, f.requests);
                assertEquals(1, f.sessionCloses);
                assertTrue(f.card().lifted);
            }
        }
    }

    @Test public void aSuccessorOnASleepingDeviceEndsAndTellsTheSender() {
        try (Fixture f = new Fixture()) {
            stop(f, bubble(f), false);
            f.awake = false;
            NotingPlayer next = f.play();
            assertTrue(next.released);
            assertTrue(f.card().lifted);
            assertEquals(1, f.viewerLeft);
            assertEquals(1, f.asleep);
        }
    }
    @Test public void gapStopsCaptureTheSenderAndEndTheCoveredSessionBeforeReturningItsScreen() {
        for (boolean music : new boolean[] {false, true}) {
            for (int action = 0; action < 4; action++) {
                try (Fixture f = new Fixture()) {
                    f.music = music;
                    stop(f, bubble(f), true);
                    java.util.List<String> order = new java.util.ArrayList<>();
                    f.viewerStop = () -> {
                        assertEquals("02005e10abc1", f.media.keptSenderDevice());
                        assertTrue(f.media.showing());
                        order.add("sender");
                    };
                    f.sleepStop = () -> {
                        assertTrue("the screen loan still belongs to the clip", f.media.showing());
                        order.add("covered session");
                    };
                    f.showing = showing -> { if (!showing) order.add("screen returned"); };
                    if (action == 0) f.media.onViewer(ViewerCommand.STOP);
                    if (action == 1) f.media.onDeviceAsleep();
                    if (action == 2) f.media.onSessionOrder(ViewerCommand.PAUSE, false);
                    if (action == 3) f.media.onSessionOrder(ViewerCommand.STOP, false);
                    assertEquals(action == 0 ? java.util.List.of("sender", "screen returned")
                            : java.util.List.of("sender", "covered session", "screen returned"), order);
                    assertNull(f.media.keptSenderDevice());
                    assertEquals(1, f.sessionCloses);
                }
            }
        }
    }

}
