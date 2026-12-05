package tv.mooncast.receiver;

import android.content.res.ColorStateList;
import android.content.res.Resources;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.Interpolator;
import android.view.animation.PathInterpolator;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import java.util.Arrays;
import tv.mooncast.receiver.hud.CaptionRoom;
import tv.mooncast.receiver.hud.FocusFrame;
import tv.mooncast.receiver.hud.HudShadeDrawable;
import tv.mooncast.receiver.hud.HudTitle;
import tv.mooncast.receiver.media.HudFocus;
import tv.mooncast.receiver.media.HudLook;
import tv.mooncast.receiver.media.HudTouch;
import tv.mooncast.receiver.media.HudTracks;
import tv.mooncast.receiver.media.Overlay;

/**
 * The views of {@code res/layout/media_hud.xml}, the HUD of a video, full or minimal.
 * Their bottom band rises while fading in and sinks while fading out on dedicated HUD
 * timings; the title, top band and veil fade in place. Its title takes the largest size that holds
 * it on two lines and stands above the captions ({@link HudTitle}). Under the playback bar,
 * choices open the quality, audio, subtitle and speed lists ({@link HudChoiceRows}). The minimal HUD, its button and its
 * line, lays the same veil, so that they read on a bright picture. It draws what an
 * {@link Overlay} says, and the focus where {@link HudFocus} has it, as {@link HudLook} has
 * them, and decides nothing. On a screen narrower than 600 dp some of its sizes differ
 * ({@code res/values/hud_fit.xml}), given again each time the screen turns.
 */
final class MediaHud {
    /** FastOutSlowInEasing of Compose, the curve of the HUD of the reference layout (hud/FastOutSlowIn). */
    private static final Interpolator CURVE = new PathInterpolator(0.4f, 0f, 0.2f, 1f);

    private final View root;
    private final View shade;
    private final View controls;
    private final HudMotion fullMotion;
    private final HudMotion minimalMotion;
    private final View heading;
    private final View top;
    private final View band;
    private final View volume;
    private final LinearLayout quick;
    private final TextView title;
    private final TextView channelLine;
    private final ImageView playSign;
    private final FocusFrame hideTile;
    private final ImageView hide;
    private final FocusFrame play;
    private final FocusFrame bar;
    private final View track;
    private final View minimal;
    private final FocusFrame minimalPlay;
    private final ImageView minimalSign;
    private final ProgressBar minimalProgress;
    private final HudChoiceRows choices;
    private final ColorStateList iconFocused;
    private final MediaTimes times;
    private final Resources resources;
    /** What the HUD shows now. */
    private HudLook look = HudLook.NONE;
    private String words;
    /** How high the captions on the screen stand, in pixels ({@link HudTitle#bottom}). */
    private float[] captionsHeights = new float[0];

