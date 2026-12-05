package tv.mooncast.receiver.media;

import java.util.Locale;
import java.util.Objects;

/**
 * The sound and subtitle tracks a video actually plays, as reported by its player, for
 * the choices beneath the HUD's bar. Either the sender or a television choice can select
 * them. Nothing is said of a track the player has not reported, or of a track that says
 * nothing the viewer reads ({@link TrackWords}).
 *
 * <p>Immutable, and equal to another that says the same, so that a screen is told of a change
 * and not of every look at the player.
 */
public final class HudTracks {
    /** Nothing told yet: the player has not said its tracks, or never does. */
    public static final HudTracks UNKNOWN =
            new HudTracks(null, null, null, null, false, false, false);

    private final String soundLanguage;
    private final String soundName;
    private final String captionsLanguage;
    private final String captionsName;
    /** The player said which subtitles it shows, or that it shows none. */
    private final boolean captionsTold;
    /** True when subtitles are shown; told with {@link #captionsTold}. */
    private final boolean captionsShown;
    /**
     * The subtitles shown are only those marked forced ({@link CaptionTrack#forced}): the few
     * lines every viewer needs, read with no subtitles asked for, and not the whole of what
     * is said. the reference layout names such a track "Français · Forcés".
     */
    private final boolean captionsForced;

    private HudTracks(String soundLanguage, String soundName, String captionsLanguage,
            String captionsName, boolean captionsTold, boolean captionsShown,
            boolean captionsForced) {
        this.soundLanguage = soundLanguage;
        this.soundName = soundName;
        this.captionsLanguage = captionsLanguage;
        this.captionsName = captionsName;
        this.captionsTold = captionsTold;
        this.captionsShown = captionsShown;
        this.captionsForced = captionsForced;
    }

    /** The same with this track of sound playing, or none known for null. */
    HudTracks withSound(SoundTrack playing) {
        return new HudTracks(playing == null ? null : playing.language,
                playing == null ? null : playing.name, captionsLanguage, captionsName,
                captionsTold, captionsShown, captionsForced);
    }

    /** The same with these subtitles shown. */
    HudTracks withCaptions(CaptionTrack shown) {
        return new HudTracks(soundLanguage, soundName, shown.language, shown.name, true, true,
                shown.forced);
    }

    /** The same with no subtitles shown. */
    HudTracks withoutCaptions() {
        return new HudTracks(soundLanguage, soundName, null, null, true, false, false);
    }

    /**
     * What follows "Audio ·": the track of sound that plays, in {@code words}; null when
     * nothing is to be said of it.
     */
    public String sound(Locale words) {
        return TrackWords.of(soundLanguage, soundName, words);
    }

    /**
     * What follows "Sous-titres ·": the subtitles shown, in {@code words}, followed by
     * {@code forced} when they are only the forced ones and their name does not say so, or
     * {@code off} when none are; null when nothing is to be said of them.
     */
    public String captions(Locale words, String off, String forced) {
        if (!captionsTold) return null;
        if (!captionsShown) return off;
        String named = TrackWords.of(captionsLanguage, captionsName, words);
        return captionsForced ? TrackWords.forced(named, forced) : named;
    }

    @Override public boolean equals(Object other) {
        if (!(other instanceof HudTracks)) return false;
        HudTracks that = (HudTracks) other;
        return captionsTold == that.captionsTold && captionsShown == that.captionsShown
                && captionsForced == that.captionsForced
                && Objects.equals(soundLanguage, that.soundLanguage)
                && Objects.equals(soundName, that.soundName)
                && Objects.equals(captionsLanguage, that.captionsLanguage)
                && Objects.equals(captionsName, that.captionsName);
    }

    @Override public int hashCode() {
        return Objects.hash(soundLanguage, soundName, captionsLanguage, captionsName,
                captionsTold, captionsShown, captionsForced);
    }

    @Override public String toString() {
        return "sound " + said(soundLanguage, soundName) + ", subtitles "
                + (!captionsTold ? "not told" : captionsShown
                        ? said(captionsLanguage, captionsName)
                                + (captionsForced ? ", forced" : "") : "off");
    }

    private static String said(String language, String name) {
        return language == null && name == null ? "unknown"
                : (language == null ? "no language said" : language)
                        + (name == null ? "" : " \"" + name + "\"");
    }
}
