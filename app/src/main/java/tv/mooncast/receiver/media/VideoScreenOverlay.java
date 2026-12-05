package tv.mooncast.receiver.media;

import java.util.Objects;
import tv.mooncast.receiver.airplay.PlaybackListener;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.airplay.TrackInfo;

/** Publishes the video overlay when it changes, retaining what its current screen knows. */
final class VideoScreenOverlay {
    private final ReceiverLog log;
    private final MediaHost host;
    private Overlay laid;
    /** The host was told that the video was seen on its current screen. */
    private boolean seen;
    private PlaybackListener video;
    private Overlay.Heading heading;

    VideoScreenOverlay(ReceiverLog log, MediaHost host) {
        this.log = log;
        this.host = host;
    }

    /** The playback instance changed, even if its screen or address stays the same. */
    void video(PlaybackListener current) {
        video = current;
        heading = null;
    }

    boolean metadata(PlaybackListener source, TrackInfo track) {
        if (source != video) return false;
        Overlay.Heading next = new Overlay.Heading(
                MediaTitle.of(track.title, null), MediaTitle.of(track.artist, null));
        if (Objects.equals(heading, next)) return false;
        heading = next;
        return true;
    }

    /** A new video or screen has not been told of its overlay. */
    void forget() {
        laid = null;
        seen = false;
    }

    /** The player is gone; its window remains ready for the next video. */
    void keep(Overlay kept, MediaPresenter.Screen shown) {
        laid = kept;
        shown.onOverlay(kept);
    }

    void show(Overlay now, LinkPlayer player, boolean kept, MediaPresenter.Screen shown) {
        if (shown != null && player.pictureDrawn() && !seen) {
            seen = true;
            host.onMediaSeen(player.senderDevice());
        }
        if (!player.pictureDrawn() && !now.sound) {
            now = now.beforePicture(kept, player.hasRequestedHud());
        }
        if (!now.sound && heading != null) now = now.withHeading(heading);
        if (shown == null || now.equals(laid)) return;
        if (laid != null && laid.awake != now.awake) {
            log.info("Player: " + (now.awake ? "its screen keeps the device awake again"
                    : "left paused: its screen no longer keeps the device awake"));
        }
        laid = now;
        shown.onOverlay(now);
    }
}
