package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import org.junit.Test;

/**
 * The service of the card's remote, turned on in the settings "Ouvrir les réglages" opened,
 * brings the home screen back, which says "Le réglage est activé": once the viewer turned it
 * on, they stayed in the settings until they found Back alone, four screens deep on a
 * Philips television.
 */
public class RemoteReturnTest {
    /** When "Ouvrir les réglages" opened the settings, in the time of elapsedRealtime. */
    private static final long T0 = 5_000_000;
    private final RemoteReturn returns = new RemoteReturn();

    @Test public void theServiceTurnedOnWhileTheViewerIsAwayBringsTheHomeScreenBackOnce() {
        returns.left(T0);
        assertFalse(returns.returning());
        assertTrue(returns.serviceConnected(T0 + 1_000));
        assertTrue(returns.returning());
        // Connected again (Android binds it again), it brings nothing more.
        assertFalse(returns.serviceConnected(T0 + 1_000));
        returns.over();
        assertFalse(returns.returning());
        assertFalse(returns.serviceConnected(T0 + 1_000));
    }

    /** As the television starts, or turned on without the card: nothing comes in front. */
    @Test public void neverOutsideAWayToTheSettings() {
        assertFalse(returns.serviceConnected(T0 + 1_000));
        assertFalse(returns.returning());
        returns.left(T0);
        returns.over();
        assertFalse(returns.serviceConnected(T0 + 1_000));
        assertFalse(returns.returning());
    }

    /** Each new way to the settings brings it back once again. */
    @Test public void eachWayBringsItBackOnce() {
        for (int way = 0; way < 2; way++) {
            returns.left(T0);
            assertTrue(returns.serviceConnected(T0 + 1_000));
            assertFalse(returns.serviceConnected(T0 + 1_000));
            returns.over();
        }
    }

    /**
     * Home on the settings the card opened: the home screen, which lay under them, stops. The
     * way ends there, and the service turned on later by another way brings nothing in front.
     * So does a screen of a session that comes over it, and the home screen closed.
     */
    @Test public void theHomeScreenLeftForAnythingButTheSettingsEndsTheWay() {
        returns.left(T0);
        assertTrue(returns.homeStopped(false, T0 + RemoteReturn.COVERED_WITHIN_MS));
        assertFalse(returns.serviceConnected(T0 + RemoteReturn.COVERED_WITHIN_MS + 6_000));
        assertFalse(returns.returning());
        returns.left(T0);
        assertTrue(returns.homeStopped(true, T0 + 1_000));
        assertFalse(returns.serviceConnected(T0 + 2_000));
        returns.left(T0);
        assertTrue(returns.homeClosed());
        assertFalse(returns.serviceConnected(T0 + 2_000));
        // Ended, or never begun, it says so no more.
        assertFalse(returns.homeClosed());
        assertFalse(returns.homeStopped(true, T0 + 3_000));
    }

    /**
     * On a device whose settings hide the home screen whole, Android stops it as they come
     * over it: within the time Android gives them to be drawn, the stop is theirs, and the
     * service turned on there still brings the home screen back.
     */
    @Test public void theStopOfTheSettingsComingOverTheHomeScreenKeepsTheWay() {
        returns.left(T0);
        assertFalse(returns.homeStopped(false, T0 + RemoteReturn.COVERED_WITHIN_MS - 1));
        assertTrue(returns.serviceConnected(T0 + 30_000));
        // Bringing the home screen back, the way is no more one a stop ends.
        assertFalse(returns.homeStopped(false, T0 + 60_000));
        assertTrue(returns.returning());
    }

    /** Ten minutes after "Ouvrir les réglages" at the latest, the way is over. */
    @Test public void theWayEndsTenMinutesAfterItBeganAtTheLatest() {
        assertEquals(10 * 60_000L, RemoteReturn.AWAY_AT_MOST_MS);
        returns.left(T0);
        assertTrue(returns.serviceConnected(T0 + RemoteReturn.AWAY_AT_MOST_MS - 1));
        returns.over();
        returns.left(T0);
        assertFalse(returns.serviceConnected(T0 + RemoteReturn.AWAY_AT_MOST_MS));
        assertFalse(returns.returning());
        // Over, a service connected once more brings nothing either.
        assertFalse(returns.serviceConnected(T0 + RemoteReturn.AWAY_AT_MOST_MS + 1));
    }

    /**
     * The way begins as the screen of the settings opened, and ends as the home screen judges
     * the way back, whatever it says; the service asks once it is on, on a television only.
     * The request it makes is no opening of the app, which asks again what was answered.
     */
    @Test public void theHomeScreenAndTheServiceTellIt() throws Exception {
        String setting = source("RemoteSetting.java");
        String open = body(setting, "boolean open(");
        assertTrue(open, open.indexOf("returns().left(SystemClock.elapsedRealtime());")
                > open.indexOf("home.startActivity(setting);"));
        assertTrue(body(setting, "private void judgeBack(").contains("returns().over();"));
        assertTrue(body(setting, "private void neverLeft(").contains("returns().over();"));
        String cardRemoteService = new String(Files.readAllBytes(new File(
                "src/github/java/tv/mooncast/receiver/CardRemoteService.java").toPath()),
                StandardCharsets.UTF_8);
        String service = body(cardRemoteService,
                "protected void onServiceConnected(").replaceAll("\\s+", " ");
        int linked = service.indexOf("link.connected(this);");
        int asked = service.indexOf("if (((ReceiverApp) getApplication()).remoteReturn()"
                + " .serviceConnected(SystemClock.elapsedRealtime())) {");
        assertTrue(service, linked > service.indexOf("disableSelf(); return; }")
                && asked > linked);
        // In front of the launcher: neither seen around the card, nor where Back leads.
        assertTrue(service, service.contains("startActivity(new Intent(this, MainActivity.class)"
                + " .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK"
                + " | Intent.FLAG_ACTIVITY_TASK_ON_HOME));"));
        // Left for anything but the settings, or closed, the home screen ends the way; not
        // built again, nor put to sleep with the device.
        String stopped = body(setting, "void stopped(").replaceAll("\\s+", " ");
        assertTrue(stopped, stopped.contains("if (!rebuilt && !asleep && returns()"
                + ".homeStopped(underSession, SystemClock.elapsedRealtime())) {"));
        assertTrue(body(setting, "void destroyed(").contains(
                "if (!rebuilt && returns().homeClosed()) {"));
        // Taken down by the system and built again from its Bundle, which keeps the way
        // (RemoteTrip.kept), the home screen was not closed: only one that finishes is.
        assertTrue(body(source("MainActivity.java"), "protected void onDestroy(").contains(
                "remote.destroyed(!isFinishing());"));
        String opened = body(source("MainActivity.java"), "protected void onNewIntent(")
                .replaceAll("\\s+", " ");
        assertTrue(opened, opened.contains("if (((ReceiverApp) getApplication()).remoteReturn()"
                + ".returning()) {"));
        assertTrue(opened, opened.indexOf(".returning()) {")
                < opened.indexOf("} else if (answers.openingRequested()) {"));
    }

    private static String source(String name) throws Exception {
        return new String(Files.readAllBytes(new File("src/main/java/tv/mooncast/receiver/"
                + name).toPath()), StandardCharsets.UTF_8);
    }

    private static String body(String source, String declared) {
        int start = source.indexOf(declared);
        assertTrue("no method " + declared, start >= 0);
        return source.substring(start, source.indexOf("\n    }\n", start));
    }
}
