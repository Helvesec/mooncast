package tv.mooncast.receiver.media;

import java.util.List;
import java.util.Locale;
import java.util.MissingResourceException;

/**
 * Which track of text of a video is shown, from what the caption setting of Android
 * asks. The player is told this choice and makes none of its own.
 *
 * <ul>
 * <li>Setting on: a track in a language the viewer reads, the most wanted language
 * first. Among those of one language a whole track before a "forced" one, which holds
 * a few lines only; then one written for the deaf and hard of hearing before one that
 * is not; then the one the stream marks as its default; then the first. When no track
 * is in a language the viewer reads, another is shown all the same, by the same order
 * and one whose language is said before one that says none: who asks for captions
 * reads those of the film rather than none, and a track that names no language tells
 * nobody whether they will read it. (Closed captions a stream carries in its pictures
 * without naming them in its list are no such track: the player has none for them, and
 * they are not shown.)</li>
 * <li>Setting off: a "forced" track only. The one in the language of the sound that
 * plays, whose foreign words it translates; else one in a language the viewer reads;
 * else one whose language, or that of the sound, is not said. A forced track known to
 * be in another language than the sound and than the viewer reads is not shown.</li>
 * <li>Subtitles that are images are never chosen: nothing here draws them.</li>
 * </ul>
 */
final class CaptionChoice {
    /** No track: nothing is shown. */
    static final int NONE = -1;

    private CaptionChoice() {}

    /**
     * @param tracks the tracks of text of the video, in its order
     * @param soundLanguage the language of the sound that plays, or null when unsaid
     * @return the place in {@code tracks} of the one to show, or {@link #NONE}
     */
    static int of(List<CaptionTrack> tracks, CaptionSetting setting, String soundLanguage) {
        int chosen = NONE;
        int best = 0;
        for (int i = 0; i < tracks.size(); i++) {
            CaptionTrack track = tracks.get(i);
            if (!track.readable) continue;
            int worth = setting.on ? whenOn(track, setting.languages)
                    : whenOff(track, setting.languages, soundLanguage);
            // The first of two that are worth the same stays.
            if (worth > best) {
                best = worth;
                chosen = i;
            }
        }
        return chosen;
    }

    /** What was chosen and from what, for the log. */
    static String said(List<CaptionTrack> tracks, int chosen, CaptionSetting setting) {
        return (chosen == NONE ? "none" : "track " + (chosen + 1)) + " of " + tracks.size()
                + (chosen == NONE ? "" : " (" + tracks.get(chosen).forJournal() + ")")
                + ", " + setting;
    }

    /** More for a better track; always more than 0. */
    private static int whenOn(CaptionTrack track, List<String> wanted) {
        int worth = wantedAs(track.language, wanted);
        worth = worth * 2 + (track.forced ? 0 : 1);
        worth = worth * 2 + (primary(track.language) == null ? 0 : 1);
        worth = worth * 2 + (track.forHardOfHearing ? 1 : 0);
        worth = worth * 2 + (track.byDefault ? 1 : 0);
        return worth * 2 + 1;
    }

    /** More for a better track; 0 for one that is not shown. */
    private static int whenOff(CaptionTrack track, List<String> wanted, String soundLanguage) {
        if (!track.forced) return 0;
        boolean said = primary(track.language) != null;
        int read = wantedAs(track.language, wanted);
        int worth;
        if (said && same(track.language, soundLanguage)) {
            worth = wanted.size() + 2;
        } else if (read > 0) {
            worth = read + 1;
        } else if (!said || primary(soundLanguage) == null) {
            worth = 1;
        } else {
            return 0;
        }
        return worth * 2 + (track.byDefault ? 1 : 0);
    }

    /** How much a language is wanted: 0 when it is not, the most for the first wanted. */
    private static int wantedAs(String language, List<String> wanted) {
        for (int i = 0; i < wanted.size(); i++) {
            if (same(language, wanted.get(i))) return wanted.size() - i;
        }
        return 0;
    }

    /**
     * True for two tags of one language, whatever the country and the script they add,
     * and whether each is written in two letters or in three ("fr", "fr-CA", "fra").
     */
    static boolean same(String one, String other) {
        String a = primary(one);
        return a != null && a.equals(primary(other));
    }

    /** The language of a tag in three letters; null when the tag says none. */
    private static String primary(String tag) {
        if (tag == null) return null;
        String language = tag.trim().toLowerCase(Locale.ROOT);
        int end = language.indexOf('-');
        if (end < 0) end = language.indexOf('_');
        if (end >= 0) language = language.substring(0, end);
        if (language.isEmpty() || language.equals("und")) return null;
        try {
            String three = Locale.forLanguageTag(language).getISO3Language();
            return three.isEmpty() ? language : three;
        } catch (MissingResourceException unknown) {
            return language;
        }
    }
}
