package tv.mooncast.receiver;

import static org.junit.Assert.assertTrue;
import static tv.mooncast.receiver.AndroidBoundaries.allocate;
import static tv.mooncast.receiver.AndroidBoundaries.field;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.graphics.Bitmap;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.airplay.SessionInfo;
import tv.mooncast.receiver.airplay.TestSessions;
import tv.mooncast.receiver.airplay.TrackInfo;
import tv.mooncast.receiver.bubble.BubblePlacementRequests;
import tv.mooncast.receiver.media.FailureCause;
import tv.mooncast.receiver.media.HudFocus;
import tv.mooncast.receiver.media.HudRemote;
import tv.mooncast.receiver.media.MainThread;
import tv.mooncast.receiver.media.MediaPresenter;
import tv.mooncast.receiver.media.Overlay;
import tv.mooncast.receiver.media.SessionMediaBridge;
import tv.mooncast.receiver.media.SoundCard;
import tv.mooncast.receiver.media.TelevisionTracks;
import tv.mooncast.receiver.music.NowPlaying;
import tv.mooncast.receiver.music.SharedFocus;
import tv.mooncast.receiver.music.SoundFocus;
import tv.mooncast.receiver.music.ViewerElsewhere;
import tv.mooncast.receiver.volume.VolumeFace;
import tv.mooncast.receiver.volume.VolumeRoom;

/**
 * The screens of a session, unchanged, over the session desk and the media presenter: their
 * keys and their lifecycle are called as Android calls them, and what reaches Android, the
 * receiver core and the audio output is noted in {@link #happened}.
 */
public final class SessionScreensRig {
    /** Read by the recording boundaries, loaded apart from this class. */
    public static NowPlaying<Bitmap> music;
    public static MediaPresenter presenter;
    public static Session session;
    public static BooleanSupplier closeHome;
    public static MainThread main;
    public static List<String> lifecycleTrace;

    final List<String> happened = new ArrayList<>();
    final List<String> lifecycle = new ArrayList<>();
    private Media mediaInFront;
    private long musicRequestId;
    /** The home screen of the app is open, in its task. */
    boolean homeOpen;
    boolean silenced;
    int focusHeld;
    private final SharedFocus shared;
    final SessionDesk desk;
    final SessionMediaBridge media;
    private final BubblePlacementHub placement;
    BubbleWindow musicBubble;
    BubbleWindow soundBubble;

    SessionScreensRig() {
        // The presenter needs a part of the focus, which needs the thread the bridge runs.
        LateMain main = new LateMain();
        shared = new SharedFocus(new SoundFocus.Platform() {
            @Override public boolean request() { focusHeld++; return true; }
            @Override public void abandon() { focusHeld--; }
        }, main);
        SharedFocus.Part ofSession = shared.part();
        media = new SessionMediaBridge(new MediaHost(), shared.part());
        main.run = media.main;
        placement = new BubblePlacementHub(new BubblePlacementHub.Home() {
            @Override public String packageName() { return null; }
            @Override public boolean owns(int uid, String name) { return false; }
            @Override public boolean isCurrentHome(int uid, String name) { return false; }
        }, "own.app", new BubblePlacementRequests.Queue() {
            @Override public void postDelayed(Runnable task, long ms) {
                main.postDelayed(task, ms);
            }
            @Override public void remove(Runnable task) { main.removeCallbacks(task); }
        }, main::nowMs);
        VolumeBoard volumes = new VolumeBoard(new WhileInFront.Timer() {
            @Override public void after(long delay, Runnable task) {
                media.main.postDelayed(task, delay);
            }
            @Override public void cancel(Runnable task) { media.main.removeCallbacks(task); }
        }, media.main::nowMs, ReceiverLog.NONE);
        desk = new SessionDesk(media.main, ReceiverLog.NONE, () -> "", media.presenter, () -> 0,
                volumes, ofSession, image -> null, () -> new SessionDesk.Cards() {
            @Override public void openMirror() { happened.add("mirror asked"); }
            @Override public void openMusic() { requestMusicScreen(); }
            @Override public NowPlaying.Screen layMusicCard() {
                BubbleWindow window = musicBubble = new BubbleWindow();
                happened.add("bubble");
                return new NowPlaying.Screen() {
                    @Override public void onTrackChanged() {}
                    @Override public void onMusicEnded() {
                        window.remove();
                        happened.add("bubble gone");
                    }
                };
            }
        }, new SessionDesk.Host() {
            @Override public void onSession(boolean open) {
                if (!open) media.presenter.onSessionEnded();
            }
            @Override public void lookAtLifetime() {}
            @Override public void picturesHidden(boolean hidden) {}
            @Override public void soundSilenced(boolean value) { silenced = value; }
            @Override public void onPlaybackTaken(SessionInfo target) {
                media.presenter.yieldPlayback();
            }
            @Override public void endSession(SessionInfo target) {
                happened.add("core closes the session");
            }
        });
        bound();
    }

