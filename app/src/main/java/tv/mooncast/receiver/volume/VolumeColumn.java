package tv.mooncast.receiver.volume;

/**
 * What the column of the volume draws for a level:
 * a line whose red rises from its bottom one step at a time, sixteen steps for the whole
 * line, over a round button with a loudspeaker in it. With no step there is no line and the
 * loudspeaker is struck through; the button stays where it is, so that nothing jumps when
 * the sound comes back. Nothing at all for no level.
 */
public final class VolumeColumn {
    /** The level of a drawable, {@code android.graphics.drawable.Drawable#setLevel}, for a whole line. */
    public static final int WHOLE_LEVEL = 10_000;

    /** The sign in the round button. */
    public enum Sign { SOUND, SILENT }

    private static final VolumeColumn NONE = new VolumeColumn(false, false, 0, Sign.SOUND);

    /** Whether the column is seen at all. */
    public final boolean shown;
    /** Whether its line is seen: not with no step. */
    public final boolean line;
    /** How much of the line is red, as the level of a drawable: 0 to {@link #WHOLE_LEVEL}. */
    public final int level;
    public final Sign sign;

    private VolumeColumn(boolean shown, boolean line, int level, Sign sign) {
        this.shown = shown;
        this.line = line;
        this.level = level;
        this.sign = sign;
    }

    /**
     * Whether this column takes another shape on screen than {@code before}: it comes or goes,
     * or its line does. A window that holds a SurfaceView says which of it is clear only
     * when it is laid out, and leaves out over the picture what it last said was clear: such
     * a change must be laid out to be seen.
     */
    public boolean reshapes(VolumeColumn before) {
        return shown != before.shown || line != before.line;
    }

    /** @param shown the level to show, or null for nothing */
    public static VolumeColumn of(VolumeShown shown) {
        if (shown == null) return NONE;
        if (shown.silent()) return new VolumeColumn(true, false, 0, Sign.SILENT);
        return new VolumeColumn(true, true, shown.steps * WHOLE_LEVEL / VolumeShown.STEPS,
                Sign.SOUND);
    }
}
