package tv.mooncast.receiver;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Random;

/**
 * Feeds a reader of what a sender sends with inputs made at random, and holds it to its
 * word: an input is read, or refused by the one exception the reader says it refuses
 * with. Anything else that comes out of it, a {@link RuntimeException} or an error as well
 * as a reading that does not end, fails the trial, and the failure says which seed and
 * which input, so that it is read again alone.
 *
 * <p>The seeds are fixed and the inputs follow from them and from nothing else: a trial
 * run twice feeds the same inputs in the same order. The short set runs with the ordinary
 * suite. The long set, the same seeds and others with many more inputs each, is asked for
 * by a property:
 *
 * <pre>./gradlew :core:test --tests '*RandomInputsTest' -PrandomInputs=long</pre>
 */
public final class RandomInputs {
    /** One reading of an input by what is tried. */
    public interface Reader {
        void read(byte[] input) throws Exception;
    }

    /** What makes one input from a source of random numbers; see {@link #from}. */
    public interface Maker {
        byte[] make(Random random);
    }

    /** True when the long set was asked for. */
    public static final boolean LONG = "long".equals(System.getProperty("mooncast.randomInputs"));

    /** The seeds of the short set, which the long set starts with. */
    private static final long[] SEEDS = {20261115L, 20261116L, 0x5eedL};
    /** How many seeds the long set has, and how many times the inputs of the short one for each. */
    private static final int LONG_SEEDS = 12;
    private static final int LONG_TIMES = 20;
    /** How long one input may take before the trial says that its reading does not end. */
    private static final long STALLED_MS = 30_000;

    private RandomInputs() {}

    /** The seeds of the set that runs: those of the short one, then others for the long. */
    public static long[] seeds() {
        if (!LONG) return SEEDS.clone();
        long[] seeds = new long[LONG_SEEDS];
        for (int i = 0; i < seeds.length; i++) {
            seeds[i] = i < SEEDS.length ? SEEDS[i] : 1_000_003L * i + 17;
        }
        return seeds;
    }

    /**
     * Feeds {@code reader} with {@code inputs} inputs for each seed of the short set, and
     * many more for the long one, each made by {@code maker}. {@code refusal} is the
     * exception the reader refuses an input with; null for a reader that refuses with none.
     *
     * @return what was fed, for a trial that says how much it was
     * @throws AssertionError when an input brought out anything else, or was not read to
     *     an end; its message names the seed and the input
     */
    public static Fed feed(String what, int inputs, Maker maker,
            Class<? extends Exception> refusal, Reader reader) throws InterruptedException {
        Feeding feeding = new Feeding(what, LONG ? inputs * LONG_TIMES : inputs, maker, refusal,
                reader);
        Thread thread = new Thread(feeding, "random-inputs");
        thread.setDaemon(true);
        long start = System.nanoTime();
        thread.start();
        // The one that waits tells an input that is not read to its end from a long trial.
        long lastStep = -1;
        long sinceNs = System.nanoTime();
        while (thread.isAlive()) {
            thread.join(100);
            long step = feeding.step;
            if (step != lastStep) {
                lastStep = step;
                sinceNs = System.nanoTime();
            } else if (thread.isAlive()
                    && System.nanoTime() - sinceNs > STALLED_MS * 1_000_000L) {
                AssertionError stalled = new AssertionError(feeding.where()
                        + " is not read to an end after " + STALLED_MS + " ms");
                stalled.setStackTrace(thread.getStackTrace());
                throw stalled;
            }
        }
        if (feeding.failure != null) throw feeding.failure;
        Fed fed = new Fed(what, feeding.fed, feeding.refused,
                (System.nanoTime() - start) / 1_000_000L);
        System.out.println(fed);
        return fed;
    }

    /** How much one trial fed its reader. */
    public static final class Fed {
        public final String what;
        public final long inputs;
        public final long refused;
        public final long millis;

        Fed(String what, long inputs, long refused, long millis) {
            this.what = what;
            this.inputs = inputs;
            this.refused = refused;
            this.millis = millis;
        }

        @Override public String toString() {
            return "Random inputs, " + (LONG ? "long" : "short") + " set, " + what + ": "
                    + inputs + " inputs from " + seeds().length + " seeds, " + refused
                    + " refused as the reader says, " + (inputs - refused) + " read, in "
                    + millis + " ms";
        }
    }

    private static final class Feeding implements Runnable {
        private final String what;
        private final int inputsPerSeed;
        private final Maker maker;
        private final Class<? extends Exception> refusal;
        private final Reader reader;
        /** Moves with every input: what the waiting thread watches. */
        volatile long step;
        private volatile long seed;
        private volatile int index;
        private volatile byte[] input;
        volatile AssertionError failure;
        long fed;
        long refused;

        Feeding(String what, int inputsPerSeed, Maker maker, Class<? extends Exception> refusal,
                Reader reader) {
            this.what = what;
            this.inputsPerSeed = inputsPerSeed;
            this.maker = maker;
            this.refusal = refusal;
            this.reader = reader;
        }

