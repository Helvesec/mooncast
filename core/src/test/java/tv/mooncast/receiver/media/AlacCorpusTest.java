package tv.mooncast.receiver.media;

import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import org.junit.Test;

/**
 * Runs the lossless comparison over a directory of {@code signal.encoding.caf} files and the
 * {@code signal.wav} each was encoded from, too large to commit, and reports how fast the
 * packets decode. Skipped unless {@code ALAC_CORPUS} names such a directory;
 * {@code src/test/resources/alac/make-vectors.sh} builds one.
 */
public final class AlacCorpusTest {
    @Test public void everyFileDecodesToItsSource() throws Exception {
        String path = System.getenv("ALAC_CORPUS");
        assumeTrue("ALAC_CORPUS is not set", path != null && !path.isEmpty());
        assertTrue("the corpus is not an input of the test task: a change of it would not run"
                + " this test again", inputsOfTheTask().contains(normalized(new File(path))));
        File[] files = new File(path).listFiles((dir, name) -> name.endsWith(".caf"));
        assertTrue("no .caf file in " + path, files != null && files.length > 0);
        Arrays.sort(files);

        Speed all = new Speed();
        Speed airPlay = new Speed();
        for (File file : files) {
            // signal.encoding.caf was encoded from signal.wav
            String signal = file.getName().substring(0, file.getName().indexOf('.'));
            byte[] cafBytes = Files.readAllBytes(file.toPath());
            byte[] wavBytes = Files.readAllBytes(new File(path, signal + ".wav").toPath());
            AlacReference.assertLossless(file.getName(), cafBytes, wavBytes);

            AlacCafFile caf = AlacCafFile.parse(cafBytes);
            all.add(caf);
            if (caf.framesPerPacket == 352 && caf.channels == 2) airPlay.add(caf);
        }
        System.out.println("ALAC corpus: " + files.length + " files bit-exact, "
                + all + "; 352-frame stereo: " + airPlay);
    }

    /** The files the build says the test task has as inputs, beside the classes it runs. */
    private static List<Path> inputsOfTheTask() {
        String said = System.getProperty("mooncast.inputs", "");
        List<Path> inputs = new ArrayList<>();
        for (String input : said.split(File.pathSeparator)) {
            if (!input.isEmpty()) inputs.add(normalized(new File(input)));
        }
        return inputs;
    }

    private static Path normalized(File file) {
        return file.getAbsoluteFile().toPath().normalize();
    }

    /** Decoding time against the duration of the audio decoded. */
    private static final class Speed {
        private double audioSeconds;
        private long decodeNanos;
        private long packets;

        /** Times the faster of two passes; the comparison before it warmed the code up. */
        void add(AlacCafFile caf) throws AlacException {
            AlacDecoder decoder = new AlacDecoder(AlacDecoder.fromMagicCookie(caf.cookie));
            short[] pcm = new short[caf.framesPerPacket * caf.channels];
            long best = Long.MAX_VALUE;
            long frames = 0;
            for (int pass = 0; pass < 2; pass++) {
                frames = 0;
                long start = System.nanoTime();
                for (byte[] packet : caf.packets) {
                    frames += decoder.decode(packet, 0, packet.length, pcm);
                }
                best = Math.min(best, System.nanoTime() - start);
            }
            audioSeconds += frames / caf.sampleRate;
            decodeNanos += best;
            packets += caf.packets.size();
        }

        @Override public String toString() {
            return String.format(Locale.ROOT, "%.0f s of audio in %.2f s, %.0f times real"
                    + " time, %.1f us per packet", audioSeconds, decodeNanos / 1e9,
                    audioSeconds / (decodeNanos / 1e9), decodeNanos / 1e3 / packets);
        }
    }
}
