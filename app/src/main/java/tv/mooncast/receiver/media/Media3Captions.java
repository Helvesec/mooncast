package tv.mooncast.receiver.media;

import android.content.Context;
import android.text.Layout;
import androidx.annotation.OptIn;
import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.Player;
import androidx.media3.common.TrackGroup;
import androidx.media3.common.TrackSelectionOverride;
import androidx.media3.common.TrackSelectionParameters;
import androidx.media3.common.Tracks;
import androidx.media3.common.text.Cue;
import androidx.media3.common.text.CueGroup;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.ExoPlayer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import tv.mooncast.receiver.airplay.MediaSelection;

/**
 * The captions of a video media3 plays: which of its tracks of text is read, and what
 * that track says now. media3 is told the one track to read, or to read none, each time
 * it says which tracks the video has and each time the caption setting of Android
 * changes ({@link CaptionTurn}); which one is the rule of {@link CaptionChoice}, and
 * media3 chooses nothing by itself. The subtitles the sender of the video chose in the
 * player of its device go before the setting ({@link SenderTracks}, {@link SenderCaptions}),
 * those it chose before this player was made as well. The text it then hands over, the subtitles of a
 * stream, the closed captions carried in its pictures or the text of a file, is written
 * on the {@link CaptionBoard} for the screen to draw. A caption that is an image is
 * left out, and so are the colours and the slant a stream gives its words: how
 * captions look is the viewer's {@link SubtitleStyle}. The track read, or that none is, is passed on to the HUD
 * ({@link TrackNews}) as {@link CaptionTurn} tells it, once media3 told its tracks.
 *
 * <p>Main thread only, as the player it listens to.
 */
