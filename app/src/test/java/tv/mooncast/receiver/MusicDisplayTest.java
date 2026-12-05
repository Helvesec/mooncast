package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.os.Bundle;
import android.view.Display;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.LongConsumer;
import java.util.function.LongSupplier;
import java.util.function.Predicate;
import org.junit.Test;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.media.FailureCause;
import tv.mooncast.receiver.media.HandRunThread;
import tv.mooncast.receiver.music.NowPlaying;

/** Real launch and activity code, with Android's power readings and calls recorded. */
public class MusicDisplayTest {
    @Test public void automaticMusicUsesTheSameInteractiveBoundaryAsDisplayPower()
            throws Exception {
        for (boolean awake : new boolean[] {false, true}) {
            for (int state : new int[] {Display.STATE_UNKNOWN, Display.STATE_OFF,
                    Display.STATE_ON, Display.STATE_DOZE, Display.STATE_DOZE_SUSPEND,
                    Display.STATE_ON_SUSPEND}) {
                Rig rig = new Rig();
                rig.awake(awake);
                rig.state(state);
                assertEquals(awake, rig.open(MusicActivity.class));
                assertEquals("awake=" + awake + ", display=" + state,
                        awake ? List.of("start", "asked") : List.of("asleep"), rig.events);
                if (awake) assertFalse(rig.requestedWake());
            }
        }
    }

    @Test public void automaticMusicDoesNotGuessWhenThePowerServiceIsMissing() throws Exception {
        Rig rig = new Rig();
        set(rig.context, "power", null);
        assertFalse(rig.open(MusicActivity.class));
        assertEquals(List.of("asleep"), rig.events);
    }

    @Test public void displayServicesDoNotOverrideAnInteractiveDevice() throws Exception {
        for (String missing : List.of("displays", "display")) {
            Rig rig = new Rig();
            if (missing.equals("display")) set(rig.displays(), "display", null);
            else set(rig.context, missing, null);
            assertTrue(rig.open(MusicActivity.class));
            assertEquals(missing, List.of("start", "asked"), rig.events);
        }
    }

    @Test public void deliberateMusicKeepsItsWakeIntentionWhenTheDeviceSleeps() throws Exception {
        Rig rig = new Rig();
        rig.awake(false);
        rig.wake = true;
        assertTrue(rig.open(MusicActivity.class));
        assertEquals(List.of("start", "asked"), rig.events);
        assertTrue(rig.requestedWake());
    }

    @Test public void aPermissionCallbackCannotChangeTheCapturedIntention() throws Exception {
        for (boolean requested : new boolean[] {false, true}) {
            Rig rig = new Rig();
            rig.wake = requested;
            set(rig.alerts, "onAccess", (Runnable) () -> {
                rig.wake = !requested;
                rig.requestId = 42;
            });
            assertTrue(rig.open(MusicActivity.class));
            assertEquals(requested, rig.requestedWake());
            assertEquals(41, rig.requestedId());
        }
    }

    @Test public void aRefusalRetainsItsIdentityAfterAReentrantPermissionCallback()
            throws Exception {
        Rig rig = new Rig();
        rig.awake(false);
        set(rig.alerts, "onAccess", (Runnable) () -> rig.requestId = 42);
        assertFalse(rig.open(MusicActivity.class));
        assertEquals(List.of(41L), rig.asleepIds);
    }

    @Test public void theLastPowerReadSeesSleepBeforeItsBroadcastArrives() throws Exception {
        Rig rig = new Rig();
        // The permission query began awake; power changes before the actual launch.
        set(rig.alerts, "onAccess", (Runnable) () -> {
            try { rig.awake(false); }
            catch (Exception failure) { throw new AssertionError(failure); }
        });
        rig.open(MusicActivity.class);
        assertEquals(List.of("asleep"), rig.events);
    }

    @Test public void wakingDoesNotReplayARejectedMusicLaunch() throws Exception {
        Rig rig = new Rig();
        rig.awake(false);
        rig.open(MusicActivity.class);
        rig.awake(true);
        assertEquals(List.of("asleep"), rig.events);
        rig.open(MusicActivity.class);
        assertEquals(List.of("asleep", "start", "asked"), rig.events);
    }

