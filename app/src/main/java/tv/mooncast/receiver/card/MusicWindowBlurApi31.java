package tv.mooncast.receiver.card;

import android.os.Build;
import android.view.Window;
import android.view.WindowManager;
import java.util.function.Consumer;

/** Direct Android 12 calls, each guarded where it is reached, including later callbacks. */
final class MusicWindowBlurApi31 implements MusicWindowBlur.Platform {
    private final Window window;
    private final WindowManager windows;

    MusicWindowBlurApi31(Window window, WindowManager windows) {
        this.window = window;
        this.windows = windows;
    }

    @Override public boolean enabled() {
        if (Build.VERSION.SDK_INT < 31) return false;
        return windows.isCrossWindowBlurEnabled();
    }

    @Override public void radius(int pixels) {
        if (Build.VERSION.SDK_INT < 31) return;
        window.setBackgroundBlurRadius(pixels);
    }

    @Override public void follow(Consumer<Boolean> listener) {
        if (Build.VERSION.SDK_INT < 31) return;
        windows.addCrossWindowBlurEnabledListener(listener);
    }

    @Override public void unfollow(Consumer<Boolean> listener) {
        if (Build.VERSION.SDK_INT < 31) return;
        windows.removeCrossWindowBlurEnabledListener(listener);
    }
}
