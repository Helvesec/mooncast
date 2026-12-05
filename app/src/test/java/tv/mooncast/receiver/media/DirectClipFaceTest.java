package tv.mooncast.receiver.media;

import static org.junit.Assert.*;

import org.junit.Test;
import tv.mooncast.receiver.media.DirectMusicClipTest.Fixture;

public class DirectClipFaceTest {
    @Test public void leavingTheKeptScreenLaysThePreviousFaceWithItsWaitingRing() {
        for (boolean closing : new boolean[] {false, true}) {
            for (boolean natural : new boolean[] {false, true}) {
                try (Fixture f = new Fixture()) {
                    NotingPlayer first = previousTrack(f);
                    if (natural) first.reports.onEnd();
                    else { f.media.onTakenBack(); f.main.pass(0); }
                    f.main.pass(500);
                    f.media.leaveKeptScreen(f, ScreenStop.VIEWER_LEFT, closing, () -> false);
                    f.focus.screenInFront(false);
                    NotingPlayer next = f.play();
                    previousFace(f);
                    f.main.pass(500);
                    previousFace(f);
                    f.prepare(next);
                    assertEquals("0:00", f.card().now.played);
                    assertEquals(SoundFace.Sign.PAUSE, SoundFace.of(f.card().now).sign);
                }
            }
        }
    }

    @Test public void recallingThenLeavingAnUnpreparedFollowerKeepsThePreviousFace() {
        try (Fixture f = new Fixture()) {
            NotingPlayer first = previousTrack(f);
            f.leave(false);
            first.reports.onEnd();
            f.main.pass(500);
            NotingPlayer next = f.play();
            previousFace(f);
            f.media.onAppHome(true, false);
            f.attach();
            f.leave(false);
            previousFace(f);
            next.reports.onTitle("Next clip");
            f.main.pass(500);
            previousFace(f);
            f.prepare(next);
            assertEquals("Next clip", f.card().now.title);
            assertEquals("0:00", f.card().now.played);
        }
    }

    private NotingPlayer previousTrack(Fixture f) {
        NotingPlayer first = f.play();
        f.attach();
        f.prepare(first);
        first.reports.onTitle("First clip");
        first.positionMs = 89_000;
        f.main.pass(250);
        return first;
    }

    @Test public void anotherDeviceCannotInheritTheUnpreparedFollowersFace() {
        try (Fixture f = new Fixture()) {
            NotingPlayer first = previousTrack(f);
            f.leave(false);
            first.reports.onEnd();
            f.main.pass(300);
            f.play();
            f.main.pass(250);
            NotingPlayer other = f.play(DirectMusicClipTest.MUSIC, "sender-b");
            assertTrue(other.picturesAtLoad);
            f.attach();
            f.leave(false);
            assertNotEquals("First clip", SoundFace.of(f.card().now).title);
            assertEquals("0:00", f.card().now.played);
        }
    }

    private void previousFace(Fixture f) {
        SoundFace face = SoundFace.of(f.card().now);
        assertEquals("First clip", face.title);
        assertEquals("1:29", face.played);
        assertEquals("1:30", face.length);
        assertEquals(SoundFace.Line.PLAYING, face.line);
        assertEquals(SoundFace.Sign.WAIT, face.sign);
    }

    @Test public void aFollowingClipKeepsThePreviousSoundFaceUntilItsTimelineIsReady() {
        try (Fixture f = new Fixture()) {
            NotingPlayer first = f.play();
            f.attach();
            f.leave(false);
            waiting(f);
            f.prepare(first);
            first.reports.onTitle("First clip");
            first.positionMs = 32_000;
            f.main.pass(250);
            SoundFace face = SoundFace.of(f.card().now);
            assertEquals("0:32", face.played);
            assertEquals("1:30", face.length);
            f.media.onTakenBack();
            f.main.pass(500);
            Overlay between = f.card().now;
            NotingPlayer next = f.play();
            for (int elapsed : new int[] {0, 250, 500}) {
                f.main.pass(elapsed);
                assertSame("loading cannot erase the previous title and timeline", between, f.card().now);
                assertEquals("First clip", f.card().now.title);
                assertEquals("0:32", f.card().now.played);
                assertEquals("1:30", f.card().now.length);
                assertEquals(SoundFace.Sign.WAIT, SoundFace.of(f.card().now).sign);
            }
            f.media.onViewer(ViewerCommand.PAUSE);
            assertEquals(SoundFace.Sign.PLAY, SoundFace.of(f.card().now).sign);
            assertEquals(SoundFace.Line.PAUSED, SoundFace.of(f.card().now).line);
            assertEquals("0:32", f.card().now.played);
            next.reports.onTitle("Second clip");
            f.prepare(next);
            assertEquals(SoundFace.Sign.PLAY, SoundFace.of(f.card().now).sign);
            assertEquals("Second clip", f.card().now.title);
            assertEquals("0:00", f.card().now.played);
            assertEquals("1:30", f.card().now.length);
            assertEquals(1, f.cards.size());
        }
    }

    @Test public void senderPauseAndResumeWhileLoadingKeepThePreviousTitleAndTimes() {
        try (Fixture f = new Fixture()) {
            NotingPlayer first = f.play();
            f.attach();
            f.prepare(first);
            f.leave(false);
            first.reports.onTitle("First clip");
            first.positionMs = 32_000;
            f.main.pass(250);
            first.reports.onEnd();
            f.main.pass(500);
            NotingPlayer next = f.play();
            next.reports.onTitle("Second clip");
            f.pause();
            assertEquals(SoundFace.Line.PAUSED, SoundFace.of(f.card().now).line);
            assertEquals(SoundFace.Sign.PLAY, SoundFace.of(f.card().now).sign);
            assertEquals("First clip", f.card().now.title);
            assertEquals("0:32", f.card().now.played);
            assertEquals("1:30", f.card().now.length);
            f.media.onRate(1);
            f.main.pass(0);
            assertEquals(SoundFace.Line.PLAYING, SoundFace.of(f.card().now).line);
            assertEquals(SoundFace.Sign.WAIT, SoundFace.of(f.card().now).sign);
            assertEquals("First clip", f.card().now.title);
            assertEquals("0:32", f.card().now.played);
            assertEquals("1:30", f.card().now.length);
            f.prepare(next);
            assertTrue(next.running);
            assertEquals("Second clip", f.card().now.title);
            assertEquals("0:00", f.card().now.played);
        }
    }

    private void waiting(Fixture f) {
        for (int elapsed : new int[] {0, 250, 500}) {
            f.main.pass(elapsed);
            SoundFace face = SoundFace.of(f.card().now);
            assertEquals(SoundFace.Line.PLAYING, face.line);
            assertEquals(SoundFace.Sign.WAIT, face.sign);
            assertTrue(face.progress);
            assertEquals("0:00", face.played);
            assertEquals("", face.length);
        }
    }

    @Test public void aPreparedStreamWithoutAnEndStillUsesTheLiveSoundFace() {
        try (Fixture f = new Fixture()) {
            NotingPlayer first = f.play();
            f.attach();
            first.reports.onLoaded(-1, 1920, 1080);
            f.leave(false);
            assertEquals(SoundFace.Line.LIVE, SoundFace.of(f.card().now).line);
            assertFalse(SoundFace.of(f.card().now).progress);
        }
    }
}
