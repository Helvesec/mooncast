package tv.mooncast.receiver;

import android.os.Handler;

/** Runs the tasks of a {@link WhileInFront.Timer} on the thread of a handler. */
final class HandlerTimer implements WhileInFront.Timer {
    private final Handler handler;

    HandlerTimer(Handler handler) {
        this.handler = handler;
    }

    @Override public void after(long delayMs, Runnable task) {
        handler.postDelayed(task, delayMs);
    }

    @Override public void cancel(Runnable task) {
        handler.removeCallbacks(task);
    }
}
