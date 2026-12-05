package tv.mooncast.receiver.music;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.view.KeyEvent;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.airplay.TrackPlaybackState;
import tv.mooncast.receiver.airplay.TrackInfo;
import tv.mooncast.receiver.airplay.TrackProgress;
import tv.mooncast.receiver.playback.AudioPosition;

public final class NowPlayingTest implements MusicHost {
    private static final long SECOND_NS = 1_000_000_000L;

    /** A task asked for later, with the delay it was asked with. */
    private static final class Later {
        final Runnable task;
        final long delayMs;

        Later(Runnable task, long delayMs) {
            this.task = task;
            this.delayMs = delayMs;
        }
    }

    private static final class Shown implements NowPlaying.Screen {
        int changes;
        boolean ended;
        /** What it was told of another card of the app over it, in order. */
        final List<Boolean> otherCards = new ArrayList<>();

        @Override public void onTrackChanged() { changes++; }
        @Override public void onMusicEnded() { ended = true; }
        @Override public void onOtherCard(boolean up) { otherCards.add(up); }
        /** Resumed, nothing over it; a screen under a card is not. */
        boolean uncovered;
        @Override public boolean uncovered() { return uncovered; }
    }

    private final List<Later> later = new ArrayList<>();
    private final List<Boolean> silences = new ArrayList<>();
    /** Every card laid, the last one last. */
    private final List<Shown> cards = new ArrayList<>();
    private final Object outputGeneration = new Object();
    private AudioPosition.Snapshot outputPosition;
    @Override public AudioPosition.Snapshot audioPosition() { return outputPosition; }
    private void heard(long sample, long seconds) {
        outputPosition = new AudioPosition.Snapshot(sample, 1000, seconds * SECOND_NS, outputGeneration);
    }
    private int opened;
    private boolean photoShown;
    /** Whether the app may display over other apps, which a card needs. */
    private boolean overOtherApps = true;
    private final NowPlaying<String> music = new NowPlaying<>(this, () -> photoShown);

    @Override public void openMusicScreen() { opened++; }
    @Override public NowPlaying.Screen layMusicCard() {
        if (!overOtherApps) return null;
        Shown card = new Shown();
        cards.add(card);
        return card;
    }
    @Override public void later(Runnable task, long delayMs) { later.add(new Later(task, delayMs)); }
    @Override public void onViewerSilenced(boolean silenced) { silences.add(silenced); }

    @Test public void theScreenOpensOnceTheSoundHasBeenOpenForAMomentWithoutAPicture() {
        music.onSessionOpened("Phone");
        music.onSoundOpened();

        assertEquals(0, opened);
        assertEquals(NowPlaying.OPEN_DELAY_MS, later.get(0).delayMs);
        runLater();

        assertEquals(1, opened);
        assertTrue(music.attach(new Shown()));
    }

    /** The name of the sender is shown beside its track, and is a text of a sender too. */
    @Test public void theNameOfTheSenderIsShownAsATextOfASenderIs() {
        music.onSessionOpened("\u202EenohP\r\nof nobody\u0000");

        assertEquals("enohP of nobody", music.senderName());
    }

    @Test public void musicThatStartsUnderAPhotoLeavesItTheScreen() {
        photoShown = true;
        music.onSessionOpened("Mac");
        music.onSoundOpened();
        runLater();

        assertEquals(0, opened);
        assertFalse(music.attach(new Shown()));
    }

    @Test public void aSessionThatMirrorsItsScreenNeverGetsTheMusicScreen() {
        music.onSessionOpened("Mac");
        music.onSoundOpened();
        music.onPictures();
        runLater();

        assertEquals(0, opened);
        assertFalse(music.attach(new Shown()));
    }

    @Test public void picturesThatCameFirstKeepTheScreenAwayToo() {
        music.onSessionOpened("Mac");
        music.onPictures();
        music.onSoundOpened();

        assertTrue(later.isEmpty());
    }

    /** An iPhone opened its sound, closed it 90 ms later and opened it again. */
    @Test public void aSoundClosedAndOpenedAgainAtOnceOpensOneScreen() {
        music.onSessionOpened("Phone");
        music.onSoundOpened();
        music.onSoundClosed();
        music.onSoundOpened();
        runLater();

        assertEquals(1, opened);
    }

    @Test public void aSoundThatClosedBeforeTheMomentWasOverOpensNoScreen() {
        music.onSessionOpened("Phone");
        music.onSoundOpened();
        music.onSoundClosed();
        runLater();

        assertEquals(0, opened);
    }

    @Test public void theScreenClosesAMomentAfterTheSoundClosed() {
        Shown screen = playing();

        music.onSoundClosed();

        assertFalse(screen.ended);
        assertEquals(NowPlaying.CLOSE_DELAY_MS, later.get(0).delayMs);
        runLater();
        assertTrue(screen.ended);
    }

    @Test public void theScreenStaysWhenTheSoundOpensAgainWithinThatMoment() {
        Shown screen = playing();

        music.onSoundClosed();
        music.onSoundOpened();
        runLater();

        assertFalse(screen.ended);
        assertEquals(1, opened);
    }

    @Test public void theScreenClosesAtOnceWhenTheSessionEnds() {
        Shown screen = playing();

        music.onSessionClosed();

        assertTrue(screen.ended);
        assertFalse(music.attach(new Shown()));
    }

    @Test public void theScreenGivesWayWhenPicturesComeAfterAll() {
        Shown screen = playing();

        music.onPictures();

        assertTrue(screen.ended);
    }

    @Test public void aScreenThatComesUpAfterTheSessionEndedIsSentAway() {
        music.onSessionOpened("Phone");
        music.onSoundOpened();
        runLater();
        music.onSessionClosed();

        assertFalse(music.attach(new Shown()));
    }

    @Test public void aScreenStillOnItsWayIsClosedWhenTheSoundStaysClosed() {
        music.onSessionOpened("Phone");
        music.onSoundOpened();
        runLater();
        music.onSoundClosed();
        Shown screen = new Shown();
        assertTrue(music.attach(screen));

        runLater();

        assertTrue(screen.ended);
    }

    /**
     * The music plays on, and its card comes over what
     * the viewer went to. The screen does not come again with the next sound; the card,
     * which stays through a sound closed and opened again at once, is what shows it.
     */
    @Test public void aViewerWhoLeavesKeepsTheSoundAndHasItsCard() {
        Shown screen = playing();

        music.detach(screen, true);

        assertEquals("the card is laid at once", 1, cards.size());
        music.onSoundClosed();
        music.onSoundOpened();
        runLater();
        assertEquals(1, opened);
        assertEquals("the same card stays", 1, cards.size());
        assertFalse(cards.get(0).ended);
        assertFalse(screen.ended);
        assertTrue(music.soundOpen());
        assertFalse(music.attach(new Shown()));
    }

    @Test public void theCardGoesAMomentAfterTheSoundClosed() {
        Shown card = inCard();

        music.onSoundClosed();

        assertFalse(card.ended);
        assertEquals(NowPlaying.CLOSE_DELAY_MS, later.get(0).delayMs);
        runLater();
        assertTrue(card.ended);
    }

    /** The next sound of the session, past that moment: the card again, not the screen. */
    @Test public void theNextSoundOfTheSessionHasTheCardAgainAfterTheSameMoment() {
        inCard();
        music.onSoundClosed();
        runLater();

        music.onSoundOpened();
        assertEquals(1, cards.size());
        assertEquals(NowPlaying.OPEN_DELAY_MS, later.get(0).delayMs);
        runLater();

        assertEquals(2, cards.size());
        assertFalse(cards.get(1).ended);
        assertEquals("no screen", 1, opened);
    }

    /** The card shows the track as the screen did, and the screen was told it ended. */
    @Test public void theCardShowsWhatTheSenderSaysOfItsTrack() {
        Shown card = inCard();

        music.onTrackInfo(new TrackInfo("Title", "Artist", "Album"));
        music.onArtwork("cover");

        assertEquals(2, card.changes);
        assertNull("its cover is not let go", music.forgetUnseenArtwork());
    }

    @Test public void theCardGoesAtOnceWhenTheSessionEndsOrPicturesCome() {
        Shown card = inCard();
        music.onSessionClosed();
        assertTrue(card.ended);

        Shown next = inCard();
        music.onPictures();
        assertTrue(next.ended);
    }

    /**
     * A video of the sender of the music covers it: the card, a window over all the others,
     * goes under it and comes back once the screen is given back (trans-session-sous-video).
     */
    @Test public void theCardHidesUnderTheVideoOfItsSenderAndComesBack() {
        Shown card = inCard();

        music.onScreenLent();
        assertTrue(card.ended);
        music.onSoundClosed();
        runLater();
        music.onSoundOpened();
        runLater();
        assertEquals("nothing over the video", 1, cards.size());

        music.onScreenReturned();

        assertEquals(2, cards.size());
        assertFalse(cards.get(1).ended);
        assertEquals("never the screen", 1, opened);
    }

    /**
     * Between two videos of a thread over the music the screen of the first is kept, black,
     * for the next ({@link tv.mooncast.receiver.media.KeptScreen}): the media screen shows
     * something all along and the screen is not given back, and the card of the music stays
     * under it, whatever its sound does, until the last video is over. It came and went over
     * the launcher between two videos in the trial of 20 November 2026.
     */
    @Test public void noCardComesBetweenTwoVideosWhileTheScreenOfTheFirstIsKept() {
        Shown card = inCard();
        music.onScreenLent();
        music.onMediaShowing(true);
        assertTrue(card.ended);

        music.onSoundClosed();
        runLater();
        music.onSoundOpened();
        runLater();
        music.onSoundClosed();
        runLater();

        assertEquals("no card while the screen is kept", 1, cards.size());
        music.onMediaShowing(false);
        assertEquals("none while it is lent", 1, cards.size());
        music.onScreenReturned();
        assertEquals(2, cards.size());
        assertFalse(cards.get(1).ended);
    }

    /** The video gave the screen back and no sound followed: the card goes a moment later. */
    @Test public void aCardBackWithoutSoundGoesAMomentLater() {
        inCard();
        music.onScreenLent();
        music.onSoundClosed();
        runLater();

        music.onScreenReturned();
        assertEquals(2, cards.size());
        assertEquals(NowPlaying.CLOSE_DELAY_MS, later.get(0).delayMs);
        runLater();

        assertTrue(cards.get(1).ended);
    }

    /** A video or a photo of any sender on the screen of the player hides the card too. */
    @Test public void theCardHidesWhileThePlayerShowsSomething() {
        Shown card = inCard();

        music.onMediaShowing(true);
        assertTrue(card.ended);
        music.onTrackInfo(new TrackInfo("Next", "", ""));
        music.onMediaShowing(false);

        assertEquals(2, cards.size());
        assertFalse(cards.get(1).ended);
    }

