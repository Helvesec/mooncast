package tv.mooncast.receiver.media;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.media.MediaScreens.Content;

public class MediaScreensTest {
    private static final class FakeScreen implements MediaScreens.Screen {
        int ended;

        @Override public void onMediaEnded() {
            ended++;
        }
    }

    @Test public void aVideoAsksForAScreenOnceAndKeepsTheOneThatAttaches() {
        MediaScreens<FakeScreen> screens = new MediaScreens<>();
        FakeScreen screen = new FakeScreen();
        assertTrue(screens.show(Content.VIDEO));
        // The same video replaced before the screen is up: no second screen.
        assertFalse(screens.show(Content.VIDEO));
        assertTrue(screens.attach(screen));
        assertSame(screen, screens.attached());
        screens.clear();
        assertEquals(1, screen.ended);
        assertNull(screens.attached());
        assertEquals(Content.NONE, screens.content());
    }

    @Test public void whatReplacesWhatIsShownKeepsTheScreen() {
        MediaScreens<FakeScreen> screens = new MediaScreens<>();
        FakeScreen screen = new FakeScreen();
        assertTrue(screens.show(Content.PHOTO));
        assertTrue(screens.attach(screen));
        assertFalse(screens.show(Content.PHOTO));
        assertFalse(screens.show(Content.VIDEO));
        assertEquals(0, screen.ended);
        assertEquals(Content.VIDEO, screens.content());
    }

    /**
     * A sound shown in its card needs no screen: the one that is up is let go, the one on
     * its way is sent away, and something is still played for whoever watches.
     */
    @Test public void aSoundInItsCardLetsItsScreenGo() {
        List<Boolean> showing = new ArrayList<>();
        MediaScreens<FakeScreen> screens = new MediaScreens<>(showing::add);
        FakeScreen screen = new FakeScreen();
        assertTrue(screens.show(Content.VIDEO));
        assertTrue(screens.attach(screen));

        assertFalse(screens.show(Content.SOUND));

        assertEquals(1, screen.ended);
        assertNull(screens.attached());
        assertEquals(Content.SOUND, screens.content());
        assertEquals("one start, no end", List.of(true), showing);
        assertFalse(screens.attach(new FakeScreen()));
        assertFalse(screens.show(Content.SOUND));
    }

    /** The screen asked for before the sound was known never shows it. */
    @Test public void aSoundInItsCardSendsAwayTheScreenOnItsWay() {
        MediaScreens<FakeScreen> screens = new MediaScreens<>();
        assertTrue(screens.show(Content.VIDEO));

        screens.show(Content.SOUND);

        assertFalse(screens.attach(new FakeScreen()));
        assertTrue("pictures after all ask for a screen anew", screens.show(Content.VIDEO));
        FakeScreen screen = new FakeScreen();
        assertTrue(screens.attach(screen));
        screens.clear();
        assertEquals(1, screen.ended);
    }

    /** The screen the device took from under what was shown goes as well. */
    @Test public void aSoundInItsCardLetsGoOfTheScreenTheDeviceTook() {
        MediaScreens<FakeScreen> screens = new MediaScreens<>();
        FakeScreen screen = new FakeScreen();
        screens.show(Content.VIDEO);
        screens.attach(screen);
        assertTrue(screens.takenByDevice(screen));

        screens.show(Content.SOUND);

        assertEquals(1, screen.ended);
        assertFalse(screens.taken());
    }

    @Test public void aScreenWithNothingToShowIsSentAway() {
        MediaScreens<FakeScreen> screens = new MediaScreens<>();
        assertFalse(screens.attach(new FakeScreen()));
        screens.show(Content.VIDEO);
        screens.clear();
        // The video ended before its screen was up.
        assertFalse(screens.attach(new FakeScreen()));
    }

    @Test public void aPhotoThatCannotBeShownTakesOffTheOneItReplaces() {
        MediaScreens<FakeScreen> screens = new MediaScreens<>();
        FakeScreen screen = new FakeScreen();
        screens.show(Content.PHOTO);
        screens.attach(screen);
        assertTrue(screens.cannotShow(Content.PHOTO));
        assertEquals(1, screen.ended);
        assertNull(screens.attached());
        assertEquals(Content.NONE, screens.content());
        // The next photo that can be shown gets a screen of its own.
        assertTrue(screens.show(Content.PHOTO));
    }

