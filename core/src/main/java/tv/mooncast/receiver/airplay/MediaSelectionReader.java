package tv.mooncast.receiver.airplay;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Reads the {@code value} of {@code setProperty?selectedMediaArray}: a list with one
 * dictionary for each group of tracks. {@code MediaSelectionGroupMediaType} names the group;
 * the keys that start with {@code MediaSelectionOptions} describe the option taken, and a
 * group without them takes none. {@code AutomaticallySelected} marks what the sender took by
 * itself.
 *
 * <p>Everything here comes from a sender, and the tree is already bounded by the reading of
 * the body. A key the receiver does not know is left; a value of a type it does not expect is
 * taken as absent; nothing throws.
 */
final class MediaSelectionReader {
    /** Kinds of groups kept; a sender names two. */
    static final int MAX_GROUPS = 8;
    /** Entries of the list looked at. */
    static final int MAX_ENTRIES = 64;
    /** Characters kept of a language, a name or a kind. */
    static final int MAX_TEXT = 128;
    /** Items looked at in a list of characteristics or of dependencies. */
    static final int MAX_LISTED = 32;

    private static final String OPTION_KEYS = "MediaSelectionOptions";
    private static final String TRANSLATION = "public.translation";

    private MediaSelectionReader() {}

    /** What {@code value} chooses, or null when it is no list of groups. */
    static MediaSelection read(Object value) {
        if (!(value instanceof List<?>)) return null;
        List<?> entries = (List<?>) value;
        List<MediaSelection.Group> groups = new ArrayList<>();
        for (int i = 0; i < Math.min(entries.size(), MAX_ENTRIES); i++) {
            Object entry = entries.get(i);
            if (!(entry instanceof Map<?, ?>)) continue;
            Map<?, ?> group = (Map<?, ?>) entry;
            String kind = text(group.get("MediaSelectionGroupMediaType"));
            if (kind == null) continue;
            groups.add(new MediaSelection.Group(kind,
                    Boolean.TRUE.equals(group.get("AutomaticallySelected")),
                    hasOption(group) ? option(group) : null));
        }
        return new MediaSelection(groups);
    }

    private static boolean hasOption(Map<?, ?> group) {
        for (Object key : group.keySet()) {
            if (key instanceof String && ((String) key).startsWith(OPTION_KEYS)) return true;
        }
        return false;
    }

    private static MediaSelection.Option option(Map<?, ?> group) {
        String language = language(group, "MediaSelectionOptionsExtendedLanguageTag",
                "MediaSelectionOptionsLanguageCode",
                "MediaSelectionOptionsUnicodeLanguageIdentifier",
                "MediaSelectionOptionsUnicodeLanguageCode");
        boolean inPicture =
                Boolean.TRUE.equals(group.get("MediaSelectionOptionsIsMuxedClosedCaption"))
                || "clcp".equals(group.get("MediaSelectionOptionsMediaType"));
        Map<?, ?> source = firstDictionary(group.get("MediaSelectionOptionsSourcingDependencies"));
        String sourceLanguage = source == null ? null : language(source,
                "SourcingDependenciesSourceExtendedLanguageTag",
                "SourcingDependenciesSourceLanguageCode");
        long sourceId = source == null ? -1
                : whole(source.get("SourcingDependenciesPersistentID"));
        boolean translated = source != null || listed(
                group.get("MediaSelectionOptionsTaggedMediaCharacteristics"), TRANSLATION);
        return new MediaSelection.Option(language, text(group.get("MediaSelectionOptionsName")),
                inPicture,
                Boolean.TRUE.equals(group.get("MediaSelectionOptionsDisplaysForcedSubtitlesOnly")),
                translated, sourceLanguage, whole(group.get("MediaSelectionOptionsPersistentID")),
                sourceId);
    }

    /** The first of {@code keys} that names a language; "und" names none. */
    private static String language(Map<?, ?> values, String... keys) {
        for (String key : keys) {
            String language = text(values.get(key));
            if (language != null && !language.toLowerCase(Locale.ROOT).equals("und")) {
                return language;
            }
        }
        return null;
    }

    /** A text trimmed and cut to {@link #MAX_TEXT}, or null when there is none. */
    private static String text(Object value) {
        if (!(value instanceof String)) return null;
        String text = ((String) value).trim();
        if (text.isEmpty()) return null;
        return text.length() > MAX_TEXT ? text.substring(0, MAX_TEXT) : text;
    }

    private static long whole(Object value) {
        return value instanceof Number ? ((Number) value).longValue() : -1;
    }

    private static Map<?, ?> firstDictionary(Object value) {
        if (!(value instanceof List<?>)) return null;
        List<?> items = (List<?>) value;
        for (int i = 0; i < Math.min(items.size(), MAX_LISTED); i++) {
            if (items.get(i) instanceof Map<?, ?>) return (Map<?, ?>) items.get(i);
        }
        return null;
    }

    private static boolean listed(Object value, String wanted) {
        if (!(value instanceof List<?>)) return false;
        List<?> items = (List<?>) value;
        for (int i = 0; i < Math.min(items.size(), MAX_LISTED); i++) {
            if (wanted.equals(items.get(i))) return true;
        }
        return false;
    }
}
