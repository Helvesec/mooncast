package tv.mooncast.receiver.media;

import static org.junit.Assert.*;

import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.media.DirectMusicClipTest.Card;
import tv.mooncast.receiver.media.DirectMusicClipTest.Fixture;

/** The retained bubble owns a bounded gap, independent of each player lifetime. */
public class ClipHandoverLifecycleTest {
    private static NotingPlayer bubble(Fixture f) {
        NotingPlayer first = f.play();
        f.attach();
        f.prepare(first);
        first.reports.onTitle("First clip");
        f.leave(false);
        f.main.pass(250);
        return first;
    }

    private static void end(Fixture f, NotingPlayer player, boolean natural) {
        if (natural) player.reports.onEnd();
        else { f.media.onTakenBack(); f.main.pass(0); }
    }

    @Test public void theNextTrackOutlivesThePreviousHandoverDeadline() {
        for (boolean natural : new boolean[] {false, true}) {
            try (Fixture f = new Fixture()) {
                NotingPlayer first = bubble(f);
                Card card = f.card();
                end(f, first, natural);
                f.main.pass(700);
                NotingPlayer next = f.play();
                f.prepare(next);
                f.main.pass(2_000);
                assertFalse("the next track still plays", next.released);
                assertTrue(next.running);
                assertFalse(card.lifted);
                assertEquals(0, f.sessionCloses);
                assertEquals(0, f.abandoned);
            }
        }
    }

    @Test public void leavingTheKeptScreenAfterANaturalEndKeepsTheNextTrackUnseen() {
        for (boolean music : new boolean[] {false, true}) {
            try (Fixture f = new Fixture()) {
                f.music = music;
                NotingPlayer first = f.play();
                f.attach();
                f.prepare(first);
                first.reports.onEnd();
                assertTrue(f.media.keepsScreen());
                f.media.onScreenStopped(f, ScreenStop.VIEWER_LEFT, false, () -> music);
                f.focus.screenInFront(false);
                f.main.pass(500);
                NotingPlayer next = f.play();
                assertFalse("no video decoder for the next track", next.picturesAtLoad);
                f.prepare(next);
                assertTrue(next.running);
                assertEquals(1, f.screens);
            }
        }
    }

    @Test public void aMomentaryLossRegainedDuringATrackDoesNotPauseTheNextOne() {
        try (Fixture f = new Fixture()) {
            NotingPlayer first = bubble(f);
            f.focus.onLostForAMoment();
            assertFalse(first.running);
            f.focus.onRegained();
            assertTrue(first.running);
            first.reports.onEnd();
            f.main.pass(500);
            NotingPlayer next = f.play();
            f.prepare(next);
            assertTrue("the next track plays", next.running);
            f.assertBubble(next);
        }
    }

    @Test public void aMomentaryLossLeftByAStoppedPlaybackDoesNotPauseALaterTrack() {
        try (Fixture f = new Fixture()) {
            bubble(f);
            f.focus.onLostForAMoment();
            f.media.onViewer(ViewerCommand.STOP);
            NotingPlayer second = f.play();
            f.attach();
            f.prepare(second);
            f.leave(false);
            assertTrue(second.running);
            second.reports.onEnd();
            f.main.pass(500);
            NotingPlayer third = f.play();
            f.prepare(third);
            assertTrue("the track after the stopped one plays", third.running);
        }
    }

    @Test public void aClipOverTheSessionMusicDoesNotInheritADirectBubble() {
        try (Fixture f = new Fixture()) {
            NotingPlayer first = bubble(f);
            Card direct = f.card();
            first.reports.onEnd();
            f.main.pass(500);
            f.music = true;
            f.play();
            assertTrue("the address-sound card goes", direct.lifted);
            assertEquals(2, f.initial.size());
        }
    }

    @Test public void anotherDeviceReplacingAKeptSessionClipTellsTheMusicCard() {
        try (Fixture f = new Fixture()) {
            f.music = true;
            NotingPlayer first = bubble(f);
            first.reports.onEnd();
            f.main.pass(500);
            f.play(DirectMusicClipTest.MUSIC, "sender-b");
            assertEquals(Boolean.FALSE, f.musicCards.get(f.musicCards.size() - 1));
        }
    }

    @Test public void openingTheAppBetweenTracksTakesTheCardAndPresenceAwayAtOnce() {
        try (Fixture f = new Fixture()) {
            NotingPlayer first = bubble(f);
            first.reports.onEnd();
            f.media.onAppHome(true, false);
            assertTrue(f.card().lifted);
            assertEquals(1, f.sessionCloses);
            assertFalse(f.media.showing());
        }
    }

