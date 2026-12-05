package tv.mooncast.receiver.playback;

import static org.junit.Assert.*;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Test;
import tv.mooncast.receiver.airplay.AudioFormat;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.airplay.SenderClock;

public class MusicJoinPreparationTest {
    private static final int RATE = 44100;
    private static final int JOIN = RATE;
    private static final int FRAME = 352;
    private static final AudioFormat FORMAT = new AudioFormat(AudioFormat.Codec.PCM, RATE, 2, FRAME);

    @Test public void previewsQueuedPacketsOnWorkerWithoutConsumingThem() throws Exception {
        short[] pcm = MusicJoinGainFixtures.pcm(MusicJoinGainTest.analytical(180, 2), 1, false);
        Preview preview = new Preview(pcm, 280, true);
        int packets = preview.queue.size();
        preview.prepare();
        assertEquals(packets, preview.queue.size());
        assertTrue(preview.decodes.get() > 0);
        assertTrue(preview.decodeThreads.toString(), preview.decodeThreads.stream()
                .allMatch(name -> name.equals("music-join-preparation")));
        long releaseDeadline = System.nanoTime() + 1_000_000_000L;
        while (preview.releases.get() == 0 && System.nanoTime() < releaseDeadline) Thread.sleep(1);
        assertEquals(1, preview.releases.get());
        short[] scratch = new short[FRAME * 2];
        long at = JOIN - RATE / 10;
        short[] corrected = preview.preparation.copy(pcm, (int) at * 2, scratch.length, at, scratch);
        assertSame(scratch, corrected);
        assertFalse(Arrays.equals(Arrays.copyOfRange(pcm, (int) at * 2, (int) at * 2 + scratch.length), corrected));
        assertTrue(preview.preparation.summary(), preview.preparation.summary().contains("gain correction applied"));
    }

    @Test public void firstDecisionAndEveryGainCopyAllocateNothingOnTheAudioThread() throws Exception {
        short[] pcm = MusicJoinGainFixtures.pcm(MusicJoinGainTest.analytical(180, 2), 1, false);
        short[] scratch = new short[FRAME * 2];
        for (int i = 0; i < 8; i++) {
            Preview warm = new Preview(pcm, 280, true);
            warm.prepare();
            copyJoin(warm.preparation, pcm, scratch);
        }
        AllocationCounter counter = new AllocationCounter(Thread.currentThread().getId());
        for (int i = 0; i < 32; i++) counter.bytes();
        long measured = counter.bytes();
        long overhead = counter.bytes() - measured;
        for (int i = 0; i < 8; i++) {
            Preview preview = new Preview(pcm, 280, true);
            preview.prepare();
            long before = counter.bytes();
            long begin = System.nanoTime();
            copyJoin(preview.preparation, pcm, scratch);
            long elapsed = System.nanoTime() - begin;
            long allocated = counter.bytes() - before - overhead;
            assertEquals("first gain decision and complete pair copies", 0, allocated);
            System.out.println("Music gain producer: allocated=" + allocated + " bytes, elapsed=" + elapsed + " ns");
        }
    }

    private static void copyJoin(MusicJoinPreparation preparation, short[] pcm, short[] scratch) {
        int end = JOIN + RATE * 400 / 1000;
        for (int at = JOIN - RATE * 280 / 1000; at < end; at += FRAME) {
            int count = Math.min(FRAME, end - at) * 2;
            preparation.copy(pcm, at * 2, count, at, scratch);
            preparation.summary();
        }
    }

    @Test public void missedDeadlineKeepsTheEntirePairOriginalEvenIfPacketsArriveLater() throws Exception {
        short[] pcm = MusicJoinGainFixtures.pcm(MusicJoinGainTest.analytical(180, 2), 1, false);
        Preview preview = new Preview(pcm, 280, true);
        short[] scratch = new short[FRAME * 2];
        long at = JOIN - RATE * 280 / 1000;
        assertNull(preview.preparation.copy(pcm, (int) at * 2, scratch.length, at, scratch));
        preview.prepare();
        assertNull(preview.preparation.copy(pcm, JOIN * 2, scratch.length, JOIN, scratch));
        assertTrue(preview.preparation.summary(), preview.preparation.summary().contains("incomplete before first held-tail write"));
        assertArrayEquals(pcm, preview.original);
    }

