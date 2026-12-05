package tv.mooncast.receiver;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.SystemClock;

/**
 * The way of the home screen to the settings "Ouvrir les réglages" of the card that offers the
 * remote of the card opens, and back: which screen opens ({@link SettingScreens#remote}), the way
 * itself ({@link RemoteTrip}), and what the home screen keeps of it while the system builds
 * it again. Out of {@link MainActivity}, which tells it when it is in front, paused, opened
 * again and stopped. Used from the main thread only.
 */
final class RemoteSetting {
    /** The key of what the home screen keeps of the way in its Bundle: no preference. */
    private static final String KEPT = "remoteTrip";

    private final Activity home;
    private final Handler main;
    /** What the home screen tells once it stays in front, before the way back is judged. */
    private final Runnable staysInFront;
    /** Reads again what the card says and draws it, after the way changed. */
    private final Runnable changed;
    private final RemoteTrip trip = new RemoteTrip();
    private final Runnable deadline = this::neverLeft;
    private final Runnable judged = this::judgeBack;
    private RemoteScreens.Choice screen;

    RemoteSetting(Activity home, Handler main, Runnable staysInFront, Runnable changed) {
        this.home = home;
        this.main = main;
        this.staysInFront = staysInFront;
        this.changed = changed;
    }

    /**
     * Reads again which screen "Ouvrir les réglages" opens, the screens noted closed or spent at
     * this opening passed over.
     */
    RemoteScreens.Choice read() {
        screen = SettingScreens.remote(home, trip.passedOver());
        return screen;
    }

    /** The screen read last ({@link #read}). */
    RemoteScreens.Choice screen() {
        return screen;
    }

    /** Whether the viewer is away to the screen "Ouvrir les réglages" opened. */
    boolean away() {
        return !trip.mayLeave();
    }

    RemoteTrip.Stage stage() {
        return trip.stage();
    }

    /**
     * Shows the disclosure before the settings, when this device has a settings screen to open.
     *
     * @return whether the card moved to the disclosure
     */
    boolean disclose() {
        if (screen == null || screen.kind == RemoteScreens.Kind.NONE || !trip.mayLeave()) {
            return false;
        }
        trip.disclose();
        changed.run();
        return true;
    }

    /** Whether the card says "Le réglage est activé". */
    boolean saysOn() {
        return trip.saysOn();
    }

    /**
     * "Ouvrir les réglages": opens the screen read last, unless the viewer is already away to one;
     * a screen that refuses to open, or the page of the setting whose service the system no
     * longer lists, is noted closed, and the card tells the next way.
     *
     * @return whether a screen of the settings now lies over the home screen
     */
    boolean open() {
        if (!trip.mayOpen() || screen == null) return false;
        Intent setting = SettingScreens.of(home, screen);
        // Told before the screen is made: one that cannot be is noted closed, not the last.
        trip.left(screen.component(), screen.kind.oneChance(), SystemClock.uptimeMillis());
        try {
            if (setting == null) throw new IllegalStateException("No setting screen");
            home.startActivity(setting);
            main.postDelayed(deadline, RemoteTrip.CLOSED_WITHIN_MS);
            returns().left(SystemClock.elapsedRealtime());
            new LogcatLog().info("The home card opened " + screen + " for the remote of the card");
            return true;
        } catch (RuntimeException refused) {
            new LogcatLog().warn("The settings for the remote of the card could not be opened",
                    refused);
            told(trip.refused());
            return false;
        }
    }

    /**
     * The home screen is in front again: the answers of its cards hear it, then what the way
     * back says, once it stays in front.
     * Android takes a screen it builds again through being in front even when it lies under
     * another one, paused in the same message: judged there, the way was over while the
     * viewer was still in the settings, and "Le réglage est activé" never said. Ahead of the queue, it comes before the screen
     * is drawn: posted behind, it came 450 ms after the card of the receiver on the bench.
     */
    void inFront() {
        main.removeCallbacks(judged);
        main.postAtFrontOfQueue(judged);
    }

    /** The home screen is paused: what "Ouvrir les réglages" opened came over it. */
    void paused() {
        main.removeCallbacks(judged);
        main.removeCallbacks(deadline);
    }

    /** MoonCast was opened again over the home screen (Home on the settings, then MoonCast). */
    void openedAgain() {
        trip.openedAgain();
    }

    /**
     * See {@link RemoteTrip#stopped}. Left for anything but the settings it opened, the home
     * screen ends the way for the service of the card's remote ({@link RemoteReturn}).
     */
    void stopped(boolean rebuilt, boolean underSession, boolean asleep) {
        trip.stopped(rebuilt, underSession, asleep);
        if (!rebuilt && !asleep
                && returns().homeStopped(underSession, SystemClock.elapsedRealtime())) {
            new LogcatLog().info("The home screen was left while the viewer was away to the"
                    + " settings: the service of the card's remote brings nothing back");
        }
    }

    /**
     * The home screen is destroyed: closed, unless it may be {@code rebuilt} from its Bundle,
     * which keeps the way ({@link #save}), as when the system takes it down while memory runs
     * short.
     */
    void destroyed(boolean rebuilt) {
        if (!rebuilt && returns().homeClosed()) {
            new LogcatLog().info("The home screen closed while the viewer was away to the"
                    + " settings: the service of the card's remote brings nothing back");
        }
    }

    /** "Continuer" on "Le réglage est activé". */
    void onSaid() {
        trip.onSaid();
    }

    void save(Bundle state) {
        state.putStringArrayList(KEPT, trip.kept());
    }

    void restore(Bundle state) {
        // A saved home screen can come from a build that offered the remote.
        if (BuildConfig.CARD_REMOTE_AVAILABLE) trip.keep(state.getStringArrayList(KEPT));
    }

    /** The home screen stayed in front: the answers hear it first, then the viewer is back. */
    private void judgeBack() {
        staysInFront.run();
        main.removeCallbacks(deadline);
        returns().over();
        told(trip.back(RemoteOffer.serviceOn(home), SystemClock.uptimeMillis()));
    }

    /**
     * The home screen was never left after "Ouvrir les réglages": what it opened closed at
     * once.
     */
    private void neverLeft() {
        returns().over();
        told(trip.neverLeft(RemoteOffer.serviceOn(home)));
    }

    /**
     * Whether the service of the card's remote, once on, brings the home screen back: one for
     * the process, which the screen does not have yet as it is made.
     */
    private RemoteReturn returns() {
        return ((ReceiverApp) home.getApplication()).remoteReturn();
    }

    private void told(RemoteTrip.Outcome outcome) {
        if (outcome == RemoteTrip.Outcome.NOTHING) return;
        new LogcatLog().info("Back from the settings for the remote of the card: " + outcome
                + ", the card says " + trip.stage() + (trip.closed().isEmpty() ? ""
                        : "; noted closed: " + trip.closed()) + (trip.spent().isEmpty() ? ""
                        : "; tried once at this opening: " + trip.spent()));
        changed.run();
    }
}
