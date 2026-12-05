package tv.mooncast.receiver.media;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.text.Normalizer;

/**
 * How the HUD names a track of sound or of text, after "Audio ·" or "Sous-titres ·", as
 * the reference layout names its own: by its language, in the words of
 * the app and with its country, when the name the stream gives it is no more than that
 * language, in whatever words; with what the name adds in brackets or after a separator
 * kept ("Français (SDH)" reads "French (SDH)" in English); else by that name as the stream
 * writes it. A track whose language is unsaid is named by its name, and one that says
 * neither by nothing.
 *
 * <p>Pure: tested without Android, with the language data of Java.
 */
final class TrackWords {
    /** What may stand between the language and what a name adds to it. */
    private static final String[] JOINS = {" (", " [", " · ", " - ", " – "};

    private TrackWords() {}

    /**
     * @param language the language tag the stream gives the track, or null
     * @param name the name it gives the track, as a menu shows it, or null
     * @param words the language of the words of the app
     * @return the words that name the track, or null when it says nothing the viewer reads
     */
    static String of(String language, String name, Locale words) {
        String named = name == null || name.trim().isEmpty() ? null : name.trim();
        Locale spoken = spoken(language);
        if (spoken == null) return named;
        String said = capitalised(full(spoken, words), words);
        if (named == null) return said;
        String folded = folded(named);
        for (String other : names(spoken, words)) {
            String it = folded(other);
            if (folded.equals(it)) return said;
            for (String join : JOINS) {
                if (folded.startsWith(it + join)) return said + named.substring(it.length());
            }
        }
        return named;
    }

    /** Keep an existing qualifier that says forced; otherwise distinguish forced subtitles. */
    static String forced(String label, String qualifier) {
        return label == null || saysForced(label) ? label : label + " · " + qualifier;
    }

    /** Words that say a track is forced wherever they stand in its name. */
    private static final List<String> FORCED = List.of("forced", "forcé", "forcée", "forcés",
            "forcées", "forcee", "forcees", "forzado", "forzados", "forzada", "forzadas",
            "forzato", "forzati", "forzata", "forzate", "forçado", "forçados", "forçada",
            "forçadas", "erzwungen");

    /** Plain words too: they say forced only in brackets or after a separator. */
    private static final List<String> FORCED_ADDED = List.of("force", "forces");

    private static boolean saysForced(String label) {
        // Android uses ICU, whose regex flags differ from the host JDK. Compare words directly.
        String words = Normalizer.normalize(label, Normalizer.Form.NFC).toLowerCase(Locale.ROOT);
        boolean added = false;
        for (int at = 0; at < words.length();) {
            int start = at;
            while (at < words.length() && Character.isLetterOrDigit(words.codePointAt(at))) {
                at += Character.charCount(words.codePointAt(at));
            }
            String word = words.substring(start, at);
            if (FORCED.contains(word) || added && FORCED_ADDED.contains(word)) return true;
            if (at < words.length()) {
                added |= separates(words, at);
                at += Character.charCount(words.codePointAt(at));
            }
        }
        return false;
    }

    /** What follows a bracket, an underscore or a join of {@link #JOINS} adds to a name. */
    private static boolean separates(String words, int at) {
        char c = words.charAt(at);
        if (c == '(' || c == '[' || c == '_') return true;
        for (String join : JOINS) {
            if (words.startsWith(join, at)) return true;
        }
        return false;
    }

    /** The language a tag says, with its country; null when it says none any language has. */
    private static Locale spoken(String tag) {
        if (tag == null) return null;
        Locale locale = Locale.forLanguageTag(tag.trim().replace('_', '-'));
        String code = locale.getLanguage();
        if (code.isEmpty() || code.equals("und")) return null;
        if (code.length() == 3) {
            // Java names the languages by their code of two letters.
            for (String two : Locale.getISOLanguages()) {
                if (new Locale(two).getISO3Language().equals(code)) {
                    locale = new Locale(two, locale.getCountry());
                    code = two;
                    break;
                }
            }
        }
        String english = locale.getDisplayLanguage(Locale.ENGLISH);
        return english.isEmpty() || english.equalsIgnoreCase(code) ? null : locale;
    }

    /** The language and, in brackets, its country, both in {@code words}. */
    private static String full(Locale spoken, Locale words) {
        String country = spoken.getDisplayCountry(words);
        String language = spoken.getDisplayLanguage(words);
        return country.isEmpty() ? language : language + " (" + country + ")";
    }

    /**
     * The names a stream may give a track that is only in {@code spoken}: in the words of the
     * app, in English, in French and in the language itself, with its country and without;
     * the longest first, so that the country is not read as something the name adds.
     */
    private static List<String> names(Locale spoken, Locale words) {
        Locale bare = new Locale(spoken.getLanguage());
        List<String> names = new ArrayList<>();
        for (Locale in : new Locale[] {words, Locale.ENGLISH, Locale.FRENCH, bare}) {
            names.add(full(spoken, in));
            names.add(spoken.getDisplayLanguage(in));
        }
        names.sort((one, other) -> other.length() - one.length());
        return names;
    }

    private static String folded(String text) {
        return text.toLowerCase(Locale.ROOT);
    }

    /** French writes the name of a language in small letters: a label begins with a capital. */
    private static String capitalised(String text, Locale words) {
        return text.isEmpty() ? text
                : text.substring(0, 1).toUpperCase(words) + text.substring(1);
    }
}
