package tv.mooncast.receiver.playback;

import static org.junit.Assert.*;

import java.lang.reflect.Field;
import org.junit.Test;
import tv.mooncast.receiver.airplay.MusicCommand;
import tv.mooncast.receiver.airplay.SynchronizedMusicStream;

/** A reopened RTP stream releases its complete waiting prefix on the first sync packet. */
public class ReopenedMusicJoinTest {
    @Test public void firstSyncBurstPreparesTheJoinBeforeItsHeldTailIsWritten() throws Exception {
        PausedMusicRig rig = new PausedMusicRig();
        int rate = PausedMusicRig.RATE;
        long[] boundary = {Long.MAX_VALUE};
        rig.musicSample = place -> {
            double ms = (place - boundary[0]) * 1000.0 / rate;
            double db = ms < -180 || ms >= 160 ? 0
                    : ms < 0 ? -24 * (ms + 180) / 180 : -24 + 24 * ms / 160;
            return (int) Math.round(8000 * Math.sin(2 * Math.PI * 200 * place / rate + .37)
                    * Math.pow(10, db / 20));
        };
        rig.playFor(4000, true);
        boundary[0] = rig.musicHead() + rate * 260L / 1000;
        rig.ordered(MusicCommand.PAUSE);
        rig.in(260, rig::appPauses);
        rig.in(335, () -> rig.caps(false));
        rig.in(359, () -> rig.caps(true));
        rig.in(2385, rig::closeStream);
        rig.run(5000);
        MusicJoinLog.awaitAllForTest(rig.lines);
        rig.log.clear();
        rig.ordered(MusicCommand.PLAY);
        try (SynchronizedMusicStream stream = new SynchronizedMusicStream(rig.format, rig.clock,
                () -> rig.time.now, rig.sink::onAudioFrame)) {
            rig.transport = stream::frame;
            rig.openStream(3_000_000_000L, true);
            rig.caps(true);
            rig.run(900);
            assertTrue("the complete 400 ms prefix waits in the receiver", stream.received() > 100);
            assertEquals("no frame can be dated before the first sync", 0, stream.delivered());
            int waiting = stream.received();
            stream.firstSync();
            assertEquals("the first sync hands over every waiting frame at once", waiting, stream.delivered());
            rig.tellPlace();
            advanceWithPreparation(rig, 4000);
        }
        MusicJoinLog.awaitAllForTest(rig.lines);
        String line = rig.log.stream().filter(value -> value.contains("Music join:")
                && value.contains("complete")).findFirst().orElseThrow(() -> new AssertionError(rig.log));
        assertTrue(line, line.contains("gain correction applied"));
        assertTrue(line, line.contains("silence written 0.000 ms"));
        System.out.println("Reopened first-sync burst: " + line);
    }

    @SuppressWarnings("unchecked")
    private static void advanceWithPreparation(PausedMusicRig rig, int millis) throws Exception {
        Field resumeField = AudioPlayer.class.getDeclaredField("resume");
        Field queueField = AudioPlayer.class.getDeclaredField("queue");
        Field preparationField = SoundResume.class.getDeclaredField("preparation");
        resumeField.setAccessible(true);
        queueField.setAccessible(true);
        preparationField.setAccessible(true);
        MusicJoinPreparation waited = null;
        long end = rig.time.now + millis * PausedMusicRig.MS;
        while (rig.time.now < end) {
            rig.run(1);
            AudioPlayer player = rig.player();
            MusicJoinPreparation preparation = (MusicJoinPreparation) preparationField.get(resumeField.get(player));
            if (preparation != null && preparation != waited) {
                MusicJoinTestBarrier.prepare(preparation,
                        (AudioQueue<AudioPlayer.Arrival>) queueField.get(player));
                waited = preparation;
            }
        }
    }
}
