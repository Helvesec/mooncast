package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.airplay.ReceiverLog;

/**
 * What the host does of the screen and the sound of a session while a video or a photo of
 * its own sender covers it, and when it gives them back.
 */
public class ScreenLoanTest {
    private static final class FakeScreen implements ReceiverService.Screen {
        int ended;

        @Override public void onPictureSize(int width, int height) {}

        @Override public void onSessionEnded() {
            ended++;
        }
    }

    private final List<String> did = new ArrayList<>();
    private final SessionScreen screens = new SessionScreen();
    private final ScreenLoan loan = new ScreenLoan(new ScreenLoan.Host() {
        @Override public void hidePictures(boolean hidden) {
            did.add(hidden ? "pictures hidden" : "pictures shown");
        }

        @Override public void silenceSound(boolean silenced) {
            did.add(silenced ? "sound silenced" : "sound heard");
        }

        @Override public void openMirrorScreen() {
            did.add("mirror screen asked");
        }

        @Override public void lendMusicScreen() {
            did.add("music screen lent");
        }

        @Override public void returnMusicScreen() {
            did.add("music screen asked");
        }

        @Override public void endCoveredSession() {
            did.add("session ended");
        }

        @Override public boolean sessionOver() {
            return over;
        }
    }, screens, ReceiverLog.NONE);
    private final FakeScreen mirror = new FakeScreen();
    /** The number of the last cover the core told. */
    private long covers;
    /** The receiver core began to end the session. */
    private boolean over;

    /** A session whose mirror screen is up, as when an iPhone mirrors. */
    private void mirroring() {
        loan.onSessionChanged();
        screens.onSessionOpened();
        screens.onPictureSize(498, 1080);
        assertTrue(screens.attach(mirror));
    }

    /** The video of the sender of the session comes: covered first, then its screen opens. */
    private void videoOver() {
        loan.onCovered(true, ++covers);
        loan.onMediaShowing(true);
        // The media screen is in front: the mirror screen is no longer visible.
        assertTrue("the mirror screen waits under the video", screens.staysUnder(mirror));
        did.clear();
    }

    @Test public void aVideoOfItsSenderHidesThePicturesAndSilencesTheSoundOfTheSession() {
        mirroring();

        loan.onCovered(true, ++covers);

        assertEquals(List.of("sound silenced", "pictures hidden"), did);
        assertTrue(loan.lent());
        // Its screen is not left: the session does not end with it.
        loan.onMediaShowing(true);
        assertTrue(screens.staysUnder(mirror));
        assertEquals(0, mirror.ended);
        assertEquals(2, did.size());
    }

    @Test public void aPhotoOfItsSenderHidesThePicturesAndLeavesTheSound() {
        mirroring();

        loan.onCovered(false, ++covers);

        assertEquals(List.of("pictures hidden"), did);
        // A video after the photo takes the sound as well; a photo after it gives it back.
        loan.onCovered(true, ++covers);
        loan.onCovered(false, ++covers);
        assertEquals(List.of("pictures hidden", "sound silenced", "sound heard"), did);
    }

    @Test public void theEndOfAVideoHeardAfterItIsPlayedAgainGivesNothingBack() {
        mirroring();
        videoOver();
        long ended = covers;

        // The video ends and is played again at once: the core covers the session anew,
        // and the end of the first cover comes after.
        loan.onCovered(true, ++covers);
        loan.onUncovered(ended);

        assertEquals("the sound of the session stays silent under the video", List.of(), did);
        assertTrue(loan.lent());
        loan.onMediaShowing(false);
        loan.onUncovered(covers);
        assertEquals(List.of("sound heard", "pictures shown", "mirror screen asked"), did);
    }

    @Test public void theScreenAndTheSoundReturnWhenTheVideoIsOverAndItsScreenClosed() {
        mirroring();
        videoOver();

        // Stopped by its sender: the media screen closes, then the core gives back.
        loan.onMediaShowing(false);
        assertEquals("not before the core says so", List.of(), did);
        loan.onUncovered(covers);

        assertEquals(List.of("sound heard", "pictures shown", "mirror screen asked"), did);
        assertFalse(loan.lent());
    }

