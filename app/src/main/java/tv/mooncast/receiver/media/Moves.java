package tv.mooncast.receiver.media;

/**
 * What the player of a video says of where the video may be moved, asked the same way
 * by everything that moves one: a jump of the viewer, a place the media session of the
 * device asks for, a move of the sender.
 *
 * <p>A player that names no place a move may go to ({@link PlatformPlayer#latestMs}) is
 * not moved: the player of the app takes a move in a file it has no index for back to
 * the beginning of the file, and the video would start again under whoever asked for
 * another place. A player that refuses to say is read the same way: it is not moved on a
 * guess.
 */
final class Moves {
    private Moves() {}

    /** True when the player names a place a move may go to. */
    static boolean possible(PlatformPlayer player) {
        try {
            return player.latestMs() >= player.earliestMs();
        } catch (RuntimeException unknown) {
            return false;
        }
    }

    /**
     * Where a jump goes ({@link Jumps#target}), within what the player says.
     *
     * @param ends the video has an end
     * @return the position to move to; {@code fromMs} itself when there is nowhere to go
     */
    static long jump(PlatformPlayer player, boolean forward, long fromMs, boolean ends) {
        return jump(player, forward, fromMs, ends, Jumps.STEP_MS);
    }

    static long jump(PlatformPlayer player, boolean forward, long fromMs, boolean ends,
            long stepMs) {
        try {
            return Jumps.target(forward, fromMs, player.earliestMs(), player.latestMs(), ends,
                    stepMs);
        } catch (RuntimeException unknown) {
            return fromMs;
        }
    }

    /**
     * Where a touch of the bar goes ({@link Jumps#at}), within what the player says.
     *
     * @return the position to move to; {@code fromMs} itself when there is nowhere to go
     */
    static long at(PlatformPlayer player, int thousandths, long fromMs, long durationMs) {
        try {
            return Jumps.at(thousandths, fromMs, durationMs, player.earliestMs(),
                    player.latestMs());
        } catch (RuntimeException unknown) {
            return fromMs;
        }
    }
}
