package tv.mooncast.receiver.card;

import static org.junit.Assert.assertEquals;
import static tv.mooncast.receiver.AndroidBoundaries.allocate;
import static tv.mooncast.receiver.AndroidBoundaries.field;

import android.content.res.Resources;
import android.view.View;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import org.junit.Test;
import tv.mooncast.receiver.R;
import tv.mooncast.receiver.airplay.TrackInfo;
import tv.mooncast.receiver.airplay.TrackProgress;
import tv.mooncast.receiver.music.CardMarks;
import tv.mooncast.receiver.music.CardRemote.Stop;
import tv.mooncast.receiver.music.NowPlaying;

/**
 * The bubble of the music selected by the remote stays still: its mark is lit and steady from
 * the first frame, as the remote moves it, gives it back and takes it again. The real card
 * and its real change of rows run, frame by frame at 16 ms, over a window surface that fades
 * the content as the card's motion does.
 */
public final class MusicBubbleSelectionTest {
    private static final long FRAME_MS = 16;
    /** How long the content takes to fade out, and in again (CardMotion, 180 ms each). */
    private static final long FADE_MS = 180;

    @Test public void theSelectedBubbleNeitherBlinksNorPulsesAsTheRemoteMovesTakesAndLeaves()
            throws Exception {
        Bubble bubble = new Bubble();
        Object still = MusicSceneRig.value(bubble.r.card, "STILL");
        assertEquals("the halo of a mark is lit, and never breathes", 1f, (float) still, 0);

        bubble.select(Stop.FRAME, true);
        bubble.select(Stop.BAR, true);
        bubble.select(Stop.BUTTON, true);
        bubble.select(Stop.BAR, true);
        bubble.select(Stop.FRAME, true);
        bubble.select(null, false);
        bubble.select(Stop.FRAME, true);
        bubble.select(Stop.BAR, true);
        bubble.select(null, false);
        assertEquals("no row changed: nothing faded", 0, bubble.surface.fades);
    }

    /**
     * With large text, the words said while the card holds the remote over a sound turned
     * off here take two lines of the bubble's column. The bubble keeps the lines of its
     * widest words for every state, so that taking the remote, moving it and giving it back
     * fade nothing.
     */
    @Test public void aSilencedBubbleWithLargeTextKeepsItsLinesAndNeverFades() throws Exception {
        Bubble bubble = new Bubble(663f, French.class);
        Object silence = MusicSceneRig.value(bubble.r.music, "silence");
        Method toggle = silence.getClass().getDeclaredMethod("toggle");
        toggle.setAccessible(true);
        toggle.invoke(silence);
        bubble.r.refresh();
        bubble.select(Stop.FRAME, true);
        bubble.select(Stop.BAR, true);
        bubble.select(null, true);
        bubble.select(Stop.FRAME, true);
        assertEquals("no row changed: nothing faded", 0, bubble.surface.fades);
    }

    @Test public void wordsWiderThanTheirLineStillFadeAroundTheResize() throws Exception {
        Bubble bubble = new Bubble();
        Class<?> layout = bubble.r.runtime.loadClass("android.widget.LinearLayout");
        layout.getField("resources").set(null, allocate(WideHint.class));
        bubble.mark(Stop.FRAME);
        assertEquals("words that may take two lines resize the bubble behind a fade", 1,
                bubble.surface.fades);
    }

    /** The real bubble, laid with its real change of rows over a {@link Surface}. */
    private static final class Bubble {
        final MusicCardRefreshTest.Rig r = new MusicCardRefreshTest.Rig();
        final Surface surface = new Surface();
        private long now;

        Bubble() throws Exception { this(810f, null); }

        /** A bubble {@code width} wide, its words read from {@code words} when given. */
        Bubble(float width, Class<? extends Resources> words) throws Exception {
            if (words != null) {
                r.runtime.loadClass("android.widget.LinearLayout").getField("resources")
                        .set(null, allocate(words));
            }
            Class<?> layout = r.runtime.loadClass(MusicBubbleLayout.class.getName());
            field(r.card, "bubbleLayout", layout.getMethod("at", float.class).invoke(null, width));
            field(r.card, "marks", new CardMarks(1, 1, 1));
            Class<?> change = r.runtime.loadClass(BubbleContentChange.class.getName());
            Class<?> face = r.runtime.loadClass(BubbleContentChange.class.getName() + "$Surface");
            Object proxy = Proxy.newProxyInstance(r.runtime, new Class<?>[] {face},
                    (self, method, arguments) -> surface.call(method.getName(), arguments));
            Constructor<?> made = change.getDeclaredConstructor(face);
            made.setAccessible(true);
            r.type.getMethod("resizeWith", Consumer.class).invoke(r.card, made.newInstance(proxy));
            r.music.onSessionOpened("Sender");
            r.music.onSoundOpened();
            r.music.onTrackInfo(new TrackInfo("Track", "Artist", ""));
            r.music.onProgress(new TrackProgress(10_000, 60_000, 0), 0);
            r.type.getMethod("follow", NowPlaying.class, BooleanSupplier.class, boolean.class,
                    String.class).invoke(r.card, r.music, (BooleanSupplier) () -> true, false,
                    "TV");
        }

