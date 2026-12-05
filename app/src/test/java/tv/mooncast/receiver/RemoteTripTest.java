package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.RemoteTrip.Outcome;
import tv.mooncast.receiver.RemoteTrip.Stage;

/**
 * The way to the settings "Ouvrir les réglages" opens, and what coming back says: on the Philips 55OLED807 the screen opened came back in
 * 296 ms with a toast, and the card said "Prêt" as if nothing had happened (20 November 2026,
 * 11:24:32); the link of that television closes itself in 250 ms.
 */
public class RemoteTripTest {
    private static final String SCREEN = "com.android.tv.settings/com.android.tv.settings.MainSettings";
    /** The page of the setting itself, which has one chance at each opening of the app. */
    private static final String PAGE =
            RemoteScreens.TV_SETTINGS + "/" + RemoteScreens.SERVICE_PAGE_CLASS;
    private final RemoteTrip trip = new RemoteTrip();

    /** Settings stay closed until the separate disclosure has been shown. */
    @Test public void disclosureMustPrecedeOpeningTheSettings() {
        assertFalse(trip.mayOpen());
        trip.disclose();
        assertEquals(Stage.DISCLOSURE, trip.stage());
        assertTrue(trip.mayOpen());
        trip.left(SCREEN, false, 0);
        assertFalse(trip.mayOpen());
        assertEquals(Outcome.NOT_YET, trip.back(false, 9_000));
        assertFalse(trip.mayOpen());
    }

    private Outcome backAfter(long millis, boolean serviceOn) {
        trip.left(SCREEN, false, 1_000);
        return trip.back(serviceOn, 1_000 + millis);
    }

    /** Back within 1 500 ms, the service off: the screen closed by itself, and is noted. */
    @Test public void backAtOnceTheScreenClosedByItself() {
        for (long millis : new long[] {250, 296, 1_499}) {
            RemoteTrip each = new RemoteTrip();
            each.left(SCREEN, false, 1_000);
            assertEquals(millis + " ms", Outcome.CLOSED, each.back(false, 1_000 + millis));
            assertEquals(Collections.singleton(SCREEN), each.closed());
            assertEquals(Stage.DETOUR, each.stage());
            assertTrue(each.mayLeave());
        }
    }

    /** Back after 1 500 ms or more, the service off: a real visit, the steps again. */
    @Test public void backLaterTheServiceIsNotOnYet() {
        assertEquals(Outcome.NOT_YET, backAfter(1_500, false));
        assertEquals(Stage.NOT_YET, trip.stage());
        assertTrue(trip.closed().isEmpty());
        assertTrue(trip.mayLeave());
    }

    /** The service on wins, however soon or late the viewer comes back. */
    @Test public void theServiceOnIsSaidWhateverTheTime() {
        assertEquals(Outcome.ON, backAfter(21_000, true));
        assertTrue(trip.saysOn());
        RemoteTrip soon = new RemoteTrip();
        soon.left(SCREEN, false, 0);
        assertEquals(Outcome.ON, soon.back(true, 250));
        assertTrue(soon.closed().isEmpty());
    }

    /**
     * Home on the settings, then MoonCast: the service on, "Le réglage est activé"; off, a
     * new opening, the screens noted closed forgotten and the card from its first words.
     */
    @Test public void openedAgainAfterHome() {
        trip.left(SCREEN, false, 0);
        trip.openedAgain();
        assertEquals(Outcome.ON, trip.back(true, 30_000));
        RemoteTrip off = new RemoteTrip();
        off.left("settings/Link", false, 0);
        assertEquals(Outcome.CLOSED, off.back(false, 300));
        off.left(SCREEN, false, 1_000);
        off.openedAgain();
        assertEquals(Outcome.NOTHING, off.back(false, 30_000));
        assertTrue(off.closed().isEmpty());
        assertEquals(Stage.ASK, off.stage());
    }

    /** Back from the recent apps, which hand no request: on, or not yet. */
    @Test public void backFromTheRecentApps() {
        assertEquals(Outcome.ON, backAfter(40_000, true));
        RemoteTrip off = new RemoteTrip();
        off.left(SCREEN, false, 0);
        assertEquals(Outcome.NOT_YET, off.back(false, 40_000));
    }

    /**
     * The home screen never left 1 500 ms after "Ouvrir les réglages": what it opened closed before
     * it showed. The service on, it is said all the same.
     */
    @Test public void neverLeftTheScreenClosedBeforeItShowed() {
        trip.left(SCREEN, false, 5_000);
        assertEquals(Outcome.CLOSED, trip.neverLeft(false));
        assertEquals(Collections.singleton(SCREEN), trip.closed());
        RemoteTrip on = new RemoteTrip();
        on.left(SCREEN, false, 5_000);
        assertEquals(Outcome.ON, on.neverLeft(true));
        assertEquals(Outcome.NOTHING, new RemoteTrip().neverLeft(false));
    }

