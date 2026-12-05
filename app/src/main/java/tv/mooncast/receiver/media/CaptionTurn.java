package tv.mooncast.receiver.media;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import tv.mooncast.receiver.airplay.MediaSelection;

/**
 * Keeps the track of text a player reads in step with the caption setting of Android
 * for as long as its video lasts. The choice ({@link CaptionChoice}) is made again each
 * time the player says which tracks the video has and each time the setting changes,
 * so a viewer who turns captions on, off, or to another language in the middle of a
 * video sees it at once, and the video is not loaded again for it.
 *
 * <p>The sender of the video may choose its subtitles in the player of its device: that
 * choice goes before the setting for the rest of the video ({@link SenderCaptions}), and
 * a change of the setting meanwhile changes nothing. Each video has its own turn, so the
 * setting decides again for the next one.
 *
 * <p>The player is told the choice each time it is made, changed or not: a player says
 * its tracks anew when they are no longer the same ones, and is to do nothing when it
 * is asked what it already does. The log is told once per change, and never of a video
 * without text, which plays as it did before there were captions; but for a choice of
 * the sender, which the log says even when the video has no track to answer it.
 *
 * <p>It knows nothing of the player nor of Android, so the rule is tested without
 * either. Not thread-safe: called on the one thread the player reports on.
 */
final class CaptionTurn {
    /** The player whose track of text is chosen. */
    interface Player {
        /**
         * Reads this one of the tracks of text it last told, and no other.
         *
         * @param track its place among them, or {@link CaptionChoice#NONE} to read none
         */
        void read(int track);

        /**
         * It reads this track of text, or none for null: told after each {@link #read} once
         * the player told its tracks, and never before, when nothing is known of what it
         * reads (the HUD says nothing then, {@link HudTracks}).
         */
        void shows(CaptionTrack shown);

        /** What was chosen and from what, in words for the log. */
        void said(String words);
    }

    private final Player player;
    private CaptionSetting setting;
    private List<CaptionTrack> tracks = Collections.emptyList();
    private String soundLanguage;
    /** What the sender of the video chose of its subtitles; null when it chose nothing. */
    private MediaSelection.Group sender;
    /** The player told its tracks at least once. */
    private boolean told;
    /** What the log was last told; null when it was told nothing. */
    private String said;

    /** @param setting what the setting asks as the video begins */
    CaptionTurn(Player player, CaptionSetting setting) {
        this.player = player;
        this.setting = setting;
    }

    /**
     * The player read which tracks the video has, or which of them it plays.
     *
     * @param found its tracks of text, in the order the player will be told one by
     * @param soundLanguage the language of the sound that plays, or null when unsaid
     */
    void tracks(List<CaptionTrack> found, String soundLanguage) {
        this.tracks = Collections.unmodifiableList(new ArrayList<>(found));
        this.soundLanguage = soundLanguage;
        told = true;
        choose();
    }

    /** The viewer changed the caption setting, or may have. */
    void asked(CaptionSetting now) {
        if (now.equals(setting)) return;
        setting = now;
        choose();
    }

    /**
     * The sender of the video chose its subtitles, or chose nothing of them any more when
     * {@code ofSender} is null. Before the player told its tracks, the choice waits for them.
     */
    void chosen(MediaSelection.Group ofSender) {
        if (Objects.equals(ofSender, sender)) return;
        sender = ofSender;
        choose();
    }

    /** Local track ownership ended: apply the retained sender or system choice again. */
    void refresh() { choose(); }

    private void choose() {
        int chosen;
        String now;
        if (sender == null) {
            chosen = CaptionChoice.of(tracks, setting, soundLanguage);
            now = tracks.isEmpty() ? null : CaptionChoice.said(tracks, chosen, setting);
        } else {
            SenderCaptions.Pick pick = SenderCaptions.of(tracks, sender);
            chosen = pick.track;
            now = told ? pick.said(tracks) : null;
        }
        player.read(chosen);
        if (told) player.shows(chosen == CaptionChoice.NONE ? null : tracks.get(chosen));
        if (Objects.equals(now, said)) return;
        said = now;
        if (now != null) player.said(now);
    }
}