    @Test public void theOrderOfTheTwoEndsDoesNotMatter() {
        mirroring();
        videoOver();

        // Ended by itself: the core hears it before the media screen is told to close.
        loan.onUncovered(covers);
        assertEquals("the sound is the session's at once", List.of("sound heard"), did);
        assertTrue("its pictures wait for the media screen to close", loan.lent());
        loan.onMediaShowing(false);

        assertEquals(List.of("sound heard", "pictures shown", "mirror screen asked"), did);
    }

    @Test public void theMirrorScreenThatIsBackInFrontIsNotAskedForAgain() {
        mirroring();
        videoOver();

        // The viewer closed the video with Back: the mirror screen is visible again
        // before the media screen is gone and before the core has ended the video.
        screens.onVisible(mirror);
        loan.onMediaShowing(false);
        loan.onUncovered(covers);

        assertEquals(List.of("sound heard", "pictures shown"), did);
    }

    @Test public void aScreenIsOpenedAtTheReturnForPicturesThatCameUnderTheVideo() {
        loan.onSessionChanged();
        screens.onSessionOpened();
        // The video came before the first picture of the session: no mirror screen yet.
        loan.onCovered(true, ++covers);
        loan.onMediaShowing(true);
        assertFalse("no screen is opened over the video", screens.onPictureSize(498, 1080));
        did.clear();

        loan.onMediaShowing(false);
        loan.onUncovered(covers);

        assertEquals(List.of("sound heard", "pictures shown", "mirror screen asked"), did);
        // Asked once: the size the decoder states next does not ask again.
        assertFalse(screens.onPictureSize(498, 1080));
    }

    /** A phone that plays its music here, and hands the video of its track over. */
    private void soundOnlyUnderAVideo() {
        loan.onSessionChanged();
        screens.onSessionOpened();
        loan.onCovered(true, ++covers);
        loan.onMediaShowing(true);
        did.clear();
    }

    /**
     * The music screen of the session waited under the video: after it, the sound went
     * on behind the home screen of the app. No
     * mirror screen is asked for a session that shows no picture.
     */
    @Test public void aSessionThatOnlyPlaysSoundHasItsMusicScreenAskedForAtTheReturn() {
        soundOnlyUnderAVideo();

        loan.onMediaShowing(false);
        loan.onUncovered(covers);

        assertEquals(List.of("sound heard", "pictures shown", "music screen asked"), did);
    }

    /**
     * The video handed over from the session of the music failed, and its sender set its
     * sound up again while the media screen said why: the music screen opened over those
     * words, the media screen heard its viewer leave, and the session ended under it. The
     * music screen is lent with the
     * screen, and waits until the words are over.
     */
    @Test public void theMusicScreenIsLentWithTheScreenOfASessionThatOnlyPlaysSound() {
        loan.onSessionChanged();
        screens.onSessionOpened();

        loan.onCovered(true, ++covers);
        loan.onMediaShowing(true);
        assertEquals(List.of("sound silenced", "pictures hidden", "music screen lent"), did);
        did.clear();

        // The video failed: the core gives the screen back, and the words stay.
        loan.onUncovered(covers);
        assertEquals("still lent under the words", List.of("sound heard"), did);
        assertTrue(loan.lent());
        loan.onMediaShowing(false);
        assertEquals(List.of("sound heard", "pictures shown", "music screen asked"), did);
    }

    @Test public void theMusicScreenComesBackWhicheverOfTheTwoEndsComesFirst() {
        soundOnlyUnderAVideo();

        loan.onUncovered(covers);
        assertEquals("the sound is heard as soon as the video is over",
                List.of("sound heard"), did);
        loan.onMediaShowing(false);

        assertEquals(List.of("sound heard", "pictures shown", "music screen asked"), did);
    }

