package tv.mooncast.receiver.card;

import static org.junit.Assert.*;
import static tv.mooncast.receiver.AndroidBoundaries.allocate;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.junit.Test;

/**
 * Every drawn face remains continuous when a JPEG joins or interrupts a cover reveal.
 */
public final class MusicCoverMixtureTest {
    static final float STEP = .05f;

    /** One onDraw of the screen: cover faces in drawing order, signs and cover glass. */
    static final class Drawn {
        final List<Object> images = new ArrayList<>();
        final List<Float> alphas = new ArrayList<>();
        final List<Float> angles = new ArrayList<>();
        float note;
        float glass;
        float content;
    }

    static Class<?> pen(MusicSceneRig rig) throws Exception {
        return rig.runtime.loadClass("tv.mooncast.receiver.card.AndroidMusicPen");
    }

    @SuppressWarnings("unchecked")
    static List<Object> list(MusicSceneRig rig, String name) throws Exception {
        return (List<Object>) pen(rig).getField(name).get(null);
    }

    static Drawn draw(MusicSceneRig rig) throws Exception {
        for (String n : new String[] {"images", "imageAlphas", "turnImages", "turnAngles",
                "signs", "signAlphas", "glassAlphas"}) list(rig, n).clear();
        Method m = rig.type.getDeclaredMethod("onDraw", Canvas.class);
        m.setAccessible(true);
        m.invoke(rig.screen, new Object[] {null});
        Drawn d = new Drawn();
        d.images.addAll(list(rig, "images"));
        for (Object a : list(rig, "imageAlphas")) d.alphas.add((Float) a);
        for (Object a : list(rig, "turnAngles")) d.angles.add((Float) a);
        assertEquals("every screen image is a cover face", d.images.size(), d.angles.size());
        List<Object> signs = list(rig, "signs"), signAlphas = list(rig, "signAlphas");
        float clear = 1;
        for (int i = 0; i < signs.size(); i++)
            if ("music".equals(signs.get(i))) clear *= 1 - (Float) signAlphas.get(i);
        d.note = 1 - clear;
        clear = 1;
        // The cover glass gradient runs from 0x33 to 0x55 alpha; 0x44 stands for its middle.
        for (Object a : list(rig, "glassAlphas")) clear *= 1 - (Float) a * (0x44 / 255f);
        d.glass = 1 - clear;
        d.content = rig.transition.alpha();
        return d;
    }

    /** Coverage per image of its draws at exactly 0 degrees (flat), in any position. */
    static Map<Object, Float> flat(Drawn d) {
        Map<Object, Float> out = new IdentityHashMap<>();
        for (int i = 0; i < d.images.size(); i++) {
            if (d.angles.get(i) != 0) continue;
            float clear = 1 - out.getOrDefault(d.images.get(i), 0f);
            out.put(d.images.get(i), 1 - clear * (1 - d.alphas.get(i)));
        }
        return out;
    }

    /** Coverage per image of all its draws, flat or turning. */
    static Map<Object, Float> all(Drawn d) {
        Map<Object, Float> out = new IdentityHashMap<>();
        for (int i = 0; i < d.images.size(); i++) {
            float clear = 1 - out.getOrDefault(d.images.get(i), 0f);
            out.put(d.images.get(i), 1 - clear * (1 - d.alphas.get(i)));
        }
        return out;
    }

    static Object last(Drawn d) { return d.images.isEmpty() ? null : d.images.get(d.images.size() - 1); }

