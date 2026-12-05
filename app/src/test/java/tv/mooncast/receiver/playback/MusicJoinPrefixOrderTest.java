package tv.mooncast.receiver.playback;

import static org.junit.Assert.*;

import org.junit.Test;

public class MusicJoinPrefixOrderTest {
    @Test public void anAlignedBackwardJumpCannotMixTwoPassagesInTheNewPrefix() throws Exception {
        MusicJoinTestInput input = new MusicJoinTestInput();
        AudioQueue<AudioPlayer.Arrival> queue = new AudioQueue<>(MusicJoinTestInput.FORMAT);
        int join = MusicJoinTestInput.JOIN, frame = MusicJoinTestInput.FRAME;
        java.util.List<SoundPiece> released = input.pieces(frame);
        for (int at = frame; at < 12 * frame; at += frame) {
            queue.add(input.packet(join + at, join + at, frame));
        }
        for (int i = join * 2; i < input.pcm.length; i++) input.pcm[i] *= 2;
        for (int at = 3 * frame; at < MusicJoinTestInput.RATE * 400 / 1000; at += frame) {
            queue.add(input.packet(join + at, join + at, frame));
        }
        MusicJoinPreparation plan = new MusicJoinPreparation(MusicJoinTestInput.FORMAT,
                MusicJoinTestInput.DEVICES, released, MusicJoinTestInput.RATE * 260 / 1000, true);
        preview(plan, queue);
        plan.awaitForTest();
        short[] scratch = new short[frame * 2];
        assertNull(plan.copy(input.pcm, (join - frame) * 2, scratch.length, join - frame, scratch));
        assertNull(plan.copy(input.pcm, join * 2, scratch.length, join, scratch));
        assertTrue(plan.summary(), plan.summary().contains("new prefix jumps back"));
    }

    @Test public void theFirstQueuedPacketCannotRewindAnAlreadyReleasedPartialPrefix() throws Exception {
        MusicJoinTestInput input = new MusicJoinTestInput();
        int join = MusicJoinTestInput.JOIN, frame = MusicJoinTestInput.FRAME;
        java.util.List<SoundPiece> released = input.pieces(12 * frame);
        for (int i = join * 2; i < input.pcm.length; i++) input.pcm[i] *= 2;
        AudioQueue<AudioPlayer.Arrival> queue = new AudioQueue<>(MusicJoinTestInput.FORMAT);
        for (int at = 3 * frame; at < MusicJoinTestInput.RATE * 400 / 1000; at += frame) {
            queue.add(input.packet(join + at, join + at, frame));
        }
        MusicJoinPreparation plan = new MusicJoinPreparation(MusicJoinTestInput.FORMAT,
                MusicJoinTestInput.DEVICES, released, MusicJoinTestInput.RATE * 260 / 1000, true);
        preview(plan, queue);
        plan.awaitForTest();
        short[] scratch = new short[frame * 2];
        assertNull(plan.copy(input.pcm, (join - frame) * 2, scratch.length, join - frame, scratch));
        assertNull(plan.copy(input.pcm, join * 2, scratch.length, join, scratch));
        assertTrue(plan.summary(), plan.summary().contains("new prefix jumps back"));
    }

    @Test public void repeatedSnapshotsOfTheSamePacketsAreNotBackwardJumps() throws Exception {
        MusicJoinTestInput input = new MusicJoinTestInput();
        AudioQueue<AudioPlayer.Arrival> queue = new AudioQueue<>(MusicJoinTestInput.FORMAT);
        int join = MusicJoinTestInput.JOIN, frame = MusicJoinTestInput.FRAME;
        for (int at = frame; at < 12 * frame; at += frame) {
            queue.add(input.packet(join + at, join + at, frame));
        }
        MusicJoinPreparation plan = new MusicJoinPreparation(MusicJoinTestInput.FORMAT,
                MusicJoinTestInput.DEVICES, input.pieces(frame), MusicJoinTestInput.RATE * 260 / 1000, true);
        preview(plan, queue);
        long deadline = System.nanoTime() + 2_000_000_000L;
        while ((Integer) MusicJoinTestInput.field(plan, "preparedFrames") < 12 * frame
                && System.nanoTime() < deadline) Thread.sleep(1);
        assertEquals(12 * frame, MusicJoinTestInput.field(plan, "preparedFrames"));
        preview(plan, queue);
        for (int at = 12 * frame; at < MusicJoinTestInput.RATE * 400 / 1000; at += frame) {
            queue.add(input.packet(join + at, join + at, frame));
        }
        preview(plan, queue);
        plan.awaitForTest();
        assertNotNull(plan.copy(input.pcm, (join - frame) * 2, frame * 2,
                join - frame, new short[frame * 2]));
        assertTrue(plan.summary(), plan.summary().contains("applied"));
    }

    @Test public void evenOneFrameOfOverlapWithTheReleasedPrefixIsRefused() throws Exception {
        MusicJoinTestInput input = new MusicJoinTestInput();
        int join = MusicJoinTestInput.JOIN, frame = MusicJoinTestInput.FRAME;
        java.util.List<SoundPiece> released = input.pieces(12 * frame);
        for (int i = join * 2; i < input.pcm.length; i++) input.pcm[i] *= 2;
        AudioQueue<AudioPlayer.Arrival> queue = new AudioQueue<>(MusicJoinTestInput.FORMAT);
        queue.add(input.packet(join + 12 * frame - 1, join + 12 * frame - 1, frame));
        for (int at = 12 * frame; at < MusicJoinTestInput.RATE * 400 / 1000; at += frame) {
            queue.add(input.packet(join + at, join + at, frame));
        }
        MusicJoinPreparation plan = new MusicJoinPreparation(MusicJoinTestInput.FORMAT,
                MusicJoinTestInput.DEVICES, released, MusicJoinTestInput.RATE * 260 / 1000, true);
        preview(plan, queue);
        plan.awaitForTest();
        short[] scratch = new short[frame * 2];
        assertNull(plan.copy(input.pcm, (join - frame) * 2, scratch.length, join - frame, scratch));
        assertNull(plan.copy(input.pcm, join * 2, scratch.length, join, scratch));
        assertTrue(plan.summary(), plan.summary().contains("new prefix jumps back"));
    }

    private static void preview(MusicJoinPreparation plan, AudioQueue<AudioPlayer.Arrival> queue)
            throws Exception {
        long previous = (Long) MusicJoinTestInput.field(plan, "revision");
        long deadline = System.nanoTime() + 2_000_000_000L;
        do {
            plan.preview(queue);
            if ((Long) MusicJoinTestInput.field(plan, "revision") != previous
                    || (Boolean) MusicJoinTestInput.field(plan, "finished")) return;
            Thread.sleep(1);
        } while (System.nanoTime() < deadline);
        fail("preview snapshot was not published");
    }
}