    /** Records the physical window independently of the card's owner. */
    final class BubbleWindow {
        private final BubblePlacementRequests.Sink position = region -> {};
        boolean shown = true;

        BubbleWindow() {
            placement.attach(position);
            placement.shown(position, this::remove);
        }

        void remove() {
            shown = false;
            placement.detach(position);
            placement.gone(position);
        }
    }

    /** startActivity queues the old window's pause before onMediaEnded posts its Back. */
    private void requestMusicScreen() {
        musicRequestId = desk.music().screenRequestId();
        happened.add("music asked");
        lifecycle.add("music start");
        Media previous = mediaInFront;
        mediaInFront = null;
        if (previous == null) return;
        try {
            if (previous.finishing()) return;
        } catch (Exception failure) {
            throw new AssertionError(failure);
        }
        int flags = ScreenLaunch.flags(MusicActivity.class);
        media.main.post(() -> {
            try {
                if ((flags & Intent.FLAG_ACTIVITY_NO_USER_ACTION) == 0) {
                    lifecycle.add("media user leave");
                    previous.call("onUserLeaveHint");
                }
                lifecycle.add("media pause");
                previous.call("onPause");
            } catch (Exception failure) {
                throw new AssertionError(failure);
            }
        });
    }

    private void bound() {
        main = media.main;
        lifecycleTrace = lifecycle;
        music = desk.music();
        presenter = media.presenter;
        session = new Session() {
            @Override public BooleanSupplier backOnMusicReturn() {
                return desk.backOnMusicReturn();
            }
            @Override public boolean musicLeftOverItsClip() {
                return desk.musicLeftOverItsClip();
            }
            @Override public boolean onMediaScreenLeftForElsewhere(boolean musicLeft) {
                return desk.onMediaScreenLeftForElsewhere(musicLeft);
            }
            @Override public boolean attachScreen(ReceiverService.Screen shown) {
                return desk.attachScreen(shown);
            }
            @Override public void detachScreen(ReceiverService.Screen gone, boolean left) {
                desk.detachScreen(gone, left);
            }
            @Override public boolean keepsScreenUnder(ReceiverService.Screen stopped) {
                return desk.keepsScreenUnder(stopped);
            }
        };
        closeHome = () -> {
            boolean open = homeOpen;
            homeOpen = false;
            happened.add(open ? "home screen closed" : "no home screen");
            return open;
        };
    }

    /** The thread of the bridge, known once the bridge is made. */
    private static final class LateMain implements MainThread {
        MainThread run;
        @Override public void post(Runnable task) { run.post(task); }
        @Override public void postDelayed(Runnable task, long ms) { run.postDelayed(task, ms); }
        @Override public void removeCallbacks(Runnable task) { run.removeCallbacks(task); }
        @Override public long nowMs() { return run == null ? 0 : run.nowMs(); }
    }

