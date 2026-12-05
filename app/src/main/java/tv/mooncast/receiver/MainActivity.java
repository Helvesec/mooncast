package tv.mooncast.receiver;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.content.res.Resources;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.View;
import tv.mooncast.receiver.card.CardScene;
import tv.mooncast.receiver.keys.OkPress;

/**
 * The screen shown when the app is opened: a card of glass that says the name senders see,
 * whether they can find the receiver, and what to do when they cannot (see {@link HomeCard});
 * before it, one card at a time, what is missing: the permission, a screen that could not be
 * shown, the place of the service in the foreground, the notifications (see
 * {@link HomeMessages}), each with buttons that take the focus and its halo.
 * The card lies over whatever is on screen when the app may display over other apps, on a
 * television; anywhere else this screen draws the scene of MoonCast under it, and takes it
 * away again the moment the permission is given (the full-screen card rule). Back closes
 * the card. Opening it also starts the receiver, should it not be running; on a device held
 * in hand, so does coming back to it.
 */
public final class MainActivity extends Activity
        implements ReceiverService.Observer, ServiceConnection {
    private static final int NOTIFICATIONS_REQUEST = 1;
    private static final String ANSWERED = "answered";
    private static final String ASKS_NOTIFICATIONS = "asksNotifications";
    private static final String UNDER_CARD = "stoppedUnderCard";
    private static final String CARD_OPENED = "cardOpened";

    private View root;
    private CardScene scene;
    private HomeCardViews views;
    /** What the receiver is at, as the service last said; null until it said, and once left. */
    private Readiness readiness;
    /** The card last shown, the message it said, and what was last logged of the receiver. */
    private HomeCard shown;
    private HomeMessages.Message shownMessage;
    private String diagnosed;
    /** The messages the viewer answered since the app was opened (see {@link RemoteOffer}). */
    private final HomeAnswers answers = new HomeAnswers();
    /** Whether the card offers the service that gives the card of the music the remote. */
    private boolean offersRemote;
    /** Whether the card asks, before the dialog of Android, to let the app show notifications. */
    private boolean asksNotifications;
    /** What the card has to say of the permission, of a screen not shown, of the foreground. */
    private MirrorScreenAccess.Offer offer = MirrorScreenAccess.Offer.NOTHING;
    private Unshown unshown;
    private ForegroundPlace.Note foregroundNote = ForegroundPlace.Note.NONE;
    /** Until when the card says "Nouvel essai…", measured by {@link SystemClock#uptimeMillis}. */
    private long retryingUntil;
    /** Whether the card is shown, hidden under a screen of a session, or going. */
    private final HomeCover cover = new HomeCover();
    /** Whether a screen of a session is in front, as the app knows it (ReceiverApp). */
    private SessionFront sessionScreens;
    private final Runnable covered = this::onCovered;
    private final Runnable render = this::render;
    /** The setting screen the system named could not be opened: only the command is left. */
    private boolean settingFailed;
    /** What the screen last read of what is missing; the log is told of each change. */
    private String accessShown;
    /** Whether this screen has told of a place the system refused, since it was last left. */
    private boolean foregroundTold;
    /** The system refused this screen the start of the service; the service is to be told. */
    private boolean startRefused;
    /** This screen was just built, which started the service: its first start does not. */
    private boolean justBuilt;
    /** Whether this screen is resumed: not while the settings the card opened lie over it. */
    private boolean resumed;
    private final Handler main = new Handler(Looper.getMainLooper());
    /** The way to the settings of the remote of the card, read again with what is missing. */
    private final RemoteSetting remote = new RemoteSetting(this, main, answers::inFront,
            this::lookAgain);
    /**
     * Reads the permission again while this screen is in front: it can be given from a
     * computer, by the command shown here, without this screen ever leaving the front.
     */
    private final WhileInFront screenAccess = new WhileInFront(new WhileInFront.Timer() {
        @Override public void after(long delayMs, Runnable task) {
            main.postDelayed(task, delayMs);
        }

        @Override public void cancel(Runnable task) {
            main.removeCallbacks(task);
        }
    }, this::lookAgain);
    private ReceiverService service;
    private boolean bound;
    private final HomeMusicOpening musicOpening = new HomeMusicOpening();

    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        return OkPress.afterCardOpen(event, false, new LogcatLog()) || super.dispatchKeyEvent(event);
    }

    @Override protected void onCreate(Bundle savedState) {
        super.onCreate(savedState);
        musicOpening.read(savedState != null, getIntent().getFlags(),
                ((ReceiverApp) getApplication()).remoteReturn().returning());
        setContentView(R.layout.main_activity);
        buildCard();
        sessionScreens = ((ReceiverApp) getApplication()).sessionScreens();
        sessionScreens.watch(covered);
        // The ground is the one the permission calls for from the first frame.
        lay(OverlayAccess.read(this));
        startReceiver(LaunchRequest.ofScreenBuilt(savedState, getIntent()));
        justBuilt = true;
        // Built again by the system, the screen goes on where it was: the app was not opened.
        if (savedState == null) {
            asksNotifications = asksForNotifications();
        } else {
            asksNotifications = savedState.getBoolean(ASKS_NOTIFICATIONS);
            answers.keep(savedState.getStringArrayList(ANSWERED));
            answers.keepUnderCard(savedState.getBoolean(UNDER_CARD));
            answers.keepCardOpened(savedState.getBoolean(CARD_OPENED));
            remote.restore(savedState);
        }
        // Built again by the system under the screen of a session, which turns and changes
        // its size by itself: this screen never hears that one come in front.
        if (sessionScreens.inFront()) onCovered();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putBoolean(ASKS_NOTIFICATIONS, asksNotifications);
        state.putStringArrayList(ANSWERED, answers.kept());
        state.putBoolean(UNDER_CARD, answers.keptUnderCard());
        state.putBoolean(CARD_OPENED, answers.keptCardOpened());
        remote.save(state);
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        musicOpening.read(false, intent.getFlags(),
                ((ReceiverApp) getApplication()).remoteReturn().returning());
        // Home on the setting the card opened, then MoonCast again: the app is opened again.
        // Not when the service of the card's remote, just turned on there, brings it back.
        if (((ReceiverApp) getApplication()).remoteReturn().returning()) {
            new LogcatLog().info("The service of the card's remote brought the home screen back");
        } else if (answers.openingRequested()) {
            new LogcatLog().info("The app was opened again over what the home card opened:"
                    + " its cards ask again");
            remote.openedAgain();
        }
        startReceiver(LaunchRequest.ofScreenUp(intent));
        if (service != null && musicOpening.take() && service.music().onAppOpened(true)) {
            apply(cover.musicInFront());
        }
    }

    /**
     * Where the receiver ends with the app, coming back to this screen starts it again: it
     * stopped a minute after the app was left, and binding to it alone would bring back a
     * service that ends the moment this screen is left. See {@link Lifetime}.
     */
    @Override protected void onStart() {
        super.onStart();
        if (!justBuilt && Lifetime.endsWithApp(ThisDevice.kind(this))) {
            startReceiver(LaunchRequest.NONE);
        }
        justBuilt = false;
        bound = bindService(new Intent(this, ReceiverService.class), this,
                Context.BIND_AUTO_CREATE);
    }

    /**
     * Also when the user comes back from the setting, which may only have covered this screen.
     * The answers hear it with the way back, once the screen stays in front (RemoteSetting).
     */
    @Override protected void onResume() {
        resumed = true;
        super.onResume();
        remote.inFront();
        screenAccess.inFront();
        // Back from the settings the card opened: in the middle again, before it is drawn.
        size();
        apply(cover.homeInFront(sessionScreens.inFront()));
    }

    @Override protected void onPause() {
        screenAccess.gone();
        remote.paused();
        resumed = false;
        size();
        super.onPause();
    }

    @Override protected void onStop() {
        // Left, the screen asks again what was answered the next time it is in front: on a
        // television without the permission, Home does not close it. A device that sleeps
        // left nothing.
        boolean asleep = !getSystemService(PowerManager.class).isInteractive();
        remote.stopped(isChangingConfigurations(), sessionScreens.inFront(), asleep);
        if (answers.stopped(isChangingConfigurations(), sessionScreens.inFront(), asleep)) {
            new LogcatLog().info("The viewer left the home screen: its cards ask again");
        }
        if (service != null) {
            service.stopObserving(this);
            // The card of the music, or of a sound, may come over what is in front now.
            service.music().onHomeLeft(!isChangingConfigurations()
                    && !sessionScreens.inFront() && !asleep);
            service.media().onAppHome(false, sessionScreens.inFront());
            // Said once: the next opening says it only if the system refused again. A
            // screen the system takes down to build it again has not been left.
            if (foregroundTold && !isChangingConfigurations()) {
                service.foreground().onTold();
                foregroundTold = false;
            }
        }
        service = null;
        cover.stopped();
        // What the card last heard of the service is old once it is left: it says nothing
        // more until the service, bound again, says what the receiver is at (onReadiness).
        // Else the card asked again of the permission shows a moment before the one that
        // says what could not be shown meanwhile.
        readiness = null;
        if (bound) {
            unbindService(this);
            bound = false;
        }
        super.onStop();
    }

    @Override protected void onDestroy() {
        // Not finishing, the screen may be built again from its Bundle, which keeps the way to
        // the settings: taken down by the system, as memory runs short, it was not closed.
        remote.destroyed(!isFinishing());
        sessionScreens.stopWatching(covered);
        views.close();
        super.onDestroy();
    }

    @Override public void onServiceConnected(ComponentName name, IBinder binder) {
        service = ((ReceiverService.Connection) binder).service();
        tellStartRefused();
        // One card at a time: the card of a failure this screen came over goes.
        if (cover.endsAFailure(sessionScreens.inFront())) service.failures().over();
        // A sound in its card leaves it for its screen, which comes over this one.
        service.media().onAppHome(true, false);
        // The music of a session plays on behind the app: its screen comes in front instead,
        // and the card hides under it or closes, as under any screen of a session. Otherwise
        // no card of the music comes over this screen while it is in front.
        boolean musicComes = service.music().onAppOpened(musicOpening.take());
        if (musicComes) {
            apply(cover.musicInFront());
            if (cover.leaving()) return;
        }
        // The service knows of a session that could not be shown, and of a place in the
        // foreground the system refused it: read before it says what the receiver is at,
        // so that the card says first what it has to say first.
        lookAgain();
        service.observe(this);
        apply(cover.heard(musicComes, sessionScreens.inFront()));
    }

    @Override public void onServiceDisconnected(ComponentName name) {
        service = null;
    }

    @Override public void onReadiness(Readiness now) {
        readiness = now;
        render();
    }

    /** Finds the card, and the scene it lies on where it cannot lie over other apps. */
    private void buildCard() {
        root = findViewById(R.id.home_root);
        scene = findViewById(R.id.home_scene);
        views = new HomeCardViews(this, findViewById(R.id.home_shade), this::press, () -> {
            startActivity(new Intent(this, PrivacyPolicyActivity.class));
            answers.cardOpened();
        });
        root.addOnLayoutChangeListener((view, left, top, right, bottom, oldLeft, oldTop,
                oldRight, oldBottom) -> {
            if (right - left != oldRight - oldLeft || bottom - top != oldBottom - oldTop) {
                view.post(this::size);
            }
        });
    }

    /**
     * Shows the first message the card has to say, or what it says of {@link #readiness},
     * and logs what it no longer says.
     */
    private void render() {
        main.removeCallbacks(render);
        if (readiness == null || cover.leaving()) return;
        long now = SystemClock.uptimeMillis();
        boolean retrying = now < retryingUntil;
        if (retrying) main.postAtTime(render, retryingUntil);
        HomeMessages.Message message = HomeMessages.first(foregroundNote, unshown, offer,
                asksNotifications, offersRemote, remote.saysOn(), answers.answered(unshown));
        HomeCard next = message != null
                ? HomeMessages.card(message, this::getString, foregroundNote, unshown, offer,
                        MirrorScreenAccess.adbCommand(getPackageName()), remote.screen(),
                        remote.stage())
                : HomeCard.of(readiness, this::getString, retrying,
                        SettingScreens.network(this) != null, DeviceWord.of(this));
        String diagnosis = HomeCard.diagnosis(readiness);
        if (!diagnosis.equals(diagnosed)) {
            diagnosed = diagnosis;
            new LogcatLog().info(diagnosis);
        }
        boolean first = shown == null;
        boolean otherMessage = !first && message != shownMessage;
        if (!first && !otherMessage && next.equals(shown)) return;
        if (first || otherMessage) {
            new LogcatLog().info("The home card says " + (message == null ? "the receiver"
                    : message));
            // Said once: see onStop.
            if (message == HomeMessages.Message.FOREGROUND) foregroundTold = true;
        }
        boolean otherActions = first || otherMessage || !shown.actions.equals(next.actions);
        shown = next;
        shownMessage = message;
        int lifetime = LifetimeWords.text(ThisDevice.kind(this));
        views.draw(next, message == null && lifetime != 0 ? getString(lifetime) : null,
                first || otherMessage);
        // A remote control lands on the button that does what the card is for.
        if (otherActions) views.focusTheLastButton();
        size();
        // Each message comes in as a card of its own.
        apply(cover.drawn(first || otherMessage));
    }

    /**
     * Sizes the card for the width of the screen, and keeps it under the row of the name and
     * the clock of the scene; see {@link HomeCardViews#size}. Beside the settings the card
     * opened while they lie over this screen, in the middle from the moment it is back.
     */
    private void size() {
        if (shown == null) return;
        Resources resources = getResources();
        views.size(root.getWidth() > 0 ? root.getWidth()
                : resources.getDisplayMetrics().widthPixels, remote.away() && !resumed);
        views.keepClear(scene.getVisibility() != View.VISIBLE ? 0
                : HomeCard.sceneClearance(root.getHeight(),
                        resources.getFraction(R.fraction.card_logo_top, 1, 1),
                        resources.getDimensionPixelSize(R.dimen.home_scene_row),
                        resources.getDimensionPixelSize(R.dimen.home_gutter)));
    }

    /**
     * What the card lies on: the scene of MoonCast, or nothing, the card alone over what is
     * on screen. Read again each second while this screen is in front, so that the scene
     * comes and goes as the permission is taken or given.
     */
    private void lay(MirrorScreenAccess access) {
        CardGround ground = CardGround.of(CardGround.Card.HOME, access, ThisDevice.kind(this));
        cover.lay(ground);
        boolean onScene = ground == CardGround.SCENE;
        if ((scene.getVisibility() == View.VISIBLE) == onScene) return;
        new LogcatLog().info("The home card lies " + (onScene ? "on the scene of MoonCast"
                : "over what is on screen"));
        scene.setVisibility(onScene ? View.VISIBLE : View.GONE);
        // Over its scene the screen is opaque for Android: what is under it stops being
        // drawn, and the screen turns with the device, not with what is under it.
        setTranslucent(!onScene);
        size();
    }

    @Override public void onBackPressed() {
        leave();
    }

    /**
     * A screen of a session came in front of the card: the card closes, or hides until this
     * screen is in front again (HomeCover). One card on screen at a time.
     */
    private void onCovered() {
        HomeCover.Step step = cover.sessionInFront();
        if (step == HomeCover.Step.NOTHING) return;
        new LogcatLog().info("A screen of a session came in front of the home card: " + step);
        apply(step);
    }

    /** Does what HomeCover says of the card. */
    private void apply(HomeCover.Step step) {
        switch (step) {
            case SHOW:
                views.enter();
                // A card that waited hidden lost its focus as it hid.
                views.focusTheLastButton();
                break;
            case HIDE:
                views.hide();
                break;
            case CLOSE:
                views.hide();
                main.removeCallbacks(render);
                finish();
                break;
            default:
                break;
        }
    }

    /** Takes the card away, then closes this screen. */
    private void leave() {
        if (!cover.leave()) return;
        main.removeCallbacks(render);
        views.leave(this::finish);
    }

    /** "Réessayer": the receiver tries again at once, and the card says so a moment. */
    private void tryAgain() {
        retryingUntil = SystemClock.uptimeMillis() + HomeCard.RETRYING_MS;
        if (service != null) service.tryAgainNow();
        render();
    }

    /** What a button of the card does. */
    private void press(HomeCard.Action action) {
        switch (action) {
            case CLOSE:
                leave();
                break;
            case CONNECTION:
                openConnectionSetting();
                break;
            case RETRY:
                tryAgain();
                break;
            case ALLOW:
                openOverlaySetting();
                break;
            case OPEN_SETTINGS:
                openRemoteSetting();
                break;
            default:
                answer(action);
                break;
        }
    }

    /**
     * "Plus tard" or "Continuer": the message shown gives way to the next one, until the
     * app is opened again. "Continuer" on the notifications opens the dialog of Android.
     */
    private void answer(HomeCard.Action action) {
        HomeMessages.Message message = shownMessage;
        if (message == null) return;
        if (message == HomeMessages.Message.REMOTE && action == HomeCard.Action.CONTINUE
                && remote.disclose()) {
            new LogcatLog().info("The viewer continued to the accessibility disclosure");
            return;
        }
        answers.answer(message, unshown);
        new LogcatLog().info("The viewer answered " + message + " with " + action);
        // What could not be shown is said once: the service forgets it.
        if (message == HomeMessages.Message.UNSHOWN && service != null) {
            service.unshownAnswered(unshown);
        }
        if (message == HomeMessages.Message.REMOTE_ON) remote.onSaid();
        if (message == HomeMessages.Message.NOTIFICATIONS && action == HomeCard.Action.CONTINUE
                && asksForNotifications()) {
            new LogcatLog().info("Asking the viewer whether the app may show notifications");
            requestPermissions(new String[] {NotificationAsk.PERMISSION},
                    NOTIFICATIONS_REQUEST);
            answers.cardOpened();
        }
        render();
    }

    private void openConnectionSetting() {
        Intent setting = SettingScreens.network(this);
        try {
            if (setting == null) throw new IllegalStateException("No setting screen");
            startActivity(setting);
            answers.cardOpened();
        } catch (RuntimeException refused) {
            new LogcatLog().warn("The settings of the network could not be opened", refused);
        }
    }

    /**
     * Tells the service, once this screen is bound to it, that the system refused to start
     * it: bound, the service runs all the same, and ends with this screen.
     */
    private void tellStartRefused() {
        if (service == null || !startRefused) return;
        startRefused = false;
        service.foreground().onStartRefused();
    }

    /**
     * Reads again what can change while this screen is in front, and shows it: whether a
     * session can open the screen by itself, and what gives it the permission when it cannot
     * (the setting of the system where there is one, the command that grants it from a
     * computer); what could not be shown for want of it; the place of the service in the
     * foreground the system refused, while the app was closed or still; whether the app may
     * still ask to show notifications. Read every second while this screen is in front:
     * nothing is drawn, and the focus is left where it is, unless what there is to say has
     * changed.
     */
    private void lookAgain() {
        MirrorScreenAccess access = OverlayAccess.read(this);
        lay(access);
        // The system is asked for its setting screen only when there is something to grant.
        offer = access.offer(access == MirrorScreenAccess.CAN_BE_GRANTED && !settingFailed
                && SettingScreens.overlay(this) != null);
        // Until the service is bound again, the card keeps what it last heard of it.
        if (service != null) {
            unshown = service.unshownScreen();
            foregroundNote = service.foreground().note();
        }
        asksNotifications &= asksForNotifications();
        // The flavor of the settings is read, and logged, once on every television, the service
        // on or not: where it is on already, as on a Philips television, nothing else reads it.
        if (ThisDevice.kind(this) == DeviceKind.TELEVISION) SettingScreens.flavor(this);
        // The screens of the settings are asked for only while the card offers the service.
        offersRemote = RemoteOffer.dueOn(this);
        if (offersRemote) remote.read();
        String shows = "\"Display over other apps\": " + access + ", the home screen offers "
                + offer + (unshown == null ? "" : " and says what could not be shown ("
                + unshown + ")") + "; the place of the service in the foreground: "
                + foregroundNote + "; " + RemoteOffer.screenSaid(offersRemote, remote.screen());
        if (!shows.equals(accessShown)) {
            accessShown = shows;
            new LogcatLog().info(shows);
        }
        render();
    }

    /**
     * "Ouvrir les réglages" on the card that offers the remote of the card: the screen chosen for
     * this device ({@link RemoteScreens}), from where the viewer turns the service on, and Android
     * warns them. Not answered: back from there the card says what comes next
     * ({@link RemoteTrip}); coming back from that screen is not an opening ({@link RemoteOffer}).
     */
    private void openRemoteSetting() {
        if (remote.open()) answers.cardOpened();
    }

    private void openOverlaySetting() {
        Intent setting = SettingScreens.overlay(this);
        try {
            if (setting == null) throw new IllegalStateException("No setting screen");
            startActivity(setting);
            answers.cardOpened();
        } catch (RuntimeException refused) {
            new LogcatLog().warn("The setting \"Display over other apps\" could not be opened",
                    refused);
            settingFailed = true;
            lookAgain();
        }
    }

    /**
     * Whether the card asks the viewer to let the app show notifications, and "Continuer"
     * then the dialog of the system: on Android 13 or later, until the viewer allowed or
     * refused. See {@link NotificationAsk}.
     */
    private boolean asksForNotifications() {
        String permission = NotificationAsk.PERMISSION;
        return NotificationAsk.asks(Build.VERSION.SDK_INT,
                checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED,
                shouldShowRequestPermissionRationale(permission));
    }

    @Override public void onRequestPermissionsResult(int request, String[] permissions,
            int[] results) {
        if (request != NOTIFICATIONS_REQUEST) return;
        // No result at all when the dialog was left, or could not be shown.
        Boolean granted = results.length == 0 ? null
                : results[0] == PackageManager.PERMISSION_GRANTED;
        new LogcatLog().info(NotificationAsk.answer(granted));
        // The service posts its notification again, which the system now shows.
        if (Boolean.TRUE.equals(granted)) startReceiver(LaunchRequest.NONE);
    }

    /**
     * Starts the service, passing on what {@code launch} holds of the request this screen
     * was just handed: a test bench sets its options that way, the service not being
     * reachable from outside the app. It takes a {@link LaunchRequest} and no request of
     * the system, which the system hands this screen again each time it builds it.
     */
    private void startReceiver(LaunchRequest launch) {
        Intent start = new Intent(this, ReceiverService.class);
        if (launch.extras() != null) start.putExtras(launch.extras());
        try {
            startForegroundService(start);
        } catch (RuntimeException refused) {
            new LogcatLog().warn("The receiver service could not be started", refused);
            startRefused = true;
            tellStartRefused();
        }
    }
}
