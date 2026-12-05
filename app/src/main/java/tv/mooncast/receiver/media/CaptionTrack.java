package tv.mooncast.receiver.media;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.MissingResourceException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * One track of text of a video, as far as the choice of its captions looks at it: what
 * the stream or the file says of it, and whether it can be shown here at all.
 */
final class CaptionTrack {
    private static final Pattern PRIMARY_LANGUAGE = Pattern.compile("([A-Za-z]{2,3})(?:[-_]|$)");
    private static final Map<String, String> JOURNAL_LANGUAGES = journalLanguages();

    /** The language the track is said to be in, as a language tag; null when unsaid. */
    final String language;
    /** The name the stream gives the track, as a menu shows it; null when unsaid. */
    final String name;
    /**
     * Marked "forced": the few lines every viewer needs, a sign in the picture or
     * words spoken in another language than the sound, and not the whole of what is said.
     */
    final boolean forced;
    /** Marked as the one to take when nothing else decides. */
    final boolean byDefault;
    /**
     * Written for the deaf and hard of hearing: it says the sounds and the music with
     * the words. Closed captions carried in the pictures are that by their nature.
     */
    final boolean forHardOfHearing;
    /** Closed captions the pictures carry, CEA-608 or 708, and not a track of their own. */
    final boolean inPicture;
    /** Text the player reads; false for subtitles that are images, which are left. */
    final boolean readable;

    CaptionTrack(String language, boolean forced, boolean byDefault, boolean forHardOfHearing,
            boolean readable) {
        this(language, null, forced, byDefault, forHardOfHearing, false, readable);
    }

    CaptionTrack(String language, String name, boolean forced, boolean byDefault,
            boolean forHardOfHearing, boolean inPicture, boolean readable) {
        this.language = language;
        this.name = name;
        this.forced = forced;
        this.byDefault = byDefault;
        this.forHardOfHearing = forHardOfHearing;
        this.inPicture = inPicture;
        this.readable = readable;
    }

    /** Describes the track for the journal using only a recognized primary language code. */
    String forJournal() {
        Matcher primary = PRIMARY_LANGUAGE.matcher(language == null ? "" : language.trim());
        String code = primary.lookingAt() ? primary.group(1).toLowerCase(Locale.ROOT) : "";
        return JOURNAL_LANGUAGES.getOrDefault(code, "no language said") + (forced ? ", forced" : "")
                + (byDefault ? ", by default" : "")
                + (forHardOfHearing ? ", for the hard of hearing" : "")
                + (readable ? "" : ", not text");
    }

    private static Map<String, String> journalLanguages() {
        Map<String, String> known = new HashMap<>();
        for (String code : Locale.getISOLanguages()) {
            Locale locale = Locale.forLanguageTag(code);
            String primary = locale.toLanguageTag();
            known.put(code, primary);
            try {
                String iso3 = locale.getISO3Language();
                if (!iso3.isEmpty()) known.put(iso3, primary);
            } catch (MissingResourceException missing) {
                // The two-letter code is still available.
            }
        }
        return known;
    }
}
