package tv.mooncast.receiver.playback;

import static org.junit.Assert.*;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;

public class MusicJoinLostPieceTest {
    @Test public void aMissingPacketOneSecondBeforeTheJoinDoesNotInvalidateItsAvailableWindow()
            throws Exception {
        for (boolean filledGap : new boolean[] {false, true}) check(filledGap, 1000, true);
    }

    @Test public void aMissingPacketInsideTheMeasuredWindowStillRefusesBothSides() throws Exception {
        for (boolean filledGap : new boolean[] {false, true}) check(filledGap, 500, false);
    }

    private static void check(boolean filledGap, int beforeMs, boolean applied) throws Exception {
        MusicJoinTestInput input = new MusicJoinTestInput();
        int rate = MusicJoinTestInput.RATE, join = rate * 1600 / 1000, frame = MusicJoinTestInput.FRAME;
        short[] heldPcm = new short[join * 2];
        System.arraycopy(input.pcm, 0, heldPcm, 0, rate * 600 / 1000 * 2);
        System.arraycopy(input.pcm, 0, heldPcm, rate * 600 / 1000 * 2, rate * 2);
        int lostAt = join - rate * beforeMs / 1000;
        HeldSound held = new HeldSound(MusicJoinTestInput.FORMAT, new PcmDecoder());
        List<SoundPiece> unheard = new ArrayList<>();
        unheard.add(new SoundPiece(0, lostAt, Arrays.copyOf(heldPcm, lostAt * 2), 0, 0));
        if (!filledGap) unheard.add(held.piece(SentFrames.frame(null, lostAt, 0), 0));
        unheard.add(new SoundPiece(lostAt + frame, join - lostAt - frame,
                Arrays.copyOfRange(heldPcm, (lostAt + frame) * 2, heldPcm.length), 0, 0));
        held.begin(unheard, 0);
        @SuppressWarnings("unchecked")
        ArrayDeque<SoundPiece> kept = (ArrayDeque<SoundPiece>) MusicJoinTestInput.field(held, "held");
        assertEquals("the explicit loss and fillUpTo preserve the same unavailable packet", 1,
                kept.stream().filter(SoundPiece::lost).count());
        List<SoundPiece> pieces = new ArrayList<>();
        for (SoundPiece piece : kept) pieces.add(piece.heldAt(piece.position, piece.senderTimeNs));
        pieces.add(new SoundPiece(join, rate * 400 / 1000,
                Arrays.copyOfRange(input.pcm, rate * 2, rate * 1400 / 1000 * 2), 0, 0));
        MusicJoinPreparation plan = new MusicJoinPreparation(MusicJoinTestInput.FORMAT,
                MusicJoinTestInput.DEVICES, pieces, rate * 260 / 1000, true);
        plan.awaitForTest();
        short[] scratch = new short[frame * 2];
        short[] result = plan.copy(heldPcm, (join - frame) * 2, scratch.length, join - frame, scratch);
        if (applied) {
            assertNotNull(plan.summary(), result);
            assertTrue(plan.summary(), plan.summary().contains("applied"));
        } else {
            assertNull(result);
            assertNull(plan.copy(input.pcm, rate * 2, scratch.length, join, scratch));
            assertTrue(plan.summary(), plan.summary().contains("missing PCM around join"));
        }
    }
}