    @Test public void theMirrorScreenBackInFrontAsksForNoMusicScreen() {
        mirroring();
        videoOver();
        screens.onVisible(mirror);

        loan.onMediaShowing(false);
        loan.onUncovered(covers);

        assertEquals(List.of("sound heard", "pictures shown"), did);
    }

    /**
     * Home on the clip of the track over the music: the session stays, still lent, and the
     * clip plays on for its sound. When it is over the music screen is asked for, which the
     * music, left by its viewer, turns into its card (18 November 2026: the session ended,
     * and the music with it).
     */
    @Test public void leavingTheVideoForElsewhereKeepsTheMusicUnderItGoingOn() {
        soundOnlyUnderAVideo();

        assertTrue(loan.onViewerWentElsewhere(true));

        assertEquals(List.of(), did);
        assertTrue(loan.lent());
        loan.onMediaShowing(false);
        loan.onUncovered(covers);
        assertEquals(List.of("sound heard", "pictures shown", "music screen asked"), did);
    }

    /**
     * The clip heard alone ends as the device goes to sleep: the session under it ends, once,
     * and the end of the clip the core says later wakes nothing (the interaction rule,
     * 19 November 2026).
     */
    @Test public void theClipHeardAloneThatEndsAsleepEndsTheSessionUnderItAndWakesNothing() {
        soundOnlyUnderAVideo();
        assertTrue(loan.onViewerWentElsewhere(true));

        loan.onClipEndedAsleep();
        loan.onMediaShowing(false);
        loan.onUncovered(covers);

        assertEquals(1, did.stream().filter("session ended"::equals).count());
        assertFalse("nothing wakes the device", did.contains("music screen asked"));
        assertFalse(loan.lent());
    }

    /** The music of a session alone under its card, the device asleep: nothing ends. */
    @Test public void aSessionThatLendsNothingIsNotEndedForTheSleepOfAClip() {
        loan.onSessionChanged();
        screens.onSessionOpened();

        loan.onClipEndedAsleep();

        assertEquals(List.of(), did);
    }

    /**
     * Back on the clip of the track over the music is to leave it as Home does (the choice
     * D7 of 19 November 2026): the loan says whether what covers the session is that clip,
     * and that question does nothing. Not a video over a mirror, a photo, a video no longer
     * covering, nor a video over no session.
     */
    @Test public void itIsKnownWithoutAnEffectWhetherTheClipOfTheMusicCoversTheSession() {
        assertFalse("nothing lent", loan.coveredByTheClipOfItsMusic());
        soundOnlyUnderAVideo();

        assertTrue(loan.coveredByTheClipOfItsMusic());
        assertTrue(loan.coveredByTheClipOfItsMusic());
        assertEquals(List.of(), did);
        assertTrue(loan.lent());
        loan.onUncovered(covers);
        assertFalse("no longer covered", loan.coveredByTheClipOfItsMusic());

        loan.onSessionChanged();
        screens.onSessionOpened();
        loan.onCovered(false, ++covers);
        loan.onMediaShowing(true);
        assertFalse("a photo", loan.coveredByTheClipOfItsMusic());

        mirroring();
        videoOver();
        assertFalse("over a mirror", loan.coveredByTheClipOfItsMusic());
    }

    /**
     * (c) The clip heard alone since its viewer left the screen of the music while it waited
     * for its pictures left no screen of its own: the loan heard nothing of a
     * viewer gone. Its end as the device goes to sleep ends the session under it once, and
     * wakes nothing; and Back finds no clip of the music any more.
     */
    @Test public void theClipHeardAloneSinceItsMusicWasLeftEndsItsSessionAsleepAsWell() {
        soundOnlyUnderAVideo();
        assertTrue(loan.coveredByTheClipOfItsMusic());

        loan.onClipEndedAsleep();
        loan.onClipEndedAsleep();
        loan.onMediaShowing(false);
        loan.onUncovered(covers);

        assertEquals(1, did.stream().filter("session ended"::equals).count());
        assertFalse("nothing wakes the device", did.contains("music screen asked"));
        assertFalse(loan.coveredByTheClipOfItsMusic());
    }