    /** A card due while the player shows something comes when it shows nothing. */
    @Test public void aCardDueWhileThePlayerShowsSomethingComesAfter() {
        Shown screen = playing();
        music.detach(screen, true);
        music.onSoundClosed();
        runLater();
        music.onMediaShowing(true);
        music.onSoundOpened();
        runLater();
        assertEquals(1, cards.size());

        music.onMediaShowing(false);

        assertEquals(2, cards.size());
    }

    /**
     * One card at a time: the card of a pairing code comes while the music floats in its
     * card, which goes under it and comes back once it is gone. It stayed over the veil of
     * the code and hid its sentence.
     */
    @Test public void theCardGoesUnderAnotherCardAndComesBackAfterIt() {
        Shown card = inCard();

        music.onOtherCard(true);
        assertTrue(card.ended);
        music.onTrackInfo(new TrackInfo("Next", "", ""));
        assertEquals(1, cards.size());
        music.onOtherCard(false);

        assertEquals(2, cards.size());
        assertFalse(cards.get(1).ended);
        assertEquals("never the screen", 1, opened);
        assertTrue("the card laid is lifted, never told", card.otherCards.isEmpty());
        assertTrue(cards.get(1).otherCards.isEmpty());
    }

    /**
     * The card of a code over the screen of the music: that screen lets its own card go,
     * keeps its scene, and has its card back once the code is gone; each told once. Its
     * large card lay under the card of the code, and its title, its artist and its times
     * were read through the figures.
     */
    @Test public void theScreenOfTheMusicLetsItsCardGoUnderAnotherCard() {
        Shown screen = playing();

        music.onOtherCard(true);
        music.onOtherCard(true);
        assertEquals(List.of(true), screen.otherCards);
        music.onOtherCard(false);
        music.onOtherCard(false);

        assertEquals(List.of(true, false), screen.otherCards);
        assertTrue("no card laid over the other apps", cards.isEmpty());
        assertFalse(screen.ended);
        assertEquals(1, opened);
    }

    /**
     * The video of the sender fails while the screen of the music waits under it: the
     * screen is given back under the card of the failure, and its own card goes until that
     * card is gone.
     */
    @Test public void theScreenGivenBackUnderTheCardOfAFailureShowsNoCardOfItsOwn() {
        Shown screen = playing();
        music.onScreenLent();
        music.onOtherCard(true);

        music.onScreenReturned();

        assertEquals(List.of(true), screen.otherCards);
        assertTrue(cards.isEmpty());
        music.onOtherCard(false);
        assertEquals(List.of(true, false), screen.otherCards);
    }

    /**
     * Home on the card of a failure or of a code laid over the screen of the music: that
     * screen, covered, hears only that it is hidden, and its viewer left it with the
     * card. It closes, and the card of the music comes over where the viewer went once the
     * other card is gone, whichever of the two screens hears it first. The music had neither
     * card nor screen until the end of the session.
     */
    @Test public void homeOnACardOverTheScreenOfTheMusicLeavesThatScreenForItsCard() {
        for (boolean hiddenFirst : new boolean[] {true, false}) {
            later.clear();
            cards.clear();
            Shown screen = playing();
            music.onOtherCard(true);

            if (hiddenFirst) assertFalse(music.onScreenHidden(screen, false, false));
            music.onOtherCard(false);
            music.onCardLeftForElsewhere();
            if (!hiddenFirst) assertTrue(music.onScreenHidden(screen, false, false));

            assertTrue("the screen of the music closes", screen.ended);
            assertEquals(hiddenFirst + ": one card", 1, cards.size());
            assertFalse(cards.get(0).ended);
            music.onTrackInfo(new TrackInfo("Next", "", ""));
            assertEquals(1, cards.get(0).changes);
            music.onSessionClosed();
        }
    }

    /**
     * The screen of the music opened in front of the card of a code, which Android tells that
     * its viewer went elsewhere: that screen was not left, it stays, and no card of the music
     * is laid. It closed at once, and the music went to its card over the launcher for the rest
     * of the session. Under the card it goes, whatever it was told before.
     */
    @Test public void aScreenThatCameInFrontOfTheCardTheViewerLeftStays() {
        Shown screen = playing();
        screen.uncovered = true;

        music.onCardLeftForElsewhere();

        assertFalse("the screen of the music stays", screen.ended);
        assertTrue("no card of the music", cards.isEmpty());
        assertEquals(1, opened);
        music.onTrackInfo(new TrackInfo("Next", "", ""));
        assertEquals(1, screen.changes);
        assertFalse("still the screen of the music",
                music.onScreenHidden(screen, false, false));

        screen.uncovered = false;
        music.onCardLeftForElsewhere();
        assertTrue(screen.ended);
        assertEquals(1, cards.size());
    }

    /** The card goes before it says so: the card of the music waits until it is gone. */
    @Test public void theCardOfTheMusicWaitsForTheCardTheViewerLeft() {
        Shown screen = playing();
        music.onOtherCard(true);

        music.onCardLeftForElsewhere();

        assertTrue(screen.ended);
        assertTrue("not over the other card", cards.isEmpty());
        music.onOtherCard(false);
        assertEquals(1, cards.size());
    }

    /**
     * Without a screen of the music, the card lay over another app or the mirror: nothing
     * changes, and the card of the music, laid under it, comes back after it.
     */
    @Test public void aCardLeftOverNoScreenOfTheMusicChangesNothing() {
        Shown card = inCard();
        music.onOtherCard(true);
        assertTrue(card.ended);

        music.onCardLeftForElsewhere();
        music.onOtherCard(false);

        assertEquals(2, cards.size());
        assertEquals(1, opened);
        music.onSessionClosed();
        music.onCardLeftForElsewhere();
        assertEquals(2, cards.size());
    }

    /**
     * After Home on such a card, the app opened again shows the screen of the music, as it
     * does while the music plays in its card. It showed the home screen with the session.
     */
    @Test public void theAppOpenedAfterHomeOnSuchACardShowsTheScreenOfTheMusic() {
        Shown screen = playing();
        music.onOtherCard(true);
        music.onOtherCard(false);
        music.onCardLeftForElsewhere();
        assertTrue(screen.ended);

        assertTrue(music.onAppOpened());

        assertEquals(2, opened);
        assertTrue(cards.get(0).ended);
    }

    /** A screen of the music that attaches under another card of the app learns of it. */
    @Test public void aScreenThatAttachesUnderAnotherCardLearnsOfIt() {
        music.onSessionOpened("Phone");
        music.onSoundOpened();
        runLater();
        music.onOtherCard(true);
        Shown screen = new Shown();

        assertTrue(music.attach(screen));

        assertEquals(List.of(true), screen.otherCards);
        music.onOtherCard(false);
        assertEquals(List.of(true, false), screen.otherCards);
    }

    /**
     * The screen of the music tells the player when it is in front, attached and seen, and
     * when it is no longer seen: a sound handed over then takes a screen of its own instead
     * of laying its card on the card of this screen. Read from its source, as the system alone runs it.
     */
    @Test public void theScreenOfTheMusicTellsThePlayerWhenItIsInFront() throws Exception {
        String screen = new String(Files.readAllBytes(new File(
                "src/main/java/tv/mooncast/receiver/MusicActivity.java").toPath()),
                StandardCharsets.UTF_8).replaceAll("\\s+", " ");
        assertTrue(screen.contains("private void tellInFront() { if (service != null)"
                + " service.media().onMusicScreenInFront(attached && seen); }"));
        assertTrue(screen.contains("super.onStart(); stopped = false; seen = true;"));
        assertTrue(screen.contains("if (attached) music.onScreenSeen(this); tellInFront();"
                + " if (attached) service.volumes().read(volume); }"));
        assertTrue(screen.contains("stopped = true; seen = false; tellInFront();"));
        assertTrue(screen.contains("attached = true;"
                + " if (stopped) music.onScreenHidden(this, false, false); codes.watchCover(this); "
                + "card.follow(music, service::soundPlaying,"
                + " DeviceWord.of(this)); tellInFront(); service.volumes().read(volume); }"));
    }

    /** No other card up: a screen that attaches is told nothing. */
    @Test public void aScreenThatAttachesWithNoOtherCardIsToldNothing() {
        Shown screen = playing();

        assertTrue(screen.otherCards.isEmpty());
    }

    /**
     * The video of the sender of the music failed: the screen of the session is given back
     * while the card of the failure says why. The card of the music came back over it 545 ms
     * after the failure and hid its button; it
     * waits until that card is gone.
     */
    @Test public void theScreenGivenBackUnderTheCardOfAFailureLeavesThatCardAlone() {
        inCard();
        music.onScreenLent();
        music.onOtherCard(true);

        music.onScreenReturned();

        assertEquals("nothing over the card of the failure", 1, cards.size());
        music.onOtherCard(false);
        assertEquals(2, cards.size());
        assertFalse(cards.get(1).ended);
    }

    /** The viewer leaves the screen of the music while another card is up: no card yet. */
    @Test public void aScreenLeftUnderAnotherCardComesAsTheCardOnceItIsGone() {
        Shown screen = playing();
        music.onOtherCard(true);

        assertTrue(music.onScreenHidden(screen, false, true));

        assertTrue(cards.isEmpty());
        music.onOtherCard(false);
        assertEquals(1, cards.size());
    }

    /**
     * The sound silenced on the screen of the music, a code over it, and Home: the card that
     * says the silence comes back once the code is gone, and the sound stays silenced
     * meanwhile.
     */
    @Test public void aSilenceStaysUnderAnotherCardForTheCardThatComesAfter() {
        Shown screen = playing();
        music.onViewerKey(KeyEvent.KEYCODE_DPAD_CENTER);
        music.onOtherCard(true);

        assertTrue(music.onScreenHidden(screen, false, true));
        assertEquals(List.of(true), silences);
        music.onOtherCard(false);

        assertEquals(1, cards.size());
        assertTrue(music.silenced());
    }

    /** Point (c): MoonCast opened again while the music plays brings its screen back. */
    @Test public void theAppOpenedAgainBringsTheScreenBackAndTakesTheCardAway() {
        Shown card = inCard();

        assertTrue(music.onAppOpened());

        assertTrue(card.ended);
        assertEquals(2, opened);
        Shown screen = new Shown();
        assertTrue(music.attach(screen));
        music.onTrackInfo(new TrackInfo("Next", "", ""));
        assertEquals(1, screen.changes);
        assertEquals("the screen asked once", 2, opened);
        assertEquals("no card while it is up", 1, cards.size());
    }

    /**
     * MoonCast opened in the moment between two sounds, before the card of the next one:
     * its screen is asked for once, and closes a moment after its sound as any does (review
     * of the step, test t3, 17 November 2026).
     */
    @Test public void theAppOpenedBeforeTheCardOfTheNextSoundAsksForTheScreenOnce() {
        inCard();
        music.onSoundClosed();
        runLater();
        music.onSoundOpened();

        assertTrue(music.onAppOpened());
        runLater();

        assertEquals("asked once", 2, opened);
        Shown screen = new Shown();
        assertTrue(music.attach(screen));
        music.onSoundClosed();
        runLater();
        assertTrue("closed after its sound", screen.ended);
    }

