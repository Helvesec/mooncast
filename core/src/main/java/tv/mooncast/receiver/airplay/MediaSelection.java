package tv.mooncast.receiver.airplay;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * What a sender chose among the tracks of its video: for each group of tracks it named, such
 * as the subtitles or the sound, the one option it took, or none of them. An iPhone says it
 * in {@code setProperty?selectedMediaArray} as it hands a video over, and again at each choice
 * its viewer makes in the player of the phone; a group it does not name keeps what it said of
 * it before.
 */
public final class MediaSelection {
    /** The group of the subtitles and of the closed captions. */
    public static final String SUBTITLES = "sbtl";
    /** The group of the sound. */
    public static final String SOUND = "soun";
    /** Nothing chosen. */
    public static final MediaSelection NONE = new MediaSelection(List.of());

    /** One group for each kind at most, in the order the sender named them. */
    public final List<Group> groups;

    /**
     * A kind named twice keeps the last of its groups, in the place of the first; kinds past
     * {@link MediaSelectionReader#MAX_GROUPS} are left.
     */
    public MediaSelection(List<Group> groups) {
        List<Group> kept = new ArrayList<>();
        for (Group group : groups) put(kept, group);
        this.groups = Collections.unmodifiableList(kept);
    }

    private static void put(List<Group> kept, Group group) {
        for (int i = 0; i < kept.size(); i++) {
            if (kept.get(i).kind.equals(group.kind)) {
                kept.set(i, group);
                return;
            }
        }
        if (kept.size() < MediaSelectionReader.MAX_GROUPS) kept.add(group);
    }

    /** The group of {@code kind}, or null when the sender said nothing of it. */
    public Group group(String kind) {
        for (Group group : groups) {
            if (group.kind.equals(kind)) return group;
        }
        return null;
    }

    /**
     * The group of {@code kind} when the sender chose in it, or null when it did not: no
     * group, or a group it left empty by itself, which says only that it took nothing of its
     * own accord.
     */
    public Group choice(String kind) {
        Group group = group(kind);
        if (group == null || (group.automatic && group.option == null)) return null;
        return group;
    }

    /**
     * What is chosen once {@code later} is said: each of its groups replaces the one of the
     * same kind in its place, a new kind comes last, and the others stay.
     */
    public MediaSelection then(MediaSelection later) {
        if (later.groups.isEmpty()) return this;
        List<Group> merged = new ArrayList<>(groups);
        for (Group group : later.groups) put(merged, group);
        MediaSelection now = new MediaSelection(merged);
        return now.equals(this) ? this : now;
    }

    @Override public boolean equals(Object other) {
        return other instanceof MediaSelection && ((MediaSelection) other).groups.equals(groups);
    }

    @Override public int hashCode() {
        return groups.hashCode();
    }

    @Override public String toString() {
        if (groups.isEmpty()) return "nothing";
        StringBuilder text = new StringBuilder();
        for (Group group : groups) {
            if (text.length() > 0) text.append("; ");
            text.append(group);
        }
        return text.toString();
    }

    /** One group of tracks and what the sender took of it. */
    public static final class Group {
        /** What the sender calls the group: {@link #SUBTITLES}, {@link #SOUND} or another. */
        public final String kind;
        /** True when the sender took this by itself, without its viewer. */
        public final boolean automatic;
        /** The option taken, or null for no track of the group. */
        public final Option option;

        public Group(String kind, boolean automatic, Option option) {
            this.kind = Objects.requireNonNull(kind);
            this.automatic = automatic;
            this.option = option;
        }

        @Override public boolean equals(Object other) {
            if (!(other instanceof Group)) return false;
            Group group = (Group) other;
            return kind.equals(group.kind) && automatic == group.automatic
                    && Objects.equals(option, group.option);
        }

        @Override public int hashCode() {
            return Objects.hash(kind, automatic, option);
        }

        @Override public String toString() {
            return kind + ": " + (option == null ? "none" : option)
                    + (automatic ? ", by the sender itself" : "");
        }
    }

    /** One track a sender chose, as it describes it. */
    public static final class Option {
        /** The language, as a tag such as {@code en} or {@code fr-FR}; null when not said. */
        public final String language;
        /** The name the stream gives the track; null when not said. */
        public final String name;
        /** Closed captions the pictures of the video carry. */
        public final boolean inPicture;
        /** Only the lines a viewer of any language needs. */
        public final boolean forcedOnly;
        /** Subtitles the sender makes itself by translating another track. */
        public final boolean translated;
        /** The language of the track a translation is made from; null when not said. */
        public final String sourceLanguage;
        /** The number the sender gives the track, -1 when not said. */
        public final long id;
        /** The number of the track a translation is made from, -1 when not said. */
        public final long sourceId;

        public Option(String language, String name, boolean inPicture, boolean forcedOnly,
                boolean translated, String sourceLanguage, long id, long sourceId) {
            this.language = language;
            this.name = name;
            this.inPicture = inPicture;
            this.forcedOnly = forcedOnly;
            this.translated = translated;
            this.sourceLanguage = sourceLanguage;
            this.id = id;
            this.sourceId = sourceId;
        }

        /** An ordinary track of {@code language} named {@code name}, either of them null. */
        public static Option of(String language, String name) {
            return new Option(language, name, false, false, false, null, -1, -1);
        }

        @Override public boolean equals(Object other) {
            if (!(other instanceof Option)) return false;
            Option option = (Option) other;
            return Objects.equals(language, option.language) && Objects.equals(name, option.name)
                    && inPicture == option.inPicture && forcedOnly == option.forcedOnly
                    && translated == option.translated
                    && Objects.equals(sourceLanguage, option.sourceLanguage)
                    && id == option.id && sourceId == option.sourceId;
        }

        @Override public int hashCode() {
            return Objects.hash(language, name, inPicture, forcedOnly, translated,
                    sourceLanguage, id, sourceId);
        }

        @Override public String toString() {
            StringBuilder text = new StringBuilder();
            if (inPicture) text.append("closed captions ");
            text.append(name == null ? "unnamed" : "\"" + name + "\"");
            text.append(" (").append(language == null ? "no language said" : language)
                    .append(')');
            if (forcedOnly) text.append(", forced only");
            if (translated) {
                text.append(", translated by the sender from ").append(
                        sourceLanguage == null ? "a track it does not name" : sourceLanguage);
            }
            if (id >= 0) text.append(", option ").append(id);
            return text.toString();
        }
    }
}
