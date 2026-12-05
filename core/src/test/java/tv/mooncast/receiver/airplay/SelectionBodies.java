package tv.mooncast.receiver.airplay;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import tv.mooncast.receiver.protocol.BplistCodec;
import tv.mooncast.receiver.protocol.BplistException;

/**
 * The groups of {@code setProperty?selectedMediaArray} in the forms an iPhone was seen to send
 * on 16 November 2026, key by key and with the types it used; the numbers of the options are
 * those of the stream of that trial, the rest is made up.
 */
final class SelectionBodies {
    private SelectionBodies() {}

    /** A track of subtitles the viewer chose. */
    static Map<String, Object> subtitles(String tag, String code, String name) {
        Map<String, Object> group = new LinkedHashMap<>();
        group.put("MediaSelectionGroupMediaType", "sbtl");
        group.put("MediaSelectionOptionsMediaType", "sbtl");
        group.put("MediaSelectionOptionsPersistentID", 2L);
        group.put("MediaSelectionOptionsLanguageCode", code);
        group.put("MediaSelectionOptionsExtendedLanguageTag", tag);
        group.put("MediaSelectionOptionsUnicodeLanguageCode", tag);
        group.put("MediaSelectionOptionsUnicodeLanguageIdentifier", tag);
        group.put("MediaSelectionOptionsName", name);
        group.put("MediaSelectionOptionsDisplaysNonForcedSubtitles", Boolean.TRUE);
        group.put("MediaSelectionOptionsDisplaysForcedSubtitlesOnly", Boolean.FALSE);
        group.put("MediaSelectionOptionsIsDefault", Boolean.TRUE);
        group.put("MediaSelectionOptionsDebugDescription",
                "Option: ID=2, Language=\"" + tag + "\", Characteristics=\"\"");
        return group;
    }

    static Map<String, Object> english() {
        return subtitles("en", "eng", "English");
    }

    /** The closed captions the pictures carry, as the viewer chose them. */
    static Map<String, Object> closedCaptions() {
        Map<String, Object> group = english();
        group.put("MediaSelectionOptionsMediaType", "clcp");
        group.put("MediaSelectionOptionsPersistentID", 1L);
        group.put("MediaSelectionOptionsIsMuxedClosedCaption", Boolean.TRUE);
        group.put("MediaSelectionOptionsTaggedMediaCharacteristics", new ArrayList<>(List.of(
                "public.accessibility.transcribes-spoken-dialog",
                "public.accessibility.describes-music-and-sound")));
        return group;
    }

    /** No subtitles. */
    static Map<String, Object> off() {
        Map<String, Object> group = new LinkedHashMap<>();
        group.put("MediaSelectionGroupMediaType", "sbtl");
        return group;
    }

    /** Subtitles the phone translates by itself from the track in English. */
    static Map<String, Object> translated() {
        Map<String, Object> source = new LinkedHashMap<>();
        source.put("SourcingDependenciesOperation", "SubtitleTranslation");
        source.put("SourcingDependenciesPersistentID", 2L);
        source.put("SourcingDependenciesSourceLanguageCode", "eng");
        source.put("SourcingDependenciesSourceExtendedLanguageTag", "en");
        source.put("SourcingDependenciesOperationSourceExtendedLanguageTag", "en-US");
        Map<String, Object> group = new LinkedHashMap<>();
        group.put("MediaSelectionGroupMediaType", "sbtl");
        group.put("MediaSelectionOptionsMediaType", "sbtl");
        group.put("MediaSelectionOptionsPersistentID", 102L);
        group.put("MediaSelectionOptionsExtendedLanguageTag", "fr-FR");
        group.put("MediaSelectionOptionsUnicodeLanguageIdentifier", "fr-FR");
        group.put("MediaSelectionOptionsIsDefault", Boolean.FALSE);
        group.put("MediaSelectionOptionsDisplaysNonForcedSubtitles", Boolean.TRUE);
        group.put("MediaSelectionOptionsTaggedMediaCharacteristics", new ArrayList<>(List.of(
                "public.machine-generated", "com.apple.machine-generated",
                "public.translation")));
        group.put("MediaSelectionOptionsSourcingDependencies",
                new ArrayList<>(List.of(source)));
        return group;
    }

    /** What a player took by itself, at the hand-over of a video of a page: two groups. */
    static List<Object> automatic() {
        Map<String, Object> sound = new LinkedHashMap<>();
        sound.put("MediaSelectionGroupMediaType", "soun");
        sound.put("MediaSelectionOptionsLanguageCode", "und");
        sound.put("MediaSelectionOptionsName", "Default");
        sound.put("AutomaticallySelected", Boolean.TRUE);
        sound.put("MediaSelectionOptionsPersistentID", 0L);
        Map<String, Object> subtitles = new LinkedHashMap<>();
        subtitles.put("MediaSelectionGroupMediaType", "sbtl");
        subtitles.put("AutomaticallySelected", Boolean.TRUE);
        return list(sound, subtitles);
    }

    /** A group of sound in the form of the subtitles one: not seen from a sender. */
    static Map<String, Object> sound(String tag, String name) {
        Map<String, Object> group = new LinkedHashMap<>();
        group.put("MediaSelectionGroupMediaType", "soun");
        group.put("MediaSelectionOptionsMediaType", "soun");
        group.put("MediaSelectionOptionsPersistentID", 5L);
        group.put("MediaSelectionOptionsExtendedLanguageTag", tag);
        group.put("MediaSelectionOptionsName", name);
        return group;
    }

    static List<Object> list(Object... groups) {
        return new ArrayList<>(List.of(groups));
    }

    /** The body {@code {value: value}}. */
    static byte[] body(Object value) throws BplistException {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("value", value);
        return BplistCodec.write(body);
    }

    /** What {@code value} reads as once written and read back as a sender's body is. */
    static MediaSelection read(Object value) throws BplistException {
        return MediaSelectionReader.read(BplistCodec.readTreeDictionary(body(value)).get("value"));
    }
}
