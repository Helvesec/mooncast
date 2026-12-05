package tv.mooncast.receiver.airplay;

/**
 * The work of the threads of one stream, for whoever closes the stream to wait for.
 *
 * <p>A stream that closes waits until its threads hand nothing more to its listener. It
 * does not wait for the threads themselves. A thread that failed has, once its work is
 * over, the session of its stream to close, behind the lock of that session; and whoever
 * closes the stream alone, for a TEARDOWN that names it or a SETUP that opens it again,
 * holds that lock. Waiting for the thread, it waited for the one that waited for it, to
 * the end of its patience.
 *
 * <p>The wait makes no object: a stream is closed, too, by a thread that found no memory
 * left for one.
 */
final class StreamWork {
    /** How many threads have work left; guarded by this object. */
    private int left;
    private boolean begun;

    /** The work of as many threads as {@code threads} says. */
    StreamWork(int threads) {
        left = threads;
    }

    /** {@code work} for one of the threads: its end is counted, however it ends. */
    Runnable counted(Runnable work) {
        return () -> {
            try {
                work.run();
            } finally {
                over();
            }
        };
    }

    private synchronized void over() {
        left--;
        notifyAll();
    }

    /**
     * Starts the threads of the stream. Their work is awaited from before the first of
     * them starts: threads that never were have no end. One that cannot be started, which
     * is how a device short of memory fails most often, has no end either, nor have those
     * after it: their work is counted as over, and the fault goes on to whoever opened
     * the stream, who closes it without a wait.
     */
    void start(Thread... threads) {
        synchronized (this) {
            begun = true;
        }
        int started = 0;
        try {
            for (Thread thread : threads) {
                thread.start();
                started++;
            }
        } finally {
            for (int never = started; never < threads.length; never++) over();
        }
    }

    /** Waits until the work of every thread is over, {@code limitMs} at the most. */
    synchronized void awaitEnd(long limitMs) throws InterruptedException {
        long untilNs = System.nanoTime() + limitMs * 1_000_000L;
        long leftMs;
        while (begun && left > 0 && (leftMs = (untilNs - System.nanoTime()) / 1_000_000L) > 0) {
            wait(leftMs);
        }
    }
}
