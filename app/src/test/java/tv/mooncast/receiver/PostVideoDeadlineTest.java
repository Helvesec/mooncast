package tv.mooncast.receiver;

import static org.junit.Assert.*;

import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.airplay.TrackPlaybackState;
import tv.mooncast.receiver.media.SessionMediaBridge;

/** The video's actual end owns the deadline, including both kinds of kept-screen wait. */
public class PostVideoDeadlineTest {
    private static final List<String> APPS = List.of(
            "com.spotify.client", "com.google.ios.youtubemusic");
    private SessionScreensRig rig;

    private void ended(String app, boolean natural, boolean paused, boolean uncover)
            throws Exception {
        rig = new SessionScreensRig();
        rig.musicPlays("Sender").home();
        rig.desk.onSessionCovered(true, 1);
        rig.media.play(app, SessionMediaBridge.DEVICE);
        assertTrue(rig.new Media().attached());
        rig.media.drawn();
        if (paused) rig.desk.onTrackPlaybackState(TrackPlaybackState.PAUSED);
        rig.desk.onSoundClosed();
        rig.media.pass(0);
        if (natural) rig.media.ended(); else rig.media.takenBack();
        if (uncover) rig.desk.onSessionUncovered(1);
        rig.media.pass(0);
    }

    private void arrival(boolean natural, long afterEnd, boolean screen) throws Exception {
        for (String app : APPS) {
            ended(app, natural, false, true);
            rig.happened.clear();
            rig.media.pass(afterEnd);
            int requestsBeforeArrival = rig.count("music asked");

            rig.desk.onSoundOpened();
            rig.media.pass(1_000);

            String which = app + ", natural=" + natural + ", arrival=" + afterEnd;
            assertEquals(which, screen ? 1 : 0,
                    rig.count("music asked") - requestsBeforeArrival);
            // Withdrawal may return the card at the deadline, before the sound arrives.
            assertEquals(which + ": " + rig.happened, screen ? 0 : 1,
                    rig.count("bubble") - rig.count("bubble gone"));
            assertEquals(which, screen, rig.new Music().attached());
        }
    }

    @Test public void aSongJustBeforeTenSecondsAfterNaturalEndReturnsToItsScreen()
            throws Exception { arrival(true, 9_999, true); }

    @Test public void aSongAtTenSecondsAfterNaturalEndStaysInItsCard()
            throws Exception { arrival(true, 10_000, false); }

    @Test public void aSongAfterTenSecondsAfterNaturalEndStaysInItsCard()
            throws Exception { arrival(true, 10_001, false); }

    @Test public void aSongJustBeforeTenSecondsAfterWithdrawalReturnsToItsScreen()
            throws Exception { arrival(false, 9_999, true); }

    @Test public void aSongAtTenSecondsAfterWithdrawalStaysInItsCard()
            throws Exception { arrival(false, 10_000, false); }

    @Test public void aSongAfterTenSecondsAfterWithdrawalStaysInItsCard()
            throws Exception { arrival(false, 10_001, false); }

    @Test public void aLateUncoverCannotRenewTheVideosReturnWindow() throws Exception {
        for (String app : APPS) {
            for (boolean natural : new boolean[] {false, true}) {
                ended(app, natural, false, false);
                rig.media.pass(12_000);
                rig.happened.clear();
                rig.desk.onSessionUncovered(1);
                rig.desk.onSoundOpened();
                rig.media.pass(1_000);
                assertEquals(app, 0, rig.count("music asked"));
                assertEquals(app, 1, rig.count("bubble"));
                assertFalse(rig.new Music().attached());
            }
        }
    }

    @Test public void withdrawingAnAlreadyEndedVideoCannotRenewItsDeadline() throws Exception {
        for (String app : APPS) {
            ended(app, true, false, true);
            rig.media.pass(5_000);
            rig.media.takenBack();
            rig.media.pass(5_000);
            rig.happened.clear();
            rig.desk.onSoundOpened();
            rig.media.pass(1_000);
            assertEquals(app, 0, rig.count("music asked"));
            assertEquals(app, 1, rig.count("bubble"));
        }
    }

    @Test public void theNextSeenVideoOwnsANewDeadline() throws Exception {
        for (boolean natural : new boolean[] {false, true}) {
            ended(APPS.get(0), natural, false, true);
            rig.media.pass(8_000);
            rig.desk.onSessionCovered(true, 2);
            rig.media.play(APPS.get(0), SessionMediaBridge.DEVICE);
            assertTrue(rig.new Media().attached());
            rig.media.drawn();
            if (natural) rig.media.ended(); else rig.media.takenBack();
            rig.desk.onSessionUncovered(2);
            rig.media.pass(9_999);
            rig.happened.clear();
            rig.desk.onSoundOpened();
            rig.media.pass(1_000);
            assertEquals(1, rig.count("music asked"));
            assertEquals(0, rig.count("bubble"));
            assertTrue(rig.new Music().attached());
        }
    }

    @Test public void aPhotoDoesNotInheritThePreviousVideosExpiredDeadline() throws Exception {
        ended(APPS.get(0), true, false, true);
        rig.media.pass(12_000);
        rig.media.photo(SessionMediaBridge.DEVICE);
        assertTrue(rig.new Media().attached());
        rig.media.presenter.onPhotoCleared();
        rig.media.pass(9_999);
        rig.happened.clear();
        rig.desk.onSoundOpened();
        rig.media.pass(1_000);
        assertEquals(1, rig.count("music asked"));
        assertEquals(0, rig.count("bubble"));
        assertTrue(rig.new Music().attached());
    }

    @Test public void aKnownPauseKeepsItsAttachedScreenForALateSong() throws Exception {
        for (String app : APPS) {
            ended(app, true, true, true);
            rig.media.pass(1_500);
            SessionScreensRig.Music paused = rig.new Music();
            assertTrue(paused.attached());
            rig.media.pass(58_500);
            rig.happened.clear();
            rig.desk.onSoundOpened();
            rig.media.pass(1_000);
            assertTrue(paused.attached());
            assertFalse(paused.finishing());
            assertEquals(0, rig.count("music asked"));
            assertEquals(0, rig.count("bubble"));
        }
    }
}
