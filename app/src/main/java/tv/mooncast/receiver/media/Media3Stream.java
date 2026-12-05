package tv.mooncast.receiver.media;

import androidx.annotation.OptIn;
import androidx.media3.common.Timeline;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.hls.HlsManifest;
import androidx.media3.exoplayer.hls.playlist.HlsMediaPlaylist;

/**
 * media3 as the {@link StreamReload.Stream} of the video it plays: what it says of
 * where it is and of the playlist it read last, in the words of the rules, and their
 * orders passed on as they are. It decides nothing.
 */
@OptIn(markerClass = UnstableApi.class)
final class Media3Stream implements StreamReload.Stream {
    private final ExoPlayer player;
    private final PlatformPlayer.Reports reports;
    /** Filled anew each time it is asked for: see {@link #windowStartMs}. */
    private final Timeline.Period period = new Timeline.Period();

    Media3Stream(ExoPlayer player, PlatformPlayer.Reports reports) {
        this.player = player;
        this.reports = reports;
    }

    @Override public boolean stillMade() { return player.isCurrentMediaItemDynamic(); }

    @Override public long inWindowMs() { return player.getCurrentPosition(); }

    /**
     * Where the window media3 counts its positions in starts, counted from the start of
     * the first one it loaded: see {@link StreamClock}. 0 for a file, and before
     * anything is loaded.
     */
    @Override public long windowStartMs() {
        Timeline timeline = player.getCurrentTimeline();
        if (timeline.isEmpty()) return 0;
        return -timeline.getPeriod(player.getCurrentPeriodIndex(), period)
                .getPositionInWindowMs();
    }

    @Override public StreamReload.Listed listed() {
        Object read = player.getCurrentManifest();
        return read instanceof HlsManifest ? listed(((HlsManifest) read).mediaPlaylist) : null;
    }

    /** A playlist of media3, whose times are in millionths of a second. */
    static StreamReload.Listed listed(HlsMediaPlaylist list) {
        long[] startsMs = new long[list.segments.size() + 1];
        for (int i = 0; i < list.segments.size(); i++) {
            startsMs[i] = list.segments.get(i).relativeStartTimeUs / 1000;
        }
        startsMs[list.segments.size()] = list.durationUs / 1000;
        return new StreamReload.Listed(list, list.mediaSequence, startsMs,
                list.playlistType == HlsMediaPlaylist.PLAYLIST_TYPE_EVENT);
    }

    @Override public void toLive() { player.seekToDefaultPosition(); }

    @Override public void to(long inWindowMs) { player.seekTo(inWindowMs); }

    @Override public void say(String decided) { reports.onNews(PlayerNews.SLOW, decided); }
}