    /** The device that took the screen of a clip that plays still ends the session under it. */
    @Test public void theDeviceThatTookTheScreenStillEndsTheSessionOfTheMusic() {
        soundOnlyUnderAVideo();

        assertFalse(loan.onViewerWentElsewhere(false));

        assertTrue(did.contains("session ended"));
        assertFalse(loan.lent());
    }

    /**
     * The screen of a video its sender took back is kept, black, for the next one of the
     * thread ({@link tv.mooncast.receiver.media.KeptScreen}): the core gives the session back
     * as the first is taken back, the media screen still shows something, and the next covers
     * the session again. Nothing is given back in between: no screen of the session is asked
     * for, and its pictures stay hidden. The screen of the
     * session comes back once the last is over and its screen gone.
     */
    @Test public void theNextVideoOnTheScreenKeptFindsTheSessionStillLent() {
        soundOnlyUnderAVideo();

        loan.onUncovered(covers);
        loan.onCovered(true, ++covers);

        assertEquals(List.of("sound heard", "sound silenced"), did);
        assertTrue(loan.lent());
        loan.onUncovered(covers);
        loan.onMediaShowing(false);
        assertEquals(List.of("sound heard", "sound silenced", "sound heard", "pictures shown",
                "music screen asked"), did);
    }

    /**
     * The core gave the screen back, and the media screen still shows something: nothing
     * covers the music any more, and leaving ends the session as before.
     */
    @Test public void leavingWhatIsStillLentButNoLongerCoveredEndsTheSessionAsBefore() {
        soundOnlyUnderAVideo();
        loan.onUncovered(covers);
        assertTrue(loan.lent());
        did.clear();

        assertFalse(loan.onViewerWentElsewhere(true));

        assertTrue(did.contains("session ended"));
    }

    /**
     * A paused video over the session of the music stays under a device that sleeps, and
     * its sender stops it: the music screen brought in front would wake the device.
     */
    @Test public void theEndOfAVideoOverTheMusicUnderADeviceThatSleepsWakesNothing() {
        soundOnlyUnderAVideo();
        loan.onMediaScreenTaken(true);

        loan.onMediaShowing(false);
        loan.onUncovered(covers);

        assertTrue(did.contains("session ended"));
        assertFalse("nothing wakes the device", did.contains("music screen asked"));
    }

    @Test public void theSessionThatClosesUnderTheVideoIsGivenNothingBack() {
        mirroring();
        videoOver();

        loan.onSessionChanged();
        screens.onSessionClosed();
        assertEquals(1, mirror.ended);
        did.clear();

        // The video plays on, and ends: the home screen comes back as it always did.
        loan.onUncovered(covers);
        loan.onMediaShowing(false);
        assertEquals(List.of(), did);
        assertFalse(loan.lent());
    }

    @Test public void leavingTheVideoForElsewhereEndsTheSessionUnderIt() {
        mirroring();
        videoOver();

        // Home: the media screen stops without closing, then ends what it showed.
        assertFalse("a session that mirrors ends", loan.onViewerWentElsewhere(true));
        loan.onMediaShowing(false);
        loan.onUncovered(covers);

        assertTrue(did.contains("session ended"));
        assertFalse("no screen comes back in front of where the viewer went",
                did.contains("mirror screen asked"));
    }

    /**
     * A paused video stays under a device that sleeps, the session under it, and its
     * sender stops it: the mirror screen brought in front woke the device, with no key
     * pressed. The session ends as it would have had the video played.
     */
    @Test public void whatCoveredTheSessionEndingUnderADeviceThatSleepsWakesNothing() {
        mirroring();
        videoOver();
        loan.onMediaScreenTaken(true);

        // Stopped by its sender while the device sleeps.
        loan.onMediaShowing(false);
        loan.onUncovered(covers);

        assertTrue(did.contains("session ended"));
        assertFalse("nothing wakes the device", did.contains("mirror screen asked"));
        assertFalse(loan.lent());
    }