    private final class MediaHost implements MediaPresenter.Host {
        @Override public void openMediaScreen() { happened.add("media asked"); }
        @Override public void onViewerLeft() {
            happened.add("core stops the video");
            desk.onStoppedHere();
        }
        @Override public void onPlaybackTaken() {
            SessionInfo target = desk.onPlaybackTaken();
            happened.add(target == null ? "core stops the video"
                    : "core ends " + target.senderName);
        }
        @Override public boolean hasSenderSession() { return desk.inSession(); }
        @Override public void onShowing(boolean showing) { desk.onMediaShowing(showing); }
        @Override public void onSoundCardShowing(boolean showing) {
            desk.music().onSoundCardShowing(showing);
        }
        @Override public void onMediaSeen(String device) { desk.onMediaSeen(device); }
        @Override public void onScreenTakenByDevice(boolean taken) {
            desk.onMediaScreenTaken(taken);
        }
        @Override public void sayFailure(FailureCause cause) { happened.add("failure"); }
        @Override public void onClipUnseen(boolean unseen) { desk.onClipUnseen(unseen); }
        @Override public void onClipEndedAsleep() { desk.onClipEndedAsleep(); }
        @Override public boolean mayLaySoundCards() { return true; }
        @Override public SoundCard laySoundCard() {
            BubbleWindow window = soundBubble = new BubbleWindow();
            happened.add("bubble");
            return new SoundCard() {
                @Override public void show(Overlay shown) {}
                @Override public void lift() {
                    window.remove();
                    happened.add("bubble gone");
                }
            };
        }
    }

    // ---- The sender ----

    void sessionOpens(String sender) {
        desk.onSessionOpened(TestSessions.ofDevice(sender, SessionMediaBridge.DEVICE));
        media.pass(0);
    }

    /** A session, its music on its screen, which is in front. */
    Music musicPlays(String sender) throws Exception {
        sessionOpens(sender);
        desk.onTrackInfo(new TrackInfo("Title", "Artist", "Album"));
        desk.onSoundOpened();
        media.pass(NowPlaying.OPEN_DELAY_MS);
        Music screen = new Music();
        assertTrue("the music screen attaches", screen.attached());
        shared.screenInFront(true);
        return screen;
    }

    /** The clip of the track, its screen over the music's, which Android stopped. */
    Media clipOver(Music music) throws Exception {
        desk.onSessionCovered(true, 1);
        media.pass(0);
        Media screen = video(true);
        desk.onSoundClosed();
        media.pass(0);
        music.call("onPause");
        music.call("onStop");
        media.hudGone();
        return screen;
    }

    /** A video on its screen, its first picture drawn. */
    Media video(boolean musicClip) throws Exception {
        media.play(musicClip);
        Media screen = new Media();
        media.drawn();
        return screen;
    }

    /** What the control thread did reaches here: the session is closed, the media stopped. */
    void coreEnds() {
        media.presenter.onStop();
        desk.onSessionClosed();
        media.pass(0);
    }

    int count(String what) { return (int) happened.stream().filter(what::equals).count(); }

    // ---- The screens, loaded anew each time with Android at recording boundaries ----

    abstract class Shown {
        final Class<?> type;
        final Object activity;

        private final Object binder;
        private final Class<?> keyType;
        private boolean destroyed;

        Shown(String name, boolean connected) throws Exception {
            AndroidBoundaries runtime = new AndroidBoundaries(one ->
                    one.equals("tv.mooncast.receiver." + name)
                            || one.startsWith("tv.mooncast.receiver." + name + "$")
                            || one.equals("tv.mooncast.receiver.SessionExit"))
                    .replace("android.app.Activity", Activity.class)
                    .replace("android.view.KeyEvent", Key.class)
                    .replace("android.os.SystemClock", MediaKeyReceptionTest.RecordingClock.class)
                    .replace("android.view.Window", Glass.class)
                    .replace("android.view.View", Pane.class)
                    .replace("android.view.SurfaceView", SurfacePane.class)
                    .replace("android.widget.ImageView", ImagePane.class)
                    .replace("tv.mooncast.receiver.card.MusicScreenView", MusicPane.class)
                    .replace("tv.mooncast.receiver.card.MusicCard", CardPane.class)
                    .replace("tv.mooncast.receiver.card.GlassPill", PillPane.class)
                    .replace("tv.mooncast.receiver.PairingCodeBoard", Board.class)
                    .replace("tv.mooncast.receiver.PairingCodeBoard$Under", Board.Under.class)
                    .replace("tv.mooncast.receiver.MusicDisplay", AwakeMusicDisplay.class)
                    .replace("tv.mooncast.receiver.ReceiverService", Bound.class)
                    .replace("tv.mooncast.receiver.ReceiverService$Connection",
                            Bound.Connection.class)
                    .replace("tv.mooncast.receiver.VolumeBoard", Volumes.class)
                    .replace("tv.mooncast.receiver.volume.VolumeView", Level.class)
                    .replace("tv.mooncast.receiver.CaptionView", Captions.class)
                    .replace("tv.mooncast.receiver.MediaOverlays", Laid.class)
                    .replace("tv.mooncast.receiver.DeviceWord", Word.class)
                    .replace("tv.mooncast.receiver.LogcatLog", Quiet.class)
                    .replace("tv.mooncast.receiver.AppHomeTask", Homes.class);
            if (name.equals("MusicActivity")) {
                runtime.replace("android.content.Intent", Request.class);
            }
            type = runtime.loadClass("tv.mooncast.receiver." + name);
            keyType = runtime.loadClass("android.view.KeyEvent");
            activity = allocate(type);
            prepare(runtime);
            binder = allocate(runtime.loadClass(
                    "tv.mooncast.receiver.ReceiverService$Connection"));
            bind();
            if (connected) connect();
        }

