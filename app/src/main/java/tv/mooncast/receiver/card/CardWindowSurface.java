package tv.mooncast.receiver.card;

import android.content.res.Resources;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.view.Window;
import android.view.WindowManager;
import java.util.function.Consumer;

/**
 * The background of one card window, including its blur lifetime and scale. A temporary
 * hide keeps the window and subscription; only removal closes them, so a return is current.
 */
final class CardWindowSurface {
    private final Resources resources;
    private final WindowManager windows;
    private final Window window;
    private final float corner;
    private final Drawable ownGlass;
    private final MusicWindowBlur musicBlur;
    private final Consumer<Boolean> blurTold = this::blurs;
    private CardGlassDrawable glass;
    private boolean followsBlur;

    CardWindowSurface(Resources resources, WindowManager windows, Window window,
            float corner, float scale, Drawable ownGlass) {
        this.resources = resources;
        this.windows = windows;
        this.window = window;
        this.corner = corner;
        this.ownGlass = ownGlass;
        glass = new CardGlassDrawable(resources, corner, CardGlass.Form.WINDOW, scale);
        glass.setFill(CardGlass.fill(Build.VERSION.SDK_INT,
                ownGlass == null && WindowBlur.enabled(windows)));
        if (ownGlass instanceof MusicCardGlassDrawable) {
            MusicWindowBlur.Platform platform = null;
            if (Build.VERSION.SDK_INT >= 31) platform = new MusicWindowBlurApi31(window, windows);
            MusicCardGlassDrawable music = (MusicCardGlassDrawable) ownGlass;
            int radius = MusicWindowBlur.radiusAt(resources.getDisplayMetrics().widthPixels);
            musicBlur = new MusicWindowBlur(platform, music::blurred, radius);
        } else musicBlur = null;
        draw(scale);
    }

    void scale(float scale) {
        CardGlassDrawable larger = new CardGlassDrawable(resources, corner,
                CardGlass.Form.WINDOW, scale);
        larger.setFill(glass.fill());
        glass = larger;
        draw(scale);
    }

    private void draw(float scale) {
        if (ownGlass != null) ownGlass.setLevel(Math.round(scale * 1000));
        window.setBackgroundDrawable(ownGlass == null ? glass : ownGlass);
    }

    /** Keep the overlay window and its outline when the launcher draws the frame. */
    void drawFrame(boolean draw) {
        if (ownGlass instanceof MusicCardGlassDrawable music) {
            music.setAlpha(draw ? 255 : 0);
            musicBlur.drawFrame(draw);
        }
    }

    CardGlass.Fill fill() { return glass.fill(); }

    void open() {
        if (musicBlur != null) musicBlur.open();
        else followsBlur = ownGlass == null && WindowBlur.follow(windows, blurTold);
    }

    void close() {
        if (musicBlur != null) musicBlur.close();
        if (followsBlur) WindowBlur.unfollow(windows, blurTold);
        followsBlur = false;
    }

    private void blurs(Boolean enabled) {
        glass.setFill(CardGlass.fill(Build.VERSION.SDK_INT, Boolean.TRUE.equals(enabled)));
    }
}
