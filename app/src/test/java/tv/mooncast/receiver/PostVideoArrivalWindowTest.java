package tv.mooncast.receiver;

import static org.junit.Assert.*;

import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.media.SessionMediaBridge;

/** The song's stream arrival, rather than a later window request, belongs to the ten seconds. */
public class PostVideoArrivalWindowTest {
    private SessionScreensRig rig;

    private void returned() throws Exception {
        rig = new SessionScreensRig();
        rig.musicPlays("Sender").home();
        rig.desk.onSessionCovered(true, 1);
        rig.media.play("com.spotify.client", SessionMediaBridge.DEVICE);
        SessionScreensRig.Media video = rig.new Media();
        rig.media.drawn();
        rig.desk.onSoundClosed();
        rig.media.takenBack();
        rig.desk.onSessionUncovered(1);
        rig.media.pass(1_500);
        assertTrue(video.finishing());
        assertEquals(1, rig.count("music asked")); // Only the original music screen.
        rig.happened.clear();
    }

    /** The setup has already spent 1.5 s of the video's absolute return window. */
    private void afterVideoEnd(long elapsedMs) { rig.media.pass(elapsedMs - 1_500); }

    @Test public void arrivalsThroughTheLastMillisecondKeepTheirScreenPastTheDeadline()
            throws Exception {
        for (long arrival : new long[] {8_999, 9_000, 9_001, 9_999}) {
            returned();
            afterVideoEnd(arrival);
            rig.desk.onSoundOpened();
            rig.media.pass(0);
            assertEquals("arrival at " + arrival, 0, rig.count("music asked"));
            rig.media.pass(999);
            assertEquals("the stream still settles for a second", 0, rig.count("music asked"));
            rig.media.pass(1);
            assertEquals("arrival at " + arrival, List.of("music asked"), rig.happened);
            assertTrue(rig.new Music().attached());
            assertEquals(List.of("music asked"), rig.happened);
        }
    }

    @Test public void arrivalsAtOrAfterTheDeadlineStayInTheBubble() throws Exception {
        for (long arrival : new long[] {10_000, 10_001, 60_000}) {
            returned();
            afterVideoEnd(arrival);
            rig.desk.onSoundOpened();
            rig.media.pass(2_000);
            assertEquals("arrival at " + arrival, List.of("bubble"), rig.happened);
        }
    }

    @Test public void sleepHomeAndSessionEndRevokeAnOtherwiseTimelyReturn() throws Exception {
        for (String end : List.of("sleep", "home", "session")) {
            returned();
            afterVideoEnd(9_500);
            if (end.equals("sleep")) rig.desk.music().onDeviceAsleep();
            else if (end.equals("home")) rig.desk.music().onViewerWentElsewhere(true);
            else rig.coreEnds();
            rig.happened.clear();
            rig.desk.onSoundOpened();
            rig.media.pass(2_000);
            assertEquals(0, rig.count("music asked"));
            assertEquals(end.equals("session") ? 0 : 1, rig.count("bubble"));
        }
    }

    @Test public void aStreamClosedInTheOpeningSecondNeverRequestsTheMusicScreen()
            throws Exception {
        for (long gap : new long[] {0, 500, 999}) {
            returned();
            afterVideoEnd(9_500);
            rig.desk.onSoundOpened();
            rig.media.pass(gap);
            rig.desk.onSoundClosed();
            rig.media.pass(2_000);
            assertEquals("closed after " + gap, 0, rig.count("music asked"));
            assertFalse(rig.new Music().attached());
        }
    }

    @Test public void picturesInTheOpeningSecondNeverRequestTheMusicScreen() throws Exception {
        for (long gap : new long[] {0, 500, 999}) {
            returned();
            afterVideoEnd(9_500);
            rig.desk.onSoundOpened();
            rig.media.pass(gap);
            rig.desk.onPictureSize(1920, 1080);
            rig.media.pass(2_000);
            assertEquals("pictures after " + gap, 0, rig.count("music asked"));
            assertFalse(rig.new Music().attached());
        }
    }

    @Test public void aReplacementStreamGetsItsOwnFullOpeningSecond() throws Exception {
        for (boolean afterVideo : new boolean[] {false, true}) {
            if (afterVideo) {
                returned();
                afterVideoEnd(9_500);
            } else {
                rig = new SessionScreensRig();
                rig.sessionOpens("Sender");
            }
            rig.desk.onSoundOpened();
            rig.media.pass(300);
            rig.desk.onSoundClosed();
            rig.media.pass(100);
            rig.desk.onSoundOpened();
            rig.media.pass(999);
            assertEquals("the first stream's deadline is obsolete", 0,
                    rig.count("music asked"));

            rig.media.pass(1);

            assertEquals(1, rig.count("music asked"));
            assertTrue(rig.new Music().attached());
        }
    }