    /**
     * MoonCast opened while the video of the sender has the screen, the music in its card:
     * the home screen stays, and once the screen is given back the music comes back on its
     * own screen over it, where no card is laid. The card alone was asked for, and the music played with nothing to
     * show it until the home screen was left.
     */
    @Test public void theAppOpenedUnderTheVideoOfTheSenderLeavesTheHomeScreen() {
        inCard();
        music.onScreenLent();

        assertFalse(music.onAppOpened());
        music.onScreenReturned();

        assertEquals("none over the home screen", 1, cards.size());
        assertEquals(2, opened);
        assertTrue(music.attach(new Shown()));
    }

    /**
     * The home screen of the app comes in front of the screen of the music between two
     * sounds, and the screen of the music stops: no card is laid over the home screen, and
     * the screen of the music comes back over it. The music played with nothing to show it
     * until the home screen was left. While a sound plays, the screen is asked in front at once instead: see
     * {@link #theAppOpenedOverTheScreenOfTheMusicBringsThatScreenInFront}.
     */
    @Test public void noCardIsLaidOverTheHomeScreenOfTheApp() {
        Shown screen = playing();
        music.onSoundClosed();
        assertFalse("between two sounds", music.onAppOpened());
        music.onSoundOpened();

        music.detach(screen, true);

        assertTrue(cards.isEmpty());
        assertEquals(2, opened);
        assertTrue(music.attach(new Shown()));
    }

    /** A card laid goes while the home screen is in front, and a silence it said with it. */
    @Test public void theCardGoesWhileTheHomeScreenIsInFront() {
        Shown card = inCard();
        music.onViewerKey(KeyEvent.KEYCODE_DPAD_CENTER);
        music.onSoundClosed();

        assertFalse("between two sounds", music.onAppOpened());
        assertTrue(card.ended);
        assertEquals("nothing says the silence", List.of(true, false), silences);
        music.onHomeLeft();

        assertEquals(2, cards.size());
        assertFalse(cards.get(1).ended);
    }

    /**
     * The session that ends under Back, on a screen that opened over the home screen of the
     * app, closes that screen; the home screen that closes with it brings no card, nor does
     * the next session, whose screen opens over another app.
     */
    @Test public void backLeavesTheAppFromAScreenThatOpenedOverTheHomeScreen() {
        assertFalse(music.onAppOpened());
        Shown screen = playing();
        music.onSessionClosed();
        assertTrue(screen.ended);

        music.onHomeLeft();
        playing();
        assertEquals(2, opened);
        assertTrue(cards.isEmpty());
    }

    /**
     * The home screen gives way to the screen of the music, which lay over it before the
     * viewer left it for its card.
     */
    @Test public void theHomeScreenGivesWayToTheScreenThatLayOverIt() {
        assertFalse(music.onAppOpened());
        music.onSessionOpened("Phone");
        music.onSoundOpened();
        runLater();
        music.onHomeLeft();
        Shown first = new Shown();
        assertTrue(music.attach(first));
        assertTrue(music.onScreenHidden(first, false, true));
        assertEquals(1, cards.size());

        assertTrue(music.onAppOpened());
        assertTrue(music.attach(new Shown()));

        assertTrue("its card goes", cards.get(0).ended);
        assertEquals(2, opened);
    }

    /**
     * The screen that waited under the video of the sender and opens once the video is over
     * lies over the home screen of the app when that is in front, and over nothing of the
     * app otherwise, whatever the screen asked for before it lay over.
     */
    @Test public void theScreenOpenedOnceTheVideoIsOverLiesOverWhatIsInFrontThen() {
        assertFalse(music.onAppOpened());
        music.onSessionOpened("Phone");
        music.onScreenLent();
        music.onSoundOpened();
        runLater();
        assertEquals("not over the video", 0, opened);

        music.onScreenReturned();
        assertEquals(1, opened);
        Shown overHome = new Shown();
        assertTrue(music.attach(overHome));

        music.onHomeLeft();
        music.onScreenLent();
        assertFalse(music.onScreenHidden(overHome, false, false));
        music.detach(overHome, false);
        music.onScreenReturned();

        assertEquals(2, opened);
        assertTrue(music.attach(new Shown()));
    }

    /** Left again, the screen gives way to the card again. */
    @Test public void theScreenBroughtBackAndLeftAgainGivesWayToTheCard() {
        inCard();
        music.onAppOpened();
        Shown screen = new Shown();
        music.attach(screen);

        assertTrue(music.onScreenHidden(screen, false, true));

        assertEquals(2, cards.size());
        assertFalse(cards.get(1).ended);
    }

    /** The screen is there or nothing plays: the app opens on its home screen. */
    @Test public void theAppOpenedOtherwiseLeavesTheHomeScreen() {
        assertFalse("no session", music.onAppOpened());
        playing();
        music.onHomeLeft();

        inCard();
        music.onSoundClosed();
        assertFalse("the sound is over", music.onAppOpened());
        music.onSoundOpened();
        music.onMediaShowing(true);
        photoShown = true;
        assertFalse("a photo holds the screen", music.onAppOpened());
        photoShown = false;
        music.onMediaShowing(false);
        music.onPictures();
        assertFalse("the session mirrors", music.onAppOpened());
        assertEquals(2, opened);
    }

    /**
     * Point (c): a screen asked for that never came, as Android keeps it from another app
     * in front without the permission, comes when MoonCast is opened while the music
     * plays. The home screen stayed.
     */
    @Test public void theAppOpenedBringsTheScreenThatNeverCame() {
        overOtherApps = false;
        music.onSessionOpened("Phone");
        music.onSoundOpened();
        runLater();
        assertEquals(1, opened);

        assertTrue(music.onAppOpened());

        assertEquals(2, opened);
        Shown screen = new Shown();
        assertTrue(music.attach(screen));
        assertTrue("the screen up comes in front again", music.onAppOpened());
        assertEquals(3, opened);
        assertFalse(screen.ended);
    }

    /**
     * MoonCast opened while the screen of the music is up, as a touch on the notification
     * of the service opens it: on a television that may display over other apps, the home
     * card lay on the large card of the screen of the music, two cards one on the other. The
     * screen of the music is asked in
     * front again, as it is, without attaching anew, and the home screen gives way to it.
     * Not over the video or the photo of a sender, which keep the screen.
     */
    @Test public void theAppOpenedOverTheScreenOfTheMusicBringsThatScreenInFront() {
        Shown screen = playing();

        assertTrue(music.onAppOpened());

        assertEquals(2, opened);
        assertFalse(screen.ended);
        assertTrue("no card", cards.isEmpty());
        assertFalse("nothing is to attach", music.attach(new Shown()));
        music.onTrackInfo(new TrackInfo("Next", "", ""));
        assertEquals("still the screen of the music", 1, screen.changes);
        assertTrue("opened again, it comes in front again", music.onAppOpened());
        assertFalse(screen.ended);
        assertTrue(cards.isEmpty());

        music.onScreenLent();
        assertFalse("under the video of its sender", music.onAppOpened());
        music.onScreenReturned();
        music.onMediaShowing(true);
        photoShown = true;
        assertFalse("under a photo", music.onAppOpened());
    }

    /**
     * The home screen opened while the music plays stays under its screen on the scene of
     * MoonCast, without the permission or on a telephone: the session that ends under Back
     * on the screen of the music leaves nothing for that home screen to bring in front.
     */
    @Test public void backLeavesTheAppFromAScreenOfTheMusicOverAHomeScreenThatStays() {
        overOtherApps = false;
        Shown screen = playing();
        assertTrue(music.onScreenHidden(screen, false, true));

        assertTrue(music.onAppOpened());
        Shown back = new Shown();
        assertTrue(music.attach(back));

        music.onSessionClosed();
        assertTrue(back.ended);
        assertFalse(music.onAppOpened());
        assertEquals("not asked again", 2, opened);
        music.onHomeLeft();
        Shown up = playing();
        assertTrue("the screen up", music.onAppOpened());
        assertFalse(up.ended);
    }

    /** The screen of the music hidden under the home screen, on its scene, comes back too. */
    @Test public void theAppOpenedOverAHiddenScreenOfTheMusicBringsItBack() {
        Shown screen = playing();
        assertFalse(music.onScreenHidden(screen, false, false));

        assertTrue(music.onAppOpened());

        assertEquals(2, opened);
        music.onScreenSeen(screen);
        assertFalse(screen.ended);
        assertTrue(cards.isEmpty());
    }

    /** Point (d): without the permission there is no card, and the sound plays on. */
    @Test public void withoutThePermissionTheMusicPlaysOnWithoutACard() {
        overOtherApps = false;
        Shown screen = playing();
        music.onViewerKey(KeyEvent.KEYCODE_DPAD_CENTER);

        assertTrue(music.onScreenHidden(screen, false, true));

        assertTrue(cards.isEmpty());
        assertEquals("nothing says the silence: the sound is heard", List.of(true, false),
                silences);
        assertTrue(music.soundOpen());
        music.onSoundClosed();
        music.onSoundOpened();
        runLater();
        assertEquals("no screen either", 1, opened);
        assertTrue("MoonCast opened again brings it back", music.onAppOpened());
        assertEquals(2, opened);
    }

    /** Point (e): play/pause, through the media session of Android, while the card is up. */
    @Test public void playPauseTurnsTheSoundOffAndOnUnderTheCard() {
        Shown card = inCard();

        music.onViewerKey(KeyEvent.KEYCODE_DPAD_CENTER);
        assertTrue(music.silenced());
        music.onViewerKey(KeyEvent.KEYCODE_DPAD_CENTER);

        assertEquals(List.of(true, false), silences);
        assertEquals(2, card.changes);
    }

    /**
     * The second press says for a moment that the sound is on again, as the design does
     * (state 36, "Son rétabli sur la TV"), then the card plays as before. Nothing said it.
     */
    @Test public void theSoundTurnedOnAgainIsSaidForAMoment() {
        Shown card = inCard();
        music.onViewerKey(KeyEvent.KEYCODE_DPAD_CENTER);
        assertFalse(music.restored());

        music.onViewerKey(KeyEvent.KEYCODE_DPAD_CENTER);

        assertTrue(music.restored());
        assertEquals(NowPlaying.RESTORED_SAID_MS, later.get(later.size() - 1).delayMs);
        int changes = card.changes;
        runLater();
        assertFalse(music.restored());
        assertEquals(changes + 1, card.changes);
    }

    /** Turned off and on again within the moment, the sound is said on for a whole moment. */
    @Test public void theMomentOfASoundTurnedOnAgainStartsAtTheLastPress() {
        inCard();
        music.onViewerKey(KeyEvent.KEYCODE_DPAD_CENTER);
        music.onViewerKey(KeyEvent.KEYCODE_DPAD_CENTER);
        Later first = later.get(later.size() - 1);
        music.onViewerKey(KeyEvent.KEYCODE_DPAD_CENTER);
        music.onViewerKey(KeyEvent.KEYCODE_DPAD_CENTER);

        first.task.run();

        assertTrue(music.restored());
    }

