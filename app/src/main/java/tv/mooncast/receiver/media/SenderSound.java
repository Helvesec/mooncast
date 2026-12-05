package tv.mooncast.receiver.media;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import tv.mooncast.receiver.airplay.MediaSelection;

/**
 * Which tracks of sound of a video may play when its sender chose one in the player of its
 * device: those of the language it chose, then of its name, and what the player is told of
 * them. One track that answers best: the player is held to it. Several, as the lists of one
 * sound in several qualities, all named alike: the player is told to prefer their language
 * and their name, which it weighs before its own reasons, and so keeps its own choice among
 * them; it is never held to them all, for it would then play the first. When they are all
 * the tracks it can play, the choice tells nothing apart and the player keeps its own
 * altogether. When no track answers, or the sender chose none, the player keeps its own
 * choice as well: a choice of tracks never silences a video.
 *
 * <p>A sender can identify its choice by language and name, or say "Default" without a
 * language when its own player chose automatically. Every list of sound of a stream may
 * answer that default by its name. Pure: tested without Android nor a player.
 */
final class SenderSound {
    /** No track is held. */
    static final int NONE = -1;

    /** What plays, and why in words for the log; no words when nothing was chosen. */
    static final class Pick {
        /**
         * The places of the tracks among those told that answer the choice best, in their
         * order; none when the player keeps its own choice.
         */
        final List<Integer> tracks;
        /** Null when the sender chose nothing, which the log is not told. */
        final String why;
        /** The place of the track the player is held to, the only one that answers; else NONE. */
        final int held;
        /**
         * The language the player is told to prefer when several tracks answer by it; else
         * null.
         */
        final String language;
        /**
         * The names the player is told to prefer when several tracks answer by their name, as
         * the stream spells them, for the player matches them letter for letter; else none.
         */
        final List<String> names;

        private Pick(List<Integer> tracks, String why, int held, String language,
                List<String> names) {
            this.tracks = tracks;
            this.why = why;
            this.held = held;
            this.language = language;
            this.names = names;
        }

        /** The player keeps its own choice, told nothing. */
        static Pick left(String why) {
            return new Pick(List.of(), why, NONE, null, List.of());
        }

        /** True when the player keeps the track it chose by itself. */
        boolean left() { return tracks.isEmpty(); }

        String said(List<SoundTrack> all) {
            if (left()) return "its own choice among " + all.size() + ", " + why;
            StringBuilder places = new StringBuilder();
            for (int track : tracks) {
                if (places.length() > 0) places.append(", ");
                places.append(track + 1);
            }
            return (tracks.size() == 1 ? "track " : "tracks ") + places + " of " + all.size()
                    + ", " + why;
        }
    }

    private static final int LANGUAGE = 8;
    private static final int NAME = 4;

    private SenderSound() {}

    /**
     * @param tracks the tracks of sound of the video, in its order
     * @param group the group of sound its sender chose in, or null when it chose nothing
     */
    static Pick of(List<SoundTrack> tracks, MediaSelection.Group group) {
        if (group == null || group.option == null) return Pick.left(null);
        MediaSelection.Option option = group.option;
        List<Integer> chosen = new ArrayList<>();
        int best = 0;
        int readable = 0;
        for (int i = 0; i < tracks.size(); i++) {
            SoundTrack track = tracks.get(i);
            if (!track.readable) continue;
            readable++;
            boolean language = option.language != null
                    && CaptionChoice.same(track.language, option.language);
            boolean name = sameName(track.name, option.name);
            if (!language && !name) continue;
            int worth = (language ? LANGUAGE : 0) + (name ? NAME : 0) + 1;
            if (worth > best) {
                best = worth;
                chosen.clear();
            }
            if (worth == best) chosen.add(i);
        }
        if (chosen.isEmpty()) {
            return Pick.left("no track answers its sender's choice");
        }
        if (chosen.size() == readable) {
            return Pick.left("every playable track answers its sender's choice");
        }
        String why = "chosen by its sender";
        List<Integer> places = Collections.unmodifiableList(chosen);
        if (chosen.size() == 1) return new Pick(places, why, chosen.get(0), null, List.of());
        List<String> names = new ArrayList<>();
        if ((best & NAME) != 0) {
            for (int track : chosen) {
                String name = tracks.get(track).name;
                if (!names.contains(name)) names.add(name);
            }
        }
        return new Pick(places, why, NONE, (best & LANGUAGE) != 0 ? option.language : null,
                Collections.unmodifiableList(names));
    }

    private static boolean sameName(String one, String other) {
        return one != null && other != null && one.trim().toLowerCase(Locale.ROOT)
                .equals(other.trim().toLowerCase(Locale.ROOT));
    }
}