    @Test public void aFrameworkRefusalDoesNotClaimThatTheScreenWasOpened() throws Exception {
        Rig rig = new Rig();
        set(rig.context, "refuseStart", true);
        assertFalse(rig.open(MusicActivity.class));
        assertEquals("the existing missing-screen watch still hears the refusal",
                List.of("asked"), rig.events);
    }

    @Test public void aRejectedMusicRequestCannotRaiseTheCardEvenIfItsCallbackWakesTheDevice()
            throws Exception {
        Rig rig = new Rig();
        rig.awake(false);
        rig.afterRefusal = () -> {
            try { rig.awake(true); }
            catch (Exception failure) { throw new AssertionError(failure); }
        };
        FailureBoard failures = new FailureBoard(new FailureBoard.Host() {
            @Override public void openCard() { rig.events.add("card"); }
            @Override public void onSays(boolean says) { }
            @Override public void after(long delayMs, Runnable task) { }
            @Override public void cancel(Runnable task) { }
        });
        ScreensUnderCard screens = new ScreensUnderCard(failures, (screen, name) -> {
            try { return rig.open(screen); }
            catch (Exception failure) { throw new AssertionError(failure); }
        });
        screens.sayFailure(FailureCause.NOT_FOUND);
        rig.events.clear();

        screens.openMusic();

        assertEquals(List.of("asleep"), rig.events);
        assertEquals(true, get(get(rig.context, "power"), "awake"));
    }

    @Test public void otherScreenLaunchesKeepTheirExistingPowerRules() throws Exception {
        for (Class<?> screen : List.of(MediaActivity.class, MirrorActivity.class,
                PairingCodeActivity.class, FailureCardActivity.class)) {
            Rig rig = new Rig();
            rig.awake(false);
            rig.state(Display.STATE_OFF);
            rig.open(screen);
            assertEquals(screen.getSimpleName(), List.of("start", "asked"), rig.events);
        }
    }

    @Test public void aLateAutomaticActivityCancelsItsRequestBeforeAttachment()
            throws Exception {
        for (boolean asleepBeforeCreate : new boolean[] {false, true}) {
            ActivityRig rig = new ActivityRig();
            rig.awake(!asleepBeforeCreate);
            rig.create(false);
            rig.awake(false);
            rig.connect();
            assertTrue(rig.finishing());
            assertFalse(rig.turnsScreenOn());
            assertEquals(List.of("asleep"), rig.musicEvents());
            assertEquals(List.of(41L), rig.musicRequestIds());
        }
    }

    @Test public void deliberateAndRestoredActivitiesReachTheirExistingAttachmentRules()
            throws Exception {
        for (boolean restored : new boolean[] {false, true}) {
            ActivityRig rig = new ActivityRig();
            rig.awake(false);
            rig.request(true);
            rig.create(restored);
            assertFalse(rig.finishing());
            assertEquals(1, rig.layouts());
            assertEquals(!restored, rig.turnsScreenOn());
            rig.connect();
            assertEquals(List.of("attach"), rig.musicEvents());
            assertEquals(List.of(41L), rig.musicRequestIds());
        }
    }

    @Test public void theMusicScreenIsUncoveredFromResumeUntilPause() throws Exception {
        ActivityRig rig = new ActivityRig();
        rig.create(false);
        assertFalse(rig.uncovered());
        rig.call("onStart");
        assertFalse(rig.uncovered());
        rig.call("onResume");
        assertTrue(rig.uncovered());
        rig.call("onPause");
        assertFalse(rig.uncovered());
        rig.call("onResume");
        assertTrue(rig.uncovered());
        rig.call("onPause");
        rig.call("onStop");
        assertFalse(rig.uncovered());
    }

    @Test public void aNewSessionKeepsItsWakeThroughTheScreensaversEarlyPause() throws Exception {
        deliberateOpeningUnderScreensaver(false);
    }

    @Test public void anExplicitAppOpeningKeepsItsWakeThroughTheScreensaversEarlyPause()
            throws Exception {
        deliberateOpeningUnderScreensaver(true);
    }

