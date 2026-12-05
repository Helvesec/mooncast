package tv.mooncast.receiver.media;

import java.util.List;
import java.util.Locale;
import tv.mooncast.receiver.airplay.MediaSelection;

/**
 * Which track of text of a video is shown when its sender chose its subtitles in the player
 * of its device: the track of the video that answers the option it took. The sender knows the
 * tracks by what the stream says of them, and the player by what it read of the same stream,
 * so they are matched by their language and their name; the number the sender gives an option
 * is not the place of a track in the player.
 *
 * <ul>
 * <li>No option: no subtitles, not even a "forced" track. The sender says what it shows,
 * and has an option of its own for the forced lines alone ({@code forcedOnly}), which is
 * served as any other; the caption setting of Android has no say in either.</li>
 * <li>Subtitles the sender translates by itself: the track it translates from, a whole one
 * in the language it names, when the stream has it; else none. The translation itself is
 * the sender's, and no track is in its language.</li>
 * <li>Closed captions of the pictures: those the player reads, of the same language and name
 * first; none when it reads none.</li>
 * <li>Another option: among the tracks that are not in the pictures, one of its language or
 * of its name, then of both, then forced or whole as the option is; else none.</li>
 * </ul>
 *
 * <p>Images are never taken. Pure: tested without Android nor a player.
 */
final class SenderCaptions {
    /** What is shown, and why in words for the log. */
    static final class Pick {
        /** The place of the track among those told, or {@link CaptionChoice#NONE}. */
        final int track;
        final String why;

        Pick(int track, String why) {
            this.track = track;
            this.why = why;
        }

        /** For the log, as {@link CaptionChoice#said} words its own. */
        String said(List<CaptionTrack> tracks) {
            return (track == CaptionChoice.NONE ? "none" : "track " + (track + 1)) + " of "
                    + tracks.size() + ", " + why;
        }
    }

    private SenderCaptions() {}

    /**
     * @param tracks the tracks of text of the video, in its order
     * @param group the group of subtitles its sender chose in, never null
     */
    static Pick of(List<CaptionTrack> tracks, MediaSelection.Group group) {
        MediaSelection.Option option = group.option;
        if (option == null) return new Pick(CaptionChoice.NONE, "turned off by its sender");
        if (option.translated) return translated(tracks, option);
        if (option.inPicture) return inPicture(tracks, option);
        int chosen = CaptionChoice.NONE;
        int best = 0;
        for (int i = 0; i < tracks.size(); i++) {
            CaptionTrack track = tracks.get(i);
            if (!track.readable || track.inPicture) continue;
            boolean language = option.language != null
                    && CaptionChoice.same(track.language, option.language);
            boolean name = sameName(track.name, option.name);
            if (!language && !name) continue;
            int worth = (language ? 8 : 0) + (name ? 4 : 0)
                    + (track.forced == option.forcedOnly ? 2 : 0) + 1;
            if (worth > best) {
                best = worth;
                chosen = i;
            }
        }
        return chosen == CaptionChoice.NONE
                ? new Pick(chosen, "no track answers its sender's choice")
                : new Pick(chosen, "chosen by its sender");
    }

    private static Pick translated(List<CaptionTrack> tracks, MediaSelection.Option option) {
        if (option.sourceLanguage != null) {
            for (int i = 0; i < tracks.size(); i++) {
                CaptionTrack track = tracks.get(i);
                if (track.readable && !track.inPicture && !track.forced
                        && CaptionChoice.same(track.language, option.sourceLanguage)) {
                    return new Pick(i, "the track its sender translates from is shown");
                }
            }
        }
        return new Pick(CaptionChoice.NONE, "the track its sender translates from is unavailable");
    }

    private static Pick inPicture(List<CaptionTrack> tracks, MediaSelection.Option option) {
        int chosen = CaptionChoice.NONE;
        int best = 0;
        for (int i = 0; i < tracks.size(); i++) {
            CaptionTrack track = tracks.get(i);
            if (!track.readable || !track.inPicture) continue;
            int worth = (option.language != null
                    && CaptionChoice.same(track.language, option.language) ? 8 : 0)
                    + (sameName(track.name, option.name) ? 4 : 0) + 1;
            if (worth > best) {
                best = worth;
                chosen = i;
            }
        }
        return chosen == CaptionChoice.NONE
                ? new Pick(chosen, "the closed captions its sender chose are no track the"
                        + " player reads")
                : new Pick(chosen, "the closed captions its sender chose");
    }

    private static boolean sameName(String one, String other) {
        return one != null && other != null && one.trim().toLowerCase(Locale.ROOT)
                .equals(other.trim().toLowerCase(Locale.ROOT));
    }
}
