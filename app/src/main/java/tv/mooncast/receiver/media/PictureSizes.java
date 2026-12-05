package tv.mooncast.receiver.media;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The size of the pictures a video read from its address is decoded in, when its
 * playlist offers it in several qualities.
 *
 * <p>The rule. On a television media3 is told that its screen does not turn. It keeps the
 * qualities up to the least one whose pictures fill the picture as that screen shows it,
 * within 2 %, and all of them when none does; among those it takes the one the network
 * allows ({@link #largestWithin} says which at the most, as media3 chooses). On a telephone
 * or a tablet, whose screen turns with the hand, the player is told nothing and chooses as
 * media3 does by itself, as for a screen that may turn.
 *
 * <p>When a decoder refuses the pictures of a quality and the playlist has a smaller
 * quality left, the video is read again from where it was, in the qualities left
 * ({@link Tries#refusal}); for that video the size refused, and every size at least as
 * wide and as tall, are put behind every other. A size is tried once for a video; when
 * nothing smaller is left the video is given up as before. The next videos are kept from
 * a size only when the refusal says the decoder does not decode it: it came before any
 * picture of that size was drawn, and a smaller quality of the same video was drawn
 * after it. Then pictures of that kind (AVC, HEVC...) at least as wide and as tall are
 * put behind every other, until pictures of that kind as wide and as tall as the size
 * refused are drawn, by any video, and for as long as the process lives at the most:
 * nothing is written down ({@link #REFUSED}). A video refused in all its qualities, or in a quality
 * it was drawn in, keeps nothing from the next ones. The size its playlist says of the
 * quality refused, which media3 chooses by, is left out of that video as well, and of the
 * next ones only when it says about the same pictures, each side within 2 % or 16 pixels.
 *
 * <p>Why. media3 by itself takes the screen it shows a video on as one that may turn: a
 * picture of 2160x3840, held upright, fills a screen of 3840x2160 turned on its side, and
 * media3 took it on a Philips 55OLED807 (MediaTek, 20 November),
 * whose decoder said it decodes that size and refused it at its first pictures. That
 * screen does not turn: it shows that picture in 1215x2160, which the quality of 1080x1920
 * of the same playlist does not fill (1920 lines of 2160), so that media3 keeps 2160x3840
 * there even told so, and the refusal is what reads the video in 1080x1920. A bound of the
 * screen as it is, no quality wider or taller than it, was tried first: it would have kept
 * that video from 2160x3840, and on a television of 1920x1080 it took a video held upright
 * in 480x852 or 540x960, enlarged to fill 1080 lines, where media3 took 1080x1920 and the
 * rule now takes 720x1280, which fills them. A decoder that says it decodes a size and
 * does not is not tried again with another decoder by media3, which does so only for one
 * that cannot be set up, nor with another quality: the video was given up, six times that
 * morning.
 *
 * <p>It knows nothing of Android nor of media3: the rule is tested with numbers.
 */
final class PictureSizes {
    /** What the decoders of this device were seen not to decode since the process started. */
    static final Refused REFUSED = new Refused();
    /** media3 takes a quality as one that fills the picture shown when it is within this. */
    private static final float FILLS = 0.98f;

    private PictureSizes() {}

    /** The width and height of pictures; less than 1 for one that is not known. */
    static final class Size {
        final int width;
        final int height;

        private Size(int width, int height) {
            this.width = width;
            this.height = height;
        }

        boolean known() { return width > 0 && height > 0; }

        long pixels() { return (long) width * height; }

        /** True when these fill {@code shown} both ways, within what media3 lets go. */
        boolean fills(Size shown) {
            return width >= (int) (shown.width * FILLS) && height >= (int) (shown.height * FILLS);
        }

        @Override public String toString() { return width + "x" + height; }
    }

    static Size size(int width, int height) { return new Size(width, height); }

    /** A quality of the pictures of a video, as media3 lists it or decodes it. */
    static final class Quality {
        /**
         * What media3 calls it, the same in its list and in the pictures it decodes, where
         * the size is the one of the pictures and may not be the one the list says; null
         * when not known.
         */
        final String id;
        /** The kind of its pictures as media3 names it ({@code video/avc}, ...), or null. */
        final String kind;
        final Size size;

        private Quality(String id, String kind, Size size) {
            this.id = id;
            this.kind = kind;
            this.size = size;
        }

        @Override public String toString() { return size.toString(); }
    }

    static Quality quality(String id, String kind, int width, int height) {
        return new Quality(id, kind, new Size(width, height));
    }

    /** A quality media3 calls nothing. */
    static Quality quality(String kind, int width, int height) {
        return quality(null, kind, width, height);
    }

    /**
     * The screen of a television, which does not turn; null for a telephone or a tablet,
     * or a television whose screen says no size.
     *
     * @param television the device is a television or a box, as {@code ThisDevice} reads it
     * @param width the width of the screen in its mode, in pixels of the screen itself
     * @param height its height, the same way
     */
    static Size fixedScreen(boolean television, int width, int height) {
        return television && width > 0 && height > 0 ? new Size(width, height) : null;
    }

    /** One line for the log, which is where a trial reads which rule a player follows. */
    static String told(boolean television, Size screen) {
        if (screen != null) {
            return "takes the qualities up to the least that fills its picture as shown on "
                    + screen + ", the screen of this television, which does not turn";
        }
        return television ? "takes the qualities as media3 does by itself: the screen of this "
                + "television says no size" : "takes the qualities as media3 does by itself: the "
                + "screen of a telephone or a tablet turns";
    }

    /**
     * The quality media3 takes at the most among {@code qualities} on {@code screen}: the
     * least that fills the picture shown, else the largest; null when none has a known
     * size. Without a screen, the largest.
     */
    static Size largestWithin(List<Size> qualities, Size screen) {
        long kept = Long.MAX_VALUE;
        if (screen != null) {
            for (Size quality : qualities) {
                if (quality.known() && quality.fills(shownOn(screen, quality))) {
                    kept = Math.min(kept, quality.pixels());
                }
            }
        }
        Size largest = null;
        for (Size quality : qualities) {
            if (quality.known() && quality.pixels() <= kept
                    && (largest == null || quality.pixels() > largest.pixels())) {
                largest = quality;
            }
        }
        return largest;
    }

    /** {@code pictures} as large as they go on {@code screen}, which does not turn. */
    static Size shownOn(Size screen, Size pictures) {
        if ((long) pictures.width * screen.height >= (long) pictures.height * screen.width) {
            return new Size(screen.width, up((long) screen.width * pictures.height, pictures.width));
        }
        return new Size(up((long) screen.height * pictures.width, pictures.height), screen.height);
    }

    private static int up(long numerator, int denominator) {
        return (int) ((numerator + denominator - 1) / denominator);
    }

    /**
     * True for the errors of media3 of a decoder that did not take pictures of that size:
     * none could be set up for it (4001), the one set up failed on them (4003), or they
     * are beyond what it says it does (4004). Not one that has no decoder of their kind
     * (4005), nor one the system took back (4006): no size answers those.
     */
    static boolean fromDecoder(int code) { return code == 4001 || code == 4003 || code == 4004; }

    /**
     * The sizes the decoders of this device do not decode, by the kind of their pictures as
     * media3 names it ({@code video/avc}, ...). Read by the thread of media3 when it
     * chooses a quality, told on the main thread.
     */
    static final class Refused {
        private final Map<String, List<Size>> byKind = new HashMap<>();

        /**
         * False for pictures of {@code kind} at least as wide and as tall as pictures of
         * that kind a decoder refused; true for pictures of a kind not known.
         */
        synchronized boolean decodes(String kind, int width, int height) {
            return kind == null || !coveredBy(byKind.get(kind), width, height);
        }

        synchronized void add(String kind, Size size) {
            if (kind == null || !size.known() || !decodes(kind, size.width, size.height)) return;
            List<Size> sizes = byKind.get(kind);
            if (sizes == null) byKind.put(kind, sizes = new ArrayList<>());
            sizes.add(size);
        }

        /**
         * Pictures of {@code kind} and {@code size} were drawn: a decoder of that kind decodes
         * them, and the sizes they are at least as wide and as tall as are refused no longer.
         *
         * @return those sizes, taken back
         */
        synchronized List<Size> drawn(String kind, Size size) {
            List<Size> takenBack = new ArrayList<>();
            List<Size> sizes = kind == null ? null : byKind.get(kind);
            if (sizes == null) return takenBack;
            for (Size refused : sizes) {
                if (size.width >= refused.width && size.height >= refused.height) {
                    takenBack.add(refused);
                }
            }
            sizes.removeAll(takenBack);
            return takenBack;
        }
    }

    /** True when the pictures are at least as wide and as tall as one of {@code sizes}. */
    private static boolean coveredBy(List<Size> sizes, int width, int height) {
        if (sizes == null) return false;
        for (Size refused : sizes) {
            if (width >= refused.width && height >= refused.height) return true;
        }
        return false;
    }

    /** True when each side of {@code one} is within 2 % or 16 pixels of that of {@code other}. */
    private static boolean near(Size one, Size other) {
        return near(one.width, other.width) && near(one.height, other.height);
    }

    private static boolean near(int one, int other) {
        int apart = Math.abs(one - other);
        return apart <= 16 || apart <= Math.max(one, other) / 50;
    }

    private static boolean among(List<Size> sizes, Size size) {
        for (Size one : sizes) {
            if (one.width == size.width && one.height == size.height) return true;
        }
        return false;
    }

    /**
     * What one video was refused in, and drawn in. Told on the main thread; read by the
     * thread of media3 when it chooses a quality ({@link #decodes}).
     */
    static final class Tries {
        private final Refused refused;
        /** The sizes this video was refused in. */
        private final List<Size> here = new ArrayList<>();
        /** Its refusals before any picture of their size was drawn, not yet kept. */
        private final List<Quality> unsure = new ArrayList<>();
        /** The sizes of the pictures drawn of it. */
        private final List<Size> drawn = new ArrayList<>();

        Tries(Refused refused) {
            this.refused = refused;
        }

        /**
         * False for pictures at least as wide and as tall as pictures this video was
         * refused in, or that this device does not decode ({@link Refused}).
         */
        synchronized boolean decodes(String kind, int width, int height) {
            return !coveredBy(here, width, height) && refused.decodes(kind, width, height);
        }

        /**
         * media3 gave the video up with {@code code} while decoding {@code pictures}: the
         * largest quality it is read again in, or null when it is given up.
         *
         * @param qualities the qualities of its pictures, as media3 lists them
         * @param screen the screen of a television, or null: see {@link #fixedScreen}
         */
        synchronized Size refusal(int code, Quality pictures, List<Quality> qualities,
                Size screen) {
            Size size = pictures.size;
            if (!fromDecoder(code) || !size.known()) return null;
            boolean again = coveredBy(here, size.width, size.height);
            // The quality refused as its list says it, which media3 chooses by.
            Size listed = listed(pictures, qualities);
            // Drawn in that size, the decoder decodes it: the refusal is the video's alone.
            boolean atFirstPictures = pictures.kind != null && !among(drawn, size);
            here.add(size);
            if (listed != null) here.add(listed);
            if (atFirstPictures) {
                unsure.add(pictures);
                // A list may say any size: the next videos are kept from it only when it says
                // about the pictures refused.
                if (listed != null && near(listed, size)) {
                    unsure.add(new Quality(pictures.id, pictures.kind, listed));
                }
            }
            List<Size> left = new ArrayList<>();
            for (Quality quality : qualities) {
                if (quality.size.known() && quality.size.pixels() < size.pixels()
                        && decodes(quality.kind, quality.size.width, quality.size.height)) {
                    left.add(quality.size);
                }
            }
            Size next = again ? null : largestWithin(left, screen);
            if (next == null) unsure.clear();
            return next;
        }

        /** The size its list says of the quality {@code pictures} are of, if not theirs. */
        private static Size listed(Quality pictures, List<Quality> qualities) {
            for (Quality quality : qualities) {
                if (pictures.id != null && pictures.id.equals(quality.id) && quality.size.known()
                        && (quality.size.width != pictures.size.width
                                || quality.size.height != pictures.size.height)) {
                    return quality.size;
                }
            }
            return null;
        }

        /**
         * media3 drew pictures of {@code kind} and {@code size} of this video: what this
         * device was said not to decode that they cover is decoded ({@link Refused#drawn}).
         * Drawn after a refusal of a larger quality that came before any picture of it, they
         * say the decoder works and does not decode that one: the qualities refused so are
         * kept for the next videos ({@link Refused}), and returned. None otherwise.
         */
        synchronized List<Quality> drawn(String kind, Size size) {
            return drawn(kind, size, new ArrayList<>());
        }

        /**
         * What the log says of pictures of {@code kind} and {@code size} drawn
         * ({@link #drawn}): the qualities kept from the next videos, and the sizes offered to
         * them again; null for neither.
         */
        synchronized String drawnNews(String kind, Size size) {
            List<Size> takenBack = new ArrayList<>();
            String kept = keptFromNext(drawn(kind, size, takenBack));
            if (takenBack.isEmpty()) return kept;
            StringBuilder again = new StringBuilder();
            for (Size back : takenBack) {
                again.append(again.length() == 0 ? "" : ", ").append(kind).append(' ').append(back);
            }
            again.append(", offered to the next videos again");
            return kept == null ? again.toString() : again + "; " + kept;
        }

        private List<Quality> drawn(String kind, Size size, List<Size> takenBack) {
            if (!size.known()) return Collections.emptyList();
            takenBack.addAll(refused.drawn(kind, size));
            if (!among(drawn, size)) drawn.add(size);
            if (unsure.isEmpty() || coveredBy(here, size.width, size.height)) {
                return Collections.emptyList();
            }
            List<Quality> kept = new ArrayList<>(unsure);
            unsure.clear();
            for (Quality quality : kept) refused.add(quality.kind, quality.size);
            return kept;
        }
    }

    /** What the log says of qualities kept from the next videos; null for none. */
    static String keptFromNext(List<Quality> kept) {
        if (kept.isEmpty()) return null;
        StringBuilder said = new StringBuilder();
        for (Quality quality : kept) {
            said.append(said.length() == 0 ? "" : ", ").append(quality.kind).append(' ')
                    .append(quality.size);
        }
        return said + " and larger, which its decoder refused, left out of the next videos "
                + "until pictures as large are drawn";
    }
}