    /** What was said of the last session is not said of the next. */
    @Test public void theNextSessionSaysNothingOfASoundTurnedOnAgain() {
        inCard();
        music.onViewerKey(KeyEvent.KEYCODE_DPAD_CENTER);
        music.onViewerKey(KeyEvent.KEYCODE_DPAD_CENTER);

        music.onSessionClosed();
        playing();

        assertFalse(music.restored());
    }

    /**
     * A session that ends while the sound is said on again leaves the next one nothing of it:
     * neither the words, nor the end of their moment, which would tell the screen of the next
     * session of a change. Held by no test before the split of the service: the test above lets the moment end first.
     */
    @Test public void aSessionThatEndsWithinTheMomentLeavesNothingOfItToTheNext() {
        inCard();
        music.onViewerKey(KeyEvent.KEYCODE_DPAD_CENTER);
        music.onViewerKey(KeyEvent.KEYCODE_DPAD_CENTER);
        Later moment = later.get(later.size() - 1);
        assertEquals(NowPlaying.RESTORED_SAID_MS, moment.delayMs);
        later.remove(moment);

        music.onSessionClosed();
        Shown screen = playing();

        assertFalse(music.restored());
        int changes = screen.changes;
        moment.task.run();
        assertFalse(music.restored());
        assertEquals(changes, screen.changes);
    }

    /** The card says the silence the screen said, and the sound is heard when it goes. */
    @Test public void aSilenceGoesFromTheScreenToTheCardAndEndsWithIt() {
        Shown screen = playing();
        music.onViewerKey(KeyEvent.KEYCODE_DPAD_CENTER);

        music.detach(screen, true);
        assertEquals(List.of(true), silences);
        assertTrue(music.silenced());

        music.onSoundClosed();
        runLater();
        assertEquals(List.of(true, false), silences);
    }

    /** Hidden under a photo, the card will say it again: the silence stays. */
    @Test public void aSilenceStaysWhileTheCardIsHidden() {
        inCard();
        music.onViewerKey(KeyEvent.KEYCODE_DPAD_CENTER);

        music.onMediaShowing(true);

        assertEquals(List.of(true), silences);
        assertTrue(music.silenced());
    }

    /**
     * A television put to sleep during a pause, then woken up: its screen stopped being
     * shown and the viewer left nothing. It was taken for a viewer who left, and the music
     * that went on had no screen and nothing to keep the television awake.
     */
    @Test public void aScreenHiddenWithoutTheViewerStaysTheScreenOfTheMusic() {
        Shown screen = playing();

        assertFalse(music.onScreenHidden(screen, false, false));
        music.onTrackInfo(new TrackInfo("Next", "", ""));

        assertEquals(1, screen.changes);
        assertFalse(screen.ended);
        music.onSessionClosed();
        assertTrue(screen.ended);
    }

    @Test public void aSoundSilencedByTheViewerStaysSoWhileItsScreenIsOnlyHidden() {
        Shown screen = playing();
        music.onViewerKey(KeyEvent.KEYCODE_DPAD_CENTER);

        assertFalse(music.onScreenHidden(screen, false, false));

        assertEquals(List.of(true), silences);
        assertTrue(music.silenced());
    }

    /** The system may take a hidden screen away for good; the viewer still left nothing. */
    @Test public void aScreenTakenAwayWhileHiddenComesBackWithTheNextSound() {
        Shown screen = playing();
        assertFalse(music.onScreenHidden(screen, false, false));

        music.detach(screen, false);
        music.onSoundClosed();
        music.onSoundOpened();
        runLater();

        assertEquals(2, opened);
    }

    /**
     * A phone goes from the cover of its track to the video of it, which its session
     * plays under: the music screen waited, hidden, under the video, and comes back in
     * front once the video is over.
     */
    @Test public void theMusicScreenThatWaitedUnderTheVideoComesBackInFront() {
        Shown screen = playing();
        assertFalse(music.onScreenHidden(screen, false, false));

        music.onScreenReturned();

        assertEquals("the screen that waited is asked in front", 2, opened);
        assertFalse("it is still attached: nothing new attaches", music.attach(new Shown()));
        music.onTrackInfo(new TrackInfo("Song", "Artist", ""));
        assertEquals("it still shows the track", 1, screen.changes);
    }

    /** The sound opened just before the video: the screen kept from taking it opens now. */
    @Test public void aMusicScreenDueUnderTheVideoOpensWhenTheVideoIsOver() {
        photoShown = true;
        music.onSessionOpened("Phone");
        music.onSoundOpened();
        runLater();
        assertEquals(0, opened);
        photoShown = false;

        music.onScreenReturned();
        music.onScreenReturned();

        assertEquals("asked once", 1, opened);
        assertTrue(music.attach(new Shown()));
    }

    /**
     * The screen that opens when the video is over is the screen of the music as any other:
     * it closes a moment after its sound.
     */
    @Test public void aMusicScreenOpenedWhenTheVideoIsOverClosesAfterItsSound() {
        music.onSessionOpened("Phone");
        music.onScreenLent();
        music.onSoundOpened();
        runLater();
        assertEquals(0, opened);

        music.onScreenReturned();
        Shown screen = new Shown();
        assertTrue(music.attach(screen));
        music.onSoundClosed();
        runLater();

        assertEquals(1, opened);
        assertTrue(screen.ended);
    }

    /**
     * The video failed, and its words, which hold nothing against other music, are on the
     * media screen: the sender sets its sound up again. The music screen opened over the
     * words then, as a move of nobody that the media screen took for its viewer leaving,
     * and the session ended.
     */
    @Test public void aSoundThatOpensWhileTheScreenIsLentOpensNothingBeforeItIsReturned() {
        music.onSessionOpened("Phone");
        music.onScreenLent();
        music.onSoundOpened();
        assertEquals(NowPlaying.OPEN_DELAY_MS, later.get(0).delayMs);
        runLater();
        assertEquals("nothing over the words, although they hold nothing", 0, opened);

        music.onScreenReturned();
        runLater();

        assertEquals("opened once, at the return", 1, opened);
        assertTrue(music.attach(new Shown()));
    }

    /**
     * What an iPhone does: it closes its sound under the video it hands over, and sets it
     * up again a moment after the video. The music screen closed under the video, and
     * what was under the video was in sight until a new one opened. It waits, and the same screen comes back in front.
     */
    @Test public void theMusicScreenWaitsUnderTheVideoThroughASoundItsSenderClosed() {
        Shown screen = playing();
        assertFalse(music.onScreenHidden(screen, false, false));
        music.onScreenLent();

        music.onSoundClosed();
        runLater();
        assertFalse("it waits under the video", screen.ended);

        music.onScreenReturned();
        assertEquals("the same screen is asked in front", 2, opened);
        music.onSoundOpened();
        runLater();

        assertFalse(screen.ended);
        assertEquals("nothing else opens", 2, opened);
        assertFalse(music.attach(new Shown()));
        music.onTrackInfo(new TrackInfo("Song", "Artist", ""));
        assertEquals(1, screen.changes);
    }

    /** No sound follows the video: the screen closes a moment after it came back. */
    @Test public void aMusicScreenBackWithoutSoundClosesAMomentLater() {
        Shown screen = playing();
        assertFalse(music.onScreenHidden(screen, false, false));
        music.onScreenLent();
        music.onSoundClosed();
        runLater();

        music.onScreenReturned();
        assertEquals(2, opened);
        assertFalse(screen.ended);
        assertEquals(NowPlaying.CLOSE_DELAY_MS, later.get(0).delayMs);
        runLater();

        assertTrue(screen.ended);
    }

    /** A sound closed under the video with no music screen: nothing comes at the return. */
    @Test public void noMusicScreenComesBackForASoundClosedWithoutOne() {
        music.onSessionOpened("Phone");
        music.onScreenLent();
        music.onSoundOpened();
        music.onSoundClosed();
        runLater();

        music.onScreenReturned();
        runLater();

        assertEquals(0, opened);
    }

    /** The screen is lent no longer once returned: the next sound has its screen again. */
    @Test public void aScreenReturnedIsLentNoLonger() {
        music.onSessionOpened("Phone");
        music.onScreenLent();
        music.onScreenReturned();

        music.onSoundOpened();
        runLater();

        assertEquals(1, opened);
    }

    /** The session that ended under the video leaves nothing lent to the next. */
    @Test public void theNextSessionIsNotLent() {
        music.onSessionOpened("Phone");
        music.onScreenLent();
        music.onSessionClosed();

        music.onSessionOpened("Phone");
        music.onSoundOpened();
        runLater();

        assertEquals(1, opened);
    }

    @Test public void aMusicScreenTheViewerLeftBeforeTheVideoIsTheCardAfterIt() {
        Shown screen = playing();
        assertTrue(music.onScreenHidden(screen, true, false));
        music.onScreenLent();

        music.onScreenReturned();

        assertEquals(1, opened);
        assertFalse(music.attach(new Shown()));
        assertEquals(2, cards.size());
        assertTrue(cards.get(0).ended);
        assertFalse(cards.get(1).ended);
    }

    @Test public void aSessionThatMirrorsGetsNoMusicScreenAtTheReturn() {
        music.onSessionOpened("Phone");
        music.onSoundOpened();
        music.onPictures();

        music.onScreenReturned();

        assertEquals(0, opened);
    }

    /** Back on the screen: the card. */
    @Test public void aScreenTheViewerClosedIsLeftForTheCard() {
        Shown screen = playing();

        assertTrue(music.onScreenHidden(screen, true, false));
        music.onSoundClosed();
        music.onSoundOpened();
        runLater();

        assertEquals(1, opened);
        assertEquals(1, cards.size());
        assertFalse(music.attach(new Shown()));
    }

    /** Home on the screen: the card, which the track goes to from then on. */
    @Test public void aScreenTheViewerWentElsewhereFromIsLeftForTheCard() {
        Shown screen = playing();
        music.onViewerKey(KeyEvent.KEYCODE_DPAD_CENTER);

        assertTrue(music.onScreenHidden(screen, false, true));
        music.onTrackInfo(new TrackInfo("Next", "", ""));
        music.onSoundClosed();
        music.onSoundOpened();
        runLater();

        assertEquals(1, opened);
        assertEquals("the screen heard of the silence only", 1, screen.changes);
        assertEquals(1, cards.get(0).changes);
        assertEquals("the card says the silence", List.of(true), silences);
    }

    /**
     * The settings panel of a television opened over the music and closed again: the
     * system said that the viewer brought something else to the front, and the screen was
     * never hidden. That word was kept, and the television put to sleep afterwards closed
     * the screen for the rest of the session as one its viewer had left.
     */
    @Test public void aScreenThatWasOnlyCoveredAndIsInFrontAgainWasNotLeft() {
        Shown screen = playing();
        ViewerElsewhere viewer = new ViewerElsewhere();
        viewer.onLeaveHint();
        viewer.onBeforeViewer();

        assertFalse("the television goes to sleep",
                music.onScreenHidden(screen, false, viewer.wentElsewhere()));
        music.onTrackInfo(new TrackInfo("Next", "", ""));

        assertEquals(1, screen.changes);
        assertFalse(screen.ended);
    }