    static String describe(Drawn d, Map<Object, String> names) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < d.images.size(); i++) {
            b.append(names.getOrDefault(d.images.get(i), "?"))
                    .append(String.format(Locale.ROOT, "@%.3f/%.0fdeg ", d.alphas.get(i),
                            d.angles.get(i)));
        }
        return b.append(String.format(Locale.ROOT, "glass %.3f note %.3f content %.3f",
                d.glass, d.note, d.content)).toString();
    }

    static MusicSceneRig rig() throws Exception {
        MusicSceneRig rig = new MusicSceneRig();
        rig.host.now = () -> rig.nowMs * 1_000_000L;
        return rig;
    }

    static void complete(MusicSceneRig rig) throws Exception {
        if (MusicSceneRig.value(rig.artwork, "callback") != null) rig.complete();
    }

    static void cover(MusicSceneRig rig, Bitmap image) throws Exception {
        rig.music.onArtwork(image);
        rig.host.clearArtwork();
        rig.refresh();
    }

    /**
     * A second cover joins a turn on the same track. Variant 0: settled A, then B, then C 400 ms
     * after B is shown. Variant 1: empty glass, late A, then B. Variant 2: a new track turns with
     * its content and C joins during the content's arrival.
     */
    @Test public void aJoinedCoverKeepsTheFlatFaceUnderTheLens() throws Exception {
        List<String> failures = new ArrayList<>();
        for (int variant = 0; variant < 3; variant++) {
            for (long gap : new long[] {200, 400, 700}) {
                String f = join(variant, gap);
                if (f != null) failures.add(f);
            }
        }
        for (String f : failures) System.out.println("JOIN " + f);
        assertTrue(String.join("\n", failures), failures.isEmpty());
    }

    private static String join(int variant, long gap) throws Exception {
        MusicSceneRig rig = rig();
        Bitmap a = allocate(Bitmap.class), b = allocate(Bitmap.class), c = allocate(Bitmap.class);
        Map<Object, String> names = new IdentityHashMap<>();
        names.put(a, "A"); names.put(b, "B"); names.put(c, "C");
        long first, second;
        if (variant == 0) {
            rig.track("Same", a);
            rig.complete();
            for (long t = 16; t < 3000; t += 16) { rig.time(t); rig.frame(); }
            first = 3000; second = first + 150 + gap;
        } else if (variant == 1) {
            rig.track("Same", null);
            for (long t = 16; t < 2500; t += 16) { rig.time(t); rig.frame(); }
            first = 2500; second = first + gap;
        } else {
            rig.track("First", a);
            rig.complete();
            for (long t = 16; t < 2000; t += 16) { rig.time(t); rig.frame(); }
            rig.time(2000);
            rig.track("Second", b);
            rig.complete();
            first = 2000; second = 3100 + gap;
        }
        Drawn previous = null;
        Map<Object, Float> previousFlat = new IdentityHashMap<>();
        float worstUp = 0, worstDown = 0, worstLens = 0;
        String at = null;
        boolean sentFirst = variant == 2, sentSecond = false;
        boolean blurFirst = variant == 2, blurSecond = false;
        for (long t = first - 32; t <= second + 2600; t += 16) {
            Bitmap one = variant == 0 ? b : a, two = variant == 0 ? c : variant == 1 ? b : c;
            if (!sentFirst && t >= first) { rig.time(first); cover(rig, one); sentFirst = true; }
            if (sentFirst && !blurFirst && t >= first + 150) {
                rig.time(first + 150); complete(rig); blurFirst = true;
            }
            if (!sentSecond && t >= second) { rig.time(second); cover(rig, two); sentSecond = true; }
            if (sentSecond && !blurSecond && t >= second + 150) {
                rig.time(second + 150); complete(rig); blurSecond = true;
            }
            rig.time(t);
            rig.frame();
            Drawn d = draw(rig);
            Map<Object, Float> flat = flat(d);
            if (previous != null) {
                java.util.Set<Object> seen = java.util.Collections.newSetFromMap(
                        new IdentityHashMap<>());
                seen.addAll(flat.keySet());
                seen.addAll(previousFlat.keySet());
                Map<Object, Float> drawnNow = all(d);
                for (Object image : seen) {
                    // A lens that ends its turn as the shown face becomes flat by design.
                    boolean finishing = image == last(d) && image == last(previous);
                    float rise = flat.getOrDefault(image, 0f) - previousFlat.getOrDefault(image, 0f);
                    if (!finishing && rise > worstUp) {
                        worstUp = rise;
                        if (rise > STEP && at == null) at = "t=" + t + " flat "
                                + names.get(image) + " rises +" + rise + " | before: "
                                + describe(previous, names) + " | after: " + describe(d, names);
                    }
                    float drop = previousFlat.getOrDefault(image, 0f)
                            - drawnNow.getOrDefault(image, 0f);
                    if (drop > worstDown) {
                        worstDown = drop;
                        if (drop > STEP && at == null) at = "t=" + t + " flat "
                                + names.get(image) + " vanishes -" + drop + " | before: "
                                + describe(previous, names) + " | after: " + describe(d, names);
                    }
                }
                float glass = Math.abs(d.glass - previous.glass);
                if (glass > worstLens) {
                    worstLens = glass;
                    if (glass > STEP && at == null) at = "t=" + t + " glass "
                            + previous.glass + " -> " + d.glass + " | before: "
                            + describe(previous, names) + " | after: " + describe(d, names);
                }
            }
            previous = d;
            previousFlat = flat;
        }
        System.out.println(String.format(Locale.ROOT,
                "JOIN variant=%d gap=%d worst flat rise %.3f, flat vanish %.3f, glass step %.3f",
                variant, gap, worstUp, worstDown, worstLens));
        if (worstUp > STEP || worstDown > STEP || worstLens > STEP) {
            return "variant=" + variant + " gap=" + gap + " " + at;
        }
        return null;
    }

    /**
     * The late JPEG arrives while the note is still fading in after the 3 s deadline.
     */
    @Test public void aJpegDuringTheNotesOwnRevealNeverBrightensOrCutsTheNote() throws Exception {
        List<String> failures = new ArrayList<>();
        for (boolean previousCover : new boolean[] {true, false}) {
            for (long after : new long[] {50, 100, 300, 600, 1000}) {
                String f = note(previousCover, after);
                if (f != null) failures.add(f);
            }
        }
        for (String f : failures) System.out.println("NOTE " + f);
        assertTrue(String.join("\n", failures), failures.isEmpty());
    }

    private static String note(boolean previousCover, long afterDeadline) throws Exception {
        MusicSceneRig rig = rig();
        rig.track("Before", previousCover ? allocate(Bitmap.class) : null);
        complete(rig);
        for (long t = 16; t < 4500; t += 16) {
            rig.time(t);
            if (t >= 3000 && t < 3016) rig.refresh();
            rig.frame();
        }
        long start = 4500, deadline = start + 3000, jpegAt = deadline + afterDeadline;
        rig.time(start);
        rig.track("After", null);
        Bitmap jpeg = allocate(Bitmap.class);
        boolean dead = false, sent = false, blurred = false;
        Drawn previous = null;
        float worstNote = 0, worstGlass = 0;
        String at = null;
        for (long t = start; t <= jpegAt + 2500; t += 16) {
            if (!dead && t >= deadline) { rig.time(deadline); rig.refresh(); dead = true; }
            if (!sent && t >= jpegAt) { rig.time(jpegAt); cover(rig, jpeg); sent = true; }
            if (sent && !blurred && t >= jpegAt + 150) {
                rig.time(jpegAt + 150); complete(rig); blurred = true;
            }
            rig.time(t);
            rig.frame();
            Drawn d = draw(rig);
            if (previous != null) {
                float step = Math.abs(d.note - previous.note);
                if (step > worstNote) {
                    worstNote = step;
                    at = String.format(Locale.ROOT, "t=%d (+%d after the JPEG) note %.3f -> %.3f",
                            t, t - jpegAt, previous.note, d.note);
                }
                worstGlass = Math.max(worstGlass, Math.abs(d.glass - previous.glass));
            }
            previous = d;
        }
        System.out.println(String.format(Locale.ROOT,
                "NOTE previousCover=%s jpeg=deadline+%d worst note step %.3f (%s), glass step %.3f",
                previousCover, afterDeadline, worstNote, at, worstGlass));
        return worstNote > STEP || worstGlass > STEP ? "previousCover=" + previousCover + " jpeg=deadline+"
                + afterDeadline + " " + at : null;
    }

}
