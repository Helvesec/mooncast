package tv.mooncast.receiver.playback;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import tv.mooncast.receiver.airplay.AudioFormat;

/** Deterministic decoded sides and packet snapshots for preparation lifecycle tests. */
final class MusicJoinTestInput {
    static final int RATE = 44100, JOIN = RATE, FRAME = 352;
    static final AudioFormat FORMAT = new AudioFormat(AudioFormat.Codec.PCM, RATE, 2, FRAME);
    static final AudioPlayer.Devices DEVICES = new AudioPlayer.Devices() {
        @Override public AudioDecoder decoder(AudioFormat format) { return new PcmDecoder(); }
    };
    final short[] pcm = MusicJoinGainFixtures.pcm(MusicJoinGainTest.analytical(180, 2), 1, false);

    List<SoundPiece> pieces(int prefixFrames) {
        return new ArrayList<>(List.of(
                new SoundPiece(0, JOIN, Arrays.copyOf(pcm, JOIN * 2), 0, 0).heldAt(0, 0),
                new SoundPiece(JOIN, prefixFrames,
                        Arrays.copyOfRange(pcm, JOIN * 2, (JOIN + prefixFrames) * 2), 0, 0)
                        .atResumeJoin()));
    }

    MusicJoinPreparation complete() throws InterruptedException {
        MusicJoinPreparation plan = new MusicJoinPreparation(FORMAT, DEVICES,
                pieces(RATE * 400 / 1000), RATE * 260 / 1000, true);
        plan.awaitForTest();
        return plan;
    }

    AudioPlayer.Arrival packet(int position, int source, int frames) {
        short[] samples = Arrays.copyOfRange(pcm, source * 2, (source + frames) * 2);
        byte[] bytes = new byte[samples.length * 2];
        for (int i = 0; i < samples.length; i++) {
            bytes[i * 2] = (byte) (samples[i] >> 8);
            bytes[i * 2 + 1] = (byte) samples[i];
        }
        return new AudioPlayer.Arrival(SentFrames.frame(bytes, position, 0), 0);
    }

    static Object field(Object target, String name) throws ReflectiveOperationException {
        Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(target);
    }

    static void field(Object target, String name, Object value) throws ReflectiveOperationException {
        Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }
}