    /** What came over the screen went, and then the viewer does go elsewhere. */
    @Test public void aScreenLeftAfterItWasOnlyCoveredIsLeft() {
        Shown screen = playing();
        ViewerElsewhere viewer = new ViewerElsewhere();
        viewer.onLeaveHint();
        viewer.onBeforeViewer();
        viewer.onLeaveHint();

        assertTrue(music.onScreenHidden(screen, false, viewer.wentElsewhere()));
        music.onSoundClosed();
        music.onSoundOpened();
        runLater();

        assertEquals(1, opened);
        assertEquals(1, cards.size());
    }

    /**
     * A photo of the same phone over its music, and Home on the photo: the music screen
     * hidden under it heard of no viewer leaving, and came back in front of where the
     * viewer went with the next sound.
     */
    @Test public void aMusicScreenUnderWhatTheViewerLeftWithHomeIsLeftForTheCard() {
        Shown screen = playing();
        music.onArtwork("cover");
        music.onViewerKey(KeyEvent.KEYCODE_DPAD_CENTER);
        music.onMediaShowing(true);
        assertFalse(music.onScreenHidden(screen, false, false));

        music.onViewerWentElsewhere(false);

        assertTrue("the screen closes", screen.ended);
        assertTrue("no card over the photo", cards.isEmpty());
        assertEquals("the card will say the silence", List.of(true), silences);
        music.onMediaShowing(false);
        assertEquals("the card comes when the photo goes", 1, cards.size());
        music.onSoundClosed();
        music.onSoundOpened();
        runLater();
        music.onScreenReturned();
        assertEquals("the screen does not come again", 1, opened);
        assertFalse(music.attach(new Shown()));
        assertNull("its cover is kept for the card", music.forgetUnseenArtwork());
    }

    /** Music that started under the photo: its card comes once the photo goes. */
    @Test public void aMusicScreenDueUnderWhatTheViewerLeftWithHomeComesAsTheCard() {
        photoShown = true;
        music.onMediaShowing(true);
        music.onSessionOpened("Phone");
        music.onSoundOpened();
        runLater();

        music.onViewerWentElsewhere(false);
        photoShown = false;
        music.onMediaShowing(false);

        assertEquals(0, opened);
        assertEquals(1, cards.size());
    }

    /**
     * The music screen that opens itself over the words of a video that failed outside its
     * session: Android tells the media screen under it that its viewer went elsewhere, as it
     * does for any screen opened over it, and the media screen says so. Taken for left, the
     * music screen closed within a second and the sound played on without it until the end
     * of the session.
     */
    @Test public void theMusicScreenThatCameOverWhatItsViewerLeftIsLeftByNobody() {
        Shown screen = playing();

        music.onViewerWentElsewhere(false);

        assertFalse("the music screen in front was left by nobody", screen.ended);
        music.onSoundClosed();
        music.onSoundOpened();
        runLater();
        assertFalse("it stays the screen of the session", screen.ended);
        assertEquals(1, opened);
        assertNull("its cover may still be shown", music.forgetUnseenArtwork());
    }

    /** The same while the music screen asked for is on its way and not attached yet. */
    @Test public void theMusicScreenOnItsWayOverWhatItsViewerLeftIsLeftByNobody() {
        music.onSessionOpened("Phone");
        music.onSoundOpened();
        runLater();

        music.onViewerWentElsewhere(false);

        assertTrue("it attaches when it is up", music.attach(new Shown()));
    }

    /**
     * Home on the screen kept after a clip leaves the music screen under it, though Android has
     * not stopped it yet: it ends, and one asked for and not up yet does not attach.
     */
    @Test public void underAKeptClipHomeLeavesTheMusicScreenUpOrOnItsWay() {
        Shown screen = playing();
        music.onScreenLent();

        music.onViewerWentElsewhere(true);

        assertTrue(screen.ended);
        music.onSessionOpened("Phone");
        music.onSoundOpened();
        runLater();
        music.onScreenLent();
        music.onViewerWentElsewhere(true);
        assertFalse(music.attach(new Shown()));
    }

    /**
     * A music screen hidden, by a device that slept, and seen again: it is in front, and the
     * word of a screen it came over leaves it the screen of the music.
     */
    @Test public void aMusicScreenSeenAgainIsLeftByNobodyWhenItComesOverAnother() {
        Shown screen = playing();
        assertFalse(music.onScreenHidden(screen, false, false));
        music.onScreenSeen(new Shown());
        music.onScreenSeen(screen);

        music.onViewerWentElsewhere(false);

        assertFalse(screen.ended);
    }

    /** What hid the screen of the last session hides nothing of the next one. */
    @Test public void theMusicScreenOfTheNextSessionIsNotHiddenByTheLastOne() {
        Shown last = playing();
        assertFalse(music.onScreenHidden(last, false, false));
        music.onSessionClosed();
        Shown screen = playing();

        music.onViewerWentElsewhere(false);

        assertFalse(screen.ended);
    }

    /** Seen again is said of the music screen only: another screen hides it still. */
    @Test public void anotherScreenSeenLeavesTheMusicScreenHidden() {
        Shown screen = playing();
        assertFalse(music.onScreenHidden(screen, false, false));
        music.onScreenSeen(new Shown());

        music.onViewerWentElsewhere(false);

        assertTrue(screen.ended);
    }

    /** The next session has its music screen as before. */
    @Test public void theNextSessionGetsItsScreenAfterHomeOnWhatCoveredTheLastOne() {
        Shown screen = playing();
        assertFalse(music.onScreenHidden(screen, false, false));
        music.onViewerWentElsewhere(false);
        music.onSessionClosed();

        music.onSessionOpened("Phone");
        music.onSoundOpened();
        runLater();

        assertEquals(2, opened);
    }

    @Test public void aScreenThatIsNotTheOneOfTheMusicHasNothingToWaitFor() {
        Shown screen = playing();
        music.onSessionClosed();

        assertTrue(music.onScreenHidden(screen, false, false));
        assertTrue(music.onScreenHidden(new Shown(), false, false));
    }

    @Test public void theNextSessionGetsItsScreenAfterAViewerLeftTheLastOne() {
        Shown screen = playing();
        music.detach(screen, true);
        music.onSessionClosed();

        music.onSessionOpened("Phone");
        music.onSoundOpened();
        runLater();

        assertEquals(2, opened);
    }

    @Test public void aScreenThatWasLetGoMayReportItsOwnEndWithoutEffect() {
        Shown screen = playing();
        music.onSessionClosed();
        music.onSessionOpened("Phone");

        music.detach(screen, true);
        music.onSoundOpened();
        runLater();

        assertEquals(2, opened);
    }

    @Test public void theScreenShowsWhatTheSenderSaysOfItsTrack() {
        Shown screen = playing();

        music.onTrackInfo(new TrackInfo("Title", "Artist", "Album"));
        music.onArtwork("cover");

        assertEquals(2, screen.changes);
        assertEquals("Title", music.track().title);
        assertEquals("cover", music.artwork());
        assertEquals("Phone", music.senderName());
    }

    /** A screen that notes the cover it would draw each time it is told of a change. */
    private final class CoverDrawn implements NowPlaying.Screen {
        final List<String> drawn = new ArrayList<>();

        @Override public void onTrackChanged() { drawn.add(music.artwork()); }
        @Override public void onMusicEnded() {}
    }

    /** The music on its screen, with its cover drawn. */
    private CoverDrawn coverOnScreen() {
        music.onSessionOpened("Phone");
        music.onSoundOpened();
        runLater();
        CoverDrawn screen = new CoverDrawn();
        assertTrue(music.attach(screen));
        music.onArtwork("cover of the album");
        return screen;
    }

    /**
     * Before each clip of its track an iPhone said "no cover", then sent the cover of the clip
     * 31 to 158 ms later: the cards hid the cover and showed the note in between, fifteen
     * times at the trial of 18 November 2026. The cover drawn stays until the next one.
     */
    @Test public void noCoverThenACoverSoonAfterNeverLeavesTheScreenWithoutOne() {
        CoverDrawn screen = coverOnScreen();

        music.onArtwork(null);
        assertEquals(1, later.size());
        assertEquals(SaidTrack.NO_COVER_KEPT_MS, later.get(0).delayMs);
        music.onArtwork("cover of the clip");
        runLater();

        assertFalse("drawn " + screen.drawn, screen.drawn.contains(null));
        assertEquals("cover of the clip", music.artwork());
    }

    /** "No cover" and nothing after it: the cover goes a moment later, and the screen hears. */
    @Test public void noCoverAloneTakesTheCoverAwayAMomentLater() {
        CoverDrawn screen = coverOnScreen();

        music.onArtwork(null);
        assertEquals("cover of the album", music.artwork());
        runLater();

        assertNull(music.artwork());
        assertNull(screen.drawn.get(screen.drawn.size() - 1));
    }

    /** The session that ends meanwhile leaves nothing waiting for the next one. */
    @Test public void noCoverLeavesNothingWaitingForTheNextSession() {
        coverOnScreen();
        music.onArtwork(null);

        music.onSessionClosed();
        music.onSessionOpened("Other phone");
        music.onArtwork("its cover");
        runLater();

        assertEquals("its cover", music.artwork());
    }

    /**
     * Nor anything for a card of the next session laid before that moment is over, which
     * hears nothing of it: the "no cover" of the session before has no cover to take away.
     */
    @Test public void noCoverOfTheSessionBeforeTellsTheCardOfTheNextNothing() {
        coverOnScreen();
        music.onArtwork(null);
        music.onSessionClosed();
        music.onSessionOpened("Other phone");
        music.onSoundOpened();
        music.onViewerWentElsewhere(false);
        assertEquals(1, cards.size());
        int told = cards.get(0).changes;

        runLater();

        assertEquals(told, cards.get(0).changes);
    }

    @Test public void theTrackSaidBeforeTheScreenIsUpIsThereWhenItComes() {
        music.onSessionOpened("Phone");
        music.onSoundOpened();
        music.onTrackInfo(new TrackInfo("Title", "", ""));
        runLater();

        assertTrue(music.attach(new Shown()));
        assertEquals("Title", music.track().title);
    }

    @Test public void nothingOfATrackOutlivesItsSession() {
        playing();
        music.onTrackInfo(new TrackInfo("Title", "Artist", "Album"));
        music.onArtwork("cover");
        music.onProgress(new TrackProgress(5_000, 60_000, 0), 0);

        music.onSessionClosed();
        music.onSessionOpened("Other phone");

        assertTrue(music.track().isEmpty());
        assertNull(music.artwork());
        assertEquals(-1, music.positionMs());
        assertEquals("Other phone", music.senderName());
    }

