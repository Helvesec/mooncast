package tv.mooncast.receiver.playback;

import static org.junit.Assert.*;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.airplay.AudioFormat;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.airplay.SenderClock;

public class MusicJoinAllocationTest {
    private static volatile Object retained;

    @Test public void openingAacPlaybackDoesNotAllocatePauseObservationBuffers() throws Exception {
        for (AudioFormat.Codec codec : new AudioFormat.Codec[] {
                AudioFormat.Codec.AAC_LC, AudioFormat.Codec.AAC_ELD}) {
            AudioFormat format = new AudioFormat(codec, 44100, 2, 1024);
            SimulatedOutput.Clock time = new SimulatedOutput.Clock();
            SimulatedOutput output = new SimulatedOutput(time);
            SenderClock clock = new SenderClock();
            clock.onExchange(time.now, time.now, time.now, time.now);
            for (int i = 0; i < 4; i++) retained = open(format, time, output, clock);
            AllocationCounter counter = new AllocationCounter();
            for (int i = 0; i < 32; i++) counter.bytes();
            long measured = counter.bytes();
            long overhead = counter.bytes() - measured;
            long before = counter.bytes();
            retained = open(format, time, output, clock);
            long bytes = counter.bytes() - before - overhead;
            System.out.println("AAC playback construction " + codec + ": " + bytes + " bytes");
            // Stream state, a 10 ms silence block, one silent packet and the 5 ms join
            // ramp fit well below 64 KiB. Resume-only PCM histories do not belong here.
            assertTrue("AAC playback allocated " + bytes + " bytes", bytes < 64 * 1024);
        }
    }

    @Test public void holdableStreamsReserveOnceAtThePauseWithFrameSizedSilenceFlags() throws Exception {
        for (AudioFormat.Codec codec : new AudioFormat.Codec[] {
                AudioFormat.Codec.ALAC, AudioFormat.Codec.PCM}) {
            SimulatedOutput.Clock time = new SimulatedOutput.Clock();
            SenderClock clock = new SenderClock();
            AudioPlayback playback = open(new AudioFormat(codec, 44100, 2, 352), time,
                    new SimulatedOutput(time), clock);
            Object feed = MusicJoinTestInput.field(playback, "feed");
            assertNull(MusicJoinTestInput.field(feed, "joinLog"));
            assertNull(MusicJoinTestInput.field(feed, "corrected"));
            playback.reserveHeldDiagnostic(List.of(new SoundPiece(0, 2048, new short[4096], 0, 0)));
            Object log = MusicJoinTestInput.field(feed, "joinLog");
            short[] scratch = (short[]) MusicJoinTestInput.field(feed, "corrected");
            assertNotNull(log);
            assertEquals("reserve the largest known packet", 4096, scratch.length);
            for (Object observation : (Object[]) MusicJoinTestInput.field(log, "observations")) {
                boolean[] flags = (boolean[]) MusicJoinTestInput.field(observation, "beforeSilence");
                assertEquals("one silence flag per frame, independent of stereo", 44100 * 800 / 1000,
                        flags.length);
            }
            playback.reserveHeldDiagnostic(List.of(new SoundPiece(0, 44100, null, 0, 0)));
            assertSame(log, MusicJoinTestInput.field(feed, "joinLog"));
            assertSame("later larger packets reuse bounded slices", scratch,
                    MusicJoinTestInput.field(feed, "corrected"));
        }
    }

    @Test public void largerPcmPacketsReuseTheBufferWithoutChangingSamplesOrDates() throws Exception {
        MusicJoinTestInput input = new MusicJoinTestInput();
        for (int capacity : new int[] {4410, 1003}) {
            MusicJoinDecisionLogTest.Fixture unsliced = new MusicJoinDecisionLogTest.Fixture();
            Object referenceFeed = MusicJoinTestInput.field(unsliced.playback, "feed");
            MusicJoinTestInput.field(referenceFeed, "corrected", new short[input.pcm.length]);
            unsliced.output.capacityFrames = capacity;
            largePackets(unsliced, input);
            MusicJoinDecisionLogTest.Fixture sliced = new MusicJoinDecisionLogTest.Fixture();
            Object feed = MusicJoinTestInput.field(sliced.playback, "feed");
            Object scratch = MusicJoinTestInput.field(feed, "corrected");
            sliced.output.capacityFrames = capacity;
            largePackets(sliced, input);
            assertSame(scratch, MusicJoinTestInput.field(feed, "corrected"));
            assertEquals(unsliced.output.heard.size(), sliced.output.heard.size());
            for (int i = 0; i < unsliced.output.heard.size(); i++) {
                SimulatedOutput.Heard a = unsliced.output.heard.get(i), b = sliced.output.heard.get(i);
                assertEquals("left sample " + i, a.left, b.left);
                assertEquals("right sample " + i, a.right, b.right);
                assertEquals("presentation date " + i, a.atNs, b.atNs);
            }
        }
    }

    private static void largePackets(MusicJoinDecisionLogTest.Fixture f, MusicJoinTestInput input)
            throws Exception {
        f.playback.prepareJoin(input.complete());
        long due = f.time.now + 100_000_000L;
        int join = MusicJoinTestInput.JOIN;
        f.playback.play(new SoundPiece(0, join, Arrays.copyOf(input.pcm, join * 2),
                due, f.time.now).heldAt(0, due));
        f.playback.play(new SoundPiece(join, input.pcm.length / 2 - join,
                Arrays.copyOfRange(input.pcm, join * 2, input.pcm.length),
                due + 1_000_000_000L, f.time.now).atResumeJoin());
        assertEquals("the partial output writes keep the sink fed", 0, f.output.underruns());
        f.time.pass(300_000_000L);
        f.output.advance();
    }

    private static AudioPlayback open(AudioFormat format, SimulatedOutput.Clock time,
            SimulatedOutput output, SenderClock clock) {
        return new AudioPlayback(format, clock, new PlaybackDelay(), new PlaybackStats(false),
                ReceiverLog.NONE, new PcmDecoder(), output, () -> time.now, () -> false);
    }

    private static final class AllocationCounter {
        final Object bean;
        final Method method;
        final Object[] arguments = {Thread.currentThread().getId()};

        AllocationCounter() throws Exception {
            bean = Class.forName("java.lang.management.ManagementFactory")
                    .getMethod("getThreadMXBean").invoke(null);
            Class<?> type = Class.forName("com.sun.management.ThreadMXBean");
            type.getMethod("setThreadAllocatedMemoryEnabled", boolean.class).invoke(bean, true);
            method = type.getMethod("getThreadAllocatedBytes", long.class);
        }

        long bytes() throws Exception { return (Long) method.invoke(bean, arguments); }
    }
}