        void mark(Stop at) throws Exception {
            r.type.getMethod("mark", Stop.class).invoke(r.card, at);
        }

        /**
         * Puts the mark on {@code at}, then watches a second of frames, the card ticking
         * every half second as it does: at each frame the content, and the mark drawn with
         * it, is whole. The line of the state is {@code said}, or kept empty.
         */
        void select(Stop at, boolean said) throws Exception {
            mark(at);
            for (int frame = 1; frame * FRAME_MS <= 1_000; frame++) {
                now += FRAME_MS;
                surface.frame(now);
                if (frame % 31 == 0) r.refresh();
                assertEquals("the light of the mark at " + now + " ms, on " + at,
                        1f, surface.alpha(now), 0);
            }
            int state = (int) r.runtime.loadClass("android.widget.TextView")
                    .getField("visibility").get(MusicSceneRig.value(r.card, "stateView"));
            assertEquals("the line says the state, or what the remote does while held",
                    said ? View.VISIBLE : View.INVISIBLE, state);
        }
    }

    /**
     * The window under the bubble's change of rows: it fades the content out and in over
     * {@link #FADE_MS} (linearly here: any change of light is a blink), and runs what waits
     * for a drawn frame at the next one.
     */
    private static final class Surface {
        int fades;
        private long now;
        private long out = -1;
        private long in = -1;
        private final List<long[]> times = new ArrayList<>();
        private final List<Runnable> waiting = new ArrayList<>();

        Object call(String name, Object[] arguments) {
            switch (name) {
                case "fadeOut":
                    fades++;
                    out = now;
                    in = -1;
                    later((Runnable) arguments[0], FADE_MS);
                    break;
                case "afterDraw":
                    later((Runnable) arguments[0], FRAME_MS);
                    break;
                case "resize":
                    ((Runnable) arguments[0]).run();
                    later((Runnable) arguments[1], FRAME_MS);
                    break;
                case "fadeIn":
                    in = now;
                    break;
                default:
                    break;
            }
            return null;
        }

        private void later(Runnable task, long inMs) {
            times.add(new long[] {now + inMs});
            waiting.add(task);
        }

        void frame(long at) {
            now = at;
            for (int each = 0; each < waiting.size(); each++) {
                if (times.get(each)[0] > at) continue;
                Runnable task = waiting.remove(each);
                times.remove(each--);
                task.run();
            }
        }

        float alpha(long at) {
            if (in >= 0) return Math.min(1, (at - in) / (float) FADE_MS);
            if (out >= 0) return 1 - Math.min(1, (at - out) / (float) FADE_MS);
            return 1;
        }
    }

    /**
     * The French words of the state, measured by the ruler of the test (10 px a character):
     * in a bubble 663 px wide, whose column is about 361 px, those said while the remote is
     * held over a sound turned off here take two lines, as at a font scale of about 1.3.
     */
    public static final class French extends Resources {
        private French() { super(null, null, null); }
        @Override public String getString(int id) {
            if (id == R.string.music_card_held_silenced) {
                return "Son coupé · Retour : cacher, son rétabli";
            }
            if (id == R.string.music_card_held_frame) return "OK : agrandir · Retour : cacher";
            if (id == R.string.music_card_held) return "Retour : cacher";
            if (id == R.string.music_card_paused) return "En pause";
            if (id == R.string.music_card_streaming) return "Diffusion audio";
            return "word";
        }
        @Override public String getString(int id, Object... arguments) {
            if (id == R.string.music_card_silenced) return "Son coupé sur " + arguments[0];
            if (id == R.string.music_card_restored) return "Son rétabli sur " + arguments[0];
            return "word";
        }
    }

    /** The words of the frame are wider than the line the bubble keeps for its state. */
    public static final class WideHint extends Resources {
        private WideHint() { super(null, null, null); }
        @Override public String getString(int id) {
            return id == R.string.music_card_held_frame
                    ? "OK : agrandir · Retour : cacher, et bien plus encore" : "word";
        }
        @Override public String getString(int id, Object... arguments) { return "word"; }
    }
}
