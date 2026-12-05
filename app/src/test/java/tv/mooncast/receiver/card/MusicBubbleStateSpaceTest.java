package tv.mooncast.receiver.card;

import static org.junit.Assert.*;
import static tv.mooncast.receiver.AndroidBoundaries.field;

import android.view.View;
import java.util.function.BooleanSupplier;
import org.junit.Test;
import tv.mooncast.receiver.SessionSoundRig;
import tv.mooncast.receiver.music.NowPlaying;

/** Pause updates the real bubble's words without adding or removing a layout row. */
public final class MusicBubbleStateSpaceTest {
    @Test public void pauseResumeAndClosingPausedSoundKeepTheSameStateRow() throws Exception {
        try (SessionSoundRig sound = new SessionSoundRig()) {
            MusicCardRefreshTest.Rig r = new MusicCardRefreshTest.Rig(sound.music());
            Class<?> layout = r.runtime.loadClass(MusicBubbleLayout.class.getName());
            field(r.card, "bubbleLayout", layout.getMethod("at", float.class).invoke(null, 810f));
            sound.caps(1);
            r.type.getMethod("follow", NowPlaying.class, BooleanSupplier.class,
                    boolean.class, String.class).invoke(r.card, sound.music(),
                            (BooleanSupplier) sound.service::soundPlaying, false, "TV");
            state(r, View.INVISIBLE);
            sound.caps(2);
            r.refresh();
            state(r, View.VISIBLE);
            sound.thread.pass(7_000);
            sound.closeSound();
            r.refresh();
            state(r, View.VISIBLE);
            sound.caps(1);
            sound.openSound();
            r.refresh();
            state(r, View.INVISIBLE);
        }
    }

    @Test public void theOrdinaryCardDoesNotAcquireAnOverlayOnlyEmptyRow() throws Exception {
        try (SessionSoundRig sound = new SessionSoundRig()) {
            MusicCardRefreshTest.Rig r = new MusicCardRefreshTest.Rig(sound.music());
            sound.caps(1);
            r.follow();
            state(r, View.GONE);
        }
    }

    private static void state(MusicCardRefreshTest.Rig r, int visibility) throws Exception {
        Object state = MusicSceneRig.value(r.card, "stateView");
        Class<?> text = r.runtime.loadClass("android.widget.TextView");
        assertEquals(visibility, text.getField("visibility").getInt(state));
        assertEquals(visibility != View.VISIBLE, text.getField("text").get(state).equals(""));
    }
}
