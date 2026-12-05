package tv.mooncast.receiver.media;

/**
 * How much of a video played from its address its player may hold loaded ahead, by the
 * memory of the device.
 *
 * <p>The rule. A device has little memory when its system says so
 * ({@code ActivityManager.isLowRamDevice}), or when an app is given no more than
 * {@link #LITTLE_MEMORY_CLASS_MB} of memory there ({@code ActivityManager.getMemoryClass}).
 * On such a device the player holds {@link #SHORT_MS} of the video ahead at the most,
 * and no more than {@link #SHORT_BYTES} whatever the time they are. Everywhere else the
 * player is told nothing, and holds what media3 holds by itself.
 *
 * <p>Why. media3 loads 50 s ahead, in as much as 144 MB, and all of it counts against
 * what the app is given: 50 s of a video of 20 Mbit/s are 125 MB, on a stick that gives
 * an app 96 or 128 MB and kills the one that asks for more. Fifteen seconds are more than
 * a network needs to recover from a slow moment, the wait for one that is lost being
 * another rule ({@link NetworkWait}); 24 MB are fifteen seconds of 12 Mbit/s, and seven
 * of a video of 25 Mbit/s, which still plays. A quarter of the least an app is given on
 * such a device, the rest being the app, its decoders' queues and the pictures of the
 * screen.
 *
 * <p>It knows nothing of Android nor of media3: the rule is tested with numbers.
 */
final class BufferLimits {
    /** The most an app is given on a device that is taken to have little memory, in MB. */
    static final int LITTLE_MEMORY_CLASS_MB = 128;
    /** How far ahead the player loads on a device of little memory. */
    static final int SHORT_MS = 15_000;
    /** How much the player holds loaded on a device of little memory, at the most. */
    static final int SHORT_BYTES = 24 * 1024 * 1024;

    /** True when the player is told how much to hold; false leaves it as media3 sets it. */
    final boolean bounded;
    private final String why;

    private BufferLimits(boolean bounded, String why) {
        this.bounded = bounded;
        this.why = why;
    }

    /**
     * @param lowRam the system says the device has little memory
     * @param memoryClassMb how much memory an app is given on the device, in MB
     * @param forTrial a trial has the device taken for one of little memory
     */
    static BufferLimits of(boolean lowRam, int memoryClassMb, boolean forTrial) {
        String given = "an app is given " + memoryClassMb + " MB here";
        if (lowRam) {
            return new BufferLimits(true, "the system says this device has little memory, "
                    + given);
        }
        if (memoryClassMb <= LITTLE_MEMORY_CLASS_MB) return new BufferLimits(true, given);
        if (forTrial) {
            return new BufferLimits(true, "a trial asks for it, though " + given);
        }
        return new BufferLimits(false, given);
    }

    /** One line for the log, which is where a trial reads which rule a player follows. */
    @Override public String toString() {
        return bounded ? "holds " + SHORT_MS / 1000 + " s of the video ahead and "
                + SHORT_BYTES / (1024 * 1024) + " MB at the most: " + why
                : "holds as much of the video ahead as media3 sets: " + why;
    }
}
