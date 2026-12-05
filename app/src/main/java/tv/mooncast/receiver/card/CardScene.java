package tv.mooncast.receiver.card;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.Resources;
import android.database.ContentObserver;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.AttributeSet;
import android.util.Log;
import android.view.View;
import java.util.Date;
import tv.mooncast.receiver.LogcatLog;
import tv.mooncast.receiver.R;

/**
 * The ground MoonCast draws under its cards when it cannot lay them over the other apps
 * (the full-screen card rule), and always on a telephone: the scene of the design
 * of 17 November. Landscapes take turns in a dissolve every thirty seconds; each covers the
 * screen; over it, a gradient darkens its top and its bottom, and an even veil the whole;
 * the official wordmark stands in red in the top left corner, the time in white in the
 * top right one. Under the card of a code a second veil darkens it all, the corner and the
 * time with it: a view laid over the scene in pairing_code_activity.xml. Until the
 * landscape is decoded, the ground is its dark blue. The credit of the photograph shown
 * stands in the bottom right corner.
 *
 * <p>The landscape is decoded away from the main thread, at the size it is drawn, when the
 * view has its size. Hidden photos may be released on a memory shortage; their return then
 * keeps the dark ground until a new decode can fade in. The clock shows the time
 * of the device in the format it is set to: while the view is in a window it turns as
 * Android tells the minute, the time, the zone or that format change, and it is read again
 * whenever the view is seen again, after the device slept say. The scene takes no focus and
 * says nothing to accessibility: it is a ground.
 */
public final class CardScene extends View {
    private final Paint landscape = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint gradient = new Paint();
    private final CardMarkShadow logoShadow;
    private final CardMarkShadow clockShadow;
    private final Drawable logo;
    private final Paint clock = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF drawn = new RectF();
    private final float[] cover = new float[4];
    private final Paint.FontMetrics clockMetrics = new Paint.FontMetrics();
    private final Paint.FontMetrics creditMetrics = new Paint.FontMetrics();
    private CardLandscapeCredit.Placement placedCredit;
    private String placedText = "";
    private int placedWidth;
    private int placedHeight;
    private final Paint attribution = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint attributionGround = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final CardLandscapeScenes<Bitmap> landscapes;
    private final CardLandscapeSequence<Bitmap> photographs;
    private final float creditMargin;
    private final float creditInset;
    private final float creditRadius;
    private boolean sceneVisible;
    private boolean coveredByOpaqueCard;
    private final int ground;
    private final int veil;
    private final int[] gradientColours;
    private final float[] gradientStops;
    private final float logoLeft;
    private final float logoTop;
    private final float logoHeight;
    private final float clockRight;
    private final float clockTop;
    private final BroadcastReceiver clockTurns = new BroadcastReceiver() {
        @Override public void onReceive(Context from, Intent said) {
            tick();
        }
    };
    private final ContentObserver formatChanges = new ContentObserver(new Handler(
            Looper.getMainLooper())) {
        @Override public void onChange(boolean selfChange) {
            tick();
        }
    };
    private boolean hearsTheClock;
    private boolean watchesTheFormat;
    private String time = "";
    /** Optional music artwork; the header stays above the shared background transition. */
    private Drawable artworkBackground;
    private int landscapeShade;
    private float landscapeAlpha = 1;
    private float creditAlpha = 1;
    private boolean landscapeAbove;
    private float musicHeaderHidden;
    private Runnable landscapeReady;
    private boolean landscapeRequested;
    private Bitmap musicPreparedPhoto;
    private final Runnable landscapeChanged = this::landscapeChanged;

    public CardScene(Context context) {
        this(context, null);
    }