    /**
     * A device short of memory gets the cover back when it is of no use: the screen of
     * the music will not open again in this session.
     */
    @Test public void theCoverNoScreenWillShowIsLetGo() {
        music.onSessionOpened("Mac");
        music.onArtwork("cover");
        music.onPictures();
        assertEquals("cover", music.forgetUnseenArtwork());
        assertNull(music.artwork());
        assertNull("it is let go once", music.forgetUnseenArtwork());

        music.onSessionOpened("Phone");
        music.onSoundOpened();
        runLater();
        Shown screen = new Shown();
        music.attach(screen);
        music.onArtwork("cover");
        music.onPictures();
        assertEquals("cover", music.forgetUnseenArtwork());
        // The cover of the next track is kept as before.
        music.onArtwork("next");
        assertEquals("next", music.artwork());
    }

    @Test public void theCoverAScreenShowsOrMayStillShowIsKept() {
        assertNull(music.forgetUnseenArtwork());
        music.onSessionOpened("Phone");
        music.onArtwork("cover");
        // No screen yet: the sound has not been open for long enough.
        music.onSoundOpened();
        assertNull(music.forgetUnseenArtwork());
        runLater();
        Shown screen = new Shown();
        music.attach(screen);
        assertNull(music.forgetUnseenArtwork());
        // Hidden by a television that sleeps, not left: it shows the cover when seen again.
        assertFalse(music.onScreenHidden(screen, false, false));
        assertNull(music.forgetUnseenArtwork());
        assertEquals("cover", music.artwork());
    }

    @Test public void aTrackToldOutsideASessionIsNotKept() {
        music.onTrackInfo(new TrackInfo("Title", "", ""));
        music.onArtwork("cover");
        music.onProgress(new TrackProgress(5_000, 60_000, 0), 0);

        assertTrue(music.track().isEmpty());
        assertNull(music.artwork());
        assertEquals(-1, music.positionMs());
    }

    @Test public void thePositionRunsWhileTheSoundPlaysAndStopsAtTheEnd() {
        playing();
        heard(1000, 10);
        music.onProgress(new TrackProgress(5000, 60000, 0, 1000, 1000), 10 * SECOND_NS);
        heard(3000, 12);
        music.tick(12 * SECOND_NS, true);
        assertEquals(7000, music.positionMs());
        assertEquals(60000, music.durationMs());
        heard(491000, 500);
        music.tick(500 * SECOND_NS, true);
        assertEquals(60000, music.positionMs());
    }

    @Test public void thePositionStandsStillWhileTheOutputDoesNotAdvance() {
        playing();
        heard(1000, 10);
        music.onProgress(new TrackProgress(5000, 60000, 0, 1000, 1000), 10 * SECOND_NS);
        heard(3000, 12);
        music.tick(12 * SECOND_NS, true);
        music.tick(40 * SECOND_NS, true);
        assertEquals(7000, music.positionMs());
        heard(4000, 41);
        music.tick(41 * SECOND_NS, false);
        assertEquals(8000, music.positionMs());
    }

    @Test public void thePositionStandsStillWhileTheSoundIsOnItsWay() {
        playing();
        heard(1000, 10);
        music.onProgress(new TrackProgress(5000, 60000, 0, 1000, 1000), 10 * SECOND_NS);
        music.onScreenLent();
        music.onSoundClosed();
        outputPosition = null;
        music.tick(11 * SECOND_NS, true);
        music.tick(30 * SECOND_NS, true);
        assertEquals(5000, music.positionMs());
    }

    @Test public void aSenderPauseOrStopFreezesTheCurrentPositionDespiteArrivingSound() {
        for (TrackPlaybackState state : new TrackPlaybackState[] {
                TrackPlaybackState.PAUSED, TrackPlaybackState.STOPPED}) {
            playing();
            heard(1000, 10);
            music.onProgress(new TrackProgress(5000, 60000, 0, 1000, 1000), 10 * SECOND_NS);
            heard(2000, 11);
            music.tick(11 * SECOND_NS, true);
            heard(3000, 12);
            music.onPlaybackState(state, 12 * SECOND_NS);
            assertEquals(7000, music.positionMs());
            heard(8000, 17);
            music.tick(17 * SECOND_NS, true);
            music.onPlaybackState(state, 18 * SECOND_NS);
            heard(10000, 19);
            music.tick(19 * SECOND_NS, true);
            assertEquals(7000, music.positionMs());
            music.onSessionClosed();
        }
    }

    @Test public void aPlayingStateResumesWithoutAddingTheTimeSpentPaused() {
        playing();
        heard(1000, 10);
        music.onProgress(new TrackProgress(5000, 60000, 0, 1000, 1000), 10 * SECOND_NS);
        heard(3000, 12);
        music.onPlaybackState(TrackPlaybackState.PAUSED, 12 * SECOND_NS);
        heard(21000, 30);
        music.onPlaybackState(TrackPlaybackState.PLAYING, 30 * SECOND_NS);
        heard(22000, 31);
        music.tick(31 * SECOND_NS, true);
        assertEquals(8000, music.positionMs());
        heard(23000, 32);
        music.onPlaybackState(TrackPlaybackState.PLAYING, 32 * SECOND_NS);
        heard(24000, 33);
        music.tick(33 * SECOND_NS, true);
        assertEquals(10000, music.positionMs());
    }

    @Test public void newProgressDoesNotReleaseTheSendersPausedPosition() {
        playing();
        heard(1000, 10);
        music.onProgress(new TrackProgress(5000, 60000, 0, 1000, 1000), 10 * SECOND_NS);
        heard(3000, 12);
        music.onPlaybackState(TrackPlaybackState.STOPPED, 12 * SECOND_NS);
        music.onProgress(new TrackProgress(20000, 60000, 0, 21000, 1000), 30 * SECOND_NS);
        heard(22000, 31);
        music.tick(31 * SECOND_NS, true);
        assertEquals(7000, music.positionMs());
    }

    @Test public void aPauseOfAMirroredScreenDoesNotFreezeItsClock() {
        playing();
        heard(1000, 10);
        music.onProgress(new TrackProgress(5000, 60000, 0, 1000, 1000), 10 * SECOND_NS);
        music.onPictures();
        music.onPlaybackState(TrackPlaybackState.PAUSED, 12 * SECOND_NS);
        heard(4000, 13);
        music.tick(13 * SECOND_NS, true);
        assertEquals(8000, music.positionMs());
    }

    @Test public void aNewProgressStartsThePositionFromWhatItSays() {
        playing();
        heard(1000, 10);
        music.onProgress(new TrackProgress(5000, 60000, 0, 1000, 1000), 10 * SECOND_NS);
        heard(11000, 20);
        music.tick(20 * SECOND_NS, true);
        music.onProgress(new TrackProgress(30000, 90000, 0, 11000, 1000), 20 * SECOND_NS);
        heard(12000, 21);
        music.tick(21 * SECOND_NS, true);
        assertEquals(31000, music.positionMs());
        assertEquals(90000, music.durationMs());
    }

    @Test public void aClipHeardAloneReportsItsPositionWithoutReleasingThePausedMusic() {
        playing();
        heard(1000, 10);
        music.onProgress(new TrackProgress(5000, 60000, 0, 1000, 1000), 10 * SECOND_NS);
        music.onPlaybackState(TrackPlaybackState.PAUSED, 10 * SECOND_NS);
        music.onScreenLent();
        music.onSoundClosed();
        music.onClipUnseen(true);
        outputPosition = null;

        music.onProgress(new TrackProgress(20000, 90000, 20 * SECOND_NS), 20 * SECOND_NS);
        assertEquals(20000, music.positionMs());
        music.onProgress(new TrackProgress(21000, 90000, 21 * SECOND_NS), 21 * SECOND_NS);
        assertEquals(21000, music.positionMs());
        assertEquals(90000, music.durationMs());

        music.onClipUnseen(false);
        music.onScreenReturned();
        heard(9000, 23);
        music.onProgress(new TrackProgress(30000, 60000, 0, 9000, 1000), 23 * SECOND_NS);
        heard(10000, 24);
        music.tick(24 * SECOND_NS, true);
        assertEquals("the clip did not release the old stream's pause", 21000, music.positionMs());

        music.onSoundOpened();
        music.onProgress(new TrackProgress(30000, 60000, 0, 10000, 1000), 25 * SECOND_NS);
        heard(11000, 26);
        music.tick(26 * SECOND_NS, true);
        assertEquals("the new stream plays without inheriting the old pause", 31000,
                music.positionMs());
    }

    @Test public void playPauseTurnsTheSoundOfThisDeviceOffAndOn() {
        Shown screen = playing();

        music.onViewerKey(KeyEvent.KEYCODE_DPAD_CENTER);
        assertTrue(music.silenced());
        music.onViewerKey(KeyEvent.KEYCODE_DPAD_CENTER);

        assertEquals(List.of(true, false), silences);
        assertFalse(music.silenced());
        assertEquals(2, screen.changes);
    }

    @Test public void aSilenceDoesNotOutliveItsSession() {
        playing();
        music.onViewerKey(KeyEvent.KEYCODE_DPAD_CENTER);

        music.onSessionClosed();

        assertEquals(List.of(true, false), silences);
        assertFalse(music.silenced());
    }

    /**
     * No card, for want of the permission: nothing would say that the sound is off, and no
     * key would turn it back on.
     */
    @Test public void aViewerWhoLeavesWithTheSoundOffHearsItAgainWithoutACard() {
        overOtherApps = false;
        Shown screen = playing();
        music.onViewerKey(KeyEvent.KEYCODE_DPAD_CENTER);

        music.detach(screen, true);

        assertEquals(List.of(true, false), silences);
        assertFalse(music.silenced());
    }

    @Test public void theMirrorScreenThatTakesOverIsHeard() {
        playing();
        music.onViewerKey(KeyEvent.KEYCODE_DPAD_CENTER);

        music.onPictures();

        assertEquals(List.of(true, false), silences);
    }

    /**
     * Without the permission, a sound silenced on the screen, a photo over it, and Home on
     * the photo: the card that would say the silence never comes, and the sound is heard
     * again once the photo is gone. It stayed silent until the end of the session, with no
     * key to end the silence.
     */
    @Test public void aSilenceForACardThatCannotBeLaidEndsWhenItIsDue() {
        overOtherApps = false;
        Shown screen = playing();
        music.onViewerKey(KeyEvent.KEYCODE_DPAD_CENTER);
        music.onMediaShowing(true);
        assertFalse(music.onScreenHidden(screen, false, false));
        music.onViewerWentElsewhere(false);
        assertEquals("kept while the photo shows", List.of(true), silences);

        music.onMediaShowing(false);

        assertTrue(cards.isEmpty());
        assertEquals(List.of(true, false), silences);
        assertFalse(music.silenced());
    }

    /** The same when the permission is taken away while the card is hidden (test t1b). */
    @Test public void aSilenceUnderAHiddenCardEndsWhenTheCardCannotComeBack() {
        inCard();
        music.onViewerKey(KeyEvent.KEYCODE_DPAD_CENTER);
        music.onMediaShowing(true);
        overOtherApps = false;

        music.onMediaShowing(false);

        assertEquals(1, cards.size());
        assertEquals(List.of(true, false), silences);
    }

