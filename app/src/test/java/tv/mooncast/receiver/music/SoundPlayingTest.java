package tv.mooncast.receiver.music;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** What the music says of its sound, and keeps the device awake for. */
public class SoundPlayingTest {
    /**
     * Spotify answered an accepted pause with "paused", then "playing" 24 ms later: the sound
     * output took the second, and frames still arrived until the stream closed two seconds
     * later. The held pause is what the music says, and the device may sleep.
     */
    @Test public void soundThatArrivesOverAPausedTrackDoesNotPlay() {
        assertFalse("the held pause is said", SoundPlaying.of(false, false, false, true, true));
    }

    @Test public void theOtherRulesStay() {
        assertTrue("sound arrives over a playing track",
                SoundPlaying.of(false, false, false, true, false));
        assertFalse("the output holds the stream paused",
                SoundPlaying.of(false, true, false, true, false));
        assertFalse("nothing arrives nor is awaited",
                SoundPlaying.of(false, false, false, false, false));
        assertTrue("the sound is on its way, as under the sender's clip",
                SoundPlaying.of(false, false, true, false, true));
        assertFalse("a paused output is not awaited",
                SoundPlaying.of(false, true, true, false, false));
        assertTrue("an unseen clip plays", SoundPlaying.of(true, true, false, false, true));
    }
}
