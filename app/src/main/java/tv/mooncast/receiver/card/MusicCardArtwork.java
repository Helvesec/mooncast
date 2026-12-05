package tv.mooncast.receiver.card;

import android.animation.ValueAnimator;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Outline;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.widget.ImageView;
import tv.mooncast.receiver.R;

/** The cover's empty glass, settled sign and late image belong to the same fixed box. */
final class MusicCardArtwork {
    private final ImageView image;
    private final ImageView sign;
    private final Runnable frame = this::frame;
    private Bitmap shown;
    private long began;
    private boolean fading;

    MusicCardArtwork(ImageView image, ImageView sign) {
        this.image = image;
        this.sign = sign;
    }

    void show(Bitmap cover, boolean unknown, boolean waiting) {
        if (unknown) cover = null;
        if (cover != shown) {
            boolean arrived = shown == null && cover != null;
            stop();
            shown = cover;
            image.setImageBitmap(cover);
            if (arrived && image.isAttachedToWindow() && ValueAnimator.areAnimatorsEnabled()) {
                began = SystemClock.uptimeMillis();
                fading = true;
                frame();
            }
        }
        sign.setImageResource(unknown ? R.drawable.card_question : R.drawable.card_music);
        image.setVisibility(cover == null ? View.GONE : View.VISIBLE);
        sign.setVisibility(cover == null && !waiting ? View.VISIBLE : View.GONE);
    }

    void stop() {
        if (!fading) return;
        image.removeCallbacks(frame);
        fading = false;
        image.setAlpha(1f);
    }

    private void frame() {
        if (!fading) return;
        float elapsed = (SystemClock.uptimeMillis() - began)
                / (float) MusicContentTransition.FADE_MILLIS;
        float alpha = ValueAnimator.areAnimatorsEnabled()
                ? CardCurve.FAST_OUT_SLOW_IN.at(elapsed) : 1;
        image.setAlpha(alpha);
        fading = alpha < 1;
        if (fading) image.postOnAnimation(frame);
    }

    /**
     * Where there is no cover: dark blue, with a pale gleam whose
     * middle is 30 % from the left and 25 % from the top, faded to nothing three quarters
     * of the way from there to the farthest corner.
     */
    static LayerDrawable emptyCover(Resources resources, float corner) {
        GradientDrawable ground = new GradientDrawable();
        ground.setColor(resources.getColor(R.color.card_artwork_empty, null));
        ground.setCornerRadius(corner);
        float x = resources.getFraction(R.fraction.card_artwork_gleam_x, 1, 1);
        float y = resources.getFraction(R.fraction.card_artwork_gleam_y, 1, 1);
        float end = resources.getFraction(R.fraction.card_artwork_gleam_end, 1, 1);
        float side = resources.getDimension(R.dimen.card_artwork_size);
        float farthest = (float) Math.hypot(1 - x, 1 - y) * side;
        GradientDrawable gleam = new GradientDrawable();
        gleam.setGradientType(GradientDrawable.RADIAL_GRADIENT);
        gleam.setColors(new int[] {resources.getColor(R.color.card_artwork_gleam, null), 0});
        gleam.setGradientCenter(x, y);
        gleam.setGradientRadius(farthest * end);
        gleam.setCornerRadius(corner);
        return new LayerDrawable(new android.graphics.drawable.Drawable[] {ground, gleam});
    }

    static ViewOutlineProvider rounded(float corner) {
        return new ViewOutlineProvider() {
            @Override public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), corner);
            }
        };
    }
}