        @Override public void run() {
            for (long next : seeds()) {
                seed = next;
                Random random = new Random(next);
                for (index = 0; index < inputsPerSeed; index++) {
                    input = maker.make(random);
                    step++;
                    try {
                        reader.read(input);
                    } catch (Throwable thrown) {
                        if (refusal != null && refusal.isInstance(thrown)) {
                            refused++;
                        } else {
                            failure = new AssertionError(where() + " brought out " + thrown
                                    + (refusal == null ? ", where nothing is thrown"
                                            : ", which is not " + refusal.getSimpleName()),
                                    thrown);
                            return;
                        }
                    }
                    fed++;
                }
            }
        }

        /** The input being read, as the message of a failure names it. */
        String where() {
            byte[] bytes = input;
            StringBuilder hex = new StringBuilder();
            for (int i = 0; i < Math.min(bytes.length, 256); i++) {
                hex.append(String.format("%02x", bytes[i]));
            }
            return what + ": seed " + seed + ", input " + index + " (" + bytes.length
                    + " bytes: " + hex + (bytes.length > 256 ? "..." : "") + ")";
        }
    }

    /**
     * Inputs made from {@code samples}, which the reader takes: most are a sample damaged
     * in a few places, some are two samples joined, some are bytes at random. A reader
     * refuses bytes at random at their first byte, and what is nearly an input goes
     * further into it.
     */
    public static Maker from(byte[]... samples) {
        return random -> {
            int kind = random.nextInt(10);
            if (kind == 0) return bytes(random, random.nextInt(4) == 0 ? 2048 : 96);
            byte[] made = samples[random.nextInt(samples.length)].clone();
            if (kind == 1) {
                byte[] other = samples[random.nextInt(samples.length)];
                int head = random.nextInt(made.length + 1);
                int tail = random.nextInt(other.length + 1);
                byte[] joined = new byte[head + other.length - tail];
                System.arraycopy(made, 0, joined, 0, head);
                System.arraycopy(other, tail, joined, head, other.length - tail);
                made = joined;
            }
            // One change goes deepest into a reader; several reach what one cannot.
            int changes = random.nextBoolean() ? 1 : 2 + random.nextInt(5);
            for (int i = 0; i < changes; i++) made = damaged(made, random);
            return made;
        };
    }

    /**
     * A dictionary of the names and values given, in the order they are given: for the
     * samples of a trial. {@code Map.of} orders its entries anew at every run, and a sample
     * written from it would not have the same bytes twice.
     */
    public static Map<String, Object> ordered(Object... namesAndValues) {
        Map<String, Object> dictionary = new LinkedHashMap<>();
        for (int i = 0; i < namesAndValues.length; i += 2) {
            dictionary.put((String) namesAndValues[i], namesAndValues[i + 1]);
        }
        return dictionary;
    }

    /** Bytes at random, {@code longest} of them at the most. */
    public static byte[] bytes(Random random, int longest) {
        byte[] made = new byte[random.nextInt(longest + 1)];
        random.nextBytes(made);
        return made;
    }

    private static final int[] EDGES = {0, 1, -1, 0x7f, 0x80, 0xff, 0x7fff, 0x8000, 0xffff,
        0x7fffffff, 0x80000000, 0x00ffffff, 0x01000000};

    /** One change to {@code source}: a bit, a byte, a number at an edge, a piece taken or added. */
    private static byte[] damaged(byte[] source, Random random) {
        if (source.length == 0) return bytes(random, 8);
        int at = random.nextInt(source.length);
        switch (random.nextInt(9)) {
            case 0:
                source[at] ^= (byte) (1 << random.nextInt(8));
                return source;
            case 1:
                source[at] = (byte) random.nextInt(256);
                return source;
            case 2:
                source[at] = (byte) (random.nextBoolean() ? 0xff : 0);
                return source;
            case 3: {
                // A number of one, two or four bytes at an edge, in either byte order.
                int edge = EDGES[random.nextInt(EDGES.length)];
                int width = 1 << random.nextInt(3);
                boolean big = random.nextBoolean();
                for (int i = 0; i < width && at + i < source.length; i++) {
                    int shift = 8 * (big ? width - 1 - i : i);
                    source[at + i] = (byte) (edge >>> shift);
                }
                return source;
            }
            case 4:
                return java.util.Arrays.copyOf(source, at);
            case 5: {
                // A piece taken out.
                int length = Math.min(source.length - at, 1 + random.nextInt(16));
                byte[] shorter = new byte[source.length - length];
                System.arraycopy(source, 0, shorter, 0, at);
                System.arraycopy(source, at + length, shorter, at, shorter.length - at);
                return shorter;
            }
            case 6: {
                // Bytes at random put in.
                byte[] added = bytes(random, 16);
                byte[] longer = new byte[source.length + added.length];
                System.arraycopy(source, 0, longer, 0, at);
                System.arraycopy(added, 0, longer, at, added.length);
                System.arraycopy(source, at, longer, at + added.length, source.length - at);
                return longer;
            }
            case 7: {
                // A piece of the input said twice.
                int length = Math.min(source.length - at, 1 + random.nextInt(32));
                byte[] longer = new byte[source.length + length];
                System.arraycopy(source, 0, longer, 0, at + length);
                System.arraycopy(source, at, longer, at + length, source.length - at);
                return longer;
            }
            default: {
                // A piece of the input written over another.
                int from = random.nextInt(source.length);
                int length = Math.min(source.length - Math.max(at, from),
                        1 + random.nextInt(16));
                System.arraycopy(source, from, source, at, length);
                return source;
            }
        }
    }
}
