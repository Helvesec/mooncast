package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import org.junit.Test;

/** What the activities, which hold the service through its connection, may call of it. */
public class ReceiverServiceSurfaceTest {
    /**
     * The receiver core tells the service that it changed, that it listens, and that it
     * stops. Called from an activity, the last would end the session and withdraw the
     * announcement while the core goes on: none of the three is the service's to offer.
     */
    @Test public void theActivitiesCannotSpeakForTheReceiverCore() {
        assertFalse("the service is not the host of the receiver core",
                CoreControl.Host.class.isAssignableFrom(ReceiverService.class));
        List<String> ofTheCore = List.of("onCoreChanged", "onListening", "onStopping");
        for (Method offered : ReceiverService.class.getMethods()) {
            assertFalse(offered.toString(), ofTheCore.contains(offered.getName()));
        }
    }

    /**
     * The service makes the cards of the sessions and hands on what a session says to them:
     * what holds them together is in SessionCards, which the service makes once. Each card added its lines to the service, which went
     * past 600 lines again.
     */
    @Test public void theServiceHoldsTheCardsThroughSessionCards() throws Exception {
        String service = new String(Files.readAllBytes(new File(
                "src/main/java/tv/mooncast/receiver/ReceiverService.java").toPath()),
                StandardCharsets.UTF_8);
        assertEquals(1, service.split("new SessionCards\\(", -1).length - 1);
        for (String held : new String[] {"PairingCodeBoard(", "OneCardAtATime(",
                "FailureBoard(", "FailureCards(", "ScreensUnderCard(", "MusicCardWindow(",
                "SoundCardWindow("}) {
            assertFalse(held, service.contains("new " + held));
        }
    }

    @Test public void everyNewVideoTellsTheMusicWhichKeptScreenItFollows() throws Exception {
        assertTrue(source("ReceiverService.java").contains(
                "@Override public void onVideoStarted(boolean follows) {"
                + " desk.music().onVideoStarted(follows); }"));
        assertTrue(source("SessionDesk.java").contains(
                "music.onTrackInfo(track, receivedNs)"));
    }

    @Test public void theSessionHearsWhatWasSeenOnTheMediaScreen() throws Exception {
        assertTrue(source("ReceiverService.java").contains(
                "@Override public void onMediaSeen(String device) { desk.onMediaSeen(device); }"));
    }

    @Test public void trackReceptionIsStampedBeforeItWaitsForTheMainThread() throws Exception {
        String desk = source("SessionDesk.java");
        String method = desk.substring(desk.indexOf("@Override public void onTrackInfo("),
                desk.indexOf("/** Comparison bytes"));
        assertTrue(method.indexOf("long receivedNs = System.nanoTime()")
                < method.indexOf("main.post("));
        assertTrue(method.contains("music.onTrackInfo(track, receivedNs)"));
    }

    /** Both focus shares use the same media teardown and one queued core operation. */
    @Test public void aTakenPlaybackKeepsItsSessionIdentityAcrossTheControlQueue()
            throws Exception {
        String service = source("ReceiverService.java");
        assertTrue(service.contains("@Override public void onPlaybackTaken() {"
                + " core.yieldPlayback(desk.onPlaybackTaken()); }"));
        assertTrue(service.contains("@Override public void onPlaybackTaken(SessionInfo target) {"
                + " media.yieldPlayback(); }"));
        assertTrue(service.contains("@Override public boolean hasSenderSession() {"
                + " return desk.inSession(); }"));
        String desk = source("SessionDesk.java");
        int ended = desk.indexOf("@Override public void end() {");
        assertTrue(ended >= 0);
        assertTrue(desk.substring(ended, desk.indexOf("}", ended))
                .contains("host.onPlaybackTaken(session);"));
        String core = source("CoreControl.java");
        int start = core.indexOf("void yieldPlayback(SessionInfo target) {");
        int end = core.indexOf("void closeSession(SessionInfo target)", start);
        assertTrue(start >= 0 && end > start);
        String yield = core.substring(start, end);
        assertEquals("one queued operation owns both ends", 1,
                yield.split("control.execute", -1).length - 1);
        assertTrue(yield.contains("current.stopPlayback(target);"));
        assertTrue(yield.contains("current.closeSession(target);"));
        assertTrue(service.contains("void endSession(SessionInfo target) {"
                + " core.closeSession(target); }"));
        assertTrue(service.contains("core.stopPlayback(desk.onStoppedHere());"));
        assertFalse("no queued close may look up a replacement session",
                core.contains("closeActiveSession("));
        assertFalse("even stopping media can close an idle session",
                core.contains("current.stopPlayback();"));
        assertTrue(core.substring(end).contains("current.closeSession(target);"));
    }

    /** Back on a screen of a session ends all that plays, whatever it is, by one teardown. */
    @Test public void backEndsWhatPlaysByTheTeardownOfATakenPlayback() throws Exception {
        assertTrue(source("ReceiverService.java").contains(
                "public void onLeftWithBack() { media.onLeftWithBack(); }"));
        String media = source("media/MediaPresenter.java");
        assertTrue(media.contains("public void yieldPlayback() {"
                + " endAll(\"another app takes playback\"); }"));
        assertTrue(media.contains("public void onLeftWithBack() {"
                + " endAll(\"the app was left with Back\"); }"));
    }

    /** A music session supplies its own card; a mirror is not mistaken for that music. */
    @Test public void thePresenterAsksTheLoanWhetherMusicWaitsUnderTheClip() throws Exception {
        String desk = source("SessionDesk.java");
        assertTrue(desk.contains("holder.musicUnder(loan::coveredByTheClipOfItsMusic);"));
        assertTrue("the mirror still has its own screen rule", desk.contains(
                "holder.picturesUnder(() -> loan.lent() && screens.hasPictures());"));
    }

    private static String source(String name) throws Exception {
        return new String(Files.readAllBytes(new File("src/main/java/tv/mooncast/receiver/"
                + name).toPath()), StandardCharsets.UTF_8).replaceAll("\\s+", " ");
    }

    @Test public void aStoppedClipCapturesItsRetainedSenderBeforeTheControlQueue()
            throws Exception {
        String core = source("CoreControl.java");
        int start = core.indexOf("void stopPlayback(SessionInfo target) {");
        int end = core.indexOf("void yieldPlayback(SessionInfo target)", start);
        assertTrue(start >= 0 && end > start);
        String stop = core.substring(start, end);
        assertTrue(stop.contains("current.stopPlayback(target, keptDevice);"));
        int capture = stop.indexOf("String keptDevice = media.keptSenderDevice();");
        assertTrue("capture before clearMedia and off-thread execution", capture >= 0);
        assertTrue(stop, capture < stop.indexOf("control.execute("));
    }
}
