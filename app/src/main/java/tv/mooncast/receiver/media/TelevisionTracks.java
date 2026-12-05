package tv.mooncast.receiver.media;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import tv.mooncast.receiver.airplay.MediaSelection;

/** Track choices made on the television, scoped to one sender session. Main thread only. */
public final class TelevisionTracks {
    public enum Kind { QUALITY, AUDIO, SUBTITLES }

    /** A supported choice of the current video. Its identity does not escape this process. */
    public static final class Choice {
        public final Kind kind;
        public final int height;
        public final String language;
        public final String name;
        public final boolean automatic;
        public final boolean off;
        public final boolean forced;
        final String key;
        final long video;

        Choice(Kind kind, String key, int height, String language, String name,
                boolean automatic, boolean off, long video) {
            this(kind, key, height, language, name, automatic, off, false, video);
        }

        Choice(Kind kind, String key, int height, String language, String name,
                boolean automatic, boolean off, boolean forced, long video) {
            this.kind = kind;
            this.key = key;
            this.height = height;
            this.language = language;
            this.name = name;
            this.automatic = automatic;
            this.off = off;
            this.forced = forced;
            this.video = video;
        }

        /** The caller supplies the translated words already used by its menu. */
        public String label(Locale locale, String auto, String disabled, String numberedTrack,
                String forcedWord) {
            if (automatic) return auto;
            if (off) return disabled;
            if (kind == Kind.QUALITY) return height + "p";
            String words = TrackWords.of(language, null, locale) == null ? numberedTrack
                    : TrackWords.of(language, name, locale);
            return forced ? TrackWords.forced(words, forcedWord) : words;
        }
    }

    public static final class Menu {
        public final List<Choice> choices;
        public final int selected;

        Menu(List<Choice> choices, int selected) {
            this.choices = Collections.unmodifiableList(new ArrayList<>(choices));
            this.selected = selected;
        }
    }

    interface Backend { void apply(); }

    private static final class Preference {
        final String language;
        final String name;
        final boolean off;
        final boolean forced;
        String key;

        Preference(Choice choice) {
            language = choice.language;
            name = choice.name;
            off = choice.off;
            forced = choice.forced;
            key = choice.key;
        }
    }

    private final EnumSet<Kind> known = EnumSet.noneOf(Kind.class);
    private final EnumMap<Kind, List<Choice>> choices = new EnumMap<>(Kind.class);
    private final EnumMap<Kind, String> selected = new EnumMap<>(Kind.class);
    private final EnumMap<Kind, MediaSelection.Option> senderOptions = new EnumMap<>(Kind.class);
    private final List<Runnable> watchers = new ArrayList<>();
    private final Runnable preferencesChanged;
    private String session;
    private long video;
    private int height;
    private Preference audio;
    private Preference text;
    private Backend backend;

    TelevisionTracks(Runnable preferencesChanged) {
        this.preferencesChanged = preferencesChanged;
        for (Kind kind : Kind.values()) choices.put(kind, List.of());
    }

    /** A different sender session forgets every local preference. */
    public void session(String identity) {
        if (Objects.equals(session, identity)) return;
        session = identity;
        reset();
    }

    public void endSession() {
        session = null;
        reset();
    }

    /** Only a changed, named, non-automatic option takes its type back from the TV. */
    public void senderRequested(MediaSelection raw) {
        boolean changed = false;
        for (MediaSelection.Group group : raw.groups) {
            Kind kind = group.kind.equals(MediaSelection.SOUND) ? Kind.AUDIO
                    : group.kind.equals(MediaSelection.SUBTITLES) ? Kind.SUBTITLES : null;
            if (kind == null || group.option == null) continue;
            MediaSelection.Option before = senderOptions.put(kind, group.option);
            if (group.automatic || group.option.equals(before)) continue;
            if (kind == Kind.AUDIO && audio != null) {
                audio = null;
                changed = true;
            } else if (kind == Kind.SUBTITLES && text != null) {
                text = null;
                changed = true;
            }
        }
        if (changed) {
            preferencesChanged.run();
            changed();
        }
    }

    private void reset() {
        senderOptions.clear();
        height = 0;
        audio = null;
        text = null;
        preferencesChanged.run();
        changed();
    }

    /** A replacement has different TrackGroups, even when it offers the same languages. */
    void nextVideo() {
        video++;
        if (audio != null) audio.key = null;
        if (text != null) text.key = null;
        for (Kind kind : Kind.values()) choices.put(kind, List.of());
        known.clear();
        selected.clear();
        changed();
    }

    void attach(Backend given) { backend = given; }

