package tv.mooncast.receiver.harness;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.MissingResourceException;
import tv.mooncast.receiver.protocol.BplistCodec;
import tv.mooncast.receiver.protocol.BplistException;

/**
 * The choices of tracks an iPhone sends with {@code PUT /setProperty?selectedMediaArray} when
 * its viewer picks subtitles in the player of the phone, in the forms seen on 16 November
 * 2026, key by key: one dictionary for each group of tracks. The numbers of the options are
 * those of the stream of that trial; the rest is made up.
 */
public final class SenderSelections {
    private static final String PLIST = "application/x-apple-binary-plist";
    /** What a trial calls a body that is no property list. */
    public static final String BROKEN = "broken";

    private SenderSelections() {}

    /**
     * The selection {@code what} names: {@code off}, {@code auto}, {@code sub:TAG[:NAME]},
     * {@code cc:TAG[:NAME]}, {@code translated:INTO:FROM} or {@code sound:TAG[:NAME]}.
     */
    public static List<Object> of(String what) {
        String[] parts = what.split(":", 3);
        String name = parts.length > 2 ? parts[2] : null;
        switch (parts[0]) {
            case "off": if (parts.length == 1) return list(off()); break;
            case "auto": if (parts.length == 1) return automatic(); break;
            case "sub": if (parts.length > 1) return list(subtitles(parts[1], name)); break;
            case "cc": if (parts.length > 1) return list(closedCaptions(parts[1], name)); break;
            case "translated":
                if (parts.length == 3) return list(translated(parts[1], parts[2]));
                break;
            case "sound": if (parts.length > 1) return list(sound(parts[1], name)); break;
            default: break;
        }
        throw new IllegalArgumentException("No selection is called " + what);
    }

    /**
     * Sends the selection {@code what}, or a body that is no property list for
     * {@value #BROKEN}, {@code times} times in a row as an iPhone repeats it, then reads the
     * property {@code enableTrack} as it does after. Its body for that reading is not known:
     * none is sent. Returns the statuses, such as {@code 200 200 200, enableTrack 200}.
     */
    public static String send(PlaybackSender sender, String what, int times)
            throws IOException {
        byte[] body;
        if (what.equals(BROKEN)) {
            body = "bplist00 not a list".getBytes(StandardCharsets.US_ASCII);
        } else {
            Map<String, Object> value = new LinkedHashMap<>();
            value.put("value", of(what));
            try {
                body = BplistCodec.write(value);
            } catch (BplistException impossible) {
                throw new IOException(impossible);
            }
        }
        StringBuilder statuses = new StringBuilder();
        for (int i = 0; i < times; i++) {
            if (i > 0) statuses.append(' ');
            statuses.append(sender.exchange("PUT", "/setProperty?selectedMediaArray", PLIST,
                    body).status());
        }
        statuses.append(", enableTrack ").append(
                sender.exchange("POST", "/getProperty?enableTrack", null, null).status());
        return statuses.toString();
    }

    /** A track of subtitles of the stream the viewer chose. */
    static Map<String, Object> subtitles(String tag, String name) {
        Map<String, Object> group = new LinkedHashMap<>();
        group.put("MediaSelectionGroupMediaType", "sbtl");
        group.put("MediaSelectionOptionsMediaType", "sbtl");
        group.put("MediaSelectionOptionsPersistentID", 2L);
        group.put("MediaSelectionOptionsLanguageCode", threeLetters(tag));
        group.put("MediaSelectionOptionsExtendedLanguageTag", tag);
        group.put("MediaSelectionOptionsUnicodeLanguageCode", tag);
        group.put("MediaSelectionOptionsUnicodeLanguageIdentifier", tag);
        group.put("MediaSelectionOptionsName", name != null ? name : languageName(tag));
        group.put("MediaSelectionOptionsDisplaysNonForcedSubtitles", Boolean.TRUE);
        group.put("MediaSelectionOptionsDisplaysForcedSubtitlesOnly", Boolean.FALSE);
        group.put("MediaSelectionOptionsIsDefault", Boolean.TRUE);
        group.put("MediaSelectionOptionsDebugDescription",
                "Option: ID=2, Language=\"" + tag + "\", Characteristics=\"\"");
        return group;
    }

