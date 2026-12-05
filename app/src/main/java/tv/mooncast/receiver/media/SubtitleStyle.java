package tv.mooncast.receiver.media;

import java.util.Objects;

/**
 * How subtitles look, as the viewer sets it in the side panel of the subtitles: the
 * settings of the reference player. Four sizes, given in its points; three looks (white
 * with a shadow, white or yellow on a dark plate) and a custom one, which takes its own
 * colour of the words, colour and opacity of the plate, and shadow. A look chosen after the
 * custom one keeps what the custom one was set to. What is not set is Medium, white on a
 * dark plate. It is saved as a line of text that any older or broken line reads back as
 * the closest valid style. Immutable.
 */
public final class SubtitleStyle {
    /** The sizes of the reference player, in its points. */
    public enum Size {
        SMALL(17), MEDIUM(21), LARGE(26), EXTRA_LARGE(32);

        public final int points;

        Size(int points) { this.points = points; }
    }

    /** The looks of the reference player, in its order. */
    public enum Appearance { SHADOW, DARK, YELLOW, CUSTOM }

    /** The colours the custom look offers for the words and for the plate, 0xAARRGGBB. */
    public enum Colour {
        WHITE(0xFFFFFFFF), YELLOW(0xFFFFFF00), CYAN(0xFF80DEEA), GREEN(0xFFA5D6A7),
        PINK(0xFFF8BBD0), BLUE(0xFF90CAF9), BLACK(0xFF000000), GREY(0xFF505050);

        public final int argb;

        Colour(int argb) { this.argb = argb; }
    }

    /** The opacities of the plate the custom look offers, in percent. */
    public static final int[] OPACITIES = {0, 25, 50, 75, 100};
    /** How opaque the dark plate of the white and the yellow looks is. */
    static final float DARK_PLATE = 0.72f;

    public static final SubtitleStyle DEFAULT = new SubtitleStyle(Size.MEDIUM,
            Appearance.DARK, Colour.WHITE, Colour.BLACK, 75, true);

    public final Size size;
    public final Appearance appearance;
    /** The words of the custom look. */
    public final Colour text;
    /** The plate of the custom look. */
    public final Colour background;
    /** The opacity of the plate of the custom look, from 0 to 100. */
    public final int opacity;
    /** Whether the words of the custom look have a shadow. */
    public final boolean shadow;

    public SubtitleStyle(Size size, Appearance appearance, Colour text, Colour background,
            int opacity, boolean shadow) {
        this.size = Objects.requireNonNull(size);
        this.appearance = Objects.requireNonNull(appearance);
        this.text = Objects.requireNonNull(text);
        this.background = Objects.requireNonNull(background);
        this.opacity = Math.max(0, Math.min(100, opacity));
        this.shadow = shadow;
    }

    public SubtitleStyle with(Size now) {
        return new SubtitleStyle(now, appearance, text, background, opacity, shadow);
    }

    public SubtitleStyle with(Appearance now) {
        return new SubtitleStyle(size, now, text, background, opacity, shadow);
    }

    public SubtitleStyle withText(Colour now) {
        return new SubtitleStyle(size, appearance, now, background, opacity, shadow);
    }

    public SubtitleStyle withBackground(Colour now) {
        return new SubtitleStyle(size, appearance, text, now, opacity, shadow);
    }

    public SubtitleStyle withOpacity(int now) {
        return new SubtitleStyle(size, appearance, text, background, now, shadow);
    }

    public SubtitleStyle withShadow(boolean now) {
        return new SubtitleStyle(size, appearance, text, background, opacity, now);
    }

    /** The colour of the words. */
    public Colour foreground() {
        switch (appearance) {
            case YELLOW: return Colour.YELLOW;
            case CUSTOM: return text;
            default: return Colour.WHITE;
        }
    }

    /** The colour of the plate behind the words, whatever its opacity. */
    public Colour backplate() { return appearance == Appearance.CUSTOM ? background : Colour.BLACK; }

    /** How opaque the plate is, from 0, none, to 1. */
    public float backgroundOpacity() {
        switch (appearance) {
            case SHADOW: return 0;
            case CUSTOM: return opacity / 100f;
            default: return DARK_PLATE;
        }
    }

    public boolean hasShadow() {
        return appearance == Appearance.SHADOW || appearance == Appearance.CUSTOM && shadow;
    }

    /** The colour the words are drawn in, 0xAARRGGBB. */
    public int words() { return foreground().argb; }

    /** The colour the plate is drawn in, its opacity in its alpha; transparent for none. */
    public int plate() {
        int alpha = Math.round(backgroundOpacity() * 255);
        return alpha << 24 | backplate().argb & 0xFFFFFF;
    }

    /** What the size of the text of the captions is multiplied by: 1 for Medium. */
    public float scale() { return size.points / (float) Size.MEDIUM.points; }

    /** The line this style is saved as. */
    public String encode() {
        return "size=" + size.name() + ";appearance=" + appearance.name() + ";text="
                + text.name() + ";background=" + background.name() + ";opacity=" + opacity
                + ";shadow=" + shadow;
    }

    /**
     * The style a saved line says. Each setting it does not say, or says in a way not
     * understood, is the default one; an opacity out of bounds is brought within them.
     *
     * @param saved the line, or null when nothing was saved
     */
    public static SubtitleStyle decode(String saved) {
        SubtitleStyle style = DEFAULT;
        if (saved == null) return style;
        for (String part : saved.split(";")) {
            int equal = part.indexOf('=');
            if (equal < 0) continue;
            String name = part.substring(0, equal).trim();
            String value = part.substring(equal + 1).trim();
            switch (name) {
                case "size":
                    style = style.with(choice(Size.class, value, style.size));
                    break;
                case "appearance":
                    style = style.with(choice(Appearance.class, value, style.appearance));
                    break;
                case "text":
                    style = style.withText(choice(Colour.class, value, style.text));
                    break;
                case "background":
                    style = style.withBackground(choice(Colour.class, value, style.background));
                    break;
                case "opacity":
                    style = style.withOpacity(number(value, style.opacity));
                    break;
                case "shadow":
                    if (value.equals("true") || value.equals("false")) {
                        style = style.withShadow(Boolean.parseBoolean(value));
                    }
                    break;
                default:
                    break;
            }
        }
        return style;
    }

    private static <T extends Enum<T>> T choice(Class<T> kind, String name, T otherwise) {
        for (T value : kind.getEnumConstants()) if (value.name().equals(name)) return value;
        return otherwise;
    }

    private static int number(String value, int otherwise) {
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException notANumber) {
            return otherwise;
        }
    }

    @Override public boolean equals(Object other) {
        if (!(other instanceof SubtitleStyle)) return false;
        SubtitleStyle that = (SubtitleStyle) other;
        return size == that.size && appearance == that.appearance && text == that.text
                && background == that.background && opacity == that.opacity
                && shadow == that.shadow;
    }

    @Override public int hashCode() {
        return Objects.hash(size, appearance, text, background, opacity, shadow);
    }

    @Override public String toString() { return encode(); }
}