    private void deliberateOpeningUnderScreensaver(boolean reused) throws Exception {
        ActivityRig rig = new ActivityRig();
        rig.request(!reused);
        rig.create(false);
        if (reused) rig.newIntent(true, 42);
        assertTrue(rig.turnsScreenOn());

        earlyPause(rig);

        // WindowManager still needs this permission at the relayout after the initial pause.
        assertTrue("the screensaver's early pause must not consume the opening",
                rig.turnsScreenOn());
        rig.call("onResume");
        assertTrue(rig.turnsScreenOn());
        rig.call("onPause");
        rig.call("onStop");
        assertFalse("stopping ends this opening's wake permission", rig.turnsScreenOn());
        rig.call("onStart");
        rig.call("onResume");
        assertFalse("a later return does not inherit it", rig.turnsScreenOn());
    }

    @Test public void anAutomaticReturnRemainsDisarmedThroughTheSameEarlyPause() throws Exception {
        ActivityRig rig = new ActivityRig();
        rig.awake(false);
        rig.create(false);
        assertFalse(rig.turnsScreenOn());

        earlyPause(rig);

        assertFalse(rig.turnsScreenOn());
        rig.connect();
        assertTrue(rig.finishing());
        assertEquals(List.of("asleep"), rig.musicEvents());
        assertEquals(List.of(41L), rig.musicRequestIds());
        assertFalse(rig.turnsScreenOn());
    }

    /** Android 11's observed order: creation, start, resume, then pause three ms later. */
    private void earlyPause(ActivityRig rig) throws Exception {
        HandRunThread main = new HandRunThread();
        rig.call("onStart");
        rig.call("onResume");
        main.postDelayed(() -> {
            try { rig.call("onPause"); }
            catch (Exception failure) { throw new AssertionError(failure); }
        }, 3);
        main.pass(3);
    }

    @Test public void aReusedActivityReplacesAndDisarmsItsWakeIntention() throws Exception {
        ActivityRig rig = new ActivityRig();
        rig.request(true);
        rig.create(false);
        assertTrue(rig.turnsScreenOn());
        rig.call("onPause");
        assertTrue("a pause can precede the first window relayout", rig.turnsScreenOn());
        rig.call("onStop");
        assertFalse(rig.turnsScreenOn());
        rig.newIntent(false);
        assertFalse(rig.turnsScreenOn());
        rig.newIntent(true);
        assertTrue(rig.turnsScreenOn());
        rig.newIntent(false);
        assertFalse(rig.turnsScreenOn());
    }

    @Test public void stoppingBeforeTheFirstResumeAlsoDisarmsTheOpening() throws Exception {
        ActivityRig rig = new ActivityRig();
        rig.request(true);
        rig.create(false);
        rig.call("onStop");
        assertFalse(rig.turnsScreenOn());
    }

    @Test public void anActivityWithNoLaunchIntentionCannotWakeTheDevice() throws Exception {
        ActivityRig rig = new ActivityRig();
        set(rig.activity, "intent", null);
        rig.create(false);
        assertFalse(rig.turnsScreenOn());
    }

    @Test public void anAttachedActivityIsNotRejectedAsANewRequestDuringSleep() throws Exception {
        ActivityRig rig = new ActivityRig();
        rig.create(false);
        AndroidBoundaries.field(rig.activity, "attached", true);
        rig.awake(false);
        rig.connect();
        assertEquals(List.of("attach"), rig.musicEvents());
    }

    @Test public void homeRetainsItsOwnIdentityWhenAnotherIntentArrivesBeforeBinding()
            throws Exception {
        ActivityRig rig = new ActivityRig();
        rig.create(false);
        rig.call("onUserLeaveHint");
        rig.call("onPause");
        rig.call("onStop");
        rig.newIntent(false, 42);
        rig.connect();
        assertEquals(List.of("left"), rig.musicEvents());
        assertEquals(List.of(41L), rig.musicRequestIds());
    }

    @Test public void homeIsReportedOnceEvenWhenTheWindowFinishedBeforeBinding() throws Exception {
        ActivityRig rig = new ActivityRig();
        rig.create(false);
        rig.call("onUserLeaveHint");
        rig.call("onPause");
        rig.call("onStop");
        assertTrue(rig.finishing());
        rig.connect();
        rig.connect();
        assertEquals(List.of("left"), rig.musicEvents());
        assertEquals(List.of(41L), rig.musicRequestIds());
    }