@OptIn(markerClass = UnstableApi.class)
final class Media3Captions implements Player.Listener, CaptionTurn.Player,
        SenderTracks.Reader {
    private final ExoPlayer player;
    private final SystemCaptions setting;
    private final CaptionBoard board;
    private final PlatformPlayer.Reports reports;
    private final SenderTracks sender;
    private final CaptionTurn turn;
    private final TrackNews news;
    /** The tracks of text last told to {@link #turn}, each by its group and its place there. */
    private final List<TrackGroup> groups = new ArrayList<>();
    private final List<Integer> places = new ArrayList<>();
    private boolean released;

    Media3Captions(Context app, ExoPlayer player, CaptionBoard board, SenderTracks sender,
            PlatformPlayer.Reports reports, TrackNews news) {
        this.player = player;
        this.news = news;
        this.setting = new SystemCaptions(app);
        this.board = board;
        this.reports = reports;
        this.sender = sender;
        // No text is read before the tracks are known and one of them is chosen.
        player.setTrackSelectionParameters(player.getTrackSelectionParameters().buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                .build());
        turn = new CaptionTurn(this, setting.now());
        turn.chosen(sender.read(this).choice(MediaSelection.SUBTITLES));
        player.addListener(this);
        setting.watch(() -> {
            if (!released) turn.asked(setting.now());
        });
    }

    /** The player is going away: nothing is said any more. */
    void release() {
        released = true;
        sender.leave(this);
        setting.close();
        board.say(Collections.emptyList());
    }

    /** Its sender chose among the tracks of the video. */
    @Override public void onChosen(MediaSelection chosen) {
        if (!released) {
            turn.chosen(chosen.choice(MediaSelection.SUBTITLES));
            turn.refresh();
        }
    }

    /** The tracks of the video, or which of them are played, are told: the choice is made. */
    @Override public void onTracksChanged(Tracks tracks) {
        if (released) return;
        List<CaptionTrack> found = new ArrayList<>();
        groups.clear();
        places.clear();
        String soundLanguage = null;
        for (Tracks.Group group : tracks.getGroups()) {
            for (int i = 0; i < group.length; i++) {
                Format format = group.getTrackFormat(i);
                if (group.getType() == C.TRACK_TYPE_AUDIO && group.isTrackSelected(i)) {
                    soundLanguage = format.language;
                }
                if (group.getType() != C.TRACK_TYPE_TEXT) continue;
                found.add(new CaptionTrack(format.language, format.label,
                        (format.selectionFlags & C.SELECTION_FLAG_FORCED) != 0,
                        (format.selectionFlags & C.SELECTION_FLAG_DEFAULT) != 0,
                        forHardOfHearing(format), carried(format),
                        group.isTrackSupported(i) && !images(format)));
                groups.add(group.getMediaTrackGroup());
                places.add(i);
            }
        }
        turn.tracks(found, soundLanguage);
    }

    @Override public void onCues(CueGroup shown) {
        if (released) return;
        List<Caption> captions = new ArrayList<>();
        for (Cue cue : shown.cues) {
            // Without text it is an image.
            if (cue.text == null || cue.text.toString().trim().isEmpty()) continue;
            captions.add(new Caption(cue.text.toString(),
                    cue.line == Cue.DIMEN_UNSET ? Float.NaN : cue.line,
                    cue.lineType == Cue.LINE_TYPE_NUMBER,
                    anchor(cue.lineAnchor, Caption.Anchor.START),
                    cue.position == Cue.DIMEN_UNSET ? Float.NaN : cue.position,
                    anchor(cue.positionAnchor, Caption.Anchor.MIDDLE),
                    cue.textAlignment == Layout.Alignment.ALIGN_NORMAL ? Caption.Anchor.START
                            : cue.textAlignment == Layout.Alignment.ALIGN_OPPOSITE
                                    ? Caption.Anchor.END : Caption.Anchor.MIDDLE));
        }
        board.say(captions);
    }

    private static Caption.Anchor anchor(int ofCue, Caption.Anchor unsaid) {
        return ofCue == Cue.ANCHOR_TYPE_START ? Caption.Anchor.START
                : ofCue == Cue.ANCHOR_TYPE_MIDDLE ? Caption.Anchor.MIDDLE
                : ofCue == Cue.ANCHOR_TYPE_END ? Caption.Anchor.END : unsaid;
    }

    /** media3 does nothing when it is asked what it was asked before. */
    @Override public void read(int track) {
        if (sender.television().owns(TelevisionTracks.Kind.SUBTITLES)) return;
        TrackSelectionParameters.Builder wanted = player.getTrackSelectionParameters()
                .buildUpon()
                .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, track == CaptionChoice.NONE);
        if (track != CaptionChoice.NONE) {
            wanted.addOverride(new TrackSelectionOverride(groups.get(track), places.get(track)));
        }
        player.setTrackSelectionParameters(wanted.build());
        if (track == CaptionChoice.NONE) board.say(Collections.emptyList());
    }

    @Override public void shows(CaptionTrack shown) {
        if (sender.television().owns(TelevisionTracks.Kind.SUBTITLES)) return;
        news.captions(shown);
    }

    @Override public void said(String words) {
        reports.onNews(PlayerNews.CAPTIONS, words);
    }

    /**
     * Closed captions carried in the pictures are written for the deaf and hard of
     * hearing; of other tracks the stream says whether they tell the sounds too.
     */
    private static boolean forHardOfHearing(Format format) {
        return (format.roleFlags & (C.ROLE_FLAG_CAPTION | C.ROLE_FLAG_DESCRIBES_MUSIC_AND_SOUND))
                != 0 || carried(format);
    }

    /** Closed captions carried in the pictures. */
    private static boolean carried(Format format) {
        return is(format, MimeTypes.APPLICATION_CEA608) || is(format, MimeTypes.APPLICATION_CEA708)
                || is(format, MimeTypes.APPLICATION_MP4CEA608);
    }

    /** Subtitles that are drawn pictures and not text. */
    static boolean images(Format format) {
        return is(format, MimeTypes.APPLICATION_PGS) || is(format, MimeTypes.APPLICATION_DVBSUBS)
                || is(format, MimeTypes.APPLICATION_VOBSUB);
    }

    /**
     * True for a track of that kind, read as media3 found it or already turned into the
     * captions it hands over, which then keeps its first kind as its coding.
     */
    private static boolean is(Format format, String kind) {
        return kind.equals(format.sampleMimeType) || kind.equals(format.codecs);
    }
}
