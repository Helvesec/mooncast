package tv.mooncast.receiver.music;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import tv.mooncast.receiver.airplay.TrackInfo;

public final class MusicFaceTest {
    private static final TrackInfo SONG =
            new TrackInfo("Morceau d’essai", "Artiste d’essai", "Album d’essai");
    private static final TrackInfo NOTHING = new TrackInfo("", "", "");

    /** State 34: everything told, no line of state, two bars in the round. */
    @Test public void aTrackToldInFullHasNoLineOfStateAndPlays() {
        MusicFace face =
                MusicFace.of(SONG, "iPhone d’essai", true, false, false, 25_000, 200_000);

        assertEquals("Morceau d’essai", face.title);
        assertEquals("Artiste d’essai", face.artist);
        assertEquals("Album d’essai", face.album);
        assertEquals("iPhone d’essai", face.sender);
        assertEquals(MusicFace.State.NONE, face.state);
        assertEquals(MusicFace.Sign.PAUSE, face.sign);
        assertTrue(face.progress);
    }

    /** State 35: nothing told, "Diffusion audio", neither line nor times. */
    @Test public void aSenderThatSaysNothingStreamsAudio() {
        MusicFace face = MusicFace.of(NOTHING, "iPhone d’essai", true, false, false, -1, 0);

        assertEquals("", face.title);
        assertEquals(MusicFace.State.STREAMING, face.state);
        assertEquals(MusicFace.Sign.PAUSE, face.sign);
        assertFalse(face.progress);
    }

    /** A title alone is a track told: no "Diffusion audio" under it. */
    @Test public void aTitleAloneIsATrackTold() {
        MusicFace face =
                MusicFace.of(new TrackInfo("Morceau", "", ""), "", true, false, false, -1, 0);

        assertEquals(MusicFace.State.NONE, face.state);
    }

    /** State 36: the sound off here, said over anything else. */
    @Test public void theSoundTurnedOffHereIsSaidOverAnythingElse() {
        assertEquals(MusicFace.State.SILENCED,
                MusicFace.of(SONG, "", true, true, false, 25_000, 200_000).state);
        MusicFace paused = MusicFace.of(NOTHING, "", false, true, false, -1, 0);

        assertEquals(MusicFace.State.SILENCED, paused.state);
        assertEquals(MusicFace.Sign.MUTE, paused.sign);
    }

    /**
     * State 36 after the second press: "Son rétabli sur la TV" and the loudspeaker, over the
     * pause of the sender too; the silence, pressed again, is said over it.
     */
    @Test public void theSoundTurnedOnAgainHereIsSaidForAMoment() {
        MusicFace face = MusicFace.of(SONG, "", true, false, true, 25_000, 200_000);

        assertEquals(MusicFace.State.RESTORED, face.state);
        assertEquals(MusicFace.Sign.VOLUME, face.sign);
        assertEquals(MusicFace.State.RESTORED,
                MusicFace.of(NOTHING, "", false, false, true, -1, 0).state);
        assertEquals(MusicFace.State.SILENCED,
                MusicFace.of(SONG, "", true, true, true, 25_000, 200_000).state);
    }

    /** The sender paused: "En pause", and the triangle in the round. */
    @Test public void aSenderThatPausedIsPaused() {
        MusicFace face = MusicFace.of(NOTHING, "", false, false, false, 25_000, 200_000);

        assertEquals(MusicFace.State.PAUSED, face.state);
        assertEquals(MusicFace.Sign.PLAY, face.sign);
        assertFalse(face.progress);
        assertTrue(face.unknown);
    }

    /** A position without a length, or a length never placed, draws no line. */
    @Test public void theLineNeedsAPositionAndALength() {
        assertFalse(MusicFace.of(SONG, "", true, false, false, 25_000, 0).progress);
        assertFalse(MusicFace.of(SONG, "", true, false, false, -1, 200_000).progress);
        assertTrue(MusicFace.of(SONG, "", true, false, false, 0, 200_000).progress);
    }

    // ---- The card that holds the remote ----

    private static MusicFace held(CardRemote.Stop at, boolean playing, boolean silenced,
            boolean restored) {
        return MusicFace.of(SONG, "", playing, silenced, restored, 25_000, 200_000, at, false);
    }

    /** On the frame, OK opens the screen of the music and Back hides: the line says both. */
    @Test public void theFrameHeldSaysOkAndBack() {
        assertEquals(MusicFace.State.HELD_FRAME, held(CardRemote.Stop.FRAME, true, false, false)
                .state);
    }

    /** On the bar OK does nothing, on the button it is play/pause: the line says Back only. */
    @Test public void theBarAndTheButtonHeldSayBackOnly() {
        assertEquals(MusicFace.State.HELD, held(CardRemote.Stop.BAR, true, false, false).state);
        assertEquals(MusicFace.State.HELD, held(CardRemote.Stop.BUTTON, true, false, false)
                .state);
    }

    /**
     * The sound off here, the card held: hiding it brings the sound back, and the line says so
     * before Back, on every stop.
     */
    @Test public void aSilenceOnACardHeldSaysThatBackBringsTheSoundBack() {
        for (CardRemote.Stop at : CardRemote.Stop.values()) {
            MusicFace face = held(at, true, true, false);
            assertEquals(at.name(), MusicFace.State.HELD_SILENCED, face.state);
            assertEquals(MusicFace.Sign.MUTE, face.sign);
        }
    }

    /**
     * Which line wins: the silence, the sound back a moment, the card held, the pause, what
     * the sender does not say; and none for a card not held whose sender said all.
     */
    @Test public void theLinesOfTheCardComeInTheirOrder() {
        assertEquals(MusicFace.State.RESTORED, held(CardRemote.Stop.BAR, true, false, true)
                .state);
        assertEquals(MusicFace.State.HELD, held(CardRemote.Stop.BAR, false, false, false).state);
        assertEquals(MusicFace.State.HELD_FRAME, MusicFace.of(NOTHING, "", true, false, false,
                -1, 0, CardRemote.Stop.FRAME, false).state);
        assertEquals(MusicFace.State.NONE, held(null, true, false, false).state);
        assertEquals(MusicFace.State.SILENCED, held(null, true, true, false).state);
        assertEquals(MusicFace.State.PAUSED, held(null, false, false, false).state);
    }

    /**
     * The card of a clip heard alone, which Back does not hide, says nothing of the remote it
     * holds, on any stop: its line is that of a card not held. A line of the card dropped this
     * and the card of a clip promised a Back that hides.
     */
    @Test public void theCardOfAClipHeardAloneHeldSaysNothingOfBack() {
        for (CardRemote.Stop at : CardRemote.Stop.values()) {
            assertEquals(at.name(), MusicFace.State.NONE, clipHeld(at, true, false).state);
            assertEquals(at.name(), MusicFace.State.SILENCED, clipHeld(at, true, true).state);
            assertEquals(at.name(), MusicFace.State.PAUSED, clipHeld(at, false, false).state);
        }
    }

    private static MusicFace clipHeld(CardRemote.Stop at, boolean playing, boolean silenced) {
        return MusicFace.of(SONG, "", playing, silenced, false, 25_000, 200_000, at, true);
    }
}