    @Test public void aNewIntentIsNotTreatedAsTheEarlierReconstruction() throws Exception {
        ActivityRig rig = new ActivityRig();
        rig.create(true);
        rig.newIntent(false, 42);
        rig.awake(false);
        rig.connect();
        assertEquals(List.of("asleep"), rig.musicEvents());
        assertEquals(List.of(42L), rig.musicRequestIds());
    }

    @Test public void aFailureCardCanOnlyFollowAReturnWhileTheDeviceIsInteractive()
            throws Exception {
        Rig rig = new Rig();
        Class<?> type = rig.runtime.loadClass("tv.mooncast.receiver.FailureCards");
        Constructor<?> constructor = type.getDeclaredConstructor(rig.contextType,
                android.os.Handler.class, ReceiverLog.class, OneCardAtATime.class);
        constructor.setAccessible(true);
        Object cards = constructor.newInstance(rig.context, null, ReceiverLog.NONE, null);
        Method mayReopen = type.getDeclaredMethod("mayReopen");
        mayReopen.setAccessible(true);
        assertEquals(true, mayReopen.invoke(cards));
        rig.awake(false);
        assertEquals(false, mayReopen.invoke(cards));
    }

    private static AndroidBoundaries runtime(Predicate<String> application) {
        return new AndroidBoundaries(application)
                .replace("android.content.Context", RecordingContext.class)
                .replace("android.content.Intent", RecordingIntent.class)
                .replace("android.os.PowerManager", RecordingPower.class)
                .replace("android.hardware.display.DisplayManager", RecordingDisplays.class)
                .replace("android.view.Display", RecordingDisplay.class)
                .replace("android.app.Activity", RecordingActivity.class)
                .replace("tv.mooncast.receiver.ScreenAlerts", RecordingAlerts.class);
    }

    private static final class Rig {
        final List<String> events = new ArrayList<>();
        final List<Long> asleepIds = new ArrayList<>();
        boolean wake;
        long requestId = 41;
        Runnable afterRefusal = () -> { };
        final AndroidBoundaries runtime = runtime(name ->
                name.equals("tv.mooncast.receiver.ScreenOpener")
                        || name.equals("tv.mooncast.receiver.MusicDisplay")
                        || name.equals("tv.mooncast.receiver.FailureCards")
                        || name.equals("tv.mooncast.receiver.FailureBoard$Host")
                        || name.startsWith("tv.mooncast.receiver.MirrorScreenAccess")
                        || name.equals("tv.mooncast.receiver.ScreenLaunch"));
        final Class<?> type = runtime.loadClass("tv.mooncast.receiver.ScreenOpener");
        final Class<?> contextType = runtime.loadClass("android.content.Context");
        final Class<?> alertsType = runtime.loadClass("tv.mooncast.receiver.ScreenAlerts");
        final Object context = contextType.getConstructor().newInstance();
        final Object alerts = alertsType.getConstructor().newInstance();
        final Object opener;

        Rig() throws Exception {
            set(context, "events", events);
            set(alerts, "events", events);
            Constructor<?> constructor = type.getDeclaredConstructor(contextType, alertsType,
                    ReceiverLog.class, BooleanSupplier.class, LongSupplier.class,
                    LongConsumer.class);
            constructor.setAccessible(true);
            opener = constructor.newInstance(context, alerts, ReceiverLog.NONE,
                    (BooleanSupplier) () -> wake,
                    (LongSupplier) () -> requestId, (LongConsumer) id -> {
                        asleepIds.add(id);
                        events.add("asleep");
                        afterRefusal.run();
                    });
        }

        void awake(boolean awake) throws Exception { set(get(context, "power"), "awake", awake); }
        Object displays() throws Exception { return get(context, "displays"); }
        void state(int state) throws Exception { set(get(displays(), "display"), "state", state); }
        boolean requestedWake() throws Exception {
            Object intent = get(context, "request");
            return (boolean) intent.getClass().getMethod("getBooleanExtra", String.class,
                    boolean.class).invoke(intent, MusicDisplay.WAKE, false);
        }
        long requestedId() throws Exception {
            Object intent = get(context, "request");
            return (long) intent.getClass().getMethod("getLongExtra", String.class,
                    long.class).invoke(intent, MusicDisplay.REQUEST, 0L);
        }
        boolean open(Class<?> screen) throws Exception {
            Method method = type.getDeclaredMethod("open", Class.class, String.class, String.class);
            method.setAccessible(true);
            return (boolean) method.invoke(opener, screen, "screen", "sender");
        }
    }

