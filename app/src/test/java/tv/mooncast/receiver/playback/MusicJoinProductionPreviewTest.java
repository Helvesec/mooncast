package tv.mooncast.receiver.playback;

import static org.junit.Assert.*;
import java.util.ArrayDeque;
import java.util.function.LongSupplier;
import org.junit.Test;
import tv.mooncast.receiver.airplay.AudioFormat;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.airplay.SenderClock;

public class MusicJoinProductionPreviewTest {
    @Test public void aReplayingPlayerTurnPublishesTheCompleteCurrentQueue() throws Exception {
        SimulatedOutput.Clock time = new SimulatedOutput.Clock();
        SenderClock clock = new SenderClock();
        clock.onExchange(time.now, time.now, time.now, time.now);
        AudioPlayer.Devices devices = new AudioPlayer.Devices() {
            @Override public AudioDecoder decoder(AudioFormat format) { return new PcmDecoder(); }
            @Override public PcmOutput output(AudioFormat format, ReceiverLog log) { return new SimulatedOutput(time); }
            @Override public LongSupplier nanoTime() { return () -> time.now; }
        };
        AudioPlayer player = new AudioPlayer(MusicJoinTestInput.FORMAT, clock, new PlaybackDelay(),
                new PlaybackStats(false), ReceiverLog.NONE, 1, devices, new ResumeGate(() -> time.now));
        player.turn(false);
        MusicJoinPreparation plan = new MusicJoinPreparation(MusicJoinTestInput.FORMAT, devices);
        SoundResume resume = (SoundResume) MusicJoinTestInput.field(player, "resume");
        MusicJoinTestInput.field(resume, "preparation", plan);
        @SuppressWarnings("unchecked")
        ArrayDeque<SoundPiece> ready = (ArrayDeque<SoundPiece>) MusicJoinTestInput.field(resume, "ready");
        ready.add(new SoundPiece(0, 352, new short[704], time.now + 100_000_000L, time.now)
                .heldAt(0, time.now + 100_000_000L));
        for (int i = 0; i < 3; i++) player.offer(SentFrames.frame(new byte[1408], 352L * (i + 1), time.now));
        @SuppressWarnings("unchecked")
        AudioQueue<AudioPlayer.Arrival> queue = (AudioQueue<AudioPlayer.Arrival>) MusicJoinTestInput.field(player, "queue");
        assertEquals(0L, MusicJoinTestInput.field(plan, "revision"));
        player.turn(false);
        assertTrue("the production turn must publish its preview", (long) MusicJoinTestInput.field(plan, "revision") > 0);
        assertEquals(queue.size(), MusicJoinTestInput.field(plan, "previewCount"));
        ((AudioPlayback) MusicJoinTestInput.field(player, "playback")).closeDiagnostic();
    }

    @Test public void theTestBarrierCannotInventTheFirstProductionSnapshot() throws Exception {
        MusicJoinTestInput input = new MusicJoinTestInput();
        int rate = MusicJoinTestInput.RATE, frame = MusicJoinTestInput.FRAME;
        MusicJoinPreparation plan = new MusicJoinPreparation(MusicJoinTestInput.FORMAT,
                MusicJoinTestInput.DEVICES, input.pieces(frame), rate * 260 / 1000, true);
        AudioQueue<AudioPlayer.Arrival> queue = new AudioQueue<>(MusicJoinTestInput.FORMAT);
        for (int at = rate + frame; at < rate + rate * 450 / 1000; at += frame) {
            queue.add(input.packet(at, at, frame));
        }
        try {
            AssertionError failure = assertThrows(AssertionError.class,
                    () -> MusicJoinTestBarrier.prepare(plan, queue));
            assertTrue(failure.getMessage(), failure.getMessage().contains("Production never published"));
            assertEquals(0L, MusicJoinTestInput.field(plan, "revision"));
        } finally { plan.cancel(); }
    }
}
