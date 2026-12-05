package tv.mooncast.receiver.card;

import android.animation.ValueAnimator;
import android.content.res.AssetManager;
import android.graphics.Bitmap;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

/** The process-wide photographs, owned and scheduled on the UI thread. */
public final class CardSceneLandscapes {
    private static CardLandscapeScenes<Bitmap> shared;

    private CardSceneLandscapes() {}

    /** Called with the receiver's other memory relief on the UI thread. */
    public static long forgetUnseen() {
        return shared == null ? 0 : shared.sequence.forgetUnseen(Bitmap::getAllocationByteCount);
    }

    static CardLandscapeScenes<Bitmap> shared(AssetManager assets) {
        if (shared == null) {
            Handler main = new Handler(Looper.getMainLooper());
            shared = new CardLandscapeScenes<>(
                    (photo, width, height, completed) -> CardLandscapeDecoder.load(
                            assets, photo, width, height, completed),
                    Bitmap::recycle, SystemClock::uptimeMillis, ValueAnimator::areAnimatorsEnabled,
                    new CardLandscapeScenes.Scheduler() {
                        @Override public void cancel(Runnable turn) { main.removeCallbacks(turn); }
                        @Override public void after(Runnable turn, long millis) {
                            main.postDelayed(turn, millis);
                        }
                    });
        }
        return shared;
    }
}