    @Test public void leavingAKeptSessionClipScreenTellsTheMusicCardAtOnce() {
        try (Fixture f = new Fixture()) {
            f.music = true;
            NotingPlayer first = f.play();
            f.attach();
            f.prepare(first);
            f.media.onTakenBack();
            f.main.pass(0);
            assertTrue(f.media.keepsMusicClip());
            assertTrue(f.musicCards.isEmpty());
            f.media.leaveKeptScreen(f, ScreenStop.VIEWER_LEFT, false, () -> true);
            assertEquals(List.of(true), f.musicCards);
        }
    }

    @Test public void anOrdinaryVideoOnItsKeptScreenIsNotAMusicClip() {
        for (String client : List.of("com.google.ios.youtube", "com.apple.WebKit.GPU")) {
            try (Fixture f = new Fixture()) {
                NotingPlayer first = f.play(client, "sender-a");
                f.attach();
                f.prepare(first);
                f.media.onTakenBack();
                f.main.pass(0);
                assertTrue(f.media.keepsScreen());
                assertFalse(client, f.media.keepsMusicClip());
            }
        }
    }

    @Test public void aShortFollowingTrackKeepsItsOwnHandoverDeadline() {
        try (Fixture f = new Fixture()) {
            NotingPlayer first = bubble(f);
            Card card = f.card();
            first.reports.onEnd();
            f.main.pass(500);
            NotingPlayer second = f.play();
            f.prepare(second);
            f.main.pass(300);
            second.reports.onEnd();
            f.main.pass(800);
            assertFalse("the old deadline was cancelled", card.lifted);
            NotingPlayer third = f.play();
            assertFalse(third.picturesAtLoad);
            assertEquals(1, f.screens);
        }
    }

    @Test public void aLossBetweenTracksYieldsAtOnceEvenWithinTheFirstArrival() {
        try (Fixture f = new Fixture()) {
            f.play();
            f.attach();
            f.leave(false);
            f.main.pass(500);
            f.media.onTakenBack();
            f.main.pass(100);
            f.focus.onLost();
            assertEquals(1, f.yielded);
            assertTrue(f.card().lifted);
        }
    }

    @Test public void theDeviceTakingAKeptScreenDoesNotChooseTheCardForTheNextTrack() {
        try (Fixture f = new Fixture()) {
            NotingPlayer first = f.play();
            f.attach();
            f.prepare(first);
            f.media.onTakenBack();
            f.main.pass(0);
            f.media.leaveKeptScreen(f, ScreenStop.DEVICE_TOOK_IT, false, () -> false);
            f.main.pass(500);
            NotingPlayer next = f.play();
            assertTrue(next.picturesAtLoad);
            assertEquals(2, f.screens);
        }
    }

    @Test public void theMediaSessionDescribesTheNextTrackOnceItPlays() {
        try (Fixture f = new Fixture()) {
            NotingPlayer first = bubble(f);
            first.reports.onEnd();
            f.main.pass(500);
            NotingPlayer next = f.play();
            f.prepare(next);
            next.reports.onTitle("Second clip");
            f.main.pass(500);
            assertEquals("Second clip", f.latest.title);
            assertEquals(tv.mooncast.receiver.airplay.PlaybackStatus.PLAYING, f.latest.status);
        }
    }
    @Test public void theGapDropsTheOldPauseAndOffersNoMovesWithoutAPlayer() {
        try (Fixture f = new Fixture()) {
            bubble(f);
            assertTrue(f.latest.moves);
            f.pause();
            assertEquals(SoundFace.Sign.PLAY, SoundFace.of(f.card().now).sign);
            f.media.onTakenBack();
            f.main.pass(0);
            SoundFace face = SoundFace.of(f.card().now);
            assertEquals(SoundFace.Line.PLAYING, face.line);
            assertEquals(SoundFace.Sign.WAIT, face.sign);
            assertTrue(face.keepsAwake);
            assertFalse(f.latest.moves);
            long actions = AndroidSession.ordersTaken(f.latest.moves);
            long moves = android.media.session.PlaybackState.ACTION_SEEK_TO
                    | android.media.session.PlaybackState.ACTION_FAST_FORWARD
                    | android.media.session.PlaybackState.ACTION_REWIND;
            assertEquals(0, actions & moves);
            long controls = android.media.session.PlaybackState.ACTION_PLAY
                    | android.media.session.PlaybackState.ACTION_PAUSE
                    | android.media.session.PlaybackState.ACTION_STOP;
            assertEquals(controls, actions & controls);
        }
    }

}
