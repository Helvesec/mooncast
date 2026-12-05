package tv.mooncast.receiver.media;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class PlayerNewsTest {
    /**
     * What the system logged when an iPhone handed over a video 853 wide to an emulator:
     * "Failed to create video/avc decoder", then the player's report 805. The sound played
     * on over a black screen and the sender was told the video was playing. What the
     * player's host does with this news is tested with the host itself, in
     * {@link MediaPresenterTest}.
     */
    @Test public void aVideoWhosePicturesCannotBeDecodedIsGivenUp() {
        assertEquals(PlayerNews.NO_PICTURE, PlayerNews.of(805));
        assertTrue(PlayerNews.of(805).endsTheVideo());
    }

    @Test public void aVideoWhoseSoundCannotBeDecodedIsGivenUp() {
        assertEquals(PlayerNews.NO_SOUND, PlayerNews.of(804));
        assertTrue(PlayerNews.of(804).endsTheVideo());
    }

    @Test public void theNewsOfAVideoThatPlaysIsToldApart() {
        assertEquals(PlayerNews.STALLED, PlayerNews.of(701));
        assertEquals(PlayerNews.RESUMED, PlayerNews.of(702));
        assertEquals(PlayerNews.FIRST_PICTURE, PlayerNews.of(3));
        for (PlayerNews news : new PlayerNews[] {PlayerNews.STALLED, PlayerNews.RESUMED,
                PlayerNews.FIRST_PICTURE, PlayerNews.OTHER}) {
            assertFalse(news.endsTheVideo());
        }
    }

    @Test public void anyOtherNewsChangesNothing() {
        for (int what : new int[] {0, 1, 2, 700, 800, 801, 802, 803, 901, 902, -1}) {
            assertEquals(PlayerNews.OTHER, PlayerNews.of(what));
        }
    }
}
