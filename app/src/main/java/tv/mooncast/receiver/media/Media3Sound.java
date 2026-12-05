package tv.mooncast.receiver.media;

import androidx.annotation.OptIn;
import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.Player;
import androidx.media3.common.TrackGroup;
import androidx.media3.common.TrackSelectionOverride;
import androidx.media3.common.TrackSelectionParameters;
import androidx.media3.common.Tracks;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.ExoPlayer;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import tv.mooncast.receiver.airplay.MediaSelection;

/**
 * The track of sound media3 plays when the sender of the video chose one in the player of its
 * device ({@link SenderSound}): it is held to the only track that answers, or told to prefer
 * the language and the name of several, among which it keeps its own choice; without a
 * choice, or with one no track answers or every track does, media3 keeps its own altogether.
 * Told each time media3 says which tracks the video has and each time the sender chooses,
 * those it chose before this player was made as well ({@link SenderTracks}). The track that
 * then plays, the one media3 says it selected and not the one it was asked for, is told for
 * the HUD ({@link TrackNews}) each time media3 says its tracks. JVM tests exercise the actual
 * selection parameters and these reports; the emulator bench checks decoding and audible
 * changes ({@code track-choices.sh}).
 *
 * <p>Main thread only, as the player it listens to.
 */
@OptIn(markerClass = UnstableApi.class)
final class Media3Sound implements Player.Listener, SenderTracks.Reader {
    private final ExoPlayer player;
    private final SenderTracks sender;
    private final PlatformPlayer.Reports reports;
    private final TrackNews news;
    private final List<SoundTrack> tracks = new ArrayList<>();
    /** Each track of {@link #tracks} by its group and its place there. */
    private final List<TrackGroup> groups = new ArrayList<>();
    private final List<Integer> places = new ArrayList<>();
    private MediaSelection.Group chosen;
    /** media3 told the tracks at least once. */
    private boolean told;
    /** What the log was last told; null when it was told nothing. */
    private String said;
    private boolean released;

    Media3Sound(ExoPlayer player, SenderTracks sender, PlatformPlayer.Reports reports,
            TrackNews news) {
        this.player = player;
        this.sender = sender;
        this.reports = reports;
        this.news = news;
        chosen = sender.read(this).choice(MediaSelection.SOUND);
        player.addListener(this);
    }

    /** The player is going away: nothing is said any more. */
    void release() {
        released = true;
        sender.leave(this);
    }

    @Override public void onChosen(MediaSelection now) {
        if (released) return;
        MediaSelection.Group group = now.choice(MediaSelection.SOUND);
        chosen = group;
        apply();
    }

    @Override public void onTracksChanged(Tracks found) {
        if (released) return;
        tracks.clear();
        groups.clear();
        places.clear();
        SoundTrack playing = null;
        // A stream may give each of its lists of sound a group of its own, or one group to
        // several: each track is told apart either way.
        for (Tracks.Group group : found.getGroups()) {
            if (group.getType() != C.TRACK_TYPE_AUDIO) continue;
            for (int i = 0; i < group.length; i++) {
                Format format = group.getTrackFormat(i);
                SoundTrack track = new SoundTrack(format.language, format.label,
                        group.isTrackSupported(i));
                if (group.isTrackSelected(i)) playing = track;
                tracks.add(track);
                groups.add(group.getMediaTrackGroup());
                places.add(i);
            }
        }
        told = true;
        apply();
        news.sound(playing);
    }

    /**
     * media3 does nothing when it is asked what it was asked before. Held to several tracks of
     * one group, it would play the first, not the one it would have chosen among them: their
     * language and their name are what it is told to prefer instead, which it weighs before
     * its own reasons. What a choice before told it is taken back each time.
     */
    private void apply() {
        if (sender.television().owns(TelevisionTracks.Kind.AUDIO)) return;
        SenderSound.Pick pick = SenderSound.of(tracks, chosen);
        TrackSelectionParameters.Builder wanted = player.getTrackSelectionParameters()
                .buildUpon()
                .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
                .setPreferredAudioLanguages(pick.language == null
                        ? new String[0] : new String[] {pick.language})
                .setPreferredAudioLabels(pick.names.toArray(new String[0]));
        if (pick.held != SenderSound.NONE) {
            wanted.addOverride(new TrackSelectionOverride(groups.get(pick.held),
                    places.get(pick.held)));
        }
        player.setTrackSelectionParameters(wanted.build());
        String now = told && pick.why != null ? pick.said(tracks) : null;
        if (Objects.equals(now, said)) return;
        said = now;
        if (now != null) reports.onNews(PlayerNews.SOUND, now);
    }
}