    MediaHud(View root) {
        this.root = root.findViewById(R.id.media_hud);
        shade = root.findViewById(R.id.media_hud_shade);
        controls = root.findViewById(R.id.media_hud_controls);
        heading = root.findViewById(R.id.media_hud_heading);
        top = root.findViewById(R.id.media_hud_top);
        band = root.findViewById(R.id.media_hud_band);
        volume = root.findViewById(R.id.volume);
        quick = root.findViewById(R.id.media_hud_quick);
        title = root.findViewById(R.id.media_hud_title);
        channelLine = root.findViewById(R.id.media_hud_title_line);
        playSign = root.findViewById(R.id.media_hud_play_sign);
        // "En direct" for a stream without end, over the line with nothing of it played,
        // where the reference layout writes a dash.
        times = new MediaTimes(controls);
        resources = root.getResources();
        hideTile = root.findViewById(R.id.media_hud_hide_tile);
        hide = root.findViewById(R.id.media_hud_hide);
        play = root.findViewById(R.id.media_hud_play);
        bar = root.findViewById(R.id.media_hud_bar);
        track = bar.findViewById(R.id.media_times_progress);
        minimal = root.findViewById(R.id.media_hud_minimal);
        fullMotion = new HudMotion(controls, shade, band, band::getHeight);
        minimalMotion = new HudMotion(minimal, shade, minimal, band::getHeight);
        HudMotion.shareVeil(fullMotion, minimalMotion);
        minimalPlay = root.findViewById(R.id.media_hud_minimal_play);
        minimalSign = root.findViewById(R.id.media_hud_minimal_play_sign);
        minimalProgress = root.findViewById(R.id.media_hud_minimal_progress);
        choices = new HudChoiceRows(root);
        iconFocused = ColorStateList.valueOf(resources.getColor(R.color.hud_icon_focused, null));
        // A tile with the focus, the reference layout: the arrow and the bar on a
        // blue ground; the button, prominent, turns white and grows, cut round.
        int focusGround = resources.getColor(R.color.hud_focus_ground, null);
        hideTile.focusedGround(focusGround);
        bar.focusedGround(focusGround);
        play.focusedTint(resources.getColor(R.color.hud_play_focused, null));
        play.focusedScale(resources.getFloat(R.dimen.hud_focus_scale));
        play.setClipToOutline(true);
        // The button of the minimal HUD is the same tile, the reference layout.
        minimalPlay.focusedTint(resources.getColor(R.color.hud_play_focused, null));
        minimalPlay.focusedScale(resources.getFloat(R.dimen.hud_focus_scale));
        minimalPlay.setClipToOutline(true);
        shade.setBackground(new HudShadeDrawable());
        // The band and its followers must reach the new layout in the same painted frame.
        band.getViewTreeObserver().addOnPreDrawListener(
                new android.view.ViewTreeObserver.OnPreDrawListener() {
                    private int aligned = -1;
                    @Override public boolean onPreDraw() {
                        int height = band.getHeight();
                        if (height == aligned || quick.getHeight() == 0) return true;
                        aligned = height;
                        alignBand();
                        volume.requestLayout();
                        return false;
                    }
                });
        // Its ceiling follows the height of the title and of the screen.
        heading.addOnLayoutChangeListener((view, left, top, right, bottom, oldLeft, oldTop,
                oldRight, oldBottom) -> {
            if (top != oldTop || bottom != oldBottom) rise();
        });
        // Posted: nothing is resized in the middle of the layout pass that reports it.
        this.root.addOnLayoutChangeListener((view, left, top, right, bottom, oldLeft, oldTop,
                oldRight, oldBottom) -> {
            if (right - left != oldRight - oldLeft) view.post(this::sized);
        });
    }

    /** Reports painted frames so captions never cross controls which are still visible. */
    void frames(Runnable listener) {
        fullMotion.frames(listener);
        minimalMotion.frames(listener);
    }

    boolean choicesOnRow() { return quick.getOrientation() == LinearLayout.HORIZONTAL; }

    boolean fullDrawn() { return fullMotion.drawn(); }

    float room() { return Math.max(fullMotion.room(), minimalMotion.room()); }

    float distance() { return fullMotion.distance(); }

    /** At rest captions stand 14 dp above the play row, not at the travel distance. */
    float captionsBottom() {
        return HudMotion.captionBottom(band.getHeight(), band.getPaddingTop(),
                resources.getDimension(R.dimen.hud_captions_above_play));
    }

    /** Puts as much of the HUD up as {@code shown} says, with what it says, or takes it away. */
    void show(Overlay shown) {
        choices.speed(shown.speed);
        HudLook now = look.shown(shown);
        if (now.full()) {
            titled(shown.hudTitle());
            channel(shown.hudChannel());
            sign(playSign, shown.paused);
            times.show(shown);
            choices.playing(shown.tracks);
        }
        if (now.minimal()) {
            sign(minimalSign, shown.paused);
            minimalProgress.setProgress(shown.thousandths);
        }
        apply(now);
    }

    /**
     * Shows the focus on {@code focused}, or on nothing for null, in the HUD that is up
     * ({@link HudLook}): a pictogram of the top is then black on a white disc (the reference layout
     *).
     */
    void focus(HudFocus.Control focused) {
        apply(look.focused(focused));
    }

    /**
     * What a touch at ({@code x}, {@code y}) of the window reached of the HUD drawn: a
     * control within the least a finger needs around it, the button of the minimal HUD
     * when it is up, or nothing, as with no HUD up ({@link HudTouch}).
     */
    HudTouch.Target touched(float x, float y) {
        float least = resources.getDimension(R.dimen.hud_touch_least);
        if (look.minimal()) {
            return reaches(minimalPlay, x, y, least, 0) ? HudTouch.Target.PLAY
                    : HudTouch.Target.NOTHING;
        }
        if (!look.full()) return HudTouch.Target.NOTHING;
        // The button first: the bar, reached beside its ends, comes near it.
        if (reaches(play, x, y, least, 0)) return HudTouch.Target.PLAY;
        if (reaches(hideTile, x, y, least, 0)) return HudTouch.Target.HIDE;
        if (reaches(bar, x, y, least, least / 2)) return HudTouch.Target.BAR;
        return HudTouch.Target.NOTHING;
    }

