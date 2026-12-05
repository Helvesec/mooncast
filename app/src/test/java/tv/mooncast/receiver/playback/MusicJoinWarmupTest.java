package tv.mooncast.receiver.playback;

import static org.junit.Assert.*;
import java.lang.reflect.Field;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Test;
import tv.mooncast.receiver.airplay.AudioFormat;

public class MusicJoinWarmupTest {
    @Test public void theWorkerWarmsTheFitBeforeDecodingItsFirstRealPreparation() throws Exception {
        MusicJoinPreparation.startWorker();
        Field workerField = MusicJoinPreparation.class.getDeclaredField("WORKER");
        workerField.setAccessible(true);
        Object worker = workerField.get(null);
        AtomicInteger countAtDecode = new AtomicInteger(-1);
        MusicJoinTestInput input = new MusicJoinTestInput();
        AudioPlayer.Devices devices = new AudioPlayer.Devices() {
            @Override public AudioDecoder decoder(AudioFormat format) {
                try { countAtDecode.set((int) MusicJoinTestInput.field(worker, "warmups")); }
                catch (NoSuchFieldException absent) { countAtDecode.set(0); }
                catch (ReflectiveOperationException error) { throw new AssertionError(error); }
                return new PcmDecoder();
            }
        };
        MusicJoinPreparation first = new MusicJoinPreparation(MusicJoinTestInput.FORMAT, devices,
                input.pieces(44100 * 400 / 1000), 44100 * 280 / 1000, true);
        first.awaitForTest();
        assertEquals("warm-up precedes real preview decoding", 1, countAtDecode.get());
        input.complete();
        assertEquals("the worker warms once", 1, MusicJoinTestInput.field(worker, "warmups"));
    }
}
