package tv.mooncast.receiver;

import android.content.Context;
import android.content.res.Resources;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;
import tv.mooncast.receiver.hud.HudPanelRow;
import tv.mooncast.receiver.media.CaptionPanel;
import tv.mooncast.receiver.media.SubtitleStyle;
import tv.mooncast.receiver.media.SubtitleStyle.Appearance;
import tv.mooncast.receiver.media.SubtitleStyle.Colour;
import tv.mooncast.receiver.media.SubtitleStyle.Size;

/**
 * The words and the samples of the side panel of the subtitles for the look of subtitles,
 * as the reference player has them ({@code SubtitleSettingsPanel}): the title of each page,
 * the rows "Size" and "Appearance" after the subtitles, the rows of the pages they open,
 * each with "Aa" in its size or in its look, or the square of its colour, and the preview
 * of the style under them. What the remote does there is {@link CaptionPanel}'s.
 */
final class HudStyleRows {
    /** The "Aa" of a size and the preview text at such a share of the points of a size, in sp. */
    static final float SIZE_SAMPLE = 0.65f;
    static final float PREVIEW = 0.75f;
    /** The height of a line of the preview text, to the size of that text. */
    static final float PREVIEW_LINE = 1.23f;

    private static final int[] SIZES = {R.string.hud_style_small, R.string.hud_style_medium,
            R.string.hud_style_large, R.string.hud_style_extra_large};
    private static final int[] LOOKS = {R.string.hud_style_white_with_shadow,
            R.string.hud_style_white_on_dark_background,
            R.string.hud_style_yellow_on_dark_background, R.string.hud_style_custom};
    /** What the row of the looks says of each, after its label. */
    private static final int[] SUMMARIES = {R.string.hud_style_white_with_shadow,
            R.string.hud_style_dark_background, R.string.hud_style_yellow_on_dark_background,
            R.string.hud_style_custom};
    private static final int[] COLOURS = {R.string.hud_style_white, R.string.hud_style_yellow,
            R.string.hud_style_cyan, R.string.hud_style_green, R.string.hud_style_pink,
            R.string.hud_style_blue, R.string.hud_style_black, R.string.hud_style_grey};

    private HudStyleRows() {}

    static String title(Resources resources, CaptionPanel.Page page) {
        switch (page) {
            case SIZE: return resources.getString(R.string.hud_style_subtitle_size);
            case APPEARANCE: return resources.getString(R.string.hud_style_appearance);
            case CUSTOM: return resources.getString(R.string.hud_style_custom);
            case TEXT_COLOUR: return resources.getString(R.string.hud_style_text_colour);
            case BACKGROUND_COLOUR:
                return resources.getString(R.string.hud_style_background_colour);
            case OPACITY: return resources.getString(R.string.hud_style_background_opacity);
            default: return resources.getString(R.string.hud_panel_subtitles);
        }
    }

    /** A row of the look of the page shown: on the first page, one of those after the subtitles. */
    static HudPanelRow row(Context context, CaptionPanel panel, int row) {
        Resources resources = context.getResources();
        SubtitleStyle style = panel.style();
        boolean chosen = panel.chosen(row);
        switch (panel.page()) {
            case SUBTITLES:
                return row == panel.sizeRow()
                        ? opens(context, R.string.hud_style_size, SIZES[style.size.ordinal()])
                        : opens(context, R.string.hud_style_appearance,
                                SUMMARIES[style.appearance.ordinal()]);
            case SIZE: {
                Size size = Size.values()[row];
                HudPanelRow line = choice(context, SIZES[row], chosen);
                TextView sample = text(context, 0xFFFFFFFF,
                        sp(resources, size.points * SIZE_SAMPLE));
                // One width for the four, the largest one's, so that their labels align.
                line.lead(sample, column(context, sp(resources,
                        Size.EXTRA_LARGE.points * SIZE_SAMPLE), 0), -2);
                return line;
            }
            case APPEARANCE: {
                Appearance look = Appearance.values()[row];
                HudPanelRow line = new HudPanelRow(context, resources.getString(LOOKS[row]),
                        null, chosen, look == Appearance.CUSTOM, true);
                if (look == Appearance.CUSTOM) {
                    ImageView glyph = new ImageView(context);
                    glyph.setImageResource(R.drawable.hud_filter);
                    int side = px(resources, R.dimen.hud_style_glyph);
                    line.lead(glyph, side, side);
                } else {
                    line.lead(swatch(context, style.with(look)), column(context,
                            resources.getDimension(R.dimen.hud_style_swatch_text),
                            px(resources, R.dimen.hud_style_swatch_padding)), -1);
                }
                return line;
            }
            case CUSTOM:
                return custom(context, style, row);
            case OPACITY:
                return new HudPanelRow(context, resources.getString(
                        R.string.hud_style_opacity_percent, SubtitleStyle.OPACITIES[row]),
                        null, chosen, false, true);
            default: {
                HudPanelRow line = choice(context, COLOURS[row], chosen);
                int side = px(resources, R.dimen.hud_style_colour);
                line.lead(colour(context, Colour.values()[row]), side, side);
                return line;
            }
        }
    }