    /**
     * How far along the line of the bar a touch at {@code x} of the window is, in
     * thousandths.
     */
    int along(float x) {
        int[] at = new int[2];
        track.getLocationInWindow(at);
        return HudTouch.along(x, at[0], at[0] + track.getWidth());
    }

    private static boolean reaches(View control, float x, float y, float least,
            float beside) {
        int[] at = new int[2];
        control.getLocationInWindow(at);
        return HudTouch.reaches(x, y, at[0], at[1], at[0] + control.getWidth(),
                at[1] + control.getHeight(), least, beside);
    }

    /** Takes the HUD away at once, veil and all. */
    void clear() {
        choices.speed(0);
        apply(HudLook.NONE);
        fullMotion.clear();
        minimalMotion.clear();
    }

    /**
     * Draws {@code now} whole: the minimal HUD, the focus, the controls of the full HUD and
     * the veil of either. Only a change of visibility starts a move.
     */
    private void apply(HudLook now) {
        if (look.full() != now.full() || look.minimal() != now.minimal()) {
            HudMotion.showTogether(fullMotion, minimalMotion, now.full(), now.minimal());
        }
        look = now;
        if (now.minimal()) minimalPlay.focused(now.minimalFocused());
        if (!now.full()) return;
        HudFocus.Control focused = now.fullFocus();
        boolean onHide = focused == HudFocus.Control.HIDE;
        hideTile.focused(onHide);
        hide.setBackgroundResource(onHide ? R.drawable.hud_icon_disc : 0);
        hide.setImageTintList(onHide ? iconFocused : null);
        play.focused(focused == HudFocus.Control.PLAY);
        bar.focused(focused == HudFocus.Control.BAR);
        choices.focus(focused);
    }

    void tracks(tv.mooncast.receiver.media.TelevisionTracks tracks) { choices.attach(tracks); }

    /** The sign in a play button: a pause while the video plays, play while it is paused. */
    private void sign(ImageView sign, boolean paused) {
        sign.setImageResource(paused ? R.drawable.hud_play : R.drawable.hud_pause);
        sign.setContentDescription(paused ? resources.getString(R.string.media_paused) : null);
    }

    /**
     * The captions on the screen stand so high, in pixels: the title stands above those that
     * would reach it.
     */
    void captions(float[] heights) {
        if (Arrays.equals(captionsHeights, heights)) return;
        captionsHeights = heights;
        rise();
    }

    /**
     * Moves the title above the captions last told, from where the screen has it now
     * ({@code hud_fit_title_bottom}), which a telephone that turns changes. Above captions
     * too high for its column to stay under the band at the top, it stops at that ceiling
     * and fades, and comes back once they are lower.
     */
    private void rise() {
        rise(((ViewGroup.MarginLayoutParams) heading.getLayoutParams()).bottomMargin,
                captionsHeights, resources.getDimension(R.dimen.hud_title_above_captions));
    }

    private void rise(float least, float[] captions, float gap) {
        float ceiling = ceiling();
        boolean above = HudTitle.bottom(least, captions, gap) <= ceiling;
        heading.animate().cancel();
        heading.animate().translationY(HudTitle.shift(least, captions, gap, ceiling))
                .alpha(above ? 1 : 0)
                .setDuration(millis(R.integer.hud_title_rise_millis)).setInterpolator(CURVE);
    }

    /** The highest the bottom of the title column stands, its top under the band at the top. */
    private float ceiling() {
        if (controls.getHeight() == 0) return Float.MAX_VALUE;
        return controls.getHeight() - heading.getHeight() - CaptionRoom.above(Overlay.Hud.FULL,
                resources.getDimensionPixelSize(R.dimen.hud_top_padding_vertical),
                resources.getDimensionPixelSize(R.dimen.hud_icon_box));
    }

    private long millis(int id) {
        return resources.getInteger(id);
    }

    private void titled(String title) {
        String now = HudTitle.words(title);
        if (now == null ? words == null : now.equals(words)) return;
        words = now;
        this.title.setText(now);
        this.title.setVisibility(now == null ? View.GONE : View.VISIBLE);
        fit();
    }

    private void channel(String channel) {
        String text = channel == null ? "" : channel;
        if (text.contentEquals(channelLine.getText())) return;
        channelLine.setText(text);
        channelLine.setVisibility(channel == null ? View.INVISIBLE : View.VISIBLE);
    }

