package tv.mooncast.receiver.media;

import androidx.media3.common.C;
import androidx.media3.common.Player;
import androidx.media3.common.Tracks;

/**
 * The pictures of a clip heard alone need no decoder. Disabling their track type lets
 * media3 reset its video renderer and release the codec, while retaining its audio stream,
 * position and source. Giving it a surface again enables pictures at the current position.
 */
final class Media3Pictures {
    private boolean needed = true;
    /** The selection of this video's pictures has been changed deliberately. */
    private boolean changed;

    void needed(Player player, boolean wanted) {
        if (needed == wanted) return;
        needed = wanted;
        changed = true;
        player.setTrackSelectionParameters(player.getTrackSelectionParameters().buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, !wanted).build());
    }

    /**
     * Selection reports can lag behind either direction of a change. After a deliberate
     * change, an unselected but supported video track is no evidence of an unreadable
     * format, including one media3 can try beyond the decoder's advertised capabilities.
     * Unsupported or unread tracks still fail when pictures are needed again.
     */
    boolean omittedOnPurpose(Tracks tracks) {
        return !needed || (changed && tracks.isTypeSupported(C.TRACK_TYPE_VIDEO, true));
    }
}