    @Test public void twentyTruncatedEnvelopeWitnessesAndNinetySixRampsKeepOutputDatesSilenceAndUnderruns() throws Exception {
        for (int fixture = 0; fixture < 5; fixture++) for (int kind = 0; kind < 4; kind++) {
            compare(MusicJoinGainFixtures.pcm(MusicJoinGainFixtures.envelope(fixture), kind, false),
                    MusicJoinGainFixtures.REF[fixture], 280, true, true,
                    "truncated" + MusicJoinGainFixtures.IDS[fixture] + "_" + new String[] {"drums", "piano", "pop", "pad"}[kind]);
        }
        for (int duration = 120; duration <= 260; duration += 20) for (int shape = 0; shape < 3; shape++) {
            for (int kind = 0; kind < 4; kind++) compare(MusicJoinGainFixtures.pcm(
                    MusicJoinGainTest.analytical(duration, shape), kind, false), -20, 280, true, true);
        }
    }

    @Test public void outsideSignatureAndMusicalWitnessesKeepPcmAndDatesBitIdentical() throws Exception {
        short[] fades = MusicJoinGainFixtures.pcm(MusicJoinGainTest.analytical(180, 2), 1, false);
        compare(fades, -20, 280, false, false);
        for (int tail : new int[] {40, 45, 50, 55, 401}) compare(fades, -20, tail, true, false);
        for (String witness : new String[] {"none", "soft", "attack", "crescendo"}) {
            double[] bins = new double[80];
            Arrays.fill(bins, -20);
            if (witness.equals("soft")) for (int i = 0; i < 8; i++) bins[50 + i] = -44 + 24 * (i + .5) / 8;
            if (witness.equals("attack")) bins[50] = -44;
            if (witness.equals("crescendo")) for (int i = 0; i < 30; i++) bins[50 + i] = -44 + 24 * (i + .5) / 30;
            compare(MusicJoinGainFixtures.pcm(bins, 1, false), -20, 280, true, false);
        }
    }

    @Test public void diagnosticReportsTheCorrectedSamplesActuallyAcceptedByTheOutput() throws Exception {
        short[] pcm = MusicJoinGainFixtures.pcm(MusicJoinGainFixtures.envelope(0), 0, false);
        Preview preview = new Preview(pcm, 280, true);
        preview.prepare();
        Run run = play(pcm, preview.preparation);
        String line = run.logs.stream().filter(value -> value.startsWith("Music join:")).findFirst().orElseThrow();
        assertTrue(line, line.contains("gain correction applied"));
        assertTrue(line, line.contains("held ramp start") && line.contains("new ramp start") && line.contains("maximum gain"));
        assertTrue(line, line.contains("silence written 0.000 ms"));
        int begin = line.indexOf("held [") + 6;
        int end = line.indexOf(']', begin);
        String[] held = line.substring(begin, end).split(" ");
        begin = line.indexOf("new [") + 5;
        end = line.indexOf(']', begin);
        String[] fresh = line.substring(begin, end).split(" ");
        assertEquals(40, held.length);
        assertEquals(20, fresh.length);
        for (int i = 0; i < held.length; i++) assertEquals(level(run.output, JOIN - RATE * 4 / 5 + i * RATE / 50), Double.parseDouble(held[i]), .051);
        for (int i = 0; i < fresh.length; i++) assertEquals(level(run.output, JOIN + i * RATE / 50), Double.parseDouble(fresh[i]), .051);
    }

    private static void compare(short[] pcm, double reference, int tail, boolean accepted, boolean changes) throws Exception {
        compare(pcm, reference, tail, accepted, changes, "");
    }