    @Test public void aPhotoThatCannotBeShownSendsAwayTheScreenOnItsWay() {
        MediaScreens<FakeScreen> screens = new MediaScreens<>();
        assertTrue(screens.show(Content.PHOTO));
        assertTrue(screens.cannotShow(Content.PHOTO));
        // The screen asked for the photo before comes up to nothing.
        assertFalse(screens.attach(new FakeScreen()));
    }

    @Test public void aPhotoThatCannotBeShownLeavesAVideoAndAnEmptyScreenAlone() {
        MediaScreens<FakeScreen> screens = new MediaScreens<>();
        assertFalse(screens.cannotShow(Content.PHOTO));
        assertEquals(Content.NONE, screens.content());
        FakeScreen screen = new FakeScreen();
        screens.show(Content.VIDEO);
        screens.attach(screen);
        assertFalse(screens.cannotShow(Content.PHOTO));
        assertEquals(0, screen.ended);
        assertSame(screen, screens.attached());
        assertEquals(Content.VIDEO, screens.content());
    }

    @Test public void whatComesAfterTheEndGetsAScreenOfItsOwn() {
        MediaScreens<FakeScreen> screens = new MediaScreens<>();
        FakeScreen first = new FakeScreen();
        screens.show(Content.VIDEO);
        screens.attach(first);
        screens.clear();
        // The first screen is still closing when a photo arrives.
        assertTrue(screens.show(Content.PHOTO));
        assertFalse(screens.detach(first, false));
        FakeScreen second = new FakeScreen();
        assertTrue(screens.attach(second));
        assertEquals(1, first.ended);
        assertEquals(0, second.ended);
    }

    @Test public void leavingTheScreenStopsWhatItShowed() {
        MediaScreens<FakeScreen> screens = new MediaScreens<>();
        FakeScreen screen = new FakeScreen();
        screens.show(Content.VIDEO);
        screens.attach(screen);
        assertTrue(screens.detach(screen, true));
        // The stop that follows finds no screen to close.
        screens.clear();
        assertEquals(0, screen.ended);
    }

    @Test public void aScreenThatClosesBecauseItsMediaEndedStopsNothing() {
        MediaScreens<FakeScreen> screens = new MediaScreens<>();
        FakeScreen screen = new FakeScreen();
        screens.show(Content.PHOTO);
        screens.attach(screen);
        screens.clear();
        assertFalse(screens.detach(screen, true));
    }

    @Test public void aScreenThatWasLeftIsAskedForAgainByWhatComesNext() {
        MediaScreens<FakeScreen> screens = new MediaScreens<>();
        FakeScreen screen = new FakeScreen();
        screens.show(Content.VIDEO);
        screens.attach(screen);
        screens.detach(screen, true);
        screens.clear();
        assertTrue(screens.show(Content.VIDEO));
    }

    @Test public void aSecondScreenTakesThePlaceOfTheFirst() {
        MediaScreens<FakeScreen> screens = new MediaScreens<>();
        FakeScreen first = new FakeScreen();
        FakeScreen second = new FakeScreen();
        screens.show(Content.VIDEO);
        screens.attach(first);
        assertTrue(screens.attach(second));
        assertEquals(1, first.ended);
        assertSame(second, screens.attached());
    }

    /**
     * Whoever keeps something for as long as a sender has a video or a photo shown, as
     * the service keeps the device awake, hears each stretch begin once and end once.
     */
    @Test public void theWatcherIsToldOnceWhenSomethingIsShownAndOnceWhenNothingIsLeft() {
        List<Boolean> told = new ArrayList<>();
        MediaScreens<FakeScreen> screens = new MediaScreens<>(told::add);
        screens.show(Content.PHOTO);
        // What replaces what is shown is not a new start, of the same kind or of another.
        screens.show(Content.PHOTO);
        screens.show(Content.VIDEO);
        screens.attach(new FakeScreen());
        assertEquals(Arrays.asList(true), told);
        screens.clear();
        // The stop that follows a viewer who left finds nothing to end.
        screens.clear();
        assertEquals(Arrays.asList(true, false), told);
        screens.show(Content.VIDEO);
        assertEquals(Arrays.asList(true, false, true), told);
    }

    @Test public void theWatcherIsToldOfAPhotoTakenOffBecauseItsFollowerCannotBeShown() {
        List<Boolean> told = new ArrayList<>();
        MediaScreens<FakeScreen> screens = new MediaScreens<>(told::add);
        assertFalse(screens.cannotShow(Content.PHOTO));
        assertEquals(0, told.size());
        screens.show(Content.PHOTO);
        assertTrue(screens.cannotShow(Content.PHOTO));
        assertEquals(Arrays.asList(true, false), told);
    }

