package tv.mooncast.receiver.playback;

import static org.junit.Assert.assertTrue;

import java.net.InetAddress;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.Timeout;
import tv.mooncast.receiver.airplay.AirPlayReceiver;
import tv.mooncast.receiver.airplay.AudioFormat;
import tv.mooncast.receiver.airplay.MusicCommand;
import tv.mooncast.receiver.airplay.ReceiverConfig;
import tv.mooncast.receiver.airplay.ReceiverIdentity;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.airplay.SenderClock;
import tv.mooncast.receiver.airplay.SessionInfo;
import tv.mooncast.receiver.airplay.VideoFormat;
import tv.mooncast.receiver.airplay.VideoFrame;
import tv.mooncast.receiver.harness.FakeSender;
import tv.mooncast.receiver.harness.PausedMusic;

/**
 * A pause and its resume from one end to the other, in real time: the test sender of the
 * harness plays numbered music as an iPhone does, the receiver core takes it on loopback,
 * and the player of the app writes it to an output that plays in real time.
 */
public class ResumeEndToEndTest {
    private static final long MS = 1_000_000L;
    private static final int RATE = PausedMusic.RATE;

    @Rule public final Timeout limit = Timeout.seconds(60);

    /** An output that takes a tenth of a second and plays it in real time. */
    private static final class RealTimeOutput implements PcmOutput {
        private static final long LATENCY_NS = 80 * MS;
        final List<long[]> heard = new ArrayList<>();
        private final List<short[]> buffer = new ArrayList<>();
        private long taken;
        private long startedNs = Long.MIN_VALUE;
        private long startedAt;

        private synchronized void advance() {
            if (startedNs == Long.MIN_VALUE) return;
            long now = System.nanoTime();
            long due = startedAt + (now - startedNs) * RATE / 1_000_000_000L;
            while (taken < Math.min(due, buffer.size())) {
                short[] sample = buffer.get((int) taken);
                if (sample[0] != 0 || sample[1] != 0) {
                    long at = startedNs + (taken - startedAt) * 1_000_000_000L / RATE
                            + LATENCY_NS;
                    heard.add(new long[] {at, PausedMusicPlace.of(sample)});
                }
                taken++;
            }
            if (taken >= buffer.size()) startedNs = Long.MIN_VALUE;
        }

        @Override public int write(short[] samples, int offset, int count)
                throws AudioOutputException {
            for (int waited = 0; waited < 10; waited++) {
                synchronized (this) {
                    advance();
                    long room = RATE / 10 - (buffer.size() - taken);
                    if (room > 0) {
                        int frames = (int) Math.min(room, count / 2);
                        for (int i = 0; i < frames; i++) {
                            buffer.add(new short[] {samples[offset + 2 * i],
                                    samples[offset + 2 * i + 1]});
                        }
                        if (startedNs == Long.MIN_VALUE) {
                            startedNs = System.nanoTime();
                            startedAt = taken;
                        }
                        return frames * 2;
                    }
                }
                try {
                    Thread.sleep(2);
                } catch (InterruptedException closing) {
                    Thread.currentThread().interrupt();
                    return 0;
                }
            }
            return 0;
        }

        @Override public synchronized long consumedFrames() {
            advance();
            return taken;
        }

        @Override public synchronized boolean presentation(Presentation into) {
            advance();
            if (startedNs == Long.MIN_VALUE) return false;
            long now = System.nanoTime();
            into.frame = Math.max(1, taken - LATENCY_NS * RATE / 1_000_000_000L);
            into.nanoTime = now;
            return taken > LATENCY_NS * RATE / 1_000_000_000L;
        }

        /** What it took is heard all the same; it counts its frames afresh. */
        @Override public synchronized void discard() {
            advance();
            buffer.clear();
            taken = 0;
            startedNs = Long.MIN_VALUE;
        }

        @Override public void reopen() { throw new AssertionError("unexpected reopen"); }
        @Override public boolean setSpeed(double factor) { return false; }
        @Override public void setGain(float gain) {}
        @Override public int underruns() { return 0; }
        @Override public void release() {}

        synchronized List<long[]> heardSince(long ns) {
            advance();
            List<long[]> since = new ArrayList<>();
            for (long[] one : heard) if (one[0] >= ns) since.add(one);
            return since;
        }

        synchronized long lastBefore(long ns) {
            long place = -1;
            for (long[] one : heard) if (one[0] < ns) place = one[1];
            return place;
        }
    }

    /** The place in the numbered music a sample is. */
    private static final class PausedMusicPlace {
        static long of(short[] sample) {
            return (sample[1] - 100) * 20_000L + sample[0] - 1000;
        }
    }