    public CardScene(Context context, AttributeSet attributes) {
        super(context, attributes);
        setFocusable(false);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        Resources resources = context.getResources();
        ground = resources.getColor(R.color.card_scene, null);
        veil = resources.getColor(R.color.card_scene_veil, null);
        gradientColours = new int[] {resources.getColor(R.color.card_scene_top, null),
                resources.getColor(R.color.card_scene_clear_above, null),
                resources.getColor(R.color.card_scene_clear_below, null),
                resources.getColor(R.color.card_scene_lower, null),
                resources.getColor(R.color.card_scene_bottom, null)};
        float clear = resources.getFraction(R.fraction.card_scene_clear_at, 1, 1);
        gradientStops = new float[] {0, clear, clear,
                resources.getFraction(R.fraction.card_scene_lower_at, 1, 1), 1};
        logoLeft = resources.getFraction(R.fraction.card_logo_left, 1, 1);
        logoTop = resources.getFraction(R.fraction.card_logo_top, 1, 1);
        logoHeight = resources.getDimension(R.dimen.card_logo_height);
        clockRight = resources.getFraction(R.fraction.card_clock_right, 1, 1);
        clockTop = resources.getFraction(R.fraction.card_clock_top, 1, 1);

        logo = resources.getDrawable(R.drawable.mooncast_logo, null);
        logo.setBounds(0, 0, CardHeaderLogo.VIEWPORT_WIDTH, CardHeaderLogo.VIEWPORT_HEIGHT);

        clock.setColor(resources.getColor(R.color.card_text, null));
        clock.setTypeface(CardFont.MEDIUM.typeface(resources));
        clock.setTextSize(resources.getDimension(R.dimen.card_clock_size));
        clock.setFontFeatureSettings(CardFont.FIGURES_OF_ONE_WIDTH);
        clock.setShadowLayer(CardGlass.blurRadius(
                        resources.getDimension(R.dimen.card_clock_shadow_blur)), 0,
                resources.getDimension(R.dimen.card_clock_shadow_y),
                resources.getColor(R.color.card_clock_shadow, null));

        logoShadow = new CardMarkShadow(CardArtworkHeader.LOGO_OPACITY);
        clockShadow = new CardMarkShadow(CardArtworkHeader.CLOCK_OPACITY);

        attribution.setColor(resources.getColor(R.color.card_credit_text, null));
        attribution.setTypeface(CardFont.MEDIUM.typeface(resources));
        attribution.setTextSize(resources.getDimension(R.dimen.card_credit_size));
        attributionGround.setColor(resources.getColor(R.color.card_credit_ground, null));
        creditMargin = resources.getDimension(R.dimen.card_credit_margin);
        creditInset = resources.getDimension(R.dimen.card_credit_inset);
        creditRadius = resources.getDimension(R.dimen.card_credit_radius);
        landscapes = CardSceneLandscapes.shared(resources.getAssets());
        photographs = landscapes.sequence;
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        watchTheClock();
        tick();
        showLandscapes();
    }

    @Override protected void onDetachedFromWindow() {
        logoShadow.clear();
        clockShadow.clear();
        stopWatchingTheClock();
        sceneVisible = false;
        landscapes.detach(this);
        super.onDetachedFromWindow();
    }