    /** The closed captions the pictures carry, as the viewer chose them. */
    static Map<String, Object> closedCaptions(String tag, String name) {
        Map<String, Object> group = subtitles(tag, name);
        group.put("MediaSelectionOptionsMediaType", "clcp");
        group.put("MediaSelectionOptionsPersistentID", 1L);
        group.put("MediaSelectionOptionsIsMuxedClosedCaption", Boolean.TRUE);
        group.put("MediaSelectionOptionsTaggedMediaCharacteristics", new ArrayList<>(List.of(
                "public.accessibility.transcribes-spoken-dialog",
                "public.accessibility.describes-music-and-sound")));
        return group;
    }

    /** No subtitles: the group alone. */
    static Map<String, Object> off() {
        Map<String, Object> group = new LinkedHashMap<>();
        group.put("MediaSelectionGroupMediaType", "sbtl");
        return group;
    }

    /**
     * Subtitles the phone makes by itself, translating into {@code intoTag} the track of
     * {@code fromTag}, which it names by its number: an iPhone asked for them at each video
     * handed over from Safari. They have neither a code of three letters nor a name.
     */
    static Map<String, Object> translated(String intoTag, String fromTag) {
        Map<String, Object> source = new LinkedHashMap<>();
        source.put("SourcingDependenciesOperation", "SubtitleTranslation");
        source.put("SourcingDependenciesPersistentID", 2L);
        source.put("SourcingDependenciesSourceLanguageCode", threeLetters(fromTag));
        source.put("SourcingDependenciesSourceExtendedLanguageTag", fromTag);
        source.put("SourcingDependenciesOperationSourceExtendedLanguageTag", fromTag);
        Map<String, Object> group = new LinkedHashMap<>();
        group.put("MediaSelectionGroupMediaType", "sbtl");
        group.put("MediaSelectionOptionsMediaType", "sbtl");
        group.put("MediaSelectionOptionsPersistentID", 102L);
        group.put("MediaSelectionOptionsExtendedLanguageTag", intoTag);
        group.put("MediaSelectionOptionsUnicodeLanguageIdentifier", intoTag);
        group.put("MediaSelectionOptionsIsDefault", Boolean.FALSE);
        group.put("MediaSelectionOptionsDisplaysNonForcedSubtitles", Boolean.TRUE);
        group.put("MediaSelectionOptionsTaggedMediaCharacteristics", new ArrayList<>(List.of(
                "public.machine-generated", "com.apple.machine-generated",
                "public.translation")));
        group.put("MediaSelectionOptionsSourcingDependencies",
                new ArrayList<>(List.of(source)));
        return group;
    }

    /**
     * What a player takes by itself, as the application YouTube on an iPhone said it at the
     * hand-over: its sound of no language said, and no subtitles.
     */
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

    /**
     * A track of sound the viewer chose, identified by its language tag and name in the
     * sender's selection group. The persistent identifier is local to this fixture.
     */
    static Map<String, Object> sound(String tag, String name) {
        Map<String, Object> group = new LinkedHashMap<>();
        group.put("MediaSelectionGroupMediaType", "soun");
        group.put("MediaSelectionOptionsMediaType", "soun");
        group.put("MediaSelectionOptionsPersistentID", 5L);
        group.put("MediaSelectionOptionsLanguageCode", threeLetters(tag));
        group.put("MediaSelectionOptionsExtendedLanguageTag", tag);
        group.put("MediaSelectionOptionsName", name != null ? name : languageName(tag));
        group.put("MediaSelectionOptionsIsDefault", Boolean.FALSE);
        return group;
    }

    /** The code of three letters an iPhone gives with a tag: eng for en. */
    private static String threeLetters(String tag) {
        try {
            String code = Locale.forLanguageTag(tag).getISO3Language();
            return code.isEmpty() ? tag : code;
        } catch (MissingResourceException unknown) {
            return tag;
        }
    }

    private static String languageName(String tag) {
        return Locale.forLanguageTag(tag).getDisplayLanguage(Locale.ENGLISH);
    }

    private static List<Object> list(Object... groups) {
        return new ArrayList<>(List.of(groups));
    }
}
