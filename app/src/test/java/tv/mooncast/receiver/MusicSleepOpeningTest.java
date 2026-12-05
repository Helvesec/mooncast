package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

import org.junit.Test;
import tv.mooncast.receiver.media.SessionMediaBridge;

/** A display-off event revokes pending music openings without discarding an existing screen. */
public class MusicSleepOpeningTest {
    @Test public void sleepBeforeTheOrdinaryOpenDelayCancelsItsRequest() throws Exception {
        SessionScreensRig rig = new SessionScreensRig();
        rig.sessionOpens("sender");
        rig.desk.onSoundOpened();
        rig.media.pass(0);

        rig.desk.music().onDeviceAsleep();
        rig.media.pass(2_000);

        assertEquals(0, rig.count("music asked"));
        assertFalse(rig.new Music().attached());
    }

    @Test public void sleepAfterAnOrdinaryRequestRejectsItsLateAttachment() throws Exception {
        SessionScreensRig rig = new SessionScreensRig();
        rig.sessionOpens("sender");
        rig.desk.onSoundOpened();
        rig.media.pass(1_000);
        assertEquals(1, rig.count("music asked"));

        rig.desk.music().onDeviceAsleep();

        assertFalse(rig.new Music().attached());
        rig.media.pass(20_000);
        assertEquals(1, rig.count("music asked"));
    }

    @Test public void sleepKeepsAnOrdinaryScreenThatWasAlreadyAttached() throws Exception {
        SessionScreensRig rig = new SessionScreensRig();
        SessionScreensRig.Music screen = rig.musicPlays("sender");

        rig.desk.music().onDeviceAsleep();
        rig.media.pass(20_000);

        assertFalse(screen.finishing());
        assertEquals(1, rig.count("music asked"));
    }
    @Test public void sleepDuringTheKeptScreenAfterANaturalEndStillClosesTheSession()
            throws Exception {
        for (boolean powerFirst : new boolean[] {false, true}) {
            SessionScreensRig rig = new SessionScreensRig();
            rig.musicPlays("sender").home();
            rig.desk.onSessionCovered(true, 1);
            rig.media.play("com.spotify.client", SessionMediaBridge.DEVICE);
            SessionScreensRig.Media video = rig.new Media();
            rig.media.drawn();
            rig.desk.onSoundClosed();
            rig.media.pass(0);
            rig.media.ended();
            rig.desk.onSessionUncovered(1);
            rig.media.pass(640);
            rig.happened.clear();

            if (powerFirst) rig.desk.music().onDeviceAsleep();
            video.stopped();
            if (!powerFirst) rig.desk.music().onDeviceAsleep();

            assertEquals(1, rig.count("core closes the session"));
            rig.coreEnds();
            rig.media.pass(20_000);
            assertFalse(rig.desk.inSession());
            assertEquals(0, rig.count("music asked"));
            assertEquals(0, rig.count("media asked"));
            assertEquals(0, rig.count("bubble"));
        }
    }

}