    @Test public void departuresDuringTheOpeningSecondRevokeTheArrivalBeforeOrAfterExpiry()
            throws Exception {
        for (long gap : new long[] {100, 600}) {
            for (String end : List.of("sleep", "home", "session")) {
                returned();
                afterVideoEnd(9_500);
                rig.desk.onSoundOpened();
                rig.media.pass(gap);
                assertEquals("no early opening", 0, rig.count("music asked"));
                if (end.equals("sleep")) rig.desk.music().onDeviceAsleep();
                else if (end.equals("home")) rig.desk.music().onViewerWentElsewhere(true);
                else {
                    rig.coreEnds();
                    rig.sessionOpens("Replacement");
                }

                rig.media.pass(2_000);

                assertEquals(end + " after " + gap, 0, rig.count("music asked"));
                assertEquals(end, end.equals("session") ? 0 : 1, rig.count("bubble"));
                assertFalse(rig.new Music().attached());
            }
        }
    }

    @Test public void aNewLoanKeepsTheOldArrivalFromOpeningOverIt() throws Exception {
        returned();
        afterVideoEnd(9_500);
        rig.desk.onSoundOpened();
        rig.media.pass(100);
        rig.desk.onSessionCovered(true, 2);

        rig.media.pass(2_000);

        assertEquals(0, rig.count("music asked"));
        assertFalse(rig.new Music().attached());
    }

    @Test public void anArrivalRevokedByACompletedLoanCannotReopenItsDismissedSuccessor()
            throws Exception {
        for (boolean openedAgain : new boolean[] {false, true}) {
            returned();
            afterVideoEnd(9_500);
            rig.desk.onSoundOpened();
            rig.media.pass(100);
            if (openedAgain) rig.desk.music().onAppOpened();
            rig.desk.music().onScreenLent();
            if (openedAgain) rig.desk.music().onHomeLeft(true);
            rig.desk.music().onScreenReturned();
            assertEquals("the new loan returned its own screen", 1, rig.count("music asked"));
            SessionScreensRig.Music successor = rig.new Music();
            assertTrue(successor.attached());
            successor.call("onDestroy");
            rig.happened.clear();

            rig.media.pass(1_000);

            assertEquals("the first arrival cannot ask for another screen", 0,
                    rig.count("music asked"));
            assertFalse(rig.new Music().attached());
        }
    }

    @Test public void anExplicitAppOpeningOwnsItsOrdinaryDelayedArrival() throws Exception {
        returned();
        afterVideoEnd(9_500);
        rig.desk.onSoundOpened();
        rig.media.pass(100);
        rig.desk.music().onAppOpened();
        rig.media.pass(899);
        assertEquals(0, rig.count("music asked"));

        rig.media.pass(1);

        assertEquals(1, rig.count("music asked"));
        assertTrue(rig.new Music().attached());
    }

    @Test public void leavingAnExplicitAppOpeningDoesNotRestoreTheOldArrival() throws Exception {
        for (boolean explicitDeparture : new boolean[] {false, true}) {
            returned();
            afterVideoEnd(9_500);
            rig.desk.onSoundOpened();
            rig.media.pass(100);
            rig.desk.music().onAppOpened();
            if (explicitDeparture) rig.desk.music().onHomeLeft(true);
            else rig.desk.music().onHomeLeft();

            rig.media.pass(1_000);

            assertEquals(0, rig.count("music asked"));
            assertEquals(1, rig.count("bubble"));
        }
    }

    @Test public void anInternalHomeStopKeepsTheDelayedSongOnItsScreen() throws Exception {
        returned();
        afterVideoEnd(9_500);
        rig.desk.onSoundOpened();
        rig.media.pass(100);
        rig.desk.music().onAppOpened();
        rig.desk.music().onHomeLeft(false);
        rig.media.pass(899);
        assertEquals(0, rig.count("music asked"));

        rig.media.pass(1);

        assertEquals(1, rig.count("music asked"));
        assertEquals(0, rig.count("bubble"));
        assertTrue(rig.new Music().attached());
    }

    @Test public void anExplicitAppOpeningAdoptsTheSongBeyondTheTemporaryReturn()
            throws Exception {
        returned();
        afterVideoEnd(9_500);
        rig.desk.onSoundOpened();
        rig.media.pass(100);
        rig.desk.music().onAppOpened();
        rig.desk.music().onHomeLeft(false);
        rig.media.pass(900);
        SessionScreensRig.Music song = rig.new Music();
        assertTrue(song.attached());
        song.call("onDestroy");
        rig.desk.onSoundClosed();
        rig.media.pass(0);
        rig.happened.clear();

        rig.desk.onSoundOpened();
        rig.media.pass(1_000);

        assertEquals(List.of("music asked"), rig.happened);
        assertTrue(rig.new Music().attached());
    }

    @Test public void aTimelyArrivalClaimedAfterExpiryIsLeftAgainWhenItsScreenCloses()
            throws Exception {
        returned();
        afterVideoEnd(9_999);
        rig.desk.onSoundOpened();
        rig.media.pass(1_000);
        SessionScreensRig.Music song = rig.new Music();
        assertTrue(song.attached());
        song.call("onDestroy");
        rig.desk.onSoundClosed();
        rig.media.pass(0);
        rig.happened.clear();

        rig.desk.onSoundOpened();
        rig.media.pass(1_000);

        assertEquals(List.of("bubble"), rig.happened);
    }
}