    /** Coming back without "Ouvrir les réglages" says nothing. */
    @Test public void backWithoutLeavingSaysNothing() {
        assertEquals(Outcome.NOTHING, trip.back(false, 1_000));
        assertEquals(Outcome.NOTHING, trip.back(true, 1_000));
        assertFalse(trip.saysOn());
        assertEquals(Stage.ASK, trip.stage());
    }

    /**
     * A second "Ouvrir les réglages" before the screen showed, or while it lies over the card: no
     * departure. It opened the screen again over itself, emptied first. Back, whatever was
     * said, "Ouvrir les réglages" opens again.
     */
    @Test public void aSecondPressWhileAwayDoesNothing() {
        assertTrue(trip.mayLeave());
        trip.left(SCREEN, false, 0);
        assertFalse(trip.mayLeave());
        assertEquals(Outcome.CLOSED, trip.back(false, 100));
        assertTrue(trip.mayLeave());
        trip.left(SCREEN, false, 0);
        trip.back(false, 9_000);
        assertTrue(trip.mayLeave());
        trip.left(SCREEN, false, 0);
        trip.back(true, 9_000);
        assertTrue(trip.mayLeave());
    }

    /** A screen that refused to open is one that closed: noted, the next way told. */
    @Test public void aScreenThatRefusedToOpenIsNoted() {
        trip.left(SCREEN, false, 0);
        assertEquals(Outcome.CLOSED, trip.refused());
        assertEquals(Collections.singleton(SCREEN), trip.closed());
        assertEquals(Stage.DETOUR, trip.stage());
        assertTrue(trip.mayLeave());
    }

    /**
     * "Le réglage est activé" is said once: "Continuer" takes it away, and so does the home
     * screen left otherwise than for the settings, which begins the next opening anew. Neither a
     * session nor sleep nor a rebuild is a leave; nor is the screen of the settings.
     */
    @Test public void theServiceOnIsSaidOnce() {
        backAfter(9_000, true);
        trip.onSaid();
        assertFalse(trip.saysOn());
        RemoteTrip left = new RemoteTrip();
        left.left(SCREEN, false, 0);
        left.back(true, 9_000);
        for (boolean[] stop : new boolean[][] {{true, false, false}, {false, true, false},
            {false, false, true}}) {
            left.stopped(stop[0], stop[1], stop[2]);
            assertTrue(left.saysOn());
        }
        left.left(SCREEN, false, 10_000);
        left.stopped(false, false, false);
        assertTrue("under the settings", left.saysOn());
        left.back(true, 20_000);
        left.stopped(false, false, false);
        assertFalse(left.saysOn());
    }

    /** Left by Home and opened again, the screens noted closed are forgotten. */
    @Test public void theScreensClosedLastAsLongAsTheOpening() {
        backAfter(200, false);
        assertEquals(Collections.singleton(SCREEN), trip.closed());
        trip.stopped(false, false, true);
        assertEquals(Collections.singleton(SCREEN), trip.closed());
        trip.stopped(false, false, false);
        assertTrue(trip.closed().isEmpty());
        assertEquals(Stage.ASK, trip.stage());
    }

    /**
     * Built again by the system while away (the size of the text changed in the settings),
     * the home screen keeps the way, but not the time of the departure: back, the service
     * off, "Le réglage n'est pas encore activé", never a screen taken for closed; on, "Le
     * réglage est activé".
     */
    @Test public void builtAgainTheWayGoesOnWithoutItsTime() {
        trip.left("settings/Link", false, 0);
        trip.back(false, 100);
        trip.left(SCREEN, false, 1_000);
        List<String> kept = trip.kept();
        RemoteTrip rebuilt = new RemoteTrip();
        rebuilt.keep(kept);
        assertFalse(rebuilt.mayLeave());
        assertEquals(Collections.singleton("settings/Link"), rebuilt.closed());
        assertEquals(Outcome.NOT_YET, rebuilt.back(false, 1_100));
        RemoteTrip on = new RemoteTrip();
        on.keep(kept);
        assertEquals(Outcome.ON, on.back(true, 1_100));
        RemoteTrip still = new RemoteTrip();
        still.keep(kept);
        assertEquals(Outcome.NOT_YET, still.neverLeft(false));
        // Nothing kept, or something of another version: the way from its start.
        RemoteTrip nothing = new RemoteTrip();
        nothing.keep(null);
        nothing.keep(Arrays.asList("NO_SUCH_STAGE"));
        assertTrue(nothing.mayLeave());
        assertEquals(Stage.ASK, nothing.stage());
        RemoteTrip home = new RemoteTrip();
        home.keep(new RemoteTrip().kept());
        assertTrue(home.mayLeave());
        assertFalse(home.saysOn());
    }