    private static final class ActivityRig {
        final AndroidBoundaries runtime = runtime(name ->
                name.equals("tv.mooncast.receiver.MusicActivity")
                        || name.equals("tv.mooncast.receiver.MusicDisplay")
                        || name.equals("tv.mooncast.receiver.SessionExit"))
                .replace("tv.mooncast.receiver.ReceiverService", RecordingService.class)
                .replace("tv.mooncast.receiver.ReceiverService$Connection", Connection.class)
                .replace("tv.mooncast.receiver.PairingCodeBoard", RecordingBoard.class)
                .replace("tv.mooncast.receiver.PairingCodeBoard$Under", RecordingBoard.Under.class)
                .replace("tv.mooncast.receiver.card.MusicScreenView", RecordingScreen.class)
                .replace("tv.mooncast.receiver.music.NowPlaying", RecordingMusic.class);
        final Class<?> type = runtime.loadClass("tv.mooncast.receiver.MusicActivity");
        final Object activity = type.getConstructor().newInstance();
        Object music;
        Object connected;

        ActivityRig() throws Exception { request(false); }
        void awake(boolean awake) throws Exception { set(get(activity, "power"), "awake", awake); }
        private Object intent(boolean wake, long id) throws Exception {
            Class<?> type = runtime.loadClass("android.content.Intent");
            Object request = type.getConstructor(runtime.loadClass("android.content.Context"),
                    Class.class).newInstance(activity, MusicActivity.class);
            type.getMethod("putExtra", String.class, boolean.class)
                    .invoke(request, MusicDisplay.WAKE, wake);
            type.getMethod("putExtra", String.class, long.class)
                    .invoke(request, MusicDisplay.REQUEST, id);
            return request;
        }
        void request(boolean wake) throws Exception { set(activity, "intent", intent(wake, 41)); }
        void newIntent(boolean wake) throws Exception { newIntent(wake, 41); }
        void newIntent(boolean wake, long id) throws Exception {
            Method method = type.getDeclaredMethod("onNewIntent",
                    runtime.loadClass("android.content.Intent"));
            method.setAccessible(true);
            method.invoke(activity, intent(wake, id));
        }
        void connect() throws Exception {
            Class<?> service = runtime.loadClass("tv.mooncast.receiver.ReceiverService");
            if (connected == null) connected = service.getConstructor().newInstance();
            music = get(connected, "music");
            Object binder = AndroidBoundaries.allocate(runtime.loadClass(
                    "tv.mooncast.receiver.ReceiverService$Connection"));
            set(binder, "bound", connected);
            type.getMethod("onServiceConnected", android.content.ComponentName.class,
                    android.os.IBinder.class).invoke(activity, null, binder);
        }
        Object musicEvents() throws Exception { return get(music, "events"); }
        Object musicRequestIds() throws Exception { return get(music, "ids"); }
        boolean finishing() throws Exception { return (boolean) get(activity, "finishing"); }
        boolean uncovered() throws Exception {
            return (boolean) type.getMethod("uncovered").invoke(activity);
        }
        boolean turnsScreenOn() throws Exception {
            return (boolean) get(activity, "turnsScreenOn");
        }
        int layouts() throws Exception { return (int) get(activity, "layouts"); }
        void create(boolean restored) throws Exception {
            Method create = type.getDeclaredMethod("onCreate", Bundle.class);
            create.setAccessible(true);
            try {
                create.invoke(activity, restored ? AndroidBoundaries.allocate(Bundle.class) : null);
            } catch (InvocationTargetException failure) {
                if (!(failure.getCause() instanceof LayoutReached)) throw failure;
                AndroidBoundaries.field(activity, "card", runtime.loadClass(
                        "tv.mooncast.receiver.card.MusicScreenView")
                        .getConstructor().newInstance());
            }
        }
        void call(String name) throws Exception {
            Method method = type.getDeclaredMethod(name);
            method.setAccessible(true);
            method.invoke(activity);
        }
    }

    private static Object get(Object target, String name) throws Exception {
        return target.getClass().getField(name).get(target);
    }

