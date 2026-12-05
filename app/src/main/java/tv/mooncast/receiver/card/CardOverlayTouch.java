package tv.mooncast.receiver.card;

import android.content.Context;
import android.hardware.input.InputManager;
import android.os.Build;
import android.view.WindowManager;

/** Input policy for the glass and shadow of a card over another app. */
final class CardOverlayTouch {
    private static final int PASS_THROUGH = WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;

    final float shadeAlpha;
    private final float glassLimit;

    private CardOverlayTouch(float shadeAlpha, float glassLimit) {
        this.shadeAlpha = shadeAlpha;
        this.glassLimit = glassLimit;
    }

    static CardOverlayTouch forDevice(Context context) {
        if (Build.VERSION.SDK_INT < 31) {
            return new CardOverlayTouch(CardLayers.SHADE_WINDOW_ALPHA, 1);
        }
        return forObscuringLimit(context.getSystemService(InputManager.class)
                .getMaximumObscuringOpacityForTouch());
    }

    static CardOverlayTouch forObscuringLimit(float limit) {
        // Android combines both window alphas as 1 - (1 - glass) * (1 - shadow), even where
        // the shadow's pixels are transparent. Keep a fixed shadow share across placement
        // updates so a change to the glass needs no separately ordered shadow transaction.
        float budget = Math.max(0, limit - 0.001f);
        float shadow = budget / 3;
        return new CardOverlayTouch(shadow, (budget - shadow) / (1 - shadow));
    }

    int glassFlags(int flags, boolean passesTouch) {
        return passesTouch ? flags | PASS_THROUGH : flags & ~PASS_THROUGH;
    }

    float glassAlpha(float alpha, boolean passesTouch) {
        return passesTouch ? alpha * glassLimit : alpha;
    }

    void apply(WindowManager.LayoutParams place, float alpha, boolean passesTouch) {
        place.flags = glassFlags(place.flags, passesTouch || alpha == 0);
        place.alpha = glassAlpha(alpha, passesTouch);
    }
}