    @Test public void theOrderOfTheTwoEndsUnderADeviceThatSleepsDoesNotMatter() {
        mirroring();
        videoOver();
        loan.onMediaScreenTaken(true);

        loan.onUncovered(covers);
        loan.onMediaShowing(false);

        assertTrue(did.contains("session ended"));
        assertFalse(did.contains("mirror screen asked"));
    }

    /** Awake again, the viewer has the video in front, and the session after it. */
    @Test public void theMediaScreenGivenBackReturnsToTheSessionAsBefore() {
        mirroring();
        videoOver();
        loan.onMediaScreenTaken(true);
        loan.onMediaScreenTaken(false);

        loan.onMediaShowing(false);
        loan.onUncovered(covers);

        assertEquals(List.of("sound heard", "pictures shown", "mirror screen asked"), did);
    }

    /** The session ended so, the next one has its screen back after its video as before. */
    @Test public void theSessionThatEndedUnderADeviceThatSleptLeavesNothingForTheNext() {
        mirroring();
        videoOver();
        loan.onMediaScreenTaken(true);
        loan.onMediaShowing(false);
        loan.onUncovered(covers);
        // The host ends the session it was asked to.
        loan.onSessionChanged();
        screens.onSessionClosed();
        did.clear();

        mirroring();
        videoOver();
        loan.onMediaShowing(false);
        loan.onUncovered(covers);

        assertEquals(List.of("sound heard", "pictures shown", "mirror screen asked"), did);
    }

    /** A paused video over no session, taken by the device, leaves nothing for the next. */
    @Test public void aMediaScreenTakenOverNoSessionChangesNoLaterReturn() {
        loan.onMediaShowing(true);
        loan.onMediaScreenTaken(true);
        loan.onMediaShowing(false);

        mirroring();
        videoOver();
        loan.onMediaShowing(false);
        loan.onUncovered(covers);

        assertEquals(List.of("sound heard", "pictures shown", "mirror screen asked"), did);
    }

    @Test public void leavingAVideoThatCoversNoSessionEndsNoSession() {
        loan.onMediaShowing(true);
        assertFalse(loan.onViewerWentElsewhere(true));
        loan.onMediaShowing(false);

        assertEquals(List.of(), did);
    }

    /**
     * The sender closes its event channel, which ends the video over its mirror, and ends
     * its session a few milliseconds later: the core gave the screen back, then began to end
     * the session, before the main thread had taken the video down. The screen the session
     * left under the video is not brought back in front of what was there before it: the end
     * of the session would close it before it came, and it would be taken for a screen the
     * system did not open.
     */
    @Test public void aSessionThatEndsAsItsVideoEndsHasNoScreenBroughtBack() {
        mirroring();
        videoOver();

        loan.onUncovered(covers);
        over = true;
        loan.onMediaShowing(false);

        assertFalse(did.contains("mirror screen asked"));
        assertFalse(loan.lent());
        loan.onSessionChanged();
        screens.onSessionClosed();
        assertEquals("the screen under the video closes with its session", 1, mirror.ended);
    }

    /** The same for a session that only plays sound: its music screen is not asked for. */
    @Test public void aSessionOfMusicThatEndsAsItsClipEndsHasNoMusicScreenAskedFor() {
        soundOnlyUnderAVideo();

        loan.onMediaShowing(false);
        over = true;
        loan.onUncovered(covers);

        assertFalse(did.contains("music screen asked"));
        assertFalse(loan.lent());
    }

    @Test public void aVideoOfAnotherSenderOverNoSessionLendsNothing() {
        // The session was closed for it by the core: nothing is covered.
        loan.onSessionChanged();
        loan.onMediaShowing(true);
        loan.onUncovered(covers);
        loan.onMediaShowing(false);

        assertEquals(List.of(), did);
        assertFalse(loan.lent());
    }
}