    @Override protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        super.onSizeChanged(width, height, oldWidth, oldHeight);
        gradient.setShader(new LinearGradient(0, 0, 0, height, gradientColours, gradientStops,
                Shader.TileMode.CLAMP));
        showLandscapes();
    }

    /** Seen again, after the device slept or the app came back: the time may have run. */
    @Override public void onVisibilityAggregated(boolean visible) {
        super.onVisibilityAggregated(visible);
        if (visible) tick();
        sceneVisible = visible;
        if (photographs != null) showLandscapes();
    }

    /** What fails to be watched leaves the clock to be read again when the scene is seen. */
    private void watchTheClock() {
        Context context = getContext();
        if (!hearsTheClock) {
            IntentFilter turns = new IntentFilter();
            for (String action : CardSceneGeometry.CLOCK_TURNS) turns.addAction(action);
            try {
                // All are sent by the system alone, to whoever asked for them, here on the
                // main thread.
                context.registerReceiver(clockTurns, turns);
                hearsTheClock = true;
            } catch (RuntimeException refused) {
                Log.w(LogcatLog.TAG, "the clock of the scene cannot hear the time", refused);
            }
        }
        if (!watchesTheFormat) {
            try {
                context.getContentResolver().registerContentObserver(
                        Settings.System.getUriFor(Settings.System.TIME_12_24), false,
                        formatChanges);
                watchesTheFormat = true;
            } catch (RuntimeException refused) {
                Log.w(LogcatLog.TAG, "the clock of the scene cannot watch its format", refused);
            }
        }
    }

    private void stopWatchingTheClock() {
        Context context = getContext();
        if (hearsTheClock) context.unregisterReceiver(clockTurns);
        if (watchesTheFormat) context.getContentResolver().unregisterContentObserver(formatChanges);
        hearsTheClock = false;
        watchesTheFormat = false;
    }

    private void tick() {
        String now = android.text.format.DateFormat.getTimeFormat(getContext()).format(new Date());
        if (now.equals(time)) return;
        time = now;
        invalidate();
    }

    /** Music owns its ground before service binding or layout can reveal a known cover. */
    public void musicBackground(Drawable background, int shade) {
        landscapeShade = shade;
        artworkBackground(background, 0, 0, false);
    }

    public void artworkBackground(Drawable background) {
        artworkBackground(background, background == null ? 1 : 0,
                background == null ? 1 : 0, false);
    }

    /** Music includes the photograph and its credit in the same content transition. */
    public void artworkBackground(Drawable background, float landscapeAlpha,
            float creditAlpha, boolean landscapeAbove) {
        if (artworkBackground == background && this.landscapeAlpha == landscapeAlpha
                && this.creditAlpha == creditAlpha && this.landscapeAbove == landscapeAbove) return;
        artworkBackground = background;
        this.landscapeAlpha = landscapeAlpha;
        this.creditAlpha = creditAlpha;
        this.landscapeAbove = landscapeAbove;
        showLandscapes();
        invalidate();
    }

    /** Decode an incoming landscape before its music content starts to fade. */
    public boolean prepareLandscape(Runnable ready) {
        landscapeRequested = true;
        if (photographs.ready()) {
            showLandscapes();
            return true;
        }
        if (landscapeReady != ready) {
            landscapeReady = ready;
            showLandscapes();
        }
        return photographs.ready();
    }

    public void cancelLandscapePreparation() {
        if (landscapeReady == null && !landscapeRequested) return;
        landscapeReady = null;
        landscapeRequested = false;
        showLandscapes();
    }

    /** The music arrival already fades this prepared first photo and its credit. */
    public void usePreparedLandscape() { musicPreparedPhoto = photographs.current(); }

    private float landscapeReveal() {
        return photographs.current() != null && photographs.current() == musicPreparedPhoto
                && photographs.departing() == null ? 1 : photographs.reveal();
    }

    private float landscapeCreditReveal() {
        return photographs.current() == musicPreparedPhoto && musicPreparedPhoto != null
                ? 1 : photographs.creditReveal();
    }

    private void landscapeChanged() {
        if (musicPreparedPhoto != photographs.current()) musicPreparedPhoto = null;
        invalidate();
        if (landscapeReady != null && photographs.ready()) {
            Runnable ready = landscapeReady;
            landscapeReady = null;
            // Keep the prepared pixels through the music departure and its zero-alpha arrival.
            showLandscapes();
            ready.run();
        }
    }

    public void coveredByOpaqueCard(boolean covered) {
        coveredByOpaqueCard = covered;
        showLandscapes();
        if (!covered) invalidate();
    }

    /** Only the music screen recalls or dismisses its two corner marks and their halos. */
    public void musicHeaderAlpha(float alpha) {
        float hidden = 1 - Math.max(0, Math.min(1, alpha));
        if (musicHeaderHidden == hidden) return;
        musicHeaderHidden = hidden;
        invalidate();
    }

    @Override public void invalidate() {
        if (!coveredByOpaqueCard) super.invalidate();
    }

    private void showLandscapes() {
        if (!isAttachedToWindow()) return;
        landscapes.show(this, sceneVisible && !coveredByOpaqueCard
                && (landscapeAlpha > 0 || landscapeRequested),
                getWidth(), getHeight(), landscapeChanged);
    }

    private void drawLandscape(Canvas canvas, Bitmap image, float alpha) {
        if (image == null || alpha <= 0) return;
        CardSceneGeometry.cover(image.getWidth(), image.getHeight(), getWidth(),
                getHeight(), cover);
        drawn.set(cover[0], cover[1], cover[2], cover[3]);
        landscape.setAlpha(Math.round(alpha * 255));
        canvas.drawBitmap(image, null, drawn, landscape);
    }

    @Override protected void onDraw(Canvas canvas) {
        if (coveredByOpaqueCard) return;
        int width = getWidth();
        int height = getHeight();
        canvas.drawColor(ground);
        if (!landscapeAbove) drawLandscapeLayer(canvas, width, height);
        if (artworkBackground != null) {
            artworkBackground.setBounds(0, 0, width, height);
            artworkBackground.draw(canvas);
        }
        if (landscapeAbove) drawLandscapeLayer(canvas, width, height);
        if (musicHeaderHidden < 1) {
            int header = musicHeaderHidden > 0 ? canvas.saveLayerAlpha(0, 0, width, height,
                    Math.round((1 - musicHeaderHidden) * 255)) : -1;
            drawLogo(canvas, width, height);
            drawClock(canvas, width, height);
            if (header >= 0) canvas.restoreToCount(header);
        }
        float shownCredit = creditAlpha * landscapeCreditReveal();
        if (shownCredit > 0) {
            int layer = shownCredit < 1 ? canvas.saveLayerAlpha(0, 0, width, height,
                    Math.round(shownCredit * 255)) : -1;
            drawCredit(canvas, width, height);
            if (layer >= 0) canvas.restoreToCount(layer);
        }
    }

    /** The credit follows the visible photo share, even when its outgoing layer stays opaque. */
    private int artworkHeaderAlpha() {
        return artworkBackground == null ? 0 : CardArtworkHeader.alpha(creditAlpha);
    }

    private void drawLandscapeLayer(Canvas canvas, int width, int height) {
        if (landscapeAlpha <= 0) return;
        int layer = landscapeAlpha < 1 ? canvas.saveLayerAlpha(0, 0, width, height,
                Math.round(landscapeAlpha * 255)) : -1;
        // A failed photograph still fades to a complete dark scene.
        canvas.drawColor(ground);
        drawLandscape(canvas, photographs.departing(), 1);
        drawLandscape(canvas, photographs.current(), landscapeReveal());
        canvas.drawRect(0, 0, width, height, gradient);
        canvas.drawColor(veil);
        canvas.drawColor(landscapeShade);
        if (layer >= 0) canvas.restoreToCount(layer);
    }

    /** The current photograph's data, kept inside the screen and clear of the glass cards. */
    private void drawCredit(Canvas canvas, int width, int height) {
        String credit = photographs.credit();
        if (credit.isEmpty()) return;
        CardLandscapeCredit.Placement placement = creditPlacement(credit, width, height);
        drawn.set(placement.left(), placement.top(), placement.right(), placement.bottom());
        canvas.drawRoundRect(drawn, creditRadius, creditRadius, attributionGround);
        int saved = canvas.save();
        canvas.translate(placement.textLeft(), placement.baseline());
        canvas.scale(placement.scale(), placement.scale());
        canvas.drawText(credit, 0, 0, attribution);
        canvas.restoreToCount(saved);
    }

    private CardLandscapeCredit.Placement creditPlacement(String text, int width, int height) {
        if (placedCredit == null || !text.equals(placedText)
                || width != placedWidth || height != placedHeight) {
            attribution.getFontMetrics(creditMetrics);
            placedCredit = CardLandscapeCredit.place(width, height, attribution.measureText(text),
                    creditMetrics.ascent, creditMetrics.descent, creditMargin, creditInset);
            placedText = text;
            placedWidth = width;
            placedHeight = height;
        }
        return placedCredit;
    }

    /** The wordmark keeps its own red and proportions above a local soft shadow. */
    private void drawLogo(Canvas canvas, int width, int height) {
        logoShadow.draw(canvas, width * logoLeft, height * logoTop,
                CardHeaderLogo.width(logoHeight), logoHeight, artworkHeaderAlpha());
        int saved = canvas.save();
        canvas.translate(width * logoLeft, height * logoTop);
        float scale = CardHeaderLogo.scale(logoHeight);
        canvas.scale(scale, scale);
        logo.draw(canvas);
        canvas.restoreToCount(saved);
    }

    /** The time, its right edge where the design puts it, its line box from the top. */
    private void drawClock(Canvas canvas, int width, int height) {
        clock.getFontMetrics(clockMetrics);
        float top = height * clockTop;
        float textWidth = clock.measureText(time);
        float left = CardSceneGeometry.leftOfRightAligned(width, clockRight, textWidth);
        float baseline = clockMetrics.leading / 2 - clockMetrics.ascent;
        clockShadow.draw(canvas, left, top, textWidth,
                clockMetrics.descent - clockMetrics.ascent, artworkHeaderAlpha());
        canvas.drawText(time, left, top + baseline, clock);
    }
}
