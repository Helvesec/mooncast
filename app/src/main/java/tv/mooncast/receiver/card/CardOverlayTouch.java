package tv.mooncast.receiver.card;

import android.content.Context;
import android.graphics.Color;
import android.hardware.input.InputManager;
import android.os.Build;
import android.view.WindowManager;
import tv.mooncast.receiver.R;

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
        float shadeColorAlpha = Color.alpha(context.getColor(R.color.card_glass_shadow)) / 255f;
        float limit = context.getSystemService(InputManager.class)
                .getMaximumObscuringOpacityForTouch();
        return forObscuringLimit(limit, shadeColorAlpha);
    }

    static CardOverlayTouch forObscuringLimit(float limit, float shadeColorAlpha) {
        // Both passive windows count toward the touch limit, even at transparent pixels.
        // Reserve enough window alpha to draw the shadow color without clipping its gain.
        // Keep that share across placements, leaving half the budget for glass at low limits.
        float budget = Math.max(0, limit - 0.001f);
        float shadow = Math.min(shadeColorAlpha, budget / 2);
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
