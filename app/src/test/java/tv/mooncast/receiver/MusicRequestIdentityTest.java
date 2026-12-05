package tv.mooncast.receiver;

import static org.junit.Assert.*;

import org.junit.Test;
import tv.mooncast.receiver.media.SessionMediaBridge;
import tv.mooncast.receiver.music.NowPlaying;

/** A delayed Android window can only leave or attach the request that opened that window. */
public class MusicRequestIdentityTest {
    private SessionScreensRig returned() throws Exception {
        SessionScreensRig rig = new SessionScreensRig();
        rig.musicPlays("Sender").home();
        rig.desk.onSessionCovered(true, 1);
        rig.media.play("com.spotify.client", SessionMediaBridge.DEVICE);
        SessionScreensRig.Media video = rig.new Media();
        rig.media.drawn();
        rig.desk.onSoundClosed();
        rig.media.pass(0);
        rig.media.ended();
        rig.desk.onSessionUncovered(1);
        rig.media.pass(1_500);
        assertTrue(video.finishing());
        rig.happened.clear();
        return rig;
    }

    @Test public void homeWaitsForItsConnectionBeforeFinishing() throws Exception {
        homeBeforeBinding(false);
    }

    @Test public void homeSurvivesDestructionBeingProcessedBeforeTheConnection() throws Exception {
        homeBeforeBinding(true);
    }

    private void homeBeforeBinding(boolean destructionFirst) throws Exception {
        for (long gap : new long[] {0, 4_000}) {
            SessionScreensRig rig = returned();
            SessionScreensRig.Music pending = rig.new Music(false);
            pending.call("onStart");
            pending.call("onResume");
            pending.home();
            if (destructionFirst) pending.destroyIfFinishing();
            else assertFalse("Home must reach the service before finish", pending.finishing());
            pending.connect();
            pending.destroyIfFinishing();

            assertTrue("the window closes once Home was delivered", pending.finishing());
            assertFalse(pending.attached());
            assertTrue(pending.type.getField("unbound").getBoolean(pending.activity));
            rig.media.pass(gap);
            rig.desk.onSoundOpened();
            rig.media.pass(NowPlaying.OPEN_DELAY_MS);
            assertEquals("Home leaves the session's card", 1, rig.count("bubble"));
            assertEquals("Home forbids a new screen", 0, rig.count("music asked"));
            assertTrue("Home keeps the session alive", rig.desk.inSession());
            assertFalse(rig.new Music().attached());
        }
    }

    @Test public void ordinaryClosureRetainsTheIdentityOfTheWindowLeftBeforeBinding()
            throws Exception {
        SessionScreensRig rig = returned();
        SessionScreensRig.Music pending = rig.new Music(false);
        long request = rig.desk.music().screenRequestId();
        rig.media.pass(3_001);
        assertEquals("closure retains the pending window's identity", request,
                rig.desk.music().screenRequestId());

        pending.home();
        pending.destroyIfFinishing();
        pending.connect();
        pending.destroyIfFinishing();
        rig.desk.onSoundOpened();
        rig.media.pass(NowPlaying.OPEN_DELAY_MS);

        assertFalse(pending.attached());
        assertEquals(1, rig.count("bubble"));
        assertEquals(0, rig.count("music asked"));
        assertTrue(rig.desk.inSession());
    }

    @Test public void lateHomeCannotCancelANewerRequestOrSession() throws Exception {
        for (boolean newSession : new boolean[] {false, true}) {
            SessionScreensRig rig = returned();
            SessionScreensRig.Music old = rig.new Music(false);
            long previous = rig.desk.music().screenRequestId();
            old.home();
            replace(rig, newSession);
            assertNotEquals(previous, rig.desk.music().screenRequestId());
            rig.happened.clear();

            old.connect();

            assertFalse(old.attached());
            assertTrue(rig.new Music().attached());
            assertEquals(0, rig.count("bubble"));
            assertTrue(rig.desk.inSession());
        }
    }

    @Test public void lateHomeCannotSeedTheCardOfAReplacementSessionBeforeItsFirstRequest()
            throws Exception {
        SessionScreensRig rig = returned();
        SessionScreensRig.Music old = rig.new Music(false);
        old.home();
        rig.sessionOpens("Sender");
        assertEquals(0, rig.desk.music().screenRequestId());
        rig.happened.clear();

        old.connect();
        rig.desk.onSoundOpened();
        rig.media.pass(NowPlaying.OPEN_DELAY_MS);

        assertEquals(0, rig.count("bubble"));
        assertEquals(1, rig.count("music asked"));
        assertTrue(rig.new Music().attached());
    }

    @Test public void anOldWindowCannotAttachToANewerRequestOrSession() throws Exception {
        for (boolean newSession : new boolean[] {false, true}) {
            SessionScreensRig rig = returned();
            SessionScreensRig.Music old = rig.new Music(false);
            replace(rig, newSession);

            old.connect();

            assertTrue(old.finishing());
            assertFalse(old.attached());
            assertTrue(rig.new Music().attached());
        }
    }

    @Test public void aLateSleepRefusalCannotCancelANewerRequestOrSession() throws Exception {
        for (boolean newSession : new boolean[] {false, true}) {
            SessionScreensRig rig = returned();
            SessionScreensRig.Music old = rig.new Music(false);
            replace(rig, newSession);
            Class<?> display = old.type.getClassLoader()
                    .loadClass("tv.mooncast.receiver.MusicDisplay");
            display.getField("awake").setBoolean(null, false);
            rig.happened.clear();

            old.connect();

            assertTrue(old.finishing());
            assertFalse(old.attached());
            assertTrue(rig.new Music().attached());
            assertEquals(0, rig.count("bubble"));
        }
    }

