package tv.mooncast.receiver.airplay;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Selection dictionaries reported by YouTube, decoded through the production reader. */
public final class YoutubeRoutineSelections {
    private YoutubeRoutineSelections() { }

    private static Map<String, Object> group(Object... pairs) {
        Map<String, Object> group = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) group.put((String) pairs[i], pairs[i + 1]);
        return group;
    }

    public static MediaSelection handover() {
        return MediaSelectionReader.read(List.of(
                group("MediaSelectionGroupMediaType", "soun",
                        "MediaSelectionOptionsLanguageCode", "und",
                        "MediaSelectionOptionsName", "Default",
                        "AutomaticallySelected", true, "MediaSelectionOptionsPersistentID", 0L),
                group("MediaSelectionGroupMediaType", "sbtl", "AutomaticallySelected", true)));
    }

    public static MediaSelection restated() {
        return MediaSelectionReader.read(List.of(
                group("MediaSelectionGroupMediaType", "sbtl"),
                group("MediaSelectionGroupMediaType", "soun",
                        "MediaSelectionOptionsLanguageCode", "und",
                        "MediaSelectionOptionsName", "Default",
                        "AutomaticallySelected", true, "MediaSelectionOptionsPersistentID", 0L)));
    }

    public static MediaSelection englishHandover() {
        return MediaSelectionReader.read(List.of(
                group("MediaSelectionGroupMediaType", "soun",
                        "MediaSelectionOptionsLanguageCode", "eng",
                        "MediaSelectionOptionsName", "English - original",
                        "AutomaticallySelected", true, "MediaSelectionOptionsPersistentID", 1L,
                        "MediaSelectionOptionsExtendedLanguageTag", "en"),
                group("MediaSelectionGroupMediaType", "sbtl", "AutomaticallySelected", true)));
    }

    public static MediaSelection englishRestated() {
        return MediaSelectionReader.read(List.of(
                group("MediaSelectionOptionsUnicodeLanguageIdentifier", "en",
                        "MediaSelectionOptionsMediaType", "soun",
                        "MediaSelectionGroupMediaType", "soun",
                        "MediaSelectionOptionsUnicodeLanguageCode", "en",
                        "MediaSelectionOptionsLanguageCode", "eng",
                        "MediaSelectionOptionsIsDefault", true,
                        "MediaSelectionOptionsExtendedLanguageTag", "en",
                        "MediaSelectionOptionsPersistentID", 1L,
                        "MediaSelectionOptionsName", "English - original"),
                group("MediaSelectionGroupMediaType", "sbtl")));
    }

    public static MediaSelection viewerSound(boolean french) {
        return MediaSelectionReader.read(List.of(group(
                "MediaSelectionOptionsUnicodeLanguageIdentifier", french ? "fr-FR" : "en-US",
                "MediaSelectionOptionsMediaType", "soun", "MediaSelectionGroupMediaType", "soun",
                "MediaSelectionOptionsUnicodeLanguageCode", french ? "fr" : "en",
                "MediaSelectionOptionsLanguageCode", french ? "fra" : "eng",
                "MediaSelectionOptionsIsDefault", true,
                "MediaSelectionOptionsExtendedLanguageTag", french ? "fr-FR" : "en-US",
                "MediaSelectionOptionsPersistentID", french ? 1L : 0L,
                "MediaSelectionOptionsName", french ? "Français (France) - original"
                        : "American English - dubbed-auto")));
    }
}