    /** The preview: the sample caption drawn in {@code style}, as the captions are. */
    static void preview(TextView sample, SubtitleStyle style) {
        Resources resources = sample.getResources();
        float size = sp(resources, style.size.points * PREVIEW);
        sample.setTextSize(TypedValue.COMPLEX_UNIT_PX, size);
        sample.setLineHeight(Math.round(size * PREVIEW_LINE));
        sample.setTextColor(style.words());
        GradientDrawable plate = new GradientDrawable();
        plate.setColor(style.plate());
        plate.setCornerRadius(resources.getDimension(R.dimen.hud_style_preview_corner));
        sample.setBackground(plate);
        if (style.hasShadow()) {
            sample.setShadowLayer(resources.getDimension(R.dimen.hud_style_preview_blur), 0,
                    resources.getDimension(R.dimen.hud_style_preview_drop), 0xFF000000);
        } else {
            sample.setShadowLayer(0, 0, 0, 0);
        }
    }

    private static HudPanelRow custom(Context context, SubtitleStyle style, int row) {
        Resources resources = context.getResources();
        switch (row) {
            case CaptionPanel.TEXT_ROW:
                return new HudPanelRow(context, resources.getString(
                        R.string.hud_style_text_colour), resources.getString(
                        COLOURS[style.text.ordinal()]), false, true, true);
            case CaptionPanel.BACKGROUND_ROW:
                return new HudPanelRow(context, resources.getString(
                        R.string.hud_style_background_colour), resources.getString(
                        COLOURS[style.background.ordinal()]), false, true, true);
            case CaptionPanel.OPACITY_ROW:
                return new HudPanelRow(context, resources.getString(
                        R.string.hud_style_background_opacity), resources.getString(
                        R.string.hud_style_opacity_percent, style.opacity), false, true, true);
            default:
                return new HudPanelRow(context, resources.getString(R.string.hud_style_shadow),
                        resources.getString(style.shadow ? R.string.hud_style_shadow_on
                                : R.string.hud_style_shadow_off), style.shadow, false, true);
        }
    }

    private static HudPanelRow opens(Context context, int label, int value) {
        Resources resources = context.getResources();
        return new HudPanelRow(context, resources.getString(label),
                resources.getString(value), false, true, true);
    }

    private static HudPanelRow choice(Context context, int label, boolean chosen) {
        return new HudPanelRow(context, context.getResources().getString(label), null, chosen,
                false, true);
    }

    /** "Aa" in a look, on its plate and with its shadow, in the middle of its column. */
    private static View swatch(Context context, SubtitleStyle style) {
        Resources resources = context.getResources();
        FrameLayout box = new FrameLayout(context);
        TextView sample = text(context, style.words(),
                resources.getDimension(R.dimen.hud_style_swatch_text));
        GradientDrawable plate = new GradientDrawable();
        plate.setColor(style.plate());
        plate.setCornerRadius(resources.getDimension(R.dimen.hud_style_swatch_corner));
        sample.setBackground(plate);
        int pad = px(resources, R.dimen.hud_style_swatch_padding);
        sample.setPadding(pad, pad, pad, pad);
        if (style.hasShadow()) {
            sample.setShadowLayer(resources.getDimension(R.dimen.hud_style_swatch_blur), 0, 0,
                    0xFF000000);
        }
        box.addView(sample, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
        return box;
    }

    /**
     * The column of the samples, the reference's, or as wide as their "Aa" at {@code size}
     * and its margin on each side, when the television's text size makes it wider.
     */
    private static int column(Context context, float size, int margin) {
        Resources resources = context.getResources();
        float words = text(context, 0, size).getPaint().measureText(
                resources.getString(R.string.hud_style_sample));
        return Math.max(px(resources, R.dimen.hud_style_sample_width),
                (int) Math.ceil(words) + 2 * margin);
    }

    private static View colour(Context context, Colour colour) {
        Resources resources = context.getResources();
        GradientDrawable square = new GradientDrawable();
        square.setColor(colour.argb);
        square.setCornerRadius(resources.getDimension(R.dimen.hud_style_colour_corner));
        square.setStroke(Math.max(1, px(resources, R.dimen.hud_style_colour_rim)),
                resources.getColor(R.color.hud_style_colour_rim, null));
        View view = new View(context);
        view.setBackground(square);
        return view;
    }

    private static TextView text(Context context, int colour, float size) {
        TextView view = new TextView(context);
        view.setText(R.string.hud_style_sample);
        view.setTextColor(colour);
        view.setTextSize(TypedValue.COMPLEX_UNIT_PX, size);
        view.setIncludeFontPadding(false);
        view.setSingleLine(true);
        view.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        return view;
    }

    private static float sp(Resources resources, float sp) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sp,
                resources.getDisplayMetrics());
    }

    private static int px(Resources resources, int id) {
        return resources.getDimensionPixelSize(id);
    }
}