    /**
     * Back from the page of the setting after a real visit, the service off: spent, it is
     * passed over until the next opening, and the card says "pas encore" with the steps of
     * the next way. Opened on a screen it did not expect, the page may stay empty, and offered
     * again it would be so without end. An ordinary screen is
     * offered again.
     */
    @Test public void thePageVisitedWithoutTheServiceOnIsNotOfferedAgainAtThisOpening() {
        trip.left(PAGE, true, 1_000);
        assertEquals(Outcome.NOT_YET, trip.back(false, 9_000));
        assertEquals(Stage.NOT_YET, trip.stage());
        assertEquals(Collections.singleton(PAGE), trip.spent());
        assertEquals(Collections.singleton(PAGE), trip.passedOver());
        assertTrue("not closed", trip.closed().isEmpty());
        assertTrue(trip.mayLeave());
        RemoteTrip ordinary = new RemoteTrip();
        ordinary.left(SCREEN, false, 1_000);
        assertEquals(Outcome.NOT_YET, ordinary.back(false, 9_000));
        assertTrue(ordinary.passedOver().isEmpty());
        // Built again while away to it: no time, a visit all the same, and spent.
        RemoteTrip rebuilt = new RemoteTrip();
        RemoteTrip away = new RemoteTrip();
        away.left(PAGE, true, 1_000);
        rebuilt.keep(away.kept());
        assertEquals(Outcome.NOT_YET, rebuilt.neverLeft(false));
        assertEquals(Collections.singleton(PAGE), rebuilt.passedOver());
    }

    /**
     * The next opening offers the page again: left by Home and opened again, or Home on the
     * page and MoonCast opened again over it. A device asleep, a screen of a session or the
     * system building the home screen again is no opening.
     */
    @Test public void theNextOpeningOffersThePageAgain() {
        trip.left(PAGE, true, 0);
        trip.back(false, 9_000);
        for (boolean[] stop : new boolean[][] {{true, false, false}, {false, true, false},
            {false, false, true}}) {
            trip.stopped(stop[0], stop[1], stop[2]);
            assertEquals(Collections.singleton(PAGE), trip.passedOver());
        }
        trip.stopped(false, false, false);
        assertTrue(trip.passedOver().isEmpty());
        assertEquals(Stage.ASK, trip.stage());
        RemoteTrip reopened = new RemoteTrip();
        reopened.left(PAGE, true, 0);
        reopened.back(false, 9_000);
        reopened.left(SCREEN, false, 10_000);
        reopened.openedAgain();
        assertEquals(Outcome.NOTHING, reopened.back(false, 40_000));
        assertTrue(reopened.passedOver().isEmpty());
    }

    /**
     * The page closed within 1 500 ms, or refused to open: noted closed, the detour, as any
     * screen. The service on, from the page as from anywhere: "Le réglage est activé", and
     * nothing spent.
     */
    @Test public void thePageClosedLeadsToTheDetourAndTurnedOnSaysSo() {
        trip.left(PAGE, true, 1_000);
        assertEquals(Outcome.CLOSED, trip.back(false, 1_400));
        assertEquals(Stage.DETOUR, trip.stage());
        assertEquals(Collections.singleton(PAGE), trip.closed());
        assertTrue(trip.spent().isEmpty());
        RemoteTrip refused = new RemoteTrip();
        refused.left(PAGE, true, 0);
        assertEquals(Outcome.CLOSED, refused.refused());
        assertEquals(Collections.singleton(PAGE), refused.passedOver());
        RemoteTrip on = new RemoteTrip();
        on.left(PAGE, true, 1_000);
        assertEquals(Outcome.ON, on.back(true, 6_000));
        assertTrue(on.saysOn());
        assertTrue(on.passedOver().isEmpty());
    }

    /**
     * Built again by the system, the home screen keeps the page spent, and that the viewer is
     * away to it: back from it later without the service on, it is spent then. What a version
     * before wrote, the screens after its first three, is not taken for this form.
     */
    @Test public void builtAgainThePageStaysSpent() {
        trip.left("settings/Link", false, 0);
        trip.back(false, 100);
        trip.left(PAGE, true, 1_000);
        trip.back(false, 9_000);
        RemoteTrip rebuilt = new RemoteTrip();
        rebuilt.keep(trip.kept());
        assertEquals(Collections.singleton("settings/Link"), rebuilt.closed());
        assertEquals(Collections.singleton(PAGE), rebuilt.spent());
        assertEquals(Stage.NOT_YET, rebuilt.stage());
        RemoteTrip away = new RemoteTrip();
        away.left(PAGE, true, 1_000);
        RemoteTrip awayRebuilt = new RemoteTrip();
        awayRebuilt.keep(away.kept());
        assertFalse(awayRebuilt.mayLeave());
        assertEquals(Outcome.NOT_YET, awayRebuilt.back(false, 2_000));
        assertEquals(Collections.singleton(PAGE), awayRebuilt.spent());
        RemoteTrip before = new RemoteTrip();
        before.keep(Arrays.asList("DETOUR", "false", "", "settings/Link", "settings/Other"));
        assertTrue(before.mayLeave());
        assertEquals(Stage.ASK, before.stage());
        assertTrue(before.passedOver().isEmpty());
        RemoteTrip tooFew = new RemoteTrip();
        tooFew.keep(Arrays.asList("DETOUR", "false", "", "false", "3", "settings/Link"));
        assertTrue(tooFew.passedOver().isEmpty());
        assertEquals(Stage.ASK, tooFew.stage());
    }
}
