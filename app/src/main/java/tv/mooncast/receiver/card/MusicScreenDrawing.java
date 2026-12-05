package tv.mooncast.receiver.card;

import tv.mooncast.receiver.music.MusicGlassRecipe;
import tv.mooncast.receiver.music.ArtworkBackdrop;
import tv.mooncast.receiver.music.BackdropShading;

/** The music screen's proportions and drawing, shared by Android and the rendering bench. */
public final class MusicScreenDrawing {
    public record Box(float left, float top, float right, float bottom) {
        public float width() { return right - left; }
        public float height() { return bottom - top; }
        public Box inset(float by) {
            return new Box(left + by, top + by, right - by, bottom - by);
        }
    }
    public enum Align { LEFT, CENTER, RIGHT }
    public interface Pen {
        void pushAlpha(float alpha);
        void popAlpha();
        default void pushTranslation(float y) { }
        default void popTranslation() { }
        void image(Object image, Box box, float corner, float alpha);
        default void coverImage(Object image, Box box, float corner, float degrees) {
            image(image, box, corner, 1);
        }
        void fill(Box box, int color, float corner);
        default void fillArea(float l, float t, float r, float b, int color, float corner) {
            fill(new Box(l, t, r, b), color, corner);
        }
        default void imageArea(Object image, float l, float t, float r, float b,
                float corner, float alpha) {
            image(image, new Box(l, t, r, b), corner, alpha);
        }
        default void strokeInset(Box box, float inset, int top, int bottom,
                float corner, float width) {
            stroke(box.inset(inset), top, bottom, corner, width);
        }
        default void glyphInset(String name, Box box, float inset, int color) {
            glyph(name, box.inset(inset), color);
        }
        void gradient(Box box, int top, int bottom, float corner);
        default void gradientAcross(Box box, int left, int right) { }
        void stroke(Box box, int top, int bottom, float corner, float width);
        void sheen(Box box, float corner);
        default void sheen(Box box, float corner, int top) { sheen(box, corner); }
        default void radial(Box box, int center, float x, float y, float radius,
                float corner) { }
        default void ellipse(Box box, int center, float x, float y, float rx, float ry) { }
        void text(String text, Box box, float size, int color, boolean bold, Align align);
        void glyph(String name, Box box, int color);
        void shadow(Box box, float corner, float blur, float drop, int color);
    }
    public record Content(Object cover, String title, String artist, String album,
            boolean unknown, boolean artworkWaiting) {
        public Content(Object cover, String title, String artist, String album, boolean unknown) {
            this(cover, title, artist, album, unknown, false);
        }
    }
    public record Controls(String origin, String state, String played, String length,
            float share, boolean progress, String sign) { }
    public record Layout(Box screen, Box cover, Box title, Box artist, Box album, Box panel,
            Box origin, Box airplay, Box bar, Box played, Box length, Box round, Box state,
            float titleSize, float textSize, float corner, float unit) { }

    public static final int TEXT = 0xFFFFFFFF;
    public static final int SECONDARY = 0xF2FFFFFF;
    public static final int TRACK = 0x59FFFFFF;
    public static final int PROGRESS = 0xFFBFFBF9;
    /** A finishing shade over the prepared colours; text also carries a soft shadow. */
    public static final int BACKDROP_VEIL = 0x08000000;
    public static final int FALLBACK_VEIL = 0x99000000;
    /** The halo of the selected bar: the blue of a focused control, partly seen through. */
    public static final int BAR_HALO = 0x66000000 | MusicGlassRecipe.HALO & 0xFFFFFF;

    private MusicScreenDrawing() { }