    private static void compare(short[] pcm, double reference, int tail, boolean accepted, boolean changes, String name) throws Exception {
        Preview preview = new Preview(pcm, tail, accepted);
        preview.prepare();
        Run before = play(pcm, null);
        Run after = play(pcm, preview.preparation);
        assertEquals(pcm.length / 2, before.output.heard.size());
        assertEquals(before.output.heard.size(), after.output.heard.size());
        assertEquals(0, before.underruns);
        assertEquals(0, after.underruns);
        assertEquals(0, before.silenceDuring);
        assertEquals(0, after.silenceDuring);
        boolean changed = false;
        for (int i = 0; i < before.output.heard.size(); i++) {
            SimulatedOutput.Heard a = before.output.heard.get(i), b = after.output.heard.get(i);
            assertEquals("every sample date", a.atNs, b.atNs);
            if (a.left != b.left || a.right != b.right) changed = true;
            if (!changes) { assertEquals(a.left, b.left); assertEquals(a.right, b.right); }
        }
        assertEquals(changes, changed);
        if (!name.isEmpty()) {
            System.out.printf(Locale.ROOT, "{\"case\":\"%s\",\"reference_dbfs\":%.1f,\"before_20ms\":%s,\"after_20ms\":%s,\"resume_ms\":%.6f,\"delay_added_ms\":0,\"silence_frames_after_initial_start\":0,\"initial_start_silence_frames\":%d,\"underruns_during_feed\":0}%n",
                    name, reference, levels(before.output), levels(after.output),
                    (after.output.heard.get(0).atNs - 5_000_000_000_000L) / 1e6, after.output.silentFramesWritten);
        }
        if (changes) for (int from = JOIN - RATE / 5; from < JOIN + RATE / 5; from += RATE / 50) {
            double level = level(after.output, from);
            assertTrue(level + " below reference " + reference, level >= reference - 6);
            assertTrue(level + " above reference " + reference, level <= reference + 3);
        }
    }

    private static List<Double> levels(SimulatedOutput output) {
        List<Double> values = new ArrayList<>();
        for (int from = JOIN - RATE / 5; from < JOIN + RATE / 5; from += RATE / 50) {
            values.add(Math.rint(level(output, from) * 1000) / 1000);
        }
        return values;
    }

    private static double level(SimulatedOutput output, int from) {
        int bin = RATE / 50;
        double energy = 0;
        for (int i = from; i < from + bin; i++) {
            SimulatedOutput.Heard value = output.heard.get(i);
            energy += (double) value.left * value.left + (double) value.right * value.right;
        }
        return 10 * Math.log10(energy / (2 * bin * 1073741824.0));
    }

    private static Run play(short[] pcm, MusicJoinPreparation preparation) throws Exception {
        SimulatedOutput.Clock time = new SimulatedOutput.Clock();
        SimulatedOutput output = new SimulatedOutput(time);
        SenderClock clock = new SenderClock();
        clock.onExchange(time.now, time.now, time.now, time.now);
        List<String> logs = Collections.synchronizedList(new ArrayList<>());
        ReceiverLog log = new ReceiverLog() {
            @Override public void info(String value) { logs.add(value); }
            @Override public void warn(String value, Throwable cause) { throw new AssertionError(value, cause); }
        };
        AudioPlayback playback = new AudioPlayback(FORMAT, clock, new PlaybackDelay(),
                new PlaybackStats(false), log, new PcmDecoder(), output, () -> time.now, () -> false);
        playback.reserveHeldDiagnostic(List.of());
        playback.prepareJoin(preparation);
        long firstDue = time.now + 100_000_000L;
        int initialSilence = 0;
        for (int at = 0; at < pcm.length / 2;) {
            int frames = Math.min(FRAME, pcm.length / 2 - at);
            if (at < JOIN) frames = Math.min(frames, JOIN - at);
            long due = firstDue + at * 1_000_000_000L / RATE;
            SoundPiece piece = new SoundPiece(at, frames, Arrays.copyOfRange(pcm, at * 2,
                    (at + frames) * 2), due, firstDue - 100_000_000L);
            if (at < JOIN) piece = piece.heldAt(at, due);
            else if (at == JOIN) piece = piece.atResumeJoin();
            playback.play(piece);
            if (at == 0) initialSilence = output.silentFramesWritten;
            at += frames;
        }
        int underruns = output.underruns();
        time.now += 300_000_000L;
        output.advance();
        playback.closeDiagnostic();
        MusicJoinLog.awaitAllForTest(log);
        return new Run(output, underruns, output.silentFramesWritten - initialSilence, logs);
    }

