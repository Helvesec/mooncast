package tv.mooncast.receiver.media;

/**
 * What a trial on the bench asks of the videos played from their address, where the
 * receiver otherwise goes by its rules. Nothing here is a setting: the app has none,
 * nothing is kept from one run to the next, and the service passes on what a bench asks
 * in the debug and trial builds only. Each thing asked holds for the videos asked for
 * from then on; a video that plays keeps what it started with.
 *
 * <p>Set and read on the main thread.
 */
public final class Trial {
    private long startHoldMs = StartHold.BY_RULE;
    private boolean readAsLoaded;
    private PlayerEngine engine = PlayerEngine.BY_RULE;
    private long pausedAwakeMs = Wakefulness.BY_RULE;
    private boolean littleMemory;

    /**
     * Sets how long every video is kept on "loading" however fast it loads.
     * {@link StartHold#BY_RULE}, which is what the bench gives when it asks for nothing,
     * leaves it to the rule; 0 holds no video; more is a hold of exactly {@code millis}.
     * See {@link StartHold#millis}.
     */
    public void holdStarts(long millis) { startHoldMs = millis; }

    /**
     * Reads every video as loaded whole from the moment it is ready; false otherwise.
     * See {@link PlayerProgress#readAsLoaded}.
     */
    public void readAsLoaded(boolean whole) { readAsLoaded = whole; }

    /** Sets which player every video gets; {@link PlayerEngine#BY_RULE} otherwise. */
    public void playWith(PlayerEngine chosen) { engine = chosen; }

    /**
     * Sets how long a paused video keeps the device awake, for a trial that cannot wait
     * the five minutes of the rule; {@link Wakefulness#BY_RULE} otherwise.
     */
    public void awakeWhilePaused(long millis) { pausedAwakeMs = millis; }

    /**
     * Has the device taken for one of little memory, whatever its system says of it:
     * the players then hold less of a video loaded ahead. See {@link BufferLimits}.
     */
    public void littleMemory(boolean taken) { littleMemory = taken; }

    /** How long a video is held on "loading"; less than 0 for the rule. */
    long startHoldMs() { return startHoldMs; }

    boolean readsAsLoaded() { return readAsLoaded; }

    PlayerEngine engine() { return engine; }

    /** How long a paused video keeps the device awake; less than 0 for the rule. */
    long pausedAwakeMs() { return pausedAwakeMs; }

    /** True when the device is taken for one of little memory, for a trial. */
    boolean littleMemory() { return littleMemory; }
}