    /** Sizes grow with the television; a narrow display never shrinks below existing text. */
    public static Layout layout(int width, int height, float scaledDensity) {
        float u = Math.min(width / 1920f, height / 1080f);
        float text = Math.max(32 * u, 12 * scaledDensity);
        float title = Math.max(44 * u, 17.8f * scaledDensity);
        float side = Math.min(width * .185f, height * .33f);
        Box panel = new Box(width * .17f, height * .67f, width * .83f, height * .89f);
        float words = title * 1.4f + text * 2.7f;
        float coverBottom = panel.top - 24 * u - words - 18 * u;
        // Preserve the words at their requested size, moving the group up before the album
        // touches the glass. Large font settings may also need a smaller cover.
        side = Math.min(side, Math.max(0, coverBottom - height * .10f));
        float top = Math.min(height * .184f, coverBottom - side);
        Box cover = new Box((width - side) / 2, top, (width + side) / 2, top + side);
        float textLeft = width * .12f, textRight = width * .88f;
        float titleTop = cover.bottom + 18 * u;
        Box name = new Box(textLeft, titleTop, textRight, titleTop + title * 1.4f);
        Box artist = new Box(textLeft, name.bottom, textRight, name.bottom + text * 1.4f);
        Box album = new Box(textLeft, artist.bottom, textRight, artist.bottom + text * 1.3f);
        float pad = 74 * u, rightPad = 58 * u, roundSize = 100 * u;
        float roundTop = panel.top + (panel.height() - roundSize) / 2;
        Box round = new Box(panel.right - rightPad - roundSize, roundTop,
                panel.right - rightPad, roundTop + roundSize);
        float start = panel.left + pad, end = round.left - 60 * u;
        Box airplay = new Box(start, panel.top + 37 * u, start + 48 * u,
                panel.top + 74.7f * u);
        Box origin = new Box(airplay.right + 26 * u, panel.top + 33 * u,
                end, panel.top + 33 * u + text * 1.4f);
        Box bar = new Box(start, panel.top + 132 * u, end, panel.top + 142 * u);
        Box times = new Box(start, bar.bottom + 19 * u, end,
                bar.bottom + 19 * u + text * 1.4f);
        Box state = new Box(start, panel.bottom + 12 * u, panel.right - pad,
                Math.max(panel.bottom + 12 * u + text * 1.4f, height * .97f));
        return new Layout(new Box(0, 0, width, height), cover, name, artist, album, panel,
                origin, airplay, bar, times, times, round, state, title, text, 52 * u, u);
    }

    /** Reserve all three word lines: a track change never moves this resting position. */
    public static float contentOffset(Layout at, float commandsAlpha) {
        float centre = (at.cover.top + at.album.bottom) / 2;
        return (at.screen.height() / 2 - centre) * (1 - commandsAlpha);
    }

    /** The prepared colours fill the screen in broad areas, independently of its cover. */
    public static void drawBackdrop(Pen pen, Box screen, Object image, float alpha) {
        float vertical = screen.height() * (ArtworkBackdrop.ZOOM - 1) / 2;
        pen.pushAlpha(alpha);
        pen.imageArea(image, screen.left, screen.top - vertical,
                screen.left + screen.width() * ArtworkBackdrop.ZOOM, screen.bottom + vertical, 0, 1);
        pen.ellipse(screen, BackdropShading.LEFT_COLOUR,
                screen.left + screen.width() * BackdropShading.LEFT_X,
                screen.top + screen.height() * BackdropShading.LEFT_Y,
                screen.width() * BackdropShading.LEFT_RX, screen.height() * BackdropShading.LEFT_RY);
        pen.ellipse(screen, BackdropShading.MIDDLE_COLOUR,
                screen.left + screen.width() * BackdropShading.MIDDLE_X,
                screen.top + screen.height() * BackdropShading.MIDDLE_Y,
                screen.width() * BackdropShading.MIDDLE_RX,
                screen.height() * BackdropShading.MIDDLE_RY);
        pen.ellipse(screen, BackdropShading.TITLE_COLOUR,
                screen.left + screen.width() * BackdropShading.TITLE_X,
                screen.top + screen.height() * BackdropShading.TITLE_Y,
                screen.width() * BackdropShading.TITLE_RX,
                screen.height() * BackdropShading.TITLE_RY);
        pen.popAlpha();
    }

    /** Two opaque faces dissolve as a complete group under its content alpha. */
    public static float outgoingAlpha(float reveal, float alpha) {
        float incoming = alpha * reveal;
        return incoming >= 1 ? 1 : (1 - reveal) / (1 - incoming);
    }

    public static void drawContent(Pen pen, Layout at, Content content, float alpha) {
        pen.pushAlpha(alpha);
        drawCover(pen, at, content);
        drawWords(pen, at, content);
        pen.popAlpha();
    }