    /**
     * The music screen silenced, then the video of its sender over it, and Home on the
     * video: the card comes back once the screen is given back, and says the silence then.
     */
    @Test public void aSilenceStaysUnderTheVideoOfTheSenderForTheCardThatComesAfter() {
        Shown screen = playing();
        music.onViewerKey(KeyEvent.KEYCODE_DPAD_CENTER);
        music.onScreenLent();
        assertFalse(music.onScreenHidden(screen, false, false));

        music.onViewerWentElsewhere(false);
        assertEquals(List.of(true), silences);
        music.onScreenReturned();

        assertEquals(1, cards.size());
        assertTrue(music.silenced());
    }

    /** Without the permission, Home on what covers a silenced screen: the sound is heard. */
    @Test public void aSilenceEndsWithHomeOnWhatCoversTheScreenWhenNoCardCanBeLaid() {
        overOtherApps = false;
        Shown screen = playing();
        music.onViewerKey(KeyEvent.KEYCODE_DPAD_CENTER);
        assertFalse(music.onScreenHidden(screen, false, false));

        music.onViewerWentElsewhere(false);

        assertTrue(screen.ended);
        assertEquals(List.of(true, false), silences);
    }

    @Test public void aKeyPressedWhileNoScreenIsUpSilencesNothing() {
        music.onSessionOpened("Phone");
        music.onSoundOpened();

        music.onViewerKey(KeyEvent.KEYCODE_DPAD_CENTER);

        assertEquals(List.of(), silences);
    }

    /**
     * The home screen of the app came in front between two sounds of a session whose music
     * was in its card: the next sound brings its screen over the home screen, where no card
     * is laid. It played with nothing to show it.
     */
    @Test public void theNextSoundBringsItsScreenOverTheHomeScreenOpenedBetweenTwoSounds() {
        Shown card = inCard();
        music.onSoundClosed();
        runLater();
        assertTrue(card.ended);
        assertFalse(music.onAppOpened());

        music.onSoundOpened();
        runLater();

        assertEquals(2, opened);
        assertEquals("no card over the home screen", 1, cards.size());
        assertTrue(music.attach(new Shown()));
    }

    /** The same within the moment the card outlives a sound. */
    @Test public void theNextSoundBringsItsScreenOverTheHomeScreenOpenedWithinTheMoment() {
        Shown card = inCard();
        music.onSoundClosed();
        assertFalse(music.onAppOpened());
        assertTrue(card.ended);

        music.onSoundOpened();
        runLater();

        assertEquals(2, opened);
        assertEquals(1, cards.size());
        assertTrue(music.attach(new Shown()));
    }

    /** Under a photo the music keeps waiting, the home screen in front or not. */
    @Test public void theHomeScreenInFrontBringsNoScreenOverAPhoto() {
        Shown card = inCard();
        music.onSoundClosed();
        runLater();
        assertTrue(card.ended);
        assertFalse(music.onAppOpened());
        photoShown = true;

        music.onSoundOpened();
        runLater();

        assertEquals(1, opened);
        assertEquals(1, cards.size());
    }

    /** Nor over the video of the sender, which has the screen of the session. */
    @Test public void theHomeScreenInFrontBringsNoScreenOverTheVideoOfTheSender() {
        Shown card = inCard();
        music.onSoundClosed();
        runLater();
        assertTrue(card.ended);
        assertFalse(music.onAppOpened());
        music.onScreenLent();

        music.onSoundOpened();
        runLater();

        assertEquals(1, opened);
        assertEquals(1, cards.size());
    }

    // ---- The video of the sender over its music, heard alone once the viewer went elsewhere ----

    /**
     * The music on its screen, and the video of its sender over it, which closed its sound
     * under it, as an iPhone does for the clip of its track (18 November 2026).
     */
    private Shown clipOverTheMusic() {
        Shown screen = playing();
        music.onScreenLent();
        music.onMediaShowing(true);
        assertFalse(music.onScreenHidden(screen, false, false));
        music.onSoundClosed();
        runLater();
        assertFalse("the screen waits under the video", screen.ended);
        return screen;
    }

    /** Home over that video: the music screen under it is left, and the video plays on unseen. */
    private Shown homeOverTheClip() {
        Shown screen = clipOverTheMusic();
        music.onViewerWentElsewhere(false);
        assertTrue("no card over the video yet", cards.isEmpty());
        music.onClipUnseen(true);
        assertTrue(screen.ended);
        assertEquals(1, cards.size());
        return cards.get(0);
    }

    @Test public void theCardIsLaidWhileTheVideoOfTheSenderPlaysOnUnseen() {
        Shown card = homeOverTheClip();

        assertFalse(card.ended);
        assertEquals("no screen asked for", 1, opened);
        assertFalse(music.attach(new Shown()));
    }

    /** The sender takes its video back, and opens its sound again 0.35 to 0.44 s later. */
    @Test public void theCardStaysWhenTheSenderGoesBackToItsCover() {
        Shown card = homeOverTheClip();

        music.onMediaShowing(false);
        music.onScreenReturned();
        music.onSoundOpened();
        runLater();
        runLater();

        assertEquals(1, cards.size());
        assertFalse(card.ended);
        assertEquals("the music screen does not come in front", 1, opened);
    }

    @Test public void theCardStaysWhicheverOfTheScreenAndItsReturnIsToldFirst() {
        Shown card = homeOverTheClip();

        music.onScreenReturned();
        music.onMediaShowing(false);
        music.onSoundOpened();
        runLater();
        runLater();

        assertEquals(1, cards.size());
        assertFalse(card.ended);
        assertEquals(1, opened);
    }

    @Test public void theCardGoesAMomentAfterAVideoThatEndedWithNoSoundAfterIt() {
        Shown card = homeOverTheClip();

        music.onMediaShowing(false);
        music.onScreenReturned();
        assertFalse(card.ended);
        runLater();

        assertTrue(card.ended);
        assertEquals(1, opened);
    }

    /**
     * Another video or a photo of the sender replaces the clip while the viewer is still
     * elsewhere: the card goes for it, and comes back after it.
     */
    @Test public void theCardGoesForWhatReplacesTheClipAndComesBackAfterIt() {
        Shown card = homeOverTheClip();

        music.onClipUnseen(false);

        assertTrue(card.ended);
        music.onMediaShowing(false);
        music.onScreenReturned();
        assertEquals(2, cards.size());
    }

    /**
     * The viewer opens the app again during the clip, which comes back on its screen, then
     * the sender goes back to its cover: the viewer, in the app, has the screen of the music,
     * as one who never left; no card over the launcher. It was sent to the launcher with the
     * card.
     */
    @Test public void aViewerBackInTheAppDuringTheClipHasTheMusicScreenAfterIt() {
        homeOverTheClip();
        photoShown = true;
        music.onClipUnseen(false);
        assertFalse(music.onAppOpened());
        // The home screen closes under the screen of the clip.
        music.onHomeLeft();

        photoShown = false;
        music.onMediaShowing(false);
        music.onScreenReturned();
        assertEquals("the music screen is asked for at once", 2, opened);
        Shown screen = new Shown();
        assertTrue(music.attach(screen));
        music.onSoundOpened();
        runLater();
        runLater();

        assertEquals("no card comes back over where the viewer is", 1, cards.size());
        assertEquals(2, opened);
        assertFalse("the sound opened: the screen stays", screen.ended);
    }

    /**
     * Back in the app during the clip, then Home before its screen came: the clip is heard
     * alone again, and the viewer, gone, has the card, then keeps it after the clip. The
     * music screen came in front of the launcher.
     */
    @Test public void aClipHeardAloneAgainAfterTheAppOpenedUnderItKeepsItsCardAfterIt() {
        homeOverTheClip();
        photoShown = true;
        music.onClipUnseen(false);
        assertFalse(music.onAppOpened());
        music.onHomeLeft();

        music.onClipUnseen(true);
        assertEquals(2, cards.size());
        Shown card = cards.get(1);
        photoShown = false;
        music.onMediaShowing(false);
        music.onScreenReturned();
        music.onSoundOpened();
        runLater();
        runLater();

        assertFalse(card.ended);
        assertEquals("no music screen in front of where the viewer went", 1, opened);
        assertEquals(2, cards.size());
    }

    /**
     * The app opened as the clip ends, before the screen is given back: no video is there
     * for its screen to follow, and the viewer is still the one who left. No music screen
     * comes for a sound that is closed. Held by neither half of the rule of the app opened
     * under the video: here the half
     * that says a video holds the screen.
     */
    @Test public void theAppOpenedAsTheClipEndsBringsNoMusicScreenAtTheReturn() {
        homeOverTheClip();
        music.onMediaShowing(false);
        assertFalse(music.onAppOpened());

        music.onScreenReturned();

        assertEquals(1, opened);
    }

    /**
     * A photo of another sender on screen as the app is opened: the screen of the session is
     * not lent to it, and the viewer who left the music still has its card after the photo.
     * The half of the same rule that says the screen is lent to the sender of the music.
     */
    @Test public void theAppOpenedOverAPhotoOfAnotherSenderLeavesTheCardOfTheMusicAfterIt() {
        inCard();
        photoShown = true;
        music.onMediaShowing(true);
        assertFalse(music.onAppOpened());
        music.onHomeLeft();

        photoShown = false;
        music.onMediaShowing(false);

        assertEquals(2, cards.size());
        assertFalse(cards.get(1).ended);
    }

    /** Back in the app, then no sound after the clip: its screen closes a moment later. */
    @Test public void theScreenDueAfterTheClipClosesAMomentLaterWithoutSound() {
        homeOverTheClip();
        photoShown = true;
        music.onClipUnseen(false);
        assertFalse(music.onAppOpened());
        music.onHomeLeft();

        photoShown = false;
        music.onMediaShowing(false);
        music.onScreenReturned();
        Shown screen = new Shown();
        assertTrue(music.attach(screen));
        runLater();

        assertTrue(screen.ended);
        assertEquals(1, cards.size());
    }

    /** The video came before the music screen opened: the music shows in its card all the same. */
    @Test public void aVideoThatStartedBeforeTheMusicScreenOpenedHasItsCardAllTheSame() {
        music.onSessionOpened("Phone");
        music.onSoundOpened();
        music.onScreenLent();
        music.onMediaShowing(true);
        music.onSoundClosed();
        runLater();
        assertEquals(0, opened);

        music.onViewerWentElsewhere(false);
        music.onClipUnseen(true);

        assertEquals(1, cards.size());
        assertEquals(0, opened);
    }

    /**
     * The music screen was asked for and not up yet when the clip came: the music hears
     * nothing of the viewer gone elsewhere, and the clip heard alone lays its card all the
     * same.
     */
    @Test public void aClipHeardAloneHasItsCardWhileTheMusicScreenWasStillOpening() {
        music.onSessionOpened("Phone");
        music.onSoundOpened();
        runLater();
        assertEquals(1, opened);
        music.onScreenLent();
        music.onMediaShowing(true);
        music.onSoundClosed();
        runLater();
        music.onViewerWentElsewhere(false);
        assertTrue(cards.isEmpty());

        music.onClipUnseen(true);

        assertEquals(1, cards.size());
        assertEquals(1, opened);
    }

