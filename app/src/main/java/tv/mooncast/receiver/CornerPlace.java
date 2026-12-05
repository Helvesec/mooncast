package tv.mooncast.receiver;

import android.content.ComponentCallbacks;
import android.content.Context;
import android.content.res.Configuration;
import android.content.res.Resources;
import tv.mooncast.receiver.bubble.BubblePlacementRequests;
import tv.mooncast.receiver.card.BubbleContentChange;
import tv.mooncast.receiver.card.BubbleRegion;
import tv.mooncast.receiver.card.CardFit;
import tv.mooncast.receiver.card.CardWindow;
import tv.mooncast.receiver.card.MusicCard;

/**
 * Where the service lays the card of the music or of a sound over the other apps: in the
 * bottom left corner of the design, 5 % of the width from the left and 12 % of the height
 * from the bottom, 451 dp wide, or as wide as a narrower screen leaves it ({@link CardFit#box}).
 * Laid again each time the configuration of the app changes, as when a telephone turns:
 * placed once, a card laid on its side kept 1083 px on the 864 of the telephone turned
 * upright, its duration cut off, and a card laid upright stayed 27 % of the height from the
 * bottom of the telephone turned on its side.
 *
 * <p>A selected launcher may temporarily request another area through BubblePlacementHub.
 * The window checks its measured glass against that area; the corner remains its fallback.
 *
 * <p>{@code resources} are those the card is drawn with; they follow the configuration of
 * the app ({@link AppLanguage#of} overrides nothing but the language). Used from the main
 * thread only, as Android calls {@link #onConfigurationChanged}.
 */
final class CornerPlace implements ComponentCallbacks {
    private final Resources resources;
    private final CardWindow window;
    private Context followed;
    private BubblePlacementHub placement;
    private final BubblePlacementRequests.Sink preferred = this::prefer;
    private final MusicCard card;
    private final BubbleContentChange changes;
    private boolean fixed;

    CornerPlace(Resources resources, CardWindow window, MusicCard card, BubbleContentChange changes) {
        this.resources = resources;
        this.window = window;
        this.card = card;
        this.changes = changes;
    }

    /** Lays the window in its corner, for the screen as it is now. */
    void place() {
        if (placement != null) placement.reapply();
        else placeCorner();
    }

    private void placeCorner() {
        float left = resources.getFraction(R.fraction.card_audio_left, 1, 1);
        window.placeFromCorner(cornerWidth(), left,
                resources.getFraction(R.fraction.card_audio_bottom, 1, 1));
    }

    private void prefer(BubbleRegion region) {
        var display = resources.getDisplayMetrics();
        boolean requested = region != null && region.shape == BubbleRegion.Shape.CARD;
        int width = requested ? region.widthAt(display.widthPixels) : 0;
        int height = requested ? region.heightAt(display.heightPixels) : 0;
        boolean thumbnail = width > 0 && height > 0;
        if (thumbnail || fixed) {
            fixed = thumbnail;
            changes.fixed(thumbnail);
            card.thumbnailHeight(thumbnail ? height : 0);
            window.placeOverlay(thumbnail || !requested ? region : null,
                    thumbnail ? width : cornerWidth());
        } else {
            window.preferRegion(requested ? null : region);
            placeCorner();
        }
    }

    private int cornerWidth() {
        float left = resources.getFraction(R.fraction.card_audio_left, 1, 1);
        int screen = resources.getDisplayMetrics().widthPixels;
        return CardFit.box(resources.getDimensionPixelSize(R.dimen.card_audio_width),
                screen, CardFit.side(screen, left));
    }

    /** From now on, lays the window again at each change of the configuration of {@code app}. */
    void follow(Context app) {
        followed = app;
        placement = ((ReceiverApp) app.getApplicationContext()).bubblePlacement();
        placement.attach(preferred);
        app.registerComponentCallbacks(this);
    }

    void shown() {
        placement.shown(preferred, this::removeNow);
    }

    private void removeNow() {
        stop();
        window.removeNow();
    }

    /** The card is taken away: no more places. */
    void stop() {
        if (followed == null) return;
        placement.detach(preferred);
        placement = null;
        followed.unregisterComponentCallbacks(this);
        followed = null;
    }

    void leave() {
        BubblePlacementHub hub = placement;
        if (hub == null) return;
        stop();
        window.leave(() -> hub.gone(preferred));
    }

    @Override public void onConfigurationChanged(Configuration changed) {
        if (followed != null) place();
    }

    @Override public void onLowMemory() {}
}
