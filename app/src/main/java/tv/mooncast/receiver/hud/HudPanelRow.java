package tv.mooncast.receiver.hud;

import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Resources;
import android.graphics.Typeface;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import tv.mooncast.receiver.R;

/**
 * One row of a side panel of the HUD, the choice row of the reference player: its label at
 * the start, after the sample of what it chooses when it has one, then its value, then the
 * mark of the row chosen or the chevron of a row that opens a page of its own. With the focus, it has the halo and the ground of a tile
 * ({@link FocusFrame}), white at 5 % in a white frame, and a red stroke at its start. A row
 * that cannot be chosen has its label greyed. It takes no focus of Android: the screen
 * says which row has it.
 */
public final class HudPanelRow {
    /** Semi-bold, as the label of the chosen row and the title of the panel are. */
    public static final Typeface SEMI_BOLD = Typeface.create(Typeface.DEFAULT, 600, false);

    public final FocusFrame frame;
    private final FrameLayout inside;
    private final View stroke;
    private final LinearLayout line;
    private final int spacing;
    private final TextView label;
    private final TextView value;
    private final ImageView mark;
    private final boolean enabled;

    /**
     * @param value what stands after the label, or null for nothing
     * @param chosen the row chosen, marked; {@code chevron} for a row that opens a page
     */
    public HudPanelRow(Context context, String label, String value, boolean chosen,
            boolean chevron, boolean enabled) {
        Resources resources = context.getResources();
        this.enabled = enabled;
        frame = new FocusFrame(context, null);
        frame.focusedGround(resources.getColor(R.color.hud_focus_ground, null));
        frame.setFocusable(false);
        frame.setSelected(chosen);
        frame.setEnabled(enabled);
        inside = new FrameLayout(context);
        frame.addView(inside, new FrameLayout.LayoutParams(-1, -1));
        stroke = new View(context);
        stroke.setBackgroundResource(R.drawable.hud_panel_stroke);
        stroke.setVisibility(View.INVISIBLE);
        FrameLayout.LayoutParams strokeAt = new FrameLayout.LayoutParams(
                size(resources, R.dimen.hud_panel_stroke_width),
                size(resources, R.dimen.hud_panel_stroke_height),
                Gravity.START | Gravity.CENTER_VERTICAL);
        strokeAt.setMarginStart(size(resources, R.dimen.hud_panel_stroke_start));
        inside.addView(stroke, strokeAt);
        line = new LinearLayout(context);
        line.setOrientation(LinearLayout.HORIZONTAL);
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.setPaddingRelative(size(resources, R.dimen.hud_panel_row_padding_start), 0,
                size(resources, R.dimen.hud_panel_row_padding_end), 0);
        inside.addView(line, new FrameLayout.LayoutParams(-1, -1));
        spacing = size(resources, R.dimen.hud_panel_row_spacing);
        this.label = text(context, label, R.dimen.hud_panel_label_size,
                resources.getColor(enabled ? R.color.hud_text : R.color.hud_panel_muted, null));
        if (chosen) this.label.setTypeface(SEMI_BOLD);
        line.addView(this.label, new LinearLayout.LayoutParams(0, -2, 1));
        this.value = text(context, value, R.dimen.hud_panel_value_size,
                resources.getColor(R.color.hud_panel_value, null));
        this.value.setMaxWidth(size(resources, R.dimen.hud_panel_value_width_max));
        this.value.setVisibility(value == null || value.isEmpty() ? View.GONE : View.VISIBLE);
        LinearLayout.LayoutParams valueAt = new LinearLayout.LayoutParams(-2, -2);
        valueAt.setMarginStart(spacing);
        line.addView(this.value, valueAt);
        mark = new ImageView(context);
        mark.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        int markSize = size(resources, chosen ? R.dimen.hud_panel_check : R.dimen.hud_panel_chevron);
        if (chosen) {
            mark.setImageResource(R.drawable.hud_check);
        } else if (chevron) {
            mark.setImageResource(R.drawable.hud_chevron);
            mark.setImageTintList(ColorStateList.valueOf(
                    resources.getColor(R.color.hud_panel_value, null)));
        }
        mark.setVisibility(chosen || chevron ? View.VISIBLE : View.GONE);
        LinearLayout.LayoutParams markAt = new LinearLayout.LayoutParams(markSize, markSize);
        markAt.setMarginStart(spacing);
        line.addView(mark, markAt);
    }

    /** A view before the label, as wide and high as given: the sample of a choice. */
    public void lead(View sample, int width, int height) {
        sample.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams at = new LinearLayout.LayoutParams(width, height);
        at.setMarginEnd(spacing);
        line.addView(sample, 0, at);
    }

    public CharSequence label() { return label.getText(); }
    public CharSequence value() { return value.getText(); }
    public boolean chosen() { return frame.isSelected(); }
    public boolean enabled() { return enabled; }
    public boolean focused() { return stroke.getVisibility() == View.VISIBLE; }

    /** It has the focus now, or no longer; a row that cannot be chosen never has it. */
    public void focused(boolean now) {
        boolean focused = now && enabled;
        frame.focused(focused);
        inside.setBackgroundResource(focused ? R.drawable.hud_panel_row_focused : 0);
        stroke.setVisibility(focused ? View.VISIBLE : View.INVISIBLE);
    }

    private static TextView text(Context context, String words, int size, int colour) {
        TextView view = new TextView(context);
        view.setText(words == null ? "" : words);
        view.setTextSize(TypedValue.COMPLEX_UNIT_PX, context.getResources().getDimension(size));
        view.setTextColor(colour);
        view.setMaxLines(1);
        view.setSingleLine(true);
        view.setEllipsize(TextUtils.TruncateAt.END);
        view.setIncludeFontPadding(false);
        view.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        return view;
    }

    private static int size(Resources resources, int id) {
        return resources.getDimensionPixelSize(id);
    }
}
