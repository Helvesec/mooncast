package tv.mooncast.receiver.playback;

import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import tv.mooncast.receiver.airplay.ReceiverLog;

/**
 * The decoders of the formats a screen stream left, stopped away from the thread that reads
 * the stream. A sender that turns its screen announces a new format, and the pictures of
 * that format are due within some 90 ms; the decoder of the old one took 350 ms to stop on
 * a television, and stopped where the stream is read, it held every picture of the new
 * format back by half a second at each turn. A decoder that leaves first moves to a surface
 * that nothing shows, which gives the screen to the decoder of the new format at once, and
 * stops on a thread of its own.
 *
 * <p>Two decoders are then at work for a moment. A device that cannot make the second while
 * the first still stops gets it once the first is gone ({@link #make}).
 */
final class RetiringDecoders {
    /** A decoder of a format the stream left. */
    interface Leaving {
        /**
         * Leaves the screen for a surface that nothing shows, and says nothing more of its
         * pictures; false when it cannot move, and must be stopped where it is.
         */
        boolean leave();

        /** Stops, and lets go of what it holds; on any thread, once. */
        void stop();
    }

    /** Makes the decoder of the format the stream is in. */
    interface Making<T> {
        T make() throws VideoPlaybackException;
    }

    /** How long a decoder that could not be made waits for the one that stops. */
    static final long STOP_WAIT_MS = 2_000;

    private final ReceiverLog log;
    private final ExecutorService thread = Executors.newSingleThreadExecutor(task -> {
        Thread stopping = new Thread(task, "video-retiring");
        stopping.setDaemon(true);
        return stopping;
    });
    /** The last stop handed to the thread: the stops run one after the other. */
    private volatile Future<?> lastStop;

    RetiringDecoders(ReceiverLog log) {
        this.log = log;
    }

    /**
     * {@code leaving} goes: off the screen at once, and stopped on the thread of the stops.
     *
     * @param drainedNs how long the pictures it had taken took to be shown, for the log
     */
    void retire(Leaving leaving, long drainedNs) {
        long since = System.nanoTime();
        String shown = "the pictures it had were shown in " + drainedNs / 1_000_000L + " ms";
        if (!leaving.leave()) {
            log.info("The decoder of the format the stream left could not leave the screen, "
                    + shown + ": it stops where the stream is read");
            leaving.stop();
            return;
        }
        String left = shown + ", it left the screen in "
                + (System.nanoTime() - since) / 1_000_000L + " ms";
        try {
            lastStop = thread.submit(() -> {
                long stopping = System.nanoTime();
                leaving.stop();
                log.info("The decoder of the format the stream left stopped in "
                        + (System.nanoTime() - stopping) / 1_000_000L
                        + " ms, away from the stream: " + left);
            });
        } catch (RejectedExecutionException closed) {
            // The renderer ends: nothing waits for the next format any more.
            leaving.stop();
        }
    }

    /**
     * Makes a decoder. One that cannot be made while a decoder that left still stops is made
     * again once that one is gone, if it is gone within {@link #STOP_WAIT_MS}; any other
     * failure is the failure of the decoder.
     */
    <T> T make(Making<T> making) throws VideoPlaybackException, InterruptedException {
        Future<?> stopping = lastStop;
        // The stop may finish while a refused creation unwinds. Remember whether it could
        // still hold resources when that creation began, not when its failure is caught.
        boolean mayReleaseResources = stopping != null && !stopping.isDone();
        try {
            return making.make();
        } catch (VideoPlaybackException refused) {
            if (!mayReleaseResources) throw refused;
            try {
                stopping.get(STOP_WAIT_MS, TimeUnit.MILLISECONDS);
            } catch (ExecutionException | TimeoutException notGone) {
                throw refused;
            }
            log.info("No decoder could be made while the one of the format the stream left"
                    + " stopped: it is made again now that that one is gone");
            return making.make();
        }
    }

    /** Lets the stops handed over finish, and takes no more. */
    void close() {
        thread.shutdown();
    }
}