    private record Run(SimulatedOutput output, int underruns, int silenceDuring, List<String> logs) {}

    private static final class AllocationCounter {
        final Object bean;
        final Method method;
        final Object[] arguments;

        AllocationCounter(long threadId) throws Exception {
            bean = Class.forName("java.lang.management.ManagementFactory").getMethod("getThreadMXBean").invoke(null);
            Class<?> type = Class.forName("com.sun.management.ThreadMXBean");
            assertEquals(true, type.getMethod("isThreadAllocatedMemorySupported").invoke(bean));
            type.getMethod("setThreadAllocatedMemoryEnabled", boolean.class).invoke(bean, true);
            method = type.getMethod("getThreadAllocatedBytes", long.class);
            arguments = new Object[] {threadId};
        }

        long bytes() throws Exception { return (Long) method.invoke(bean, arguments); }
    }

    private static final class Preview {
        final short[] original;
        final AudioQueue<AudioPlayer.Arrival> queue = new AudioQueue<>(FORMAT);
        final AtomicInteger decodes = new AtomicInteger();
        final AtomicInteger releases = new AtomicInteger();
        final List<String> decodeThreads = Collections.synchronizedList(new ArrayList<>());
        final MusicJoinPreparation preparation;

        Preview(short[] pcm, int tailMs, boolean accepted) {
            original = pcm.clone();
            List<SoundPiece> pieces = new ArrayList<>();
            pieces.add(new SoundPiece(0, JOIN, Arrays.copyOf(pcm, JOIN * 2), 0, 0).heldAt(0, 0));
            pieces.add(new SoundPiece(JOIN, FRAME,
                    Arrays.copyOfRange(pcm, JOIN * 2, (JOIN + FRAME) * 2), 0, 0).atResumeJoin());
            for (int at = JOIN + FRAME; at < pcm.length / 2;) {
                int frames = Math.min(FRAME, pcm.length / 2 - at);
                byte[] bytes = new byte[frames * 4];
                for (int f = 0; f < frames; f++) SimulatedOutput.sample(bytes, f, pcm[(at + f) * 2], pcm[(at + f) * 2 + 1]);
                queue.add(new AudioPlayer.Arrival(SentFrames.frame(bytes, at, 0), 0));
                at += frames;
            }
            AudioPlayer.Devices devices = new AudioPlayer.Devices() {
                @Override public AudioDecoder decoder(AudioFormat format) {
                    return new AudioDecoder() {
                        final PcmDecoder decoder = new PcmDecoder();
                        @Override public void decode(byte[] bytes, long tag, Output output) {
                            decodes.incrementAndGet();
                            decodeThreads.add(Thread.currentThread().getName());
                            decoder.decode(bytes, tag, output);
                        }
                        @Override public void reset() { decoder.reset(); }
                        @Override public void release() { releases.incrementAndGet(); decoder.release(); }
                    };
                }
            };
            preparation = new MusicJoinPreparation(FORMAT, devices, pieces, RATE * tailMs / 1000, accepted);
        }

        void prepare() throws Exception {
            // This unit fixture has no AudioPlayer to publish its first snapshot.
            java.util.concurrent.locks.ReentrantLock lock = (java.util.concurrent.locks.ReentrantLock)
                    MusicJoinTestInput.field(preparation, "previewLock");
            lock.lock();
            try { preparation.preview(queue); } finally { lock.unlock(); }
            MusicJoinTestBarrier.prepare(preparation, queue);
        }
    }
}