    private static void set(Object target, String name, Object value) throws Exception {
        target.getClass().getField(name).set(target, value);
    }

    public static class RecordingContext {
        public RecordingPower power = new RecordingPower();
        public RecordingDisplays displays = new RecordingDisplays();
        public List<String> events = new ArrayList<>();
        public RecordingIntent request;
        public boolean refuseStart;
        public <T> T getSystemService(Class<T> type) {
            if (type == RecordingPower.class) return type.cast(power);
            if (type == RecordingDisplays.class) return type.cast(displays);
            throw new AssertionError(type);
        }
        public void startActivity(RecordingIntent intent) {
            if (refuseStart) throw new IllegalStateException("refused");
            request = intent;
            events.add("start");
        }
    }

    public static final class RecordingPower {
        public boolean awake = true;
        public boolean isInteractive() { return awake; }
    }

    public static final class RecordingDisplays {
        public RecordingDisplay display = new RecordingDisplay();
        public RecordingDisplay getDisplay(int id) {
            assertEquals(Display.DEFAULT_DISPLAY, id);
            return display;
        }
    }

    public static final class RecordingDisplay {
        public int state = Display.STATE_ON;
        public int getState() { return state; }
    }

    public static final class RecordingIntent {
        private final Map<String, Boolean> extras = new HashMap<>();
        private final Map<String, Long> ids = new HashMap<>();
        public RecordingIntent(RecordingContext context, Class<?> screen) { }
        public RecordingIntent addFlags(int flags) { return this; }
        public RecordingIntent putExtra(String name, boolean value) {
            extras.put(name, value);
            return this;
        }
        public boolean getBooleanExtra(String name, boolean fallback) {
            return extras.getOrDefault(name, fallback);
        }
        public RecordingIntent putExtra(String name, long value) {
            ids.put(name, value);
            return this;
        }
        public long getLongExtra(String name, long fallback) {
            return ids.getOrDefault(name, fallback);
        }
    }

    public static final class RecordingAlerts {
        public List<String> events = new ArrayList<>();
        public Runnable onAccess = () -> { };
        public MirrorScreenAccess access() {
            onAccess.run();
            return MirrorScreenAccess.GRANTED;
        }
        public void onAsked(Class<?> screen, String name, String sender) { events.add("asked"); }
    }

    public static class RecordingActivity extends RecordingContext {
        public boolean finishing;
        public boolean turnsScreenOn;
        public RecordingIntent intent;
        public int layouts;
        public RecordingIntent getIntent() { return intent; }
        public void setIntent(RecordingIntent given) { intent = given; }
        public void setTurnScreenOn(boolean wake) { turnsScreenOn = wake; }
        public void finish() { finishing = true; }
        public boolean isFinishing() { return finishing; }
        public boolean isChangingConfigurations() { return false; }
        public void setContentView(int layout) { layouts++; throw new LayoutReached(); }
        protected void onCreate(Bundle state) { }
        protected void onNewIntent(RecordingIntent intent) { }
        protected void onStart() { }
        protected void onResume() { }
        protected void onPause() { }
        protected void onUserLeaveHint() { }
        protected void onSaveInstanceState(Bundle state) { }
        protected void onStop() { }
        protected void onDestroy() { }
    }

    public static final class RecordingBoard {
        public interface Under { void onCodeCover(boolean opaque); }
    }

    public static final class RecordingScreen {
        public void stopFollowing() { }
    }

    public static final class RecordingMusic {
        public final List<String> events = new ArrayList<>();
        public final List<Long> ids = new ArrayList<>();
        public void onScreenRequestAsleep(long id) { ids.add(id); events.add("asleep"); }
        public void onScreenRequestLeft(long id) { ids.add(id); events.add("left"); }
        public boolean attach(NowPlaying.Screen screen, long id) {
            ids.add(id);
            events.add("attach");
            return false;
        }
    }

    public static final class RecordingService {
        public final RecordingMusic music = new RecordingMusic();
        public RecordingMusic music() { return music; }
        public RecordingBoard pairingCodes() { return null; }
    }

    public static final class Connection extends android.os.Binder {
        public RecordingService bound;
        public RecordingService service() { return bound; }
    }

    /** Stops at the first UI call; the wake intention must already have been applied. */
    public static final class LayoutReached extends RuntimeException { }
}
