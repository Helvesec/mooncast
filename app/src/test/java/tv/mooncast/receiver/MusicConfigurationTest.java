package tv.mooncast.receiver;

import static org.junit.Assert.*;
import static tv.mooncast.receiver.AndroidBoundaries.allocate;
import static tv.mooncast.receiver.AndroidBoundaries.field;

import android.content.Context;
import android.content.ContextWrapper;
import android.view.View;
import java.lang.reflect.Method;
import org.junit.Test;
import tv.mooncast.receiver.music.ViewerElsewhere;

/** The real Activity distinguishes resource reconstruction from a viewer's departure. */
public final class MusicConfigurationTest {
    @Test public void configurationStopAndDestroyOfferTheSeatToItsReplacement() throws Exception {
        Rig rig = new Rig(true);
        rig.lifecycle("onStop");
        assertEquals(1, rig.music.getClass().getField("hidden").getInt(rig.music));
        assertFalse(rig.music.getClass().getField("closing").getBoolean(rig.music));
        assertFalse(rig.music.getClass().getField("left").getBoolean(rig.music));
        rig.lifecycle("onDestroy");
        assertEquals(1, rig.music.getClass().getField("recreated").getInt(rig.music));
        assertEquals(0, rig.music.getClass().getField("detached").getInt(rig.music));
        assertTrue(rig.music.getClass().getField("pendingHint").getBoolean(rig.music));
    }

    @Test public void rebuildingBeforeTheServiceAttachesDoesNotFinishTheReplacement()
            throws Exception {
        Rig rig = new Rig(true);
        field(rig.activity, "attached", false);
        rig.lifecycle("onStop");
        assertEquals(0, rig.type.getField("finished").getInt(rig.activity));
    }

    @Test public void anOrdinaryDestroyDoesNotKeepAnUnrequestedReplacement() throws Exception {
        Rig rig = new Rig(false);
        rig.lifecycle("onDestroy");
        assertEquals(0, rig.music.getClass().getField("recreated").getInt(rig.music));
        assertEquals(1, rig.music.getClass().getField("detached").getInt(rig.music));
    }

    @Test public void aReattachedHintReachesTheActivityAfterItsBriefRestart() throws Exception {
        Rig rig = new Rig(false);
        field(rig.activity, "attached", false);
        rig.lifecycle("onStart");
        rig.lifecycle("onResume");
        assertFalse(rig.viewer.wentElsewhere());
        rig.type.getMethod("onPendingLeaveHint").invoke(rig.activity);
        assertTrue(rig.viewer.wentElsewhere());
        rig.lifecycle("onResume");
        assertFalse("Back from the panel clears the hint", rig.viewer.wentElsewhere());
    }

    private static final class Rig {
        final AndroidBoundaries runtime = new AndroidBoundaries(name ->
                name.equals("tv.mooncast.receiver.MusicActivity"))
                .replace("tv.mooncast.receiver.PairingCodeBoard", Board.class)
                .replace("tv.mooncast.receiver.PairingCodeBoard$Under", Board.Under.class)
                .replace("android.app.Activity", Activity.class)
                .replace("tv.mooncast.receiver.card.MusicScreenView", Screen.class)
                .replace("tv.mooncast.receiver.music.NowPlaying", Music.class);
        final Class<?> type = runtime.loadClass("tv.mooncast.receiver.MusicActivity");
        final Object activity = allocate(type);
        final Object music = allocate(runtime.loadClass("tv.mooncast.receiver.music.NowPlaying"));
        final ViewerElsewhere viewer = new ViewerElsewhere();
        Rig(boolean changing) throws Exception {
            type.getField("changing").setBoolean(activity, changing);
            field(activity, "music", music);
            field(activity, "attached", true);
            field(activity, "card", allocate(runtime.loadClass(
                    "tv.mooncast.receiver.card.MusicScreenView")));
            viewer.onLeaveHint();
            field(activity, "viewer", viewer);
        }
        void lifecycle(String name) throws Exception {
            Method method = type.getDeclaredMethod(name);
            method.setAccessible(true);
            method.invoke(activity);
        }
    }

    public static final class Board {
        public interface Under { void onCodeCover(boolean opaque); }
        public void unwatchCover(Under under) { }
    }
    public static class Activity extends ContextWrapper {
        public boolean changing;
        public int finished;
        public Activity() { super(null); }
        public boolean isChangingConfigurations() { return changing; }
        public boolean isFinishing() { return false; }
        public void finish() { finished++; }
        protected void onStart() { }
        protected void onResume() { }
        protected void onStop() { }
        protected void onDestroy() { }
    }
    public static class Screen extends View {
        public Screen(Context context) { super(context); }
        public void stopFollowing() { }
    }
    public static final class Music {
        public int hidden, recreated, detached;
        public boolean closing, left, pendingHint;
        public boolean onScreenHidden(tv.mooncast.receiver.music.NowPlaying.Screen screen,
                boolean closing, boolean left) {
            hidden++; this.closing = closing; this.left = left; return false;
        }
        public void recreating(tv.mooncast.receiver.music.NowPlaying.Screen screen, boolean hint) {
            recreated++; pendingHint = hint;
        }
        public void detach(tv.mooncast.receiver.music.NowPlaying.Screen screen, boolean left) {
            detached++;
        }
    }
}
