package tv.mooncast.receiver.media;

import static org.junit.Assert.*;
import static tv.mooncast.receiver.AndroidBoundaries.allocate;
import static tv.mooncast.receiver.AndroidBoundaries.field;

import android.content.Context;
import android.content.ContextWrapper;
import android.graphics.Bitmap;
import android.view.SurfaceHolder;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import org.junit.Test;
import tv.mooncast.receiver.AndroidBoundaries;
import tv.mooncast.receiver.airplay.PlaybackRequest;
import tv.mooncast.receiver.airplay.PlaybackStatus;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.music.MusicHost;
import tv.mooncast.receiver.music.NowPlaying;
import tv.mooncast.receiver.music.ViewerElsewhere;
import tv.mooncast.receiver.volume.VolumeFace;

/** Real Activity, music and playback, with Android and service wiring at recording boundaries. */
public final class MusicClipConfigurationTest {
    public static State state;

    @Test public void aClipHeldUnderSettingsSurvivesRecreationUntilHomeOrBack() throws Exception {
        for (boolean rebuild : new boolean[] {false, true}) {
            for (boolean home : new boolean[] {false, true}) {
                for (boolean loadedBefore : new boolean[] {false, true}) {
                    state = new State();
                    String which = "rebuild=" + rebuild + ", home=" + home
                            + ", loaded before=" + loadedBefore;
                    try {
                        state.music.onSessionOpened("Sender");
                        state.music.onSoundOpened();
                        state.opening.run();
                        ActivityRig old = new ActivityRig();
                        old.call("onStart");
                        old.call("onResume");
                        old.connect();
                        state.media.onPlay(new PlaybackRequest("https://example.test/clip.mp4",
                                0, 0, 1, Map.of()), state.statuses::add);
                        state.thread.pass(0);
                        old.call("onUserLeaveHint");
                        old.call("onPause");
                        if (loadedBefore) state.load();
                        ActivityRig shown = old;
                        if (rebuild) {
                            old.type.getField("changing").setBoolean(old.activity, true);
                            old.call("onStop");
                            old.call("onDestroy");
                            shown = new ActivityRig();
                            // Android briefly resumes a replacement still covered by its panel.
                            shown.call("onStart");
                            shown.call("onResume");
                            shown.call("onPause");
                            shown.connect();
                        }
                        if (!loadedBefore) state.load();
                        state.thread.pass(MediaPresenter.SCREEN_LIMIT_MS + 1_000);
                        assertEquals(which + ": no window asked from behind settings",
                                0, state.screens);
                        assertTrue(which, state.player.running);
                        assertFalse(which, state.player.released);
                        assertFalse(which, state.statuses.contains(PlaybackStatus.FAILED));
                        if (home) {
                            shown.call("onStop");
                            shown.call("onDestroy");
                            assertEquals(which, 1, state.cards);
                            assertTrue(which, state.media.unseenUnpaused());
                            assertEquals(which, 0, state.screens);
                        } else {
                            shown.call("onResume");
                            assertEquals(which + ": only returning asks for its clip", 1,
                                    state.screens);
                            assertTrue(which, state.media.attach(new MediaScreen()));
                            state.media.setDisplay((SurfaceHolder) Proxy.newProxyInstance(
                                    SurfaceHolder.class.getClassLoader(),
                                    new Class<?>[] {SurfaceHolder.class}, (p, m, a) -> null));
                            assertEquals(which, 0, state.cards);
                        }
                        state.thread.pass(MediaPresenter.SCREEN_LIMIT_MS + 1_000);
                        assertTrue(which, state.player.running);
                        assertFalse(which, state.player.released);
                        assertFalse(which, state.statuses.contains(PlaybackStatus.FAILED));
                    } finally {
                        state.media.shutdown();
                    }
                }
            }
        }
    }

    public static final class State implements MusicHost, MediaPresenter.Host {
        final HandRunThread thread = new HandRunThread();
        final List<PlaybackStatus> statuses = new ArrayList<>();
        public final NowPlaying<Bitmap> music = new NowPlaying<>(this, () -> false);
        NotingPlayer player;
        public final MediaPresenter media = new MediaPresenter(thread, reports -> {
            player = new NotingPlayer(reports);
            return player;
        }, this, new ReceiverLog() {
            @Override public void info(String message) { }
            @Override public void warn(String message, Throwable cause) { }
        }, 1920, 1080);
        Runnable opening;
        int cards, screens;
        State() { media.trial().holdStarts(0); }
        void load() {
            player.reports.onLoaded(45_000, 1280, 720);
            thread.pass(1_000);
        }
        @Override public void openMusicScreen() { }
        @Override public void later(Runnable task, long delayMs) {
            if (delayMs == NowPlaying.OPEN_DELAY_MS) opening = task;
        }
        @Override public void onViewerSilenced(boolean silenced) { }
        @Override public NowPlaying.Screen layMusicCard() {
            cards++;
            return new NowPlaying.Screen() {
                @Override public void onTrackChanged() { }
                @Override public void onMusicEnded() { }
            };
        }
        @Override public void openMediaScreen() { screens++; }
        @Override public void onViewerLeft() { }
    }

