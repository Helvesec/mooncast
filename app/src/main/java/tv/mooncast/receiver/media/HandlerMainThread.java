package tv.mooncast.receiver.media;

import android.os.Handler;
import android.os.SystemClock;

/** The main thread of the app, through its handler. */
public final class HandlerMainThread implements MainThread {
    private final Handler handler;

    public HandlerMainThread(Handler handler) {
        this.handler = handler;
    }

    @Override public void post(Runnable task) { handler.post(task); }

    @Override public void postDelayed(Runnable task, long delayMs) {
        handler.postDelayed(task, delayMs);
    }

    @Override public void removeCallbacks(Runnable task) { handler.removeCallbacks(task); }

    @Override public long nowMs() { return SystemClock.elapsedRealtime(); }
}