        /** Android accepts a new binding, including a media screen returning after sleep. */
        void bind() throws Exception {
            field(activity, "bound", true);
            type.getField("unbound").setBoolean(activity, false);
        }

        /** The service is bound: told a moment after the screen asked for it. */
        void connect() throws Exception {
            // Android drops a queued service connection after the client unbinds.
            if (type.getField("unbound").getBoolean(activity)) return;
            type.getMethod("onServiceConnected", android.content.ComponentName.class,
                    android.os.IBinder.class).invoke(activity, null, binder);
        }

        /** Run the destruction Android scheduled for a finished activity. */
        void destroyIfFinishing() throws Exception {
            if (!destroyed && finishing()) {
                call("onDestroy");
                destroyed = true;
            }
        }

        abstract void prepare(AndroidBoundaries runtime) throws Exception;

        void call(String name) throws Exception {
            Class<?> owner = type;
            Method method;
            while (true) {
                try { method = owner.getDeclaredMethod(name); break; }
                catch (NoSuchMethodException absent) {
                    owner = owner.getSuperclass();
                    if (owner == null) throw absent;
                }
            }
            method.setAccessible(true);
            try {
                method.invoke(activity);
            } catch (InvocationTargetException failed) {
                if (failed.getCause() instanceof Error) throw (Error) failed.getCause();
                throw (Exception) failed.getCause();
            }
        }

        /** Back, as Android tells an activity of it: once for each press, as it is let go. */
        void back() throws Exception {
            type.getMethod("onBackPressed").invoke(activity);
        }

        /** Individual framework callbacks, including a release cancelled by a window change. */
        void backKey(boolean down, boolean cancelled) throws Exception {
            Object key = keyType.getConstructor(boolean.class).newInstance(cancelled);
            type.getMethod(down ? "onKeyDown" : "onKeyUp", int.class, keyType)
                    .invoke(activity, android.view.KeyEvent.KEYCODE_BACK, key);
        }

        /** Home, then the launcher in front: the hint, the pause, the stop. */
        void home() throws Exception {
            call("onUserLeaveHint");
            if (this instanceof Music) call("onPause");
            stopped();
        }

        void stopped() throws Exception {
            if (mediaInFront == this) mediaInFront = null;
            shared.screenInFront(false);
            call("onStop");
        }

        boolean finishing() throws Exception {
            return type.getField("finishing").getBoolean(activity);
        }

        boolean attached() throws Exception {
            java.lang.reflect.Field attached = type.getDeclaredField("attached");
            attached.setAccessible(true);
            return attached.getBoolean(activity);
        }

        Object fresh(AndroidBoundaries runtime, String name) throws Exception {
            return allocate(runtime.loadClass(name));
        }
    }

    final class Music extends Shown {
        Music() throws Exception { this(true); }
        Music(boolean connected) throws Exception {
            super("MusicActivity", false);
            if (connected) { call("onStart"); call("onResume"); connect(); }
        }

        void newIntent(long id) throws Exception {
            Class<?> intent = type.getClassLoader().loadClass("android.content.Intent");
            Object request = intent.getConstructor(long.class).newInstance(id);
            Method callback = type.getDeclaredMethod("onNewIntent", intent);
            callback.setAccessible(true);
            callback.invoke(activity, request);
        }

        @Override void prepare(AndroidBoundaries runtime) throws Exception {
            field(activity, "requestId", musicRequestId);
            field(activity, "card", fresh(runtime, "tv.mooncast.receiver.card.MusicScreenView"));
            field(activity, "viewer", new ViewerElsewhere());
            field(activity, "revealKey", -1);
        }
    }

