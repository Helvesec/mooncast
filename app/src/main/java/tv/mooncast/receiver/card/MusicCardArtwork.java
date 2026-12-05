package tv.mooncast.receiver.card;

import android.animation.ValueAnimator;
import android.graphics.Bitmap;
import android.os.SystemClock;
import android.view.View;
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
}