    void detach(Backend given) {
        if (backend != given) return;
        backend = null;
        for (Kind kind : Kind.values()) choices.put(kind, List.of());
        known.clear();
        selected.clear();
        changed();
    }

    long video() { return video; }

    void catalog(Backend source, Kind kind, List<Choice> found, String playing) {
        if (backend != source) return;
        choices.put(kind, Collections.unmodifiableList(new ArrayList<>(found)));
        known.add(kind);
        selected.put(kind, playing);
    }

    void changed() {
        for (Runnable watcher : new ArrayList<>(watchers)) watcher.run();
    }

    public void watch(Runnable watcher) {
        if (!watchers.contains(watcher)) watchers.add(watcher);
    }

    public void unwatch(Runnable watcher) { watchers.remove(watcher); }

    /** Whether the current player reported this type, including an empty catalog. */
    public boolean catalogKnown(Kind kind) { return known.contains(kind); }

    /** Synthetic Auto/Off entries do not make an unknown or absent track type available. */
    public boolean hasChoices(Kind kind) { return !choices.get(kind).isEmpty(); }

    public Menu menu(Kind kind) {
        List<Choice> found = new ArrayList<>();
        if (kind == Kind.QUALITY) found.add(new Choice(kind, "auto", 0, null, null,
                true, false, false, video));
        if (kind == Kind.SUBTITLES) found.add(new Choice(kind, "off", 0, null, null,
                false, true, false, video));
        found.addAll(choices.get(kind));
        String playing = selected.get(kind);
        if (kind == Kind.QUALITY) {
            Choice wanted = resolved(kind);
            playing = wanted == null ? "auto" : wanted.key;
        } else if (kind == Kind.SUBTITLES && playing == null) {
            playing = "off";
        }
        int at = -1;
        for (int i = 0; i < found.size(); i++) if (found.get(i).key.equals(playing)) at = i;
        return new Menu(found, at);
    }

    /** A menu from a replaced video cannot select a track in the new one. */
    public boolean choose(Choice chosen) {
        if (backend == null || chosen == null || chosen.video != video) return false;
        boolean available = chosen.automatic || chosen.off;
        for (Choice current : choices.get(chosen.kind)) {
            if (current.key.equals(chosen.key) && current.height == chosen.height
                    && Objects.equals(current.language, chosen.language)
                    && Objects.equals(current.name, chosen.name)
                    && current.forced == chosen.forced) available = true;
        }
        if (!available) return false;
        if (chosen.kind == Kind.QUALITY) height = chosen.height;
        else if (chosen.kind == Kind.AUDIO) audio = new Preference(chosen);
        else text = new Preference(chosen);
        preferencesChanged.run();
        backend.apply();
        changed();
        return true;
    }

    boolean owns(Kind kind) {
        return kind == Kind.SUBTITLES && text != null && text.off || resolved(kind) != null;
    }

    boolean captionsOff() { return text != null && text.off; }

    Choice resolved(Kind kind) {
        if (kind == Kind.QUALITY) {
            if (height == 0) return null;
            Choice best = null;
            for (Choice choice : choices.get(kind)) {
                if (choice.height <= height && (best == null || choice.height > best.height)) {
                    best = choice;
                }
            }
            return best;
        }
        Preference preference = kind == Kind.AUDIO ? audio : text;
        if (preference == null || preference.off) return null;
        for (Choice choice : choices.get(kind)) {
            if (choice.key.equals(preference.key)
                    && Objects.equals(choice.name, preference.name)
                    && Objects.equals(choice.language, preference.language)
                    && choice.forced == preference.forced) return choice;
        }
        // A track without a language is deliberately not carried into another video.
        if (TrackWords.of(preference.language, null, Locale.ENGLISH) == null) return null;
        Choice sameLanguage = null;
        for (Choice choice : choices.get(kind)) {
            if (!sameLanguage(preference.language, choice.language)) continue;
            if (choice.forced == preference.forced
                    && Objects.equals(preference.name, choice.name)) return choice;
            if (sameLanguage == null || sameLanguage.forced != preference.forced
                    && choice.forced == preference.forced) sameLanguage = choice;
        }
        return sameLanguage;
    }

    private static boolean sameLanguage(String one, String other) {
        if (one == null || other == null) return false;
        Locale a = Locale.forLanguageTag(one.replace('_', '-'));
        Locale b = Locale.forLanguageTag(other.replace('_', '-'));
        return !a.getLanguage().isEmpty() && language(a).equals(language(b));
    }

    private static String language(Locale locale) {
        try {
            String code = locale.getISO3Language();
            return code.isEmpty() ? locale.getLanguage() : code;
        } catch (java.util.MissingResourceException ignored) {
            return locale.getLanguage();
        }
    }
}
