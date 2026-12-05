package tv.mooncast.receiver.card;

import android.os.Build;
import android.view.WindowManager;
import java.lang.reflect.Method;
import java.util.function.Consumer;

/**
 * Whether Android blurs behind windows, from Android 12
 * ({@code WindowManager.isCrossWindowBlurEnabled}, and its listeners). The radius of the
 * blur behind the window
 * of a card is given by its theme (CardWindowTheme in res/values-v31), which Android 11
 * does not read. This boundary reaches the methods by name after checking Android 12;
 * reflection is outside the build's API check. The music card instead uses direct calls
 * with local version guards in {@link MusicWindowBlurApi31}, which that check verifies.
 * A method that is not found blurs nothing, and the card takes the fill that reads without
 * a blur ({@link CardGlass.Fill#PLAIN}).
 */
public final class WindowBlur {
    private WindowBlur() {}

    /** Whether this device blurs behind windows now: it may not have it, or stop to save power. */
    public static boolean enabled(WindowManager windows) {
        if (Build.VERSION.SDK_INT < CardGlass.FIRST_BLURRING_SDK) return false;
        try {
            Method enabled = WindowManager.class.getMethod("isCrossWindowBlurEnabled");
            return Boolean.TRUE.equals(enabled.invoke(windows));
        } catch (ReflectiveOperationException | RuntimeException absent) {
            return false;
        }
    }

    /**
     * Tells {@code told}, on the main thread, each time the device starts or stops blurring
     * behind windows, and once at once.
     *
     * @return false when it could not be asked, below Android 12 among others
     */
    public static boolean follow(WindowManager windows, Consumer<Boolean> told) {
        return listener(windows, "addCrossWindowBlurEnabledListener", told);
    }

    /** Tells {@code told} nothing more. */
    public static void unfollow(WindowManager windows, Consumer<Boolean> told) {
        listener(windows, "removeCrossWindowBlurEnabledListener", told);
    }

    private static boolean listener(WindowManager windows, String name, Consumer<Boolean> told) {
        if (Build.VERSION.SDK_INT < CardGlass.FIRST_BLURRING_SDK) return false;
        try {
            WindowManager.class.getMethod(name, Consumer.class).invoke(windows, told);
            return true;
        } catch (ReflectiveOperationException | RuntimeException absent) {
            return false;
        }
    }
}
