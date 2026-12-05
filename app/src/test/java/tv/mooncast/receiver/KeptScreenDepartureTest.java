package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class KeptScreenDepartureTest {
    /**
     * Home on the screen kept after a music clip leaves the screen of the music under it,
     * which Android has not stopped yet; after another video it leaves the one in front. Back
     * closes the screen of the music with the session in both, and the home screen of the app.
     */
    @Test public void homeLeavesTheMusicOfAClipAndBackEndsTheMusicOfAnyVideo() throws Exception {
        for (boolean musicClip : new boolean[] {false, true}) {
            for (boolean back : new boolean[] {false, true}) {
                SessionScreensRig rig = new SessionScreensRig();
                String which = "music clip " + musicClip + ", back " + back;
                SessionScreensRig.Music music = rig.musicPlays("Phone");
                rig.desk.onSessionCovered(musicClip, 1);
                rig.media.pass(0);
                SessionScreensRig.Media kept = rig.video(musicClip);
                rig.media.hudGone();
                rig.media.takenBack();
                assertTrue(which, rig.media.presenter.keepsScreen());
                rig.homeOpen = true;
                rig.happened.clear();

                if (back) kept.back();
                else kept.call("onUserLeaveHint");

                assertTrue(which, kept.finishing());
                assertFalse(which, rig.media.presenter.keepsScreen());
                assertEquals(which, back || musicClip, music.finishing());
                assertEquals(which, !back, rig.desk.inSession());
                assertEquals(which, !back, rig.homeOpen);
                assertEquals(which, back ? 1 : 0, rig.count("core ends Phone"));
            }
        }
    }
}