    /** A silence the viewer laid on the music says nothing of the video: it is lifted. */
    @Test public void aSilenceOfTheViewerIsNotSaidOverAVideoHeardAlone() {
        Shown screen = playing();
        music.onViewerKey(KeyEvent.KEYCODE_DPAD_CENTER);
        assertTrue(music.silenced());
        music.onScreenLent();
        music.onMediaShowing(true);
        assertFalse(music.onScreenHidden(screen, false, false));
        music.onSoundClosed();
        music.onViewerWentElsewhere(false);

        music.onClipUnseen(true);

        assertFalse(music.silenced());
        assertEquals(List.of(true, false), silences);
    }

    /**
     * The video heard alone has its own keys, which pause it for its sender: the card takes
     * play/pause again once the video is over, and is told so.
     */
    @Test public void playPauseIsNotTheMusicsWhileAVideoIsHeardAlone() {
        assertTrue(music.takesPlayPause());
        Shown card = homeOverTheClip();
        assertFalse(music.takesPlayPause());
        int changes = card.changes;

        music.onMediaShowing(false);
        music.onScreenReturned();

        assertTrue(music.takesPlayPause());
        assertTrue(card.changes > changes);
    }

    @Test public void theCardIsToldOfItsKeysWhicheverOfTheScreenAndItsReturnIsToldFirst() {
        Shown card = homeOverTheClip();
        int changes = card.changes;

        music.onScreenReturned();
        music.onMediaShowing(false);

        assertTrue(music.takesPlayPause());
        assertTrue(card.changes > changes);
    }

    @Test public void nothingIsHeardAloneOutsideASessionOrOneThatMirrors() {
        music.onClipUnseen(true);
        assertTrue(cards.isEmpty());
        assertTrue(music.takesPlayPause());

        music.onSessionOpened("Mac");
        music.onPictures();
        music.onClipUnseen(true);
        assertTrue(cards.isEmpty());
    }

    @Test public void theEndOfTheSessionTakesTheCardOfAVideoHeardAloneAway() {
        Shown card = homeOverTheClip();

        music.onSessionClosed();

        assertTrue(card.ended);
        assertTrue(music.takesPlayPause());
    }

    /** A session whose viewer left its music screen for its card, nothing left to run. */
    private Shown inCard() {
        Shown screen = playing();
        assertTrue(music.onScreenHidden(screen, false, true));
        Shown card = cards.get(cards.size() - 1);
        assertFalse(card.ended);
        return card;
    }

    /** A session whose music screen is up, with nothing left to run later. */
    private Shown playing() {
        music.onSessionOpened("Phone");
        music.onSoundOpened();
        runLater();
        Shown screen = new Shown();
        assertTrue(music.attach(screen));
        return screen;
    }

    /**
     * Home on the screen kept after a clip, whether Android stopped the screen of
     * the music under it yet or not, then the app opened again during the clip: the viewer is back in the app, and has the screen of the
     * music at the return to the cover, with no card over where it is, as observed on
     * 19 November 2026.
     */
    @Test public void afterTheKeptClipTheAppOpenedAgainHasTheMusicScreenAtTheReturn() {
        for (boolean musicScreenStopped : new boolean[] {true, false}) {
            NowPlayingTest one = new NowPlayingTest();
            NowPlaying<String> music = one.music;
            Shown screen;
            if (musicScreenStopped) {
                screen = one.clipOverTheMusic();
            } else {
                screen = one.playing();
                music.onScreenLent();
                music.onMediaShowing(true);
                music.onSoundClosed();
                one.runLater();
            }
            String which = musicScreenStopped ? "stopped" : "not stopped yet";
            music.onViewerWentElsewhere(true);
            music.onViewerWentElsewhere(false);
            music.onClipUnseen(true);
            assertTrue(which, screen.ended);
            assertEquals(which, 1, one.cards.size());

            one.photoShown = true;
            music.onClipUnseen(false);
            assertFalse(which, music.onAppOpened());
            music.onHomeLeft();
            one.photoShown = false;
            music.onMediaShowing(false);
            music.onScreenReturned();

            assertEquals(which, 2, one.opened);
            assertTrue(which, music.attach(new Shown()));
            music.onSoundOpened();
            one.runLater();
            one.runLater();
            assertEquals(which, 1, one.cards.size());
            assertTrue(which, one.cards.get(0).ended);
        }
    }

    /**
     * The clip of the track played for its sound under a panel of the television laid over
     * the screen of the music, which Android never stopped: the clip over, that screen is not
     * asked for again, and does not come in front of the panel the viewer looks at.
     */
    @Test public void theScreenNeverHiddenIsNotAskedForAgainWhenTheClipIsOver() {
        Shown screen = playing();
        music.onScreenLent();
        music.onSoundClosed();
        runLater();
        assertFalse(screen.ended);
        assertEquals(1, opened);

        music.onScreenReturned();
        music.onSoundOpened();
        runLater();
        runLater();

        assertEquals("not asked for again", 1, opened);
        assertFalse(screen.ended);
        assertTrue(cards.isEmpty());
    }

    /** Hidden under the screen of the clip, it is asked for again when the clip is over. */
    @Test public void theScreenHiddenUnderTheClipIsAskedForAgain() {
        Shown screen = clipOverTheMusic();
        assertEquals(1, opened);

        music.onMediaShowing(false);
        music.onScreenReturned();

        assertEquals(2, opened);
        assertFalse(screen.ended);
    }

    // ---- The card the viewer hid ----

    /**
     * The viewer hid the card over the launcher: it goes, and the music plays on with nothing
     * laid over the apps.
     */
    @Test public void theCardTheViewerHidGoesAndTheMusicPlaysOn() {
        Shown card = inCard();
        int screens = opened;

        music.onViewerHidTheCard();

        assertTrue(card.ended);
        assertEquals("no screen instead", screens, opened);
        assertEquals(1, cards.size());
        assertTrue(music.soundOpen());
    }

    @Test public void aHiddenCardStaysAwayAtTheNextTrack() {
        inCard();
        music.onViewerHidTheCard();

        music.onTrackInfo(new TrackInfo("Next", "Artist", "Album"));
        music.onSoundClosed();
        music.onSoundOpened();
        runLater();

        assertEquals(1, cards.size());
    }

    /** Nor after a pairing code or the card of a failure, which a card laid gives way to. */
    @Test public void aHiddenCardStaysAwayAfterAnotherCard() {
        inCard();
        music.onViewerHidTheCard();

        music.onOtherCard(true);
        music.onOtherCard(false);

        assertEquals(1, cards.size());
    }

    /**
     * A silence only the card said is heard again as it goes: nothing would say it any more.
     * Kept, it lasted until the end of the session (tests t1 and t1b, 17 November 2026).
     */
    @Test public void aSilenceTheHiddenCardSaidIsHeardAgain() {
        inCard();
        music.onViewerKey(KeyEvent.KEYCODE_DPAD_CENTER);
        assertEquals(List.of(true), silences);

        music.onViewerHidTheCard();

        assertEquals(List.of(true, false), silences);
        assertFalse(music.silenced());
    }

    /** With no card nor screen, play/pause has nothing to say a silence: it does nothing. */
    @Test public void playPauseTurnsNothingWhileTheCardIsHidden() {
        inCard();
        music.onViewerHidTheCard();

        music.onViewerKey(KeyEvent.KEYCODE_DPAD_CENTER);

        assertTrue(silences.isEmpty());
    }

    /** MoonCast opened again: the screen of the music, then its card again after Home. */
    @Test public void openingTheAppBringsTheScreenAndHomeLaysTheCardAgain() {
        inCard();
        music.onViewerHidTheCard();
        int screens = opened;

        assertTrue(music.onAppOpened());
        assertEquals(screens + 1, opened);
        Shown screen = new Shown();
        assertTrue(music.attach(screen));
        assertTrue(music.onScreenHidden(screen, false, true));

        assertEquals(2, cards.size());
        assertFalse(cards.get(1).ended);
    }

    /** The same when the home screen of the app comes up instead of the screen of the music. */
    @Test public void theHomeScreenOfTheAppLeftLaysTheCardAgain() {
        inCard();
        music.onViewerHidTheCard();
        music.onSoundClosed();

        assertFalse(music.onAppOpened());
        music.onHomeLeft();

        assertEquals(2, cards.size());
    }

    @Test public void aNewSessionLaysItsCardAgain() {
        inCard();
        music.onViewerHidTheCard();

        inCard();

        assertEquals(2, cards.size());
        assertFalse(cards.get(1).ended);
    }

    /** Asked with no card laid, as with the screen of the music up, it hides nothing. */
    @Test public void hidingWithNoCardLaidChangesNothing() {
        Shown screen = playing();

        music.onViewerHidTheCard();
        assertTrue(music.onScreenHidden(screen, false, true));

        assertEquals(1, cards.size());
        assertFalse(cards.get(0).ended);
    }

    /**
     * Something else begins: the sound
     * of the session closed, for longer than the screen outlives it, and opens again.
     */
    @Test public void aSoundThatClosedAndOpensAgainLaysTheCardAgain() {
        inCard();
        music.onViewerHidTheCard();
        music.onSoundClosed();
        assertEquals(NowPlaying.CLOSE_DELAY_MS, later.get(0).delayMs);
        runLater();

        music.onSoundOpened();
        runLater();

        assertEquals(2, cards.size());
        assertFalse(cards.get(1).ended);
    }

    /** Opened again at once, as between two tracks, it is the same music: still hidden. */
    @Test public void aSoundThatOpensAgainAtOnceKeepsItHidden() {
        inCard();
        music.onViewerHidTheCard();

        music.onSoundClosed();
        music.onSoundOpened();
        runLater();
        runLater();

        assertEquals(1, cards.size());
    }

    /** A video of the sender that took the screen begins something else: the card is back after it. */
    @Test public void aVideoThatTookTheScreenLaysTheCardAgainAfterIt() {
        inCard();
        music.onViewerHidTheCard();

        music.onScreenLent();
        assertEquals(1, cards.size());
        music.onScreenReturned();

        assertEquals(2, cards.size());
        assertFalse(cards.get(1).ended);
    }

    /**
     * The card of a clip heard alone is not hidden: MoonCast opened again did not bring the
     * video back to its screen on a Philips television, and a clip hidden would
     * play on with no way back to it.
     */
    @Test public void theCardOfAClipHeardAloneIsNotHidden() {
        Shown card = homeOverTheClip();

        music.onViewerHidTheCard();

        assertFalse(card.ended);
        assertEquals(1, cards.size());
    }

    /** Runs what was asked for later, as if each delay had gone by. */
    private void runLater() {
        List<Later> due = new ArrayList<>(later);
        later.clear();
        for (Later one : due) one.task.run();
    }
}