    public static void drawCover(Pen pen, Layout at, Content content) {
        drawCoverShadow(pen, at);
        drawCoverImage(pen, at, content);
    }

    public static void drawCoverShadow(Pen pen, Layout at) {
        pen.shadow(at.cover, 20 * at.unit, 80 * at.unit, 18 * at.unit, 0x99000000);
    }

    /** The previous face fades under the arriving lens; its shadow follows the turn. */
    public static void drawCoverTransition(Pen pen, Layout at, Content before, Content content,
            float reveal, float outgoing, float degrees, float chrome,
            boolean turningArrival, float turnReveal) {
        drawCoverTransition(pen, at, null, 0, 1, before, content, reveal, outgoing,
                degrees, chrome, turningArrival, turnReveal);
    }

    /** An interrupted reveal keeps both outgoing faces at their last drawn opacities. */
    public static void drawCoverTransition(Pen pen, Layout at, Content older, float olderAlpha,
            float beforeAlpha, Content before, Content content, float reveal, float outgoing,
            float degrees, float chrome, boolean turningArrival, float turnReveal) {
        drawCoverTransition(pen, at, older, olderAlpha, beforeAlpha, before, content, reveal,
                outgoing, degrees, chrome, turningArrival, turnReveal, 1);
    }

    /** A restarted turn inherits the shadow that was actually drawn, not an opaque case. */
    public static float drawCoverTransition(Pen pen, Layout at, Content older, float olderAlpha,
            float beforeAlpha, Content before, Content content, float reveal, float outgoing,
            float degrees, float chrome, boolean turningArrival, float turnReveal,
            float outgoingShadow) {
        float olderOpacity = older == null ? 0 : olderAlpha * (1 - reveal);
        float beforeOpacity = before == null ? 0
                : beforeAlpha * (turningArrival ? 1 - reveal : outgoing);
        // The outgoing mixture still occupies the flat case while the new lens turns.
        float shadow = Math.max(chrome,
                Math.min(1, olderOpacity + beforeOpacity) * outgoingShadow);
        pen.pushAlpha(shadow);
        drawCoverShadow(pen, at);
        pen.popAlpha();
        if (older != null) {
            pen.pushAlpha(olderOpacity);
            drawCoverImage(pen, at, older);
            pen.popAlpha();
        }
        if (before != null) {
            pen.pushAlpha(beforeOpacity);
            drawCoverImage(pen, at, before);
            pen.popAlpha();
        }
        float incoming = before == null ? 1 : turningArrival ? Math.max(reveal, turnReveal) : reveal;
        pen.pushAlpha(incoming);
        drawCoverImage(pen, at, content, degrees);
        pen.popAlpha();
        return shadow;
    }

    public static void drawCoverImage(Pen pen, Layout at, Content content) {
        drawCoverImage(pen, at, content, 0);
    }

    public static void drawCoverImage(Pen pen, Layout at, Content content, float degrees) {
        float radius = 20 * at.unit;
        if (content.cover != null && !content.unknown) {
            pen.coverImage(content.cover, at.cover, radius, degrees);
        } else {
            pen.gradient(at.cover, 0x33202020, 0x55202020, radius);
            if (!content.artworkWaiting) pen.glyphInset(content.unknown ? "question" : "music",
                    at.cover, at.cover.width() * .25f, SECONDARY);
        }
    }

    public static void drawWords(Pen pen, Layout at, Content content) {
        pen.text(content.title, at.title, at.titleSize, TEXT, true, Align.CENTER);
        pen.text(content.artist, at.artist, at.textSize, SECONDARY, false, Align.CENTER);
        pen.text(content.album, at.album, at.textSize, SECONDARY, false, Align.CENTER);
    }

    /** Commands stay in place while the track above them changes. */
    public static void drawPanel(Pen pen, Layout at, Controls controls) {
        drawPanel(pen, at, controls, controls, 1);
    }

    /** The shell stays live; time and progress belong to the track whose words are shown. */
    public static void drawPanel(Pen pen, Layout at, Controls controls, Controls progress,
            float progressAlpha) {
        drawPanel(pen, at, controls, progress, progressAlpha, controls.state, 1);
    }