    /** The viewer left: what was shown is over when the screen is, not at the stop that follows. */
    @Test public void aScreenThatIsOnlyGoneDoesNotEndWhatIsShownForTheWatcher() {
        List<Boolean> told = new ArrayList<>();
        MediaScreens<FakeScreen> screens = new MediaScreens<>(told::add);
        FakeScreen screen = new FakeScreen();
        screens.show(Content.VIDEO);
        screens.attach(screen);
        screens.detach(screen, false);
        assertEquals(Arrays.asList(true), told);
    }

    @Test public void aScreenTheDeviceTookIsStillTheScreenOfWhatIsShown() {
        MediaScreens<FakeScreen> screens = new MediaScreens<>();
        FakeScreen screen = new FakeScreen();
        screens.show(Content.VIDEO);
        screens.attach(screen);
        assertFalse(screens.taken());
        assertTrue(screens.takenByDevice(screen));
        assertTrue(screens.taken());
        assertNull("it is not up", screens.attached());
        assertEquals(Content.VIDEO, screens.content());
        assertEquals(0, screen.ended);
        // The device is awake again: the same screen is up, and nothing ended.
        assertTrue(screens.attach(screen));
        assertSame(screen, screens.attached());
        assertFalse(screens.taken());
        assertEquals(0, screen.ended);
    }

    @Test public void aScreenTheDeviceTookIsToldWhenWhatItShowedIsOver() {
        MediaScreens<FakeScreen> screens = new MediaScreens<>();
        FakeScreen screen = new FakeScreen();
        screens.show(Content.VIDEO);
        screens.attach(screen);
        screens.takenByDevice(screen);
        screens.clear();
        assertEquals("it would come back to nothing", 1, screen.ended);
        assertFalse(screens.taken());
        // And is told once.
        screens.clear();
        assertEquals(1, screen.ended);
        assertFalse(screens.attach(screen));
    }

    @Test public void whatIsShownMayAskForAScreenBeforeTheDeviceGivesItsOwnBack() {
        MediaScreens<FakeScreen> screens = new MediaScreens<>();
        FakeScreen screen = new FakeScreen();
        screens.show(Content.VIDEO);
        screens.attach(screen);
        screens.takenByDevice(screen);
        assertTrue(screens.show(Content.VIDEO));
        assertFalse("asked for once", screens.show(Content.VIDEO));
        // Another screen than the one the device took comes up: that one is let go.
        FakeScreen other = new FakeScreen();
        assertTrue(screens.attach(other));
        assertEquals(1, screen.ended);
        assertEquals(0, other.ended);
        assertFalse(screens.taken());
    }

    /**
     * What the device takes is a screen, not what is shown: whoever keeps something for as
     * long as a sender has a video shown keeps it while the device sleeps under a paused
     * video, and lets it go when the video is over.
     */
    @Test public void theWatcherHearsNothingOfAScreenTheDeviceTookUntilWhatItShowedIsOver() {
        List<Boolean> told = new ArrayList<>();
        MediaScreens<FakeScreen> screens = new MediaScreens<>(told::add);
        FakeScreen screen = new FakeScreen();
        screens.show(Content.VIDEO);
        screens.attach(screen);
        screens.takenByDevice(screen);
        assertEquals(Arrays.asList(true), told);
        // The device is awake again, and the video goes on: no new start either.
        screens.show(Content.VIDEO);
        screens.attach(screen);
        screens.takenByDevice(screen);
        assertEquals(Arrays.asList(true), told);
        screens.clear();
        assertEquals(Arrays.asList(true, false), told);
        assertEquals(1, screen.ended);
    }

    @Test public void theDeviceTakesNoScreenThatWasLetGoOrShowedNothing() {
        MediaScreens<FakeScreen> screens = new MediaScreens<>();
        FakeScreen screen = new FakeScreen();
        assertFalse(screens.takenByDevice(screen));
        screens.show(Content.PHOTO);
        screens.attach(screen);
        screens.clear();
        assertFalse(screens.takenByDevice(screen));
        assertFalse(screens.taken());
    }

    /** A video and a sound in its card are what a player plays; a photo and nothing are not. */
    @Test public void aPlayerPlaysAVideoOrASoundInItsCard() {
        assertTrue(Content.VIDEO.played());
        assertTrue(Content.SOUND.played());
        assertFalse(Content.PHOTO.played());
        assertFalse(Content.NONE.played());
    }
}