    final class Media extends Shown {
        Media() throws Exception { this(true); }
        Media(boolean connected) throws Exception {
            super("MediaActivity", connected);
            mediaInFront = this;
        }

        void choicesOpen(boolean open) throws Exception {
            java.lang.reflect.Field overlays = type.getDeclaredField("overlays");
            overlays.setAccessible(true);
            field(overlays.get(activity), "choicesOpen", open);
        }

        @Override void prepare(AndroidBoundaries runtime) throws Exception {
            field(activity, "root", fresh(runtime, "android.view.View"));
            field(activity, "soundView", fresh(runtime, "android.view.View"));
            field(activity, "surfaceView", fresh(runtime, "android.view.SurfaceView"));
            field(activity, "photoView", fresh(runtime, "android.widget.ImageView"));
            field(activity, "overlays", fresh(runtime, "tv.mooncast.receiver.MediaOverlays"));
            field(activity, "volume", fresh(runtime, "tv.mooncast.receiver.volume.VolumeView"));
            field(activity, "captions", fresh(runtime, "tv.mooncast.receiver.CaptionView"));
            field(activity, "soundGlass", VolumeRoom.Avoided.NOTHING);
            field(activity, "remote", new HudRemote());
            field(activity, "visible", true);
            field(activity, "awake", true);
        }
    }

    final class Mirror extends Shown {
        Mirror() throws Exception { this(true); }
        Mirror(boolean connected) throws Exception { super("MirrorActivity", connected); }

        @Override void prepare(AndroidBoundaries runtime) throws Exception {
            field(activity, "root", fresh(runtime, "android.view.View"));
            field(activity, "visible", true);
        }
    }