    /** A track state leaves and arrives with the identity that gives it meaning. */
    public static void drawPanel(Pen pen, Layout at, Controls controls, Controls progress,
            float progressAlpha, String state, float stateAlpha) {
        drawPanel(pen, at, controls, progress, progressAlpha, state, stateAlpha, 1);
    }

    /** The glass stays while another card takes the reading area above the music. */
    public static void drawPanel(Pen pen, Layout at, Controls controls, Controls progress,
            float progressAlpha, String state, float stateAlpha, float wordsAlpha) {
        drawPanel(pen, at, controls, progress, progressAlpha, state, stateAlpha, wordsAlpha,
                false);
    }

    /** A selected bar takes the mark of the focus around its line ({@link #barMark}). */
    public static void drawPanel(Pen pen, Layout at, Controls controls, Controls progress,
            float progressAlpha, String state, float stateAlpha, float wordsAlpha,
            boolean barMarked) {
        drawGlass(pen, at.panel, at.corner, at.unit);
        pen.pushAlpha(wordsAlpha);
        pen.glyph("airplay", at.airplay, TEXT);
        pen.text(controls.origin, at.origin, at.textSize, TEXT, false, Align.LEFT);
        pen.fill(at.round, 0x20FFFFFF, at.round.width() / 2);
        pen.glyphInset(controls.sign, at.round, 22 * at.unit, TEXT);
        if (progress != null && progress.progress) {
            pen.pushAlpha(progressAlpha);
            pen.fill(at.bar, TRACK, at.bar.height() / 2);
            float end = at.bar.left + at.bar.width() * Math.max(0, Math.min(1, progress.share));
            pen.fillArea(at.bar.left, at.bar.top, end, at.bar.bottom, PROGRESS,
                    at.bar.height() / 2);
            float knob = 13 * at.unit;
            float middle = (at.bar.top + at.bar.bottom) / 2;
            pen.fillArea(end - knob, middle - knob, end + knob, middle + knob, TEXT, knob);
            if (barMarked) drawBarMark(pen, at);
            pen.text(progress.played, at.played, at.textSize, TEXT, false, Align.LEFT);
            pen.text(progress.length, at.length, at.textSize, TEXT, false, Align.RIGHT);
            pen.popAlpha();
        }
        pen.pushAlpha(stateAlpha);
        pen.text(state, at.state, at.textSize, TEXT, false, Align.CENTER);
        pen.popAlpha();
        pen.popAlpha();
    }

    /**
     * Where the mark of the selected bar goes: around its line, with room for its knob at
     * either end, and never around the times under it nor the words above it.
     */
    public static Box barMark(Layout at) {
        float knob = 13 * at.unit;
        float middle = (at.bar.top + at.bar.bottom) / 2;
        float side = knob + 10 * at.unit, half = knob + 6 * at.unit;
        return new Box(at.bar.left - side, middle - half, at.bar.right + side, middle + half);
    }

    /** The blue halo of a focused control, then its light rim, as on the card. */
    private static void drawBarMark(Pen pen, Layout at) {
        Box mark = barMark(at);
        float corner = mark.height() / 2;
        pen.stroke(mark, BAR_HALO, BAR_HALO, corner, 6 * at.unit);
        pen.stroke(mark, MusicGlassRecipe.HALO_RIM, MusicGlassRecipe.HALO_RIM, corner,
                2 * at.unit);
    }

    /** A neutral shaded centre, lit inner edges and a fine white rim. */
    public static void drawGlass(Pen pen, Box box, float corner, float rim) {
        pen.gradient(box, MusicGlassRecipe.TINT_TOP, MusicGlassRecipe.TINT_BOTTOM, corner);
        pen.sheen(box, corner);
        float unit = box.width() / (1920 * .66f);
        MusicGlassDepth.draw(pen, box, corner, 12 * unit, 26 * unit,
                MusicGlassRecipe.INNER_TOP, MusicGlassRecipe.INNER_BOTTOM);
        pen.strokeInset(box, rim * 1.15f, MusicGlassRecipe.RIM_TOP,
                MusicGlassRecipe.RIM_BOTTOM, corner, rim * 2.3f);
    }
}