    @Test public void aWindowWithoutAnIdentityCannotAttachOrLeaveTheSession() throws Exception {
        SessionScreensRig rig = returned();
        SessionScreensRig.Music unknown = rig.new Music(false);
        AndroidBoundaries.field(unknown.activity, "requestId", 0L);
        unknown.home();
        unknown.connect();

        assertFalse(unknown.attached());
        assertTrue(rig.new Music().attached());
        assertEquals(0, rig.count("bubble"));
    }

    @Test public void aRebuiltWindowKeepsItsRequestThroughTheDevicesSleep() throws Exception {
        SessionScreensRig rig = new SessionScreensRig();
        SessionScreensRig.Music original = rig.musicPlays("Sender");
        long request = rig.desk.music().screenRequestId();
        original.activity.getClass().getField("changing").setBoolean(original.activity, true);
        original.call("onPause");
        original.call("onStop");
        original.call("onDestroy");
        rig.desk.music().onDeviceAsleep();

        SessionScreensRig.Music replacement = rig.new Music();

        assertEquals(request, rig.desk.music().screenRequestId());
        assertTrue(replacement.attached());
        assertFalse(replacement.finishing());
    }

    @Test public void aHintCancelledByResumeDoesNotLeaveTheScreenBeforeBinding()
            throws Exception {
        for (boolean bindBeforeResume : new boolean[] {false, true}) {
            SessionScreensRig rig = returned();
            SessionScreensRig.Music pending = rig.new Music(false);
            pending.call("onUserLeaveHint");
            pending.call("onPause");
            if (bindBeforeResume) pending.connect();
            pending.call("onResume");
            if (!bindBeforeResume) pending.connect();

            assertTrue(pending.attached());
            assertFalse(pending.finishing());
            assertEquals(0, rig.count("bubble"));
        }
    }

    @Test public void aConfigurationStopDoesNotConfirmThePendingHint() throws Exception {
        SessionScreensRig rig = returned();
        SessionScreensRig.Music pending = rig.new Music(false);
        pending.call("onUserLeaveHint");
        pending.call("onPause");
        pending.activity.getClass().getField("changing").setBoolean(pending.activity, true);
        pending.call("onStop");
        pending.connect();

        assertTrue(pending.attached());
        assertFalse(pending.finishing());
        assertEquals(0, rig.count("bubble"));
        pending.call("onDestroy");
        assertTrue(rig.new Music().attached());
    }

    @Test public void aDeviceStopBeforeBindingKeepsTheAttachedPresentationHidden()
            throws Exception {
        SessionScreensRig rig = soundRequested();
        SessionScreensRig.Music pending = rig.new Music(false);
        pending.call("onStop");
        pending.type.getClassLoader().loadClass("tv.mooncast.receiver.MusicDisplay")
                .getField("awake").setBoolean(null, false);
        pending.connect();

        assertTrue(pending.attached());
        assertFalse(pending.finishing());
        assertEquals(0, rig.count("bubble"));
        rig.desk.music().onScreenReturned();
        assertEquals("the stopped screen still needs to be brought back", 1,
                rig.count("music asked"));
    }

    @Test public void beingStoppedCannotRestoreARequestTheServiceCancelledForSleep()
            throws Exception {
        SessionScreensRig rig = soundRequested();
        SessionScreensRig.Music pending = rig.new Music(false);
        pending.call("onStop");
        rig.desk.music().onDeviceAsleep();
        pending.connect();

        assertFalse(pending.attached());
        assertTrue(pending.finishing());
        assertEquals(0, rig.count("music asked"));
    }

    @Test public void aWindowNotYetStartedIsNotMistakenForAStoppedPresentation() throws Exception {
        SessionScreensRig rig = soundRequested();
        SessionScreensRig.Music pending = rig.new Music(false);
        pending.connect();
        assertTrue(pending.attached());

        rig.desk.music().onScreenReturned();

        assertEquals(0, rig.count("music asked"));
    }

    @Test public void backBeforeBindingSurvivesANewIntentForTheSameSession() throws Exception {
        SessionScreensRig rig = soundRequested();
        SessionScreensRig.Music pending = rig.new Music(false);
        long first = rig.desk.music().screenRequestId();
        pending.back();
        assertFalse("Back waits for the service", pending.finishing());
        assertTrue("a return requests the same session again", rig.desk.music().onAppOpened(false));
        long returned = rig.desk.music().screenRequestId();
        assertNotEquals(first, returned);
        pending.newIntent(returned);
        rig.homeOpen = true;
        rig.happened.clear();

        pending.connect();

        assertTrue("the queued Back still closes its window", pending.finishing());
        assertFalse("the session ends at the delayed binding", rig.desk.inSession());
        assertEquals(1, rig.count("home screen closed"));
        assertEquals(0, rig.count("bubble"));
        assertTrue("playback is silenced", rig.silenced);
    }

    private SessionScreensRig soundRequested() {
        SessionScreensRig rig = new SessionScreensRig();
        rig.sessionOpens("Sender");
        rig.desk.onSoundOpened();
        rig.media.pass(NowPlaying.OPEN_DELAY_MS);
        rig.happened.clear();
        return rig;
    }

    private void replace(SessionScreensRig rig, boolean newSession) {
        if (newSession) rig.sessionOpens("Sender");
        else rig.media.pass(NowPlaying.CLOSE_DELAY_MS);
        rig.desk.onSoundOpened();
        rig.media.pass(NowPlaying.OPEN_DELAY_MS);
    }
}