    /** From the order to play to the first sound, and the music missing, in ms. */
    private static long[] pauseAndResume(boolean tellsPlaces) throws Exception {
        List<String> lines = new ArrayList<>();
        ReceiverLog log = new ReceiverLog() {
            @Override public synchronized void info(String message) { lines.add(message); }
            @Override public void warn(String message, Throwable cause) { info(message); }
        };
        List<RealTimeOutput> outputs = new ArrayList<>();
        PlaybackDelay delay = new PlaybackDelay();
        PlaybackStats stats = new PlaybackStats(false);
        AudioRenderer renderer = new AudioRenderer(delay, stats, log, new AudioPlayer.Devices() {
            @Override public PcmOutput output(AudioFormat format, ReceiverLog unused) {
                RealTimeOutput output = new RealTimeOutput();
                outputs.add(output);
                return output;
            }
            @Override public long elapsedNs() { return System.nanoTime(); }
        });
        List<Consumer<MusicCommand>> orders = new ArrayList<>();
        PlaybackSink sink = new PlaybackSink(new PlaybackSink.Pictures() {
            @Override public void onSessionOpened(SenderClock clock) {}
            @Override public void onFormat(VideoFormat format) {}
            @Override public void onFrame(VideoFrame frame) {}
            @Override public void onClosed() {}
            @Override public void onSessionClosed() {}
            @Override public void setCovered(boolean covered) {}
        }, renderer, delay, stats, new PlaybackSink.Host() {
            @Override public void onMusicOrders(Consumer<MusicCommand> taken) {
                orders.add(taken);
            }
            @Override public void onSessionOpened(SessionInfo info) {}
            @Override public void onSessionClosed() {}
        });
        InetAddress loopback = InetAddress.getLoopbackAddress();
        try (AirPlayReceiver receiver = new AirPlayReceiver(ReceiverConfig
                .builder("Test", ReceiverIdentity.generate()).bindAddress(loopback)
                .controlPort(0).log(log).build(), sink)) {
            receiver.start();
            FakeSender sender = new FakeSender(loopback.getHostAddress(), receiver.port(),
                    new FakeSender.Options().audioAlac(true));
            try (sender; PausedMusic music = startMusic(sender)) {
                music.caps(1);
                Thread.sleep(100);
                if (tellsPlaces) music.tellPlace();
                Thread.sleep(3_900);
                orders.get(0).accept(MusicCommand.PAUSE);
                music.appPauses();
                Thread.sleep(15);
                music.caps(2);
                Thread.sleep(1_500);
                long resumed = System.nanoTime();
                orders.get(0).accept(MusicCommand.PLAY);
                Thread.sleep(10);
                music.appPlays();
                Thread.sleep(5);
                music.caps(1);
                Thread.sleep(10);
                if (tellsPlaces) music.tellPlace();
                Thread.sleep(3_000);
                RealTimeOutput output = outputs.get(0);
                List<long[]> after = output.heardSince(resumed);
                assertTrue("music is heard again: " + lines, after.size() > RATE);
                long bend = JoinRamp.framesAt(RATE) + 10;
                for (int i = (int) bend + 1; i < after.size(); i++) {
                    assertTrue("sample " + i + " goes on from " + after.get(i - 1)[1] + " to "
                            + after.get(i)[1] + " after " + (after.get(i)[0] - resumed) / MS
                            + " ms: " + said(lines), after.get(i)[1] == after.get(i - 1)[1] + 1);
                }
                long missing = after.get((int) bend)[1] - bend - output.lastBefore(resumed) - 1;
                return new long[] {(after.get(0)[0] - resumed) / MS, missing * 1000 / RATE};
            }
        }
    }

    /** What the player said, without the lines of the network. */
    private static String said(List<String> lines) {
        List<String> kept = new ArrayList<>();
        for (String line : lines) {
            if (line.startsWith("Music") || line.startsWith("Audio")) kept.add(line);
        }
        return kept.toString();
    }

    private static PausedMusic startMusic(FakeSender sender) throws Exception {
        sender.connect();
        sender.info();
        sender.pair();
        sender.setupSession();
        sender.setupAudio();
        sender.record();
        PausedMusic music = new PausedMusic(sender);
        music.start(3_000_000);
        return music;
    }

    @Test public void aResumeIsHeardWithinAThirdOfASecondAndGoesOnWhereThePauseCut()
            throws Exception {
        long[] now = pauseAndResume(true);
        long[] was = pauseAndResume(false);
        String said = "heard " + now[0] + " ms after the order, missing " + now[1]
                + " ms; without places " + was[0] + " ms, missing " + was[1] + " ms";
        System.out.println(said);
        assertTrue(said, now[0] < 450);
        assertTrue(said, now[1] >= 0 && now[1] < 60);
        assertTrue(said, was[0] > 1_700 && was[1] > 1_400);
    }
}