    private static final class ActivityRig {
        final AndroidBoundaries runtime = new AndroidBoundaries(name ->
                name.equals("tv.mooncast.receiver.MusicActivity"))
                .replace("android.app.Activity", Activity.class)
                .replace("tv.mooncast.receiver.card.MusicScreenView", Screen.class)
                .replace("tv.mooncast.receiver.PairingCodeBoard", Board.class)
                .replace("tv.mooncast.receiver.PairingCodeBoard$Under", Board.Under.class)
                .replace("tv.mooncast.receiver.ReceiverService", Service.class)
                .replace("tv.mooncast.receiver.ReceiverService$Connection", Service.Connection.class)
                .replace("tv.mooncast.receiver.VolumeBoard", Volumes.class)
                .replace("tv.mooncast.receiver.MusicDisplay", AwakeMusicDisplay.class)
                .replace("tv.mooncast.receiver.DeviceWord", Word.class);
        final Class<?> type = runtime.loadClass("tv.mooncast.receiver.MusicActivity");
        final Object activity = allocate(type);
        ActivityRig() throws Exception {
            field(activity, "requestId", state.music.screenRequestId());
            field(activity, "card", allocate(runtime.loadClass(
                    "tv.mooncast.receiver.card.MusicScreenView")));
            field(activity, "viewer", new ViewerElsewhere());
            field(activity, "revealKey", -1);
        }
        void call(String name) throws Exception {
            Method method = type.getDeclaredMethod(name);
            method.setAccessible(true);
            method.invoke(activity);
        }
        void connect() throws Exception {
            Object binder = allocate(runtime.loadClass(
                    "tv.mooncast.receiver.ReceiverService$Connection"));
            type.getMethod("onServiceConnected", android.content.ComponentName.class,
                    android.os.IBinder.class).invoke(activity, null, binder);
        }
    }

    public static class Activity extends ContextWrapper {
        public boolean changing, finishing;
        public Activity() { super(null); }
        public boolean isChangingConfigurations() { return changing; }
        public boolean isFinishing() { return finishing; }
        public void finish() { finishing = true; }
        public void setTurnScreenOn(boolean wake) { }
        protected void onStart() { }
        protected void onResume() { }
        protected void onPause() { }
        protected void onStop() { }
        protected void onDestroy() { }
        protected void onUserLeaveHint() { }
    }
    public static class Screen extends android.view.View {
        public Screen(Context context) { super(context); }
        public void follow(NowPlaying<Bitmap> music, BooleanSupplier playing, String device) { }
        public void stopFollowing() { }
        public void refresh() { }
        public void wordsCoveredByCard(boolean covered) { }
        public void coveredByOpaqueCard(boolean covered) { }
    }
    public static final class Board {
        public interface Under { void onCodeCover(boolean opaque); }
        public boolean showsCode() { return false; }
        public void watchCover(Under under) { }
        public void unwatchCover(Under under) { }
    }
    public static final class Service {
        public NowPlaying<Bitmap> music() { return state.music; }
        public Board pairingCodes() { return new Board(); }
        public Volumes volumes() { return new Volumes(); }
        public MediaPresenter media() { return state.media; }
        public boolean soundPlaying() { return true; }
        public void onMusicScreenLeaving(boolean leaving) { state.media.onMusicLeaving(leaving); }
        public void onMusicScreenLeft() { state.media.onMusicLeftOverItsClip(); }
        public static class Connection extends android.os.Binder {
            public Service service() { return new Service(); }
        }
    }
    public static final class Volumes {
        public void read(VolumeFace face) { }
        public void leave(VolumeFace face) { }
    }
    public static final class Word {
        public static String of(Context context) { return "TV"; }
    }
    public static final class AwakeMusicDisplay {
        public static boolean lit(Context context) { return true; }
    }
    private static final class MediaScreen implements MediaPresenter.Screen {
        @Override public void onVideo() { }
        @Override public void onVideoSize(int width, int height) { }
        @Override public void onSoundOnly(boolean sound) { }
        @Override public void onOverlay(Overlay shown) { }
        @Override public void onPhoto(Bitmap photo) { }
        @Override public void onMediaEnded() { }
    }
}
