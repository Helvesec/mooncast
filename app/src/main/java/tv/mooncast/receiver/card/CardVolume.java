package tv.mooncast.receiver.card;

import tv.mooncast.receiver.music.MusicFace;
import tv.mooncast.receiver.volume.VolumeColumn;

/**
 * The volume a sender sets, in the card of the music laid over the other apps: the column of
 * the screens laid on its side of the card. Its round shows the loudspeaker for as long as
 * the level is shown, struck through with no step, and a line beside it rises as the line of
 * the column does; what the round said of the music comes back after.
 */
public final class CardVolume {
    private CardVolume() {
    }

    /** The sign of the round of the card, while {@code volume} is shown or not. */
    public static MusicFace.Sign sign(MusicFace.Sign usual, VolumeColumn volume) {
        if (!volume.shown) return usual;
        return volume.sign == VolumeColumn.Sign.SILENT ? MusicFace.Sign.MUTE
                : MusicFace.Sign.VOLUME;
    }
}
