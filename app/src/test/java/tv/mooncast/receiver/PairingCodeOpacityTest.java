package tv.mooncast.receiver;

import static org.junit.Assert.*;
import static tv.mooncast.receiver.AndroidBoundaries.allocate;
import static tv.mooncast.receiver.AndroidBoundaries.field;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

/** Real activity frames and departure; only its Android window and service board are replaced. */
public final class PairingCodeOpacityTest {
    public static final List<String> order = new ArrayList<>();
    @Test public void coverageStartsAtFullOpacityAndEndsBeforeTheFirstDepartureFrame()
            throws Exception {
        for (boolean scene : new boolean[] {true, false}) {
            AndroidBoundaries runtime = new AndroidBoundaries(name ->
                    name.equals("tv.mooncast.receiver.PairingCodeActivity")
                    || name.equals("tv.mooncast.receiver.PairingCodeStage"))
                    .replace("tv.mooncast.receiver.PairingCodeBoard", Board.class)
                    .replace("tv.mooncast.receiver.PairingCodeBoard$Screen", Board.Screen.class)
                    .replace("tv.mooncast.receiver.card.CardWindow", Window.class);
            Class<?> type = runtime.loadClass("tv.mooncast.receiver.PairingCodeActivity");
            Object activity = allocate(type);
            Object board = runtime.loadClass("tv.mooncast.receiver.PairingCodeBoard")
                    .getConstructor().newInstance();
            Object window = runtime.loadClass("tv.mooncast.receiver.card.CardWindow")
                    .getConstructor().newInstance();
            field(activity, "codes", board);
            field(activity, "ground", allocate(Ground.class));
            field(activity, "stage", allocate(runtime.loadClass(
                    "tv.mooncast.receiver.PairingCodeStage")));
            field(activity, "window", window);
            field(activity, "sceneBehind", scene);
            Method frame = type.getDeclaredMethod("cardFrame", float.class);
            frame.setAccessible(true);
            frame.invoke(activity, 0f);
            frame.invoke(activity, .5f);
            frame.invoke(activity, .999f);
            frame.invoke(activity, 1f);
            List<?> covers = (List<?>) board.getClass().getField("covers").get(board);
            assertEquals(List.of(false, false, false, scene), covers);
            Method leave = type.getDeclaredMethod("leave");
            leave.setAccessible(true);
            order.clear();
            leave.invoke(activity);
            assertEquals(List.of("cover:false", "leave"), order);
            assertEquals("uncover before the window begins to fade", false,
                    covers.get(covers.size() - 1));
            assertTrue(window.getClass().getField("leaving").getBoolean(window));
            frame.invoke(activity, 1f);
            assertEquals("a departure's initial frame cannot cover again", false,
                    covers.get(covers.size() - 1));
        }
    }

    public static final class Board {
        public interface Screen { void onCode(String code); void onCodeGone(); }
        public final List<Boolean> covers = new ArrayList<>();
        public void cover(Screen screen, boolean opaque) {
            covers.add(opaque);
            order.add("cover:" + opaque);
        }
    }
    public static final class Window {
        public boolean leaving;
        public void leave(Runnable gone) { leaving = true; order.add("leave"); }
    }
    public static class Ground extends android.view.View {
        public Ground(android.content.Context context) { super(context); }
        @Override public void setAlpha(float alpha) {}
    }
}