    public static class Activity extends ContextWrapper {
        public boolean finishing;
        public boolean changing;
        public boolean unbound;
        public Activity() { super(null); }
        public boolean isChangingConfigurations() { return changing; }
        public boolean isFinishing() { return finishing; }
        public void finish() { finishing = true; }
        public void setTurnScreenOn(boolean wake) {}
        public void setIntent(Request intent) {}
        protected void onNewIntent(Request intent) {}
        public void unbindService(android.content.ServiceConnection gone) { unbound = true; }
        public void onBackPressed() { finish(); }
        public boolean onKeyDown(int code, Key key) { return true; }
        public boolean onKeyUp(int code, Key key) {
            if (code == android.view.KeyEvent.KEYCODE_BACK && !key.isCanceled()) onBackPressed();
            return true;
        }
        public Glass getWindow() throws Exception { return allocate(Glass.class); }
        protected void onStart() {}
        protected void onResume() {}
        protected void onPause() {}
        protected void onStop() {}
        protected void onDestroy() {}
        protected void onUserLeaveHint() {}
    }
    public static final class Key {
        private final boolean cancelled;
        public Key(boolean cancelled) { this.cancelled = cancelled; }
        public int getRepeatCount() { return 0; }
        public long getEventTime() { return 0; }
        public boolean isCanceled() { return cancelled; }
    }
    public static class Glass {
        public void addFlags(int flags) {}
        public void clearFlags(int flags) {}
    }
    public static class Pane {
        public boolean post(Runnable task) {
            lifecycleTrace.add("view post");
            main.post(() -> { lifecycleTrace.add("view run"); task.run(); });
            return true;
        }
        public void setVisibility(int value) {}
        public int getVisibility() { return 8; }
        public int getWidth() { return 0; }
        public int getHeight() { return 0; }
        public void setAlpha(float value) {}
        public void setTranslationY(float value) {}
    }
    public static class SurfacePane extends Pane {}
    public static class CardPane extends Pane {}
    public static class PillPane extends Pane {}
    public static class ImagePane extends Pane {
        public void setImageBitmap(Bitmap shown) {}
    }
    public static class MusicPane extends Pane {
        public void follow(NowPlaying<Bitmap> music, BooleanSupplier playing, String word) {}
        public void stopFollowing() {}
        public void refresh() {}
        public void wordsCoveredByCard(boolean covered) {}
        public void coveredByOpaqueCard(boolean covered) {}
    }
    public static final class Board {
        public interface Under { void onCodeCover(boolean opaque); }
        public boolean showsCode() { return false; }
        public void watchCover(Under under) {}
        public void unwatchCover(Under under) {}
    }
    public static final class Request {
        public final long id;
        public Request(long id) { this.id = id; }
        public Request(Context context, Class<?> screen) { this(0); }
        public Request addFlags(int flags) { return this; }
    }
    public static final class AwakeMusicDisplay {
        public static boolean awake = true;
        public static boolean lit(Context context) { return awake; }
        public static boolean requested(Request intent) { return false; }
        public static long requestId(Request intent) { return intent == null ? 0 : intent.id; }
    }
    /** What the screens are bound to: each call as ReceiverService answers it. */
    public static final class Bound {
        public NowPlaying<Bitmap> music() { return music; }
        public MediaPresenter media() { return presenter; }
        public Board pairingCodes() { return new Board(); }
        public Volumes volumes() { return new Volumes(); }
        public String senderName() { return "Sender"; }
        public boolean soundPlaying() { return true; }
        public void onLeftWithBack() { presenter.onLeftWithBack(); }
        public BooleanSupplier backOnMusicReturn() { return session.backOnMusicReturn(); }
        public void onMusicScreenLeaving(boolean leaving) {
            presenter.onMusicLeaving(leaving && session.musicLeftOverItsClip());
        }
        public void onMusicScreenLeft() {
            if (session.musicLeftOverItsClip()) presenter.onMusicLeftOverItsClip();
        }
        public boolean onMediaScreenLeftForElsewhere(boolean musicLeft) {
            return session.onMediaScreenLeftForElsewhere(musicLeft);
        }
        public boolean attachScreen(ReceiverService.Screen shown) {
            return session.attachScreen(shown);
        }
        public void detachScreen(ReceiverService.Screen gone, boolean left) {
            session.detachScreen(gone, left);
        }
        public boolean keepsScreenUnder(ReceiverService.Screen stopped) {
            return session.keepsScreenUnder(stopped);
        }
        public static class Connection extends android.os.Binder {
            public Bound service() { return new Bound(); }
        }
    }
    /** The session desk, which only its own package sees, for the bound service. */
    public interface Session {
        BooleanSupplier backOnMusicReturn();
        boolean musicLeftOverItsClip();
        boolean onMediaScreenLeftForElsewhere(boolean musicLeft);
        boolean attachScreen(ReceiverService.Screen shown);
        void detachScreen(ReceiverService.Screen gone, boolean left);
        boolean keepsScreenUnder(ReceiverService.Screen stopped);
    }
    public static final class Volumes {
        public void read(VolumeFace face) {}
        public void leave(VolumeFace face) {}
    }
    public static final class Level extends Pane implements VolumeFace {
        public void keepClearOf(VolumeRoom.Avoided avoided) {}
        @Override public void onVolume(tv.mooncast.receiver.volume.VolumeShown shown) {}
    }
    public static final class Captions extends Pane
            implements tv.mooncast.receiver.media.CaptionBoard.Reader {
        @Override public void onCaptions(List<tv.mooncast.receiver.media.Caption> said) {}
        public void picture(int width, int height) {}
    }
    public static final class Laid {
        public boolean choicesOpen;
        public void tracks(TelevisionTracks tracks) {}
        public void from(String name) {}
        public void clear() {}
        public void show(Overlay shown) {}
        public void focus(HudFocus.Control focused) {}
        public Overlay holdChoices(Overlay shown) { return shown; }
        public boolean closeChoices() {
            boolean was = choicesOpen;
            choicesOpen = false;
            return was;
        }
        public boolean choicesOpen() { return choicesOpen; }
        public boolean choiceKey(HudFocus.Control focus, int code, int repeat) { return false; }
        public boolean choicesOnRow() { return false; }
        public CardPane soundCard() throws Exception { return allocate(CardPane.class); }
    }
    public static final class Word {
        public static String of(Context context) { return "TV"; }
    }
    public static final class Quiet implements ReceiverLog {
        @Override public void info(String message) {}
        @Override public void warn(String message, Throwable cause) {}
    }
    public static final class Homes {
        public static boolean close(Context context) {
            return closeHome.getAsBoolean();
        }
    }
}
