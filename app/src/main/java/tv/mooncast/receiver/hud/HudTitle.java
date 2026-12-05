package tv.mooncast.receiver.hud;

import java.util.Locale;
import java.util.function.IntPredicate;

/**
 * The title of the HUD of a video: the title the video carries, in capitals,
 * at the largest size that holds it on its lines, standing above captions that would
 * reach it. The screen measures; this decides.
 */
public final class HudTitle {
    private HudTitle() {}

    /**
     * The words of the title, in capitals as in France, or null for a
     * video that carries no title: its place stays empty.
     */
    public static String words(String title) {
        if (title == null || title.trim().isEmpty()) return null;
        return title.toUpperCase(Locale.FRANCE);
    }

    /**
     * The largest size from {@code least} to {@code most} that {@code fits}, tried at the
     * largest first and then by halves; {@code least} when
     * none does, for a title then cut at the end of its lines.
     */
    public static int size(IntPredicate fits, int least, int most) {
        if (fits.test(most)) return most;
        int low = least;
        int high = most;
        while (low < high) {
            int middle = (low + high + 1) / 2;
            if (fits.test(middle)) low = middle;
            else high = middle - 1;
        }
        return low;
    }

    /**
     * The title holds at a size laid out on {@code lines} lines {@code height} high: on its
     * lines at the most, and no higher than the reference layout allows it.
     */
    public static boolean holds(int lines, float height, int mostLines, float highest) {
        return lines <= mostLines && height <= highest;
    }

    /**
     * How far the title moves from where it stands without captions, downwards as a view
     * counts it: 0, or less than 0 for a title that rises above captions. See {@link #bottom}.
     */
    public static float shift(float least, float[] captions, float gap) {
        return least - bottom(least, captions, gap);
    }

    /**
     * How far the title moves, as {@link #shift(float, float[], float)} has it, up to its
     * {@code ceiling} at the most. See {@link #bottom(float, float[], float, float)}.
     */
    public static float shift(float least, float[] captions, float gap, float ceiling) {
        return least - bottom(least, captions, gap, ceiling);
    }

    /**
     * Where the bottom of the column of the title stands, as {@link #bottom(float, float[],
     * float)} has it, but no higher than {@code ceiling}, the highest it may stand for the
     * column to stay under the band at the top of the screen; never lower than {@code least}.
     */
    public static float bottom(float least, float[] captions, float gap, float ceiling) {
        return Math.min(bottom(least, captions, gap), Math.max(least, ceiling));
    }

    /**
     * How high above the bottom of the screen the bottom of the column of the title stands,
     * the empty line under the title and the space above it included: at {@code least}, or
     * higher to stay {@code gap}
     * clear of the captions that would reach it. A
     * caption reaches it when its foot is under the bottom of the column, as the captions
     * the reference layout lays 135 dp above the bottom are; one whose foot is higher, at the top of
     * the screen, moves it not. A caption that the risen title then reaches, one stood on
     * those at the bottom, counts in turn. All in the same unit.
     *
     * @param captions how high above the bottom of the screen each caption stands, two
     *     numbers for each, its foot and then its head ({@code CaptionLayout.heights});
     *     none when none shows
     */
    public static float bottom(float least, float[] captions, float gap) {
        float bottom = least;
        // Each rise takes the title above one caption more: as many as there are at most.
        for (boolean rose = true; rose; ) {
            rose = false;
            for (int i = 0; i + 1 < captions.length; i += 2) {
                if (captions[i] < bottom && captions[i + 1] + gap > bottom) {
                    bottom = captions[i + 1] + gap;
                    rose = true;
                }
            }
        }
        return bottom;
    }
}
