package tv.mooncast.receiver.card;

import static org.junit.Assert.assertEquals;

import org.junit.Test;
import tv.mooncast.receiver.music.MusicFace;
import tv.mooncast.receiver.volume.VolumeColumn;
import tv.mooncast.receiver.volume.VolumeShown;

public class CardVolumeTest {
    @Test public void theRoundShowsTheLoudspeakerWhileALevelIsShown() {
        for (MusicFace.Sign usual : MusicFace.Sign.values()) {
            assertEquals(MusicFace.Sign.VOLUME,
                    CardVolume.sign(usual, VolumeColumn.of(VolumeShown.of(-12))));
        }
    }

    @Test public void theRoundIsStruckThroughWithNoStep() {
        assertEquals(MusicFace.Sign.MUTE,
                CardVolume.sign(MusicFace.Sign.PAUSE, VolumeColumn.of(VolumeShown.of(-144))));
    }

    @Test public void theRoundSaysTheMusicAgainOnceTheLevelIsGone() {
        for (MusicFace.Sign usual : MusicFace.Sign.values()) {
            assertEquals(usual, CardVolume.sign(usual, VolumeColumn.of(null)));
        }
    }
}