    /**
     * The screen has a new width: the HUD takes the sizes of a screen so wide
     * ({@link #fitted}), and its title stands above the captions from its new place. The
     * title column is 55 % as wide as what the margin of the title leaves of the screen, and
     * its title is sized again to that width.
     */
    private void sized() {
        fitted();
        rise();
        int width = Math.round(resources.getFraction(R.fraction.hud_title_width, 1, 1)
                * (root.getWidth() - resources.getDimension(R.dimen.hud_fit_title_start)));
        ViewGroup.LayoutParams params = heading.getLayoutParams();
        if (width <= 0 || params.width == width) return;
        params.width = width;
        heading.setLayoutParams(params);
        fit();
    }

    /**
     * Gives the HUD the sizes that differ on a narrow screen ({@code res/values/hud_fit.xml}),
     * as the resources have them now. The layout gave them once, from the screen it was made
     * on, and that screen is not made anew when a telephone turns.
     */
    private void fitted() {
        sides(top, R.dimen.hud_fit_top_padding_horizontal);
        sides(band, R.dimen.hud_fit_band_padding_horizontal);
        sides(minimal, R.dimen.hud_fit_minimal_padding_horizontal);
        // Its button where that of the full HUD stands, whose band is higher when narrow.
        minimal.setPaddingRelative(minimal.getPaddingStart(), minimal.getPaddingTop(),
                minimal.getPaddingEnd(),
                resources.getDimensionPixelSize(R.dimen.hud_fit_minimal_padding_bottom));
        ViewGroup.MarginLayoutParams column =
                (ViewGroup.MarginLayoutParams) heading.getLayoutParams();
        column.setMarginStart(resources.getDimensionPixelSize(R.dimen.hud_fit_title_start));
        column.bottomMargin = resources.getDimensionPixelSize(R.dimen.hud_fit_title_bottom);
        heading.setLayoutParams(column);
        // The stack can grow to fit the available choices.
        quick.setMinimumHeight(resources.getDimensionPixelSize(R.dimen.hud_fit_quick_row_height));
        alignBand();
    }

    /** Measured rows, including large fonts, also place the minimal button and the title. */
    private void alignBand() {
        if (quick.getHeight() == 0) return;
        int bottom = band.getPaddingBottom() + quick.getHeight()
                + resources.getDimensionPixelSize(R.dimen.hud_band_spacing);
        if (minimal.getPaddingBottom() != bottom) {
            minimal.setPaddingRelative(minimal.getPaddingStart(), minimal.getPaddingTop(),
                    minimal.getPaddingEnd(), bottom);
        }
        ViewGroup.MarginLayoutParams column =
                (ViewGroup.MarginLayoutParams) heading.getLayoutParams();
        int titleBottom = band.getHeight()
                + resources.getDimensionPixelSize(R.dimen.hud_title_above_captions);
        if (column.bottomMargin != titleBottom) {
            column.bottomMargin = titleBottom;
            heading.setLayoutParams(column);
        }
    }

    private void sides(View view, int padding) {
        int side = resources.getDimensionPixelSize(padding);
        view.setPaddingRelative(side, view.getPaddingTop(), side, view.getPaddingBottom());
    }

    /**
     * Gives the title the largest size that holds it, on its lines and within the height
     * the reference layout allows it, each line as high as its size.
     */
    private void fit() {
        int width = heading.getLayoutParams().width;
        if (words == null || width <= 0) return;
        TextPaint paint = new TextPaint(title.getPaint());
        int lines = resources.getInteger(R.integer.hud_title_lines);
        float highest = resources.getDimension(R.dimen.hud_title_height_max);
        int size = HudTitle.size(sp -> {
            StaticLayout laid = laid(paint, sp, width);
            return HudTitle.holds(laid.getLineCount(), laid.getHeight(), lines, highest);
        }, sp(R.dimen.hud_title_size_min), sp(R.dimen.hud_title_size_max));
        float pixels = px(size);
        title.setTextSize(TypedValue.COMPLEX_UNIT_PX, pixels);
        title.setLineHeight(Math.round(pixels));
    }

    /** The title laid out at {@code sp}, each of its lines as high as that size. */
    private StaticLayout laid(TextPaint paint, int sp, int width) {
        float pixels = px(sp);
        paint.setTextSize(pixels);
        int natural = paint.getFontMetricsInt(null);
        return StaticLayout.Builder.obtain(words, 0, words.length(), paint, width)
                .setIncludePad(false)
                .setLineSpacing(Math.round(pixels) - natural, 1)
                .build();
    }

    private int sp(int id) {
        TypedValue value = new TypedValue();
        resources.getValue(id, value, true);
        return Math.round(TypedValue.complexToFloat(value.data));
    }

    private float px(int sp) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sp,
                resources.getDisplayMetrics());
    }
}
