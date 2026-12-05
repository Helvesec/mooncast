package tv.mooncast.receiver.media;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import tv.mooncast.receiver.R;
import tv.mooncast.receiver.airplay.PlaybackStatus;

/** The card of a sound handed over by its address, states 30 to 32 of the design. */
public class SoundFaceTest {
    private final OverlayRules rules = new OverlayRules();

    private SoundFace face(PlaybackStatus status, long positionMs, long durationMs,
            String title) {
        return SoundFace.of(rules.at(10_000, status, positionMs, durationMs, title, true));
    }

    /** State 30: the title, "Lecture audio", the line and the times, the pause sign. */
    @Test public void aSoundThatPlaysSaysItsTitleItsLineAndItsTimes() {
        SoundFace playing = face(PlaybackStatus.PLAYING, 25_000, 200_000, " Morceau d’essai ");

        assertEquals("Morceau d’essai", playing.title);
        assertEquals(SoundFace.Line.PLAYING, playing.line);
        assertEquals(SoundFace.Sign.PAUSE, playing.sign);
        assertTrue(playing.progress);
        assertEquals(0.125f, playing.share, 0);
        assertEquals("0:25", playing.played);
        assertEquals("3:20", playing.length);
    }

    /** State 32: "En pause", and the triangle in the round. */
    @Test public void aPausedSoundSaysSo() {
        SoundFace paused = face(PlaybackStatus.PAUSED, 25_000, 200_000, "Morceau d’essai");

        assertEquals(SoundFace.Line.PAUSED, paused.line);
        assertEquals(SoundFace.Sign.PLAY, paused.sign);
        assertTrue(paused.progress);
    }

    /** State 31: a sound that carries no title leaves the card to say what it is. */
    @Test public void aSoundWithoutATitleHasNone() {
        assertEquals("", face(PlaybackStatus.PLAYING, 0, 12_000, null).title);
        assertEquals("", face(PlaybackStatus.PLAYING, 0, 12_000, "  ").title);
    }

    /**
     * A stream without end says "En direct", as the HUD of a video does, with neither line
     * nor times; paused, it says that it is.
     */
    @Test public void aStreamWithoutEndIsLive() {
        SoundFace live = face(PlaybackStatus.PLAYING, 61_000, 0, "Radio");

        assertEquals(SoundFace.Line.LIVE, live.line);
        assertFalse(live.progress);
        assertNull(live.length);
        assertEquals(0, live.share, 0);
        assertEquals(SoundFace.Line.PAUSED, face(PlaybackStatus.PAUSED, 61_000, 0, "Radio").line);
    }

    /** Each line says the words of its state, those of the design. */
    @Test public void eachLineSaysItsWords() {
        assertEquals(R.string.sound_card_playing, SoundFace.Line.PLAYING.words);
        assertEquals(R.string.music_card_paused, SoundFace.Line.PAUSED.words);
        assertEquals(R.string.hud_live, SoundFace.Line.LIVE.words);
        assertEquals(R.string.media_network_title, SoundFace.Line.NETWORK.words);
    }

    /**
     * A sound that waits for data shows the thin ring in place of its sign, and keeps its
     * line; it keeps the device awake as one that plays.
     */
    @Test public void aSoundThatWaitsShowsTheRingInItsRound() {
        rules.at(10_000, PlaybackStatus.PLAYING, 20_000, 200_000, "Morceau", true);
        rules.at(11_000, PlaybackStatus.LOADING, 20_000, 200_000, "Morceau", true);
        SoundFace waiting = SoundFace.of(
                rules.at(11_600, PlaybackStatus.LOADING, 20_000, 200_000, "Morceau", true));

        assertEquals(SoundFace.Sign.WAIT, waiting.sign);
        assertEquals(SoundFace.Line.PLAYING, waiting.line);
        assertTrue(waiting.keepsAwake);
    }

    /**
     * A sound whose network is lost says "Connexion interrompue" under its title, with the
     * ring in its round; paused meanwhile, it says the same with the triangle.
     */
    @Test public void aSoundWithoutItsNetworkSaysSo() {
        SoundFace lost = SoundFace.of(rules.awaiting(true)
                .at(10_000, PlaybackStatus.LOADING, 20_000, 200_000, "Morceau", true));
        assertEquals(SoundFace.Line.NETWORK, lost.line);
        assertEquals(SoundFace.Sign.WAIT, lost.sign);

        SoundFace paused = SoundFace.of(rules.awaiting(true)
                .at(11_000, PlaybackStatus.PAUSED, 20_000, 200_000, "Morceau", true));
        assertEquals(SoundFace.Line.NETWORK, paused.line);
        assertEquals(SoundFace.Sign.PLAY, paused.sign);
        assertFalse("paused: the device may sleep", paused.keepsAwake);
    }
}
