package tv.mooncast.receiver.playback;

import static org.junit.Assert.*;

import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.Parameterized;
import tv.mooncast.receiver.airplay.AudioFormat;
import tv.mooncast.receiver.airplay.MusicCommand;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.airplay.SenderClock;

/** Retained music on an open stream ends at the deadline of the music after it. */
@RunWith(Parameterized.class)
public class HeldOpenResumeTimingTest {
    private static final long MS = SimulatedOutput.MS;
    private static final int RATE = SimulatedOutput.RATE;
    private static final int FRAME = 352;

    @Parameterized.Parameters(name = "held={0}ms, new due={1}ms, contrary caps={2}ms")
    public static Object[][] scenarios() {
        return new Object[][] {{1617, 1768, 20}, {1650, 1767, 30}};
    }

    private final int heldMs, dueMs, contraryMs;

    public HeldOpenResumeTimingTest(int heldMs, int dueMs, int contraryMs) {
        this.heldMs = heldMs;
        this.dueMs = dueMs;
        this.contraryMs = contraryMs;
    }

    @Test public void heldTimestampsLeaveTheInitialSilenceBeforeTheMusicNotAtItsJoin()
            throws Exception {
        SimulatedOutput.Clock time = new SimulatedOutput.Clock();
        SimulatedOutput output = new SimulatedOutput(time);
        SenderClock clock = new SenderClock();
        clock.onExchange(time.now, time.now, time.now, time.now);
        PlaybackStats stats = new PlaybackStats(false);
        AudioFormat format = new AudioFormat(AudioFormat.Codec.PCM, RATE, 2, FRAME);
        AudioPlayback playback = new AudioPlayback(format, clock,
                new PlaybackDelay(), stats, ReceiverLog.NONE, new PcmDecoder(), output,
                () -> time.now, () -> false);
        for (int i = 0; i < 20; i++) {
            playback.idle();
            time.now += 10 * MS;
            output.advance();
        }
        playback.discard();
        time.now += 1000 * MS;
        output.advance();
        int underruns = output.underruns();
        long released = time.now;
        int heldFrames = (heldMs * RATE + 999) / 1000;
        long newDue = released + dueMs * MS;
        long firstDue = newDue - heldFrames * 1_000_000_000L / RATE;
        long newFrom = heldFrames + 50L * FRAME;
        List<SoundPiece> before = new ArrayList<>();
        for (int from = 0; from < heldFrames;) {
            int count = Math.min(FRAME, heldFrames - from);
            short[] samples = new short[count * 2];
            for (int i = 0; i < count; i++) {
                samples[2 * i] = SimulatedOutput.left(from + i);
                samples[2 * i + 1] = SimulatedOutput.right(from + i);
            }
            long oldDue = newDue - (newFrom - from) * 1_000_000_000L / RATE;
            before.add(new SoundPiece(from, count, samples, oldDue, released - 1000 * MS));
            from += count;
        }
        HeldSound held = new HeldSound(format, new PcmDecoder());
        held.begin(before, Long.MIN_VALUE);
        // The stream stays open through its silence; only the new music authorizes a join.
        for (long position = heldFrames; position < newFrom; position += FRAME) {
            long due = newDue - (newFrom - position) * 1_000_000_000L / RATE;
            held.take(SentFrames.frame(new byte[FRAME * 4], position, due),
                    released - 500 * MS, false, false);
        }
        assertFalse("silence alone is not resumed music", held.aheadCame());
        held.take(SentFrames.frame(SimulatedOutput.music(heldFrames, FRAME), newFrom, newDue),
                released, true, true);
        assertTrue("the first new music supplies the join", held.aheadCame());
        assertEquals("the retained duration matches the scenario", heldMs, held.heldMillis());
        assertEquals("the first new deadline is preserved", newDue, held.newDueNs());
        for (SoundPiece piece : held.release()) playback.play(piece);
        for (int i = 1; i < RATE * 3 / FRAME; i++) {
            long position = newFrom + (long) i * FRAME;
            long content = heldFrames + (long) i * FRAME;
            long due = newDue + (long) i * FRAME * 1_000_000_000L / RATE;
            playback.play(SimulatedOutput.music(content, FRAME), position, due,
                    due - 1750 * MS, true);
        }
        output.advance();
        assertEquals("no underrun from the start through the join", underruns,
                output.underruns());
        List<SimulatedOutput.Heard> heard = output.heard;
        assertTrue("new music was heard", heard.size() > heldFrames + RATE);
        assertEquals("held music starts at its own deadline", firstDue, heard.get(0).atNs, MS);
        assertEquals("the new music follows on its deadline", newDue,
                heard.get(heldFrames).atNs, MS);
        assertEquals("the first new sample is kept", heldFrames,
                heard.get(heldFrames).place());
        long gap = continuous(heard);
        System.out.println("held=" + heldMs + ", new due=" + dueMs + ": start="
                + (heard.get(0).atNs - released) / 1e6 + " ms, gap=" + gap / 1e6
                + " ms, underruns=" + (output.underruns() - underruns));
    }

    @Test public void aPlayingCapsAfterPausedCapsDoesNotReleaseMusicWithoutNewMusic()
            throws Exception {
        PausedMusicRig rig = new PausedMusicRig();
        rig.playFor(4000, true);
        rig.ordered(MusicCommand.PAUSE);
        rig.appPauses();
        long pause = rig.time.now;
        long resumes = rig.log.stream().filter(s -> s.contains("Music resumed:")).count();
        rig.in(15, () -> rig.caps(false));
        rig.in(15 + contraryMs, () -> rig.caps(true));
        rig.run(1000);
        assertEquals("contrary caps do not release held music", resumes,
                rig.log.stream().filter(s -> s.contains("Music resumed:")).count());
        assertTrue("the output pipeline drains, then stays silent",
                rig.heard(pause + 150 * MS, rig.time.now).isEmpty());
        SimulatedOutput output = rig.outputs.get(rig.outputs.size() - 1);
        int underruns = output.underruns();
        long play = rig.time.now;
        rig.ordered(MusicCommand.PLAY);
        rig.appPlays();
        rig.in(15, () -> rig.caps(true));
        rig.in(25, rig::tellPlace);
        rig.run(4000);
        List<SimulatedOutput.Heard> heard = rig.heard(play, Long.MAX_VALUE);
        assertTrue("held and new music play", heard.size() > 2 * RATE);
        long latency = heard.get(0).atNs - play;
        assertTrue("resume under 0.3 s: " + latency / 1e6, latency < 300 * MS);
        long gap = continuous(heard);
        assertEquals("the resumed music does not run dry", underruns, output.underruns());
        System.out.println("contrary caps=" + contraryMs + ": resume=" + latency / 1e6
                + " ms, gap=" + gap / 1e6 + " ms, underruns="
                + (output.underruns() - underruns));
    }

    private static long continuous(List<SimulatedOutput.Heard> heard) {
        long gap = 0;
        for (int i = JoinRamp.framesAt(RATE) + 1; i < heard.size(); i++) {
            SimulatedOutput.Heard before = heard.get(i - 1), after = heard.get(i);
            assertEquals("every sample follows its predecessor", before.place() + 1,
                    after.place());
            gap = Math.max(gap, after.atNs - before.atNs);
        }
        assertTrue("no audible gap: " + gap / 1e6 + " ms", gap < MS);
        return gap;
    }
}
