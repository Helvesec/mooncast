package tv.mooncast.receiver.card;

import android.content.res.Resources;
import android.graphics.Rect;
import android.view.View;
import android.widget.FrameLayout;
import tv.mooncast.receiver.R;
import tv.mooncast.receiver.volume.VolumeRoom;

/**
 * The card of a sound in the middle of the screen of a video, over its scene, as a view,
 * when no card can be laid over the other apps (the screen of the music lays the same card
 * as a window of its own, card/CardWindow). Larger there than in the corner of another app, as large as asked
 * unless the screen is too small for that, never smaller than its own size ({@link CardFit}).
 * The glass is what must fit: the shadow may reach past the edges of the screen.
 */
public final class CentredCard {
    /** Told where the glass of the card starts and ends, from the left, as it is fitted. */
    public interface Glass {
        void at(float start, float end);
    }

    private final View root;
    private final MusicCard card;
    private final Glass glass;
    /** The width of the glass of the card at its own size: narrower on a narrow screen. */
    private int glassWidth;

    /** Keeps {@code card}, a child of {@code root} laid in its middle, as large as it may be. */
    public CentredCard(View root, MusicCard card) {
        this(root, card, (start, end) -> { });
    }

    /**
     * As {@link #CentredCard(View, MusicCard)}, and tells {@code glass} where the glass of the
     * card starts and ends once fitted: the volume is not drawn over it, as on a screen
     * narrower than a television it would be.
     */
    public CentredCard(View root, MusicCard card, Glass glass) {
        this.root = root;
        this.card = card;
        this.glass = glass;
        placeGlass();
        root.addOnLayoutChangeListener((view, left, top, right, bottom, oldLeft, oldTop,
                oldRight, oldBottom) -> fit());
        card.addOnLayoutChangeListener((view, left, top, right, bottom, oldLeft, oldTop,
                oldRight, oldBottom) -> fit());
    }

    /**
     * The glass as wide as the card of the design, or as the screen allows with the same
     * sides free as the card laid over the other apps keeps. Again when a telephone turned:
     * its width changed, and the glass may be narrowed or widened.
     */
    public void placeGlass() {
        Resources resources = root.getResources();
        int screen = resources.getDisplayMetrics().widthPixels;
        glassWidth = CardFit.box(resources.getDimensionPixelSize(R.dimen.card_audio_width),
                screen, CardFit.side(screen, side()));
        FrameLayout.LayoutParams place = (FrameLayout.LayoutParams) card.getLayoutParams();
        int width = card.widthFor(glassWidth);
        if (place.width == width) return;
        place.width = width;
        card.setLayoutParams(place);
    }

    private void fit() {
        Rect shadow = card.shadow();
        float scale = CardFit.scale(CardFit.FULL_SCALE, glassWidth,
                card.getHeight() - shadow.top - shadow.bottom,
                CardFit.within(root.getWidth(), side()), CardFit.within(root.getHeight(), side()));
        float middle = card.getLeft() + card.getWidth() / 2f;
        glass.at(VolumeRoom.startOf(middle, scale, glassWidth),
                VolumeRoom.endOf(middle, scale, glassWidth));
        if (scale == card.getScaleX()) return;
        card.setScaleX(scale);
        card.setScaleY(scale);
    }

    private float side() {
        return root.getResources().getFraction(R.fraction.card_audio_left, 1, 1);
    }
}
