package tv.mooncast.receiver;

import android.content.Context;
import android.content.res.Resources;
import android.graphics.Outline;
import android.graphics.Rect;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;
import tv.mooncast.receiver.hud.FocusFrame;
import tv.mooncast.receiver.hud.HudPanelRow;
import tv.mooncast.receiver.media.CaptionPanel;
import tv.mooncast.receiver.media.HudFocus;
import tv.mooncast.receiver.media.Overlay;
import tv.mooncast.receiver.media.SubtitleStyle;
import tv.mooncast.receiver.media.TelevisionTracks;

/**
 * The side panel of the subtitles, opened by OK on their choice under the bar of the HUD:
 * the settings panel of the reference player, at the right above the bar, in its glass, with
 * a header (back arrow, title, close cross), a thin line, the subtitles of the video as
 * its first rows, then those of their look, which scroll within it when they are many, and
 * under them a preview in that look ({@code values/hud_panel.xml}, {@link HudStyleRows}).
 * It stands at the right in every language, above the choice that opened it, as the row of
 * the choices goes from left to right in every language. What the remote does in it is
 * {@link CaptionPanel}'s; this draws it, and says where it stands for the captions and the
 * volume to keep clear of it. A look chosen is saved at once ({@link SubtitleStyles}), and
 * the captions on the screen take it.
 */
final class HudCaptionPanel {
    private final FrameLayout root;
    private final Resources resources;
    private final CaptionPanel panel = new CaptionPanel();
    private final SubtitleStyles styles;
    private final CaptionPanel.Styles chosen;
    private final LinearLayout box;
    private final TextView title;
    private final ScrollView scroll;
    private final LinearLayout list;
    private final ImageView more;
    private final LinearLayout previewBox;
    private final TextView sample;
    private final HudPanelMotion motion;
    private final List<HudPanelRow> rows = new ArrayList<>();
    private final Runnable changed = this::refresh;
    private Runnable moved = () -> {};
    private TelevisionTracks tracks;
    /** The row a long list opens with at its top, once laid out; -1 for none. */
    private int firstRow = -1;

    HudCaptionPanel(View view) {
        root = view.findViewById(R.id.media_root);
        resources = view.getResources();
        Context context = view.getContext();
        styles = new SubtitleStyles(context);
        chosen = styles::save;
        box = new LinearLayout(context);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackgroundResource(R.drawable.hud_panel_glass);
        box.setElevation(resources.getDimension(R.dimen.hud_panel_elevation));
        box.setOutlineProvider(new GlassOutline(resources.getDimension(R.dimen.hud_panel_corner)));
        box.setClipToOutline(true);
        int pad = px(R.dimen.hud_panel_padding);
        int spacing = px(R.dimen.hud_panel_spacing);
        box.setPadding(pad, pad, pad, pad);
        // The HUD owns remote focus; a touch beside the rows stays in the panel.
        box.setFocusable(false);
        box.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        box.setClickable(true);
        LinearLayout header = new LinearLayout(context);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        // Its bounds reach the edges of the glass, so that the halo of its arrow spills
        // as far as the glass, which cuts it; the rows reach them across.
        header.setClipChildren(false);
        header.setPadding(pad, pad, pad, spacing);
        int icon = px(R.dimen.hud_icon_box);
        FocusFrame backTile = tile(context, R.drawable.hud_back, R.string.hud_panel_back);
        backTile.setOnClickListener(v -> back());
        header.addView(backTile, new LinearLayout.LayoutParams(icon, icon));
        title = new TextView(context);
        title.setTextColor(resources.getColor(R.color.hud_text, null));
        title.setTypeface(HudPanelRow.SEMI_BOLD);
        title.setSingleLine(true);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        title.setIncludeFontPadding(false);
        title.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        int beside = px(R.dimen.hud_panel_title_padding);
        title.setPaddingRelative(beside, 0, beside, 0);
        header.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        FocusFrame closeTile = tile(context, R.drawable.hud_close, R.string.hud_panel_close);
        closeTile.setOnClickListener(v -> close());
        header.addView(closeTile, new LinearLayout.LayoutParams(icon, icon));
        LinearLayout.LayoutParams headerAt = new LinearLayout.LayoutParams(-1,
                pad + icon + spacing);
        headerAt.setMargins(-pad, -pad, -pad, 0);
        box.addView(header, headerAt);
        box.addView(divider(context), new LinearLayout.LayoutParams(-1, divider()));
        scroll = new ScrollView(context);
        scroll.setFocusable(false);
        scroll.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        list = new LinearLayout(context);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setClipChildren(false);
        list.setClipToPadding(false);
        // The rows reach into the padding of the glass, where their halo is seen.
        list.setPadding(pad, 0, pad, 0);
        scroll.addView(list, new ScrollView.LayoutParams(-1, -2));
        LinearLayout.LayoutParams scrollAt = spaced(-1, -2);
        scrollAt.leftMargin = -pad;
        scrollAt.rightMargin = -pad;
        box.addView(scroll, scrollAt);
        more = new ImageView(context);
        more.setImageResource(R.drawable.hud_down);
        more.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        more.setVisibility(View.GONE);
        LinearLayout.LayoutParams moreAt = spaced(px(R.dimen.hud_panel_more),
                px(R.dimen.hud_panel_more));
        moreAt.gravity = Gravity.CENTER_HORIZONTAL;
        box.addView(more, moreAt);
        box.addView(divider(context), spaced(-1, divider()));
        previewBox = new LinearLayout(context);
        previewBox.setOrientation(LinearLayout.VERTICAL);
        TextView named = new TextView(context);
        named.setText(R.string.hud_style_preview);
        named.setTextColor(resources.getColor(R.color.hud_panel_value, null));
        named.setTextSize(TypedValue.COMPLEX_UNIT_PX,
                resources.getDimension(R.dimen.hud_style_preview_label));
        named.setIncludeFontPadding(false);
        named.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        previewBox.addView(named, new LinearLayout.LayoutParams(-1, -2));
        sample = new TextView(context);
        sample.setText(R.string.hud_style_preview_sample);
        sample.setGravity(Gravity.CENTER);
        sample.setMaxLines(2);
        sample.setEllipsize(android.text.TextUtils.TruncateAt.END);
        sample.setIncludeFontPadding(false);
        int across = px(R.dimen.hud_style_preview_across);
        int down = px(R.dimen.hud_style_preview_down);
        sample.setPadding(across, down, across, down);
        LinearLayout.LayoutParams sampleAt = new LinearLayout.LayoutParams(-2, -2);
        sampleAt.gravity = Gravity.CENTER_HORIZONTAL;
        sampleAt.topMargin = px(R.dimen.hud_style_preview_spacing);
        previewBox.addView(sample, sampleAt);
        box.addView(previewBox, spaced(-1, -2));
        scroll.setOnScrollChangeListener((v, x, y, oldX, oldY) -> showMore());
        list.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (firstRow >= 0 && firstRow < rows.size()) {
                scroll.scrollTo(0, rows.get(firstRow).frame.getTop());
            }
            firstRow = -1;
            reveal(false);
            showMore();
        });
        box.setVisibility(View.GONE);
        motion = new HudPanelMotion(box);
        // At the right in every language: the choice that opens it stands there
        // (media_hud_quick goes from left to right), and the panel is above it.
        FrameLayout.LayoutParams at = new FrameLayout.LayoutParams(
                px(R.dimen.hud_panel_width), -2, Gravity.TOP | Gravity.RIGHT);
        at.topMargin = px(R.dimen.hud_panel_top_margin);
        at.rightMargin = px(R.dimen.hud_panel_end_margin);
        // Above the caption sibling too, which keeps left of it all the same.
        root.addView(box, at);
        root.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> fit());
        box.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (l != ol || t != ot || r != or || b != ob) moved.run();
        });
    }

    /** Told whenever the panel comes, goes or moves. */
    void moved(Runnable listener) { moved = listener; }

    void attach(TelevisionTracks next) {
        close();
        if (tracks != null) tracks.unwatch(changed);
        tracks = next;
        if (tracks != null) tracks.watch(changed);
    }

    boolean open() { return panel.open(); }

    /** Closing never commits its highlighted row. False when it was not open. */
    boolean close() {
        boolean was = panel.open();
        panel.close();
        hide();
        return was;
    }

    /** Back: up one page, or the panel closed back to its choice. False when not open. */
    boolean back() {
        if (!panel.back()) return false;
        if (!panel.open()) hide();
        else render(true);
        return true;
    }

    Overlay hold(Overlay shown) {
        if (shown.sound || shown.covered) close();
        return panel.hold(shown);
    }

    boolean key(HudFocus.Control focus, int key, int repeat) {
        if (tracks == null) return false;
        if (panel.open()) {
            if (key == KeyEvent.KEYCODE_BACK) return false; // onBackPressed, on release
            boolean ok = key == KeyEvent.KEYCODE_DPAD_CENTER || key == KeyEvent.KEYCODE_ENTER;
            // The press that opened the panel cannot also apply its highlighted row.
            if (repeat != 0 && ok) return true;
            CaptionPanel.Page page = panel.page();
            SubtitleStyle style = panel.style();
            boolean used = panel.key(key, tracks, chosen);
            shown(page, style);
            return used;
        }
        if (focus != HudFocus.Control.SUBTITLES || repeat != 0
                || key != KeyEvent.KEYCODE_DPAD_CENTER && key != KeyEvent.KEYCODE_ENTER) {
            return false;
        }
        // Not before the player reports the subtitles: "none" would be invented.
        if (!tracks.catalogKnown(TelevisionTracks.Kind.SUBTITLES)) return true;
        panel.open(tracks.menu(TelevisionTracks.Kind.SUBTITLES), styles.now());
        render(true);
        return true;
    }

    /** Where the glass stands in the screen, or null while it is not up and laid out. */
    Rect shown() {
        if (!panel.open() || box.getVisibility() != View.VISIBLE || box.getWidth() == 0) {
            return null;
        }
        return new Rect(box.getLeft(), box.getTop(), box.getRight(), box.getBottom());
    }

    /** How much of the right of the screen captions stay left of: the panel and a gap. */
    int besideRight() {
        Rect at = shown();
        return at == null ? 0 : root.getWidth() - at.left + px(R.dimen.hud_panel_captions_gap);
    }

    /** The rows shown stay until the subtitles of a next video are reported. */
    private void refresh() {
        if (!panel.open() || tracks == null) return;
        if (!tracks.catalogKnown(TelevisionTracks.Kind.SUBTITLES)) return;
        panel.refresh(tracks.menu(TelevisionTracks.Kind.SUBTITLES));
        render(false);
    }

    /** After a key or a touch: the panel as it is now, from what it was before. */
    private void shown(CaptionPanel.Page page, SubtitleStyle style) {
        if (!panel.open()) hide();
        else if (panel.page() != page) render(true);
        else if (!panel.style().equals(style)) render(false);
        else highlight();
    }

    /** The glass goes; the captions and the volume are free of it at once. */
    private void hide() {
        if (motion.away()) return;
        motion.go();
        moved.run();
    }

    /** @param anew a page shown anew, from its top, rather than the same page changed */
    private void render(boolean anew) {
        String words = HudStyleRows.title(resources, panel.page());
        title.setText(words);
        title.setTextSize(TypedValue.COMPLEX_UNIT_PX, resources.getDimension(
                words.length() > resources.getInteger(R.integer.hud_panel_title_long)
                        ? R.dimen.hud_panel_title_size_long : R.dimen.hud_panel_title_size));
        list.removeAllViews();
        rows.clear();
        Context context = root.getContext();
        TelevisionTracks.Menu entries = panel.entries();
        boolean first = panel.page() == CaptionPanel.Page.SUBTITLES;
        for (int i = 0; i < panel.rows(); i++) {
            HudPanelRow row;
            if (first && !panel.available() && i == 0) {
                row = new HudPanelRow(context, resources.getString(R.string.hud_panel_subtitles),
                        resources.getString(R.string.hud_panel_unavailable), false, false, false);
            } else if (first && i < panel.languages()) {
                row = new HudPanelRow(context, HudChoiceRows.label(resources,
                        entries.choices.get(i), i), null, panel.chosen(i), false, true);
            } else {
                row = HudStyleRows.row(context, panel, i);
            }
            int index = i;
            if (panel.enabled(i)) row.frame.setOnClickListener(v -> touched(index));
            add(row);
        }
        HudStyleRows.preview(sample, panel.style());
        boolean appearing = motion.away();
        if (appearing) motion.come();
        fit();
        highlight();
        if (appearing || anew) {
            // As the reference panel opens a long list: its highlighted row fourth from the top.
            scroll.scrollTo(0, 0);
            firstRow = rows.size() > 6 ? Math.max(0, panel.cursor() - 3) : -1;
        }
        if (appearing) moved.run();
    }

    private void touched(int row) {
        CaptionPanel.Page page = panel.page();
        SubtitleStyle style = panel.style();
        panel.touched(row, tracks, chosen);
        shown(page, style);
    }

    private void add(HudPanelRow row) {
        if (!rows.isEmpty()) list.addView(divider(root.getContext()),
                new LinearLayout.LayoutParams(-1, divider()));
        row.frame.setFocusable(false);
        list.addView(row.frame, new LinearLayout.LayoutParams(-1,
                px(R.dimen.hud_panel_row_height)));
        rows.add(row);
    }

    private void highlight() {
        int cursor = panel.cursor();
        for (int i = 0; i < rows.size(); i++) rows.get(i).focused(i == cursor);
        scroll.post(() -> reveal(true));
    }

    /** Scrolls the least that shows the highlighted row whole. */
    private void reveal(boolean smoothly) {
        int cursor = panel.cursor();
        if (!panel.open() || cursor < 0 || cursor >= rows.size()) return;
        View row = rows.get(cursor).frame;
        int top = scroll.getScrollY();
        int height = scroll.getHeight();
        int to = row.getTop() < top ? row.getTop()
                : row.getBottom() > top + height ? row.getBottom() - height : top;
        if (to == top) return;
        if (smoothly) scroll.smoothScrollTo(0, to);
        else scroll.scrollTo(0, to);
    }

    /**
     * Its width and its height at most, those of the reference panel, within the screen:
     * never lower than hud_band_spacing above the bar of the HUD. The rows take what the
     * header and the preview leave, and scroll within it.
     */
    private void fit() {
        if (!panel.open() || root.getWidth() <= 0 || root.getHeight() <= 0) return;
        FrameLayout.LayoutParams at = (FrameLayout.LayoutParams) box.getLayoutParams();
        int width = Math.min(px(R.dimen.hud_panel_width), root.getWidth() - 2 * at.rightMargin);
        int most = Math.min(px(R.dimen.hud_panel_height_max),
                barTop() - px(R.dimen.hud_band_spacing) - at.topMargin);
        int spacing = px(R.dimen.hud_panel_spacing);
        int pad = px(R.dimen.hud_panel_padding);
        list.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        int content = list.getMeasuredHeight();
        // Measured anew: a measure kept for the same sizes may predate its lines.
        sample.forceLayout();
        previewBox.forceLayout();
        previewBox.measure(View.MeasureSpec.makeMeasureSpec(width - 2 * pad,
                View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0,
                View.MeasureSpec.UNSPECIFIED));
        int room = 0;
        boolean longer = false;
        // The rows keep room for one at least: a preview too tall for that, at the largest
        // sizes of text, loses its second line first. Its lines are counted, not set, until
        // it is known how many it keeps: setting them lays the screen out anew.
        int lines = 2;
        for (; lines >= 1; lines--) {
            int fixed = 2 * pad + px(R.dimen.hud_icon_box) + 4 * spacing + 2 * divider()
                    + previewBox.getMeasuredHeight()
                    + (lines - sample.getMaxLines()) * sample.getLineHeight();
            room = Math.min(px(R.dimen.hud_panel_list_max), most - fixed);
            longer = content > room;
            if (longer) {
                room = Math.min(room, most - fixed - spacing - px(R.dimen.hud_panel_more));
            }
            if (lines == 1 || room >= px(R.dimen.hud_panel_row_height)) break;
        }
        if (sample.getMaxLines() != lines) sample.setMaxLines(lines);
        more.setVisibility(longer ? View.INVISIBLE : View.GONE);
        int height = longer ? wholeRows(room) : Math.max(0, Math.min(content, room));
        LinearLayout.LayoutParams scrolled = (LinearLayout.LayoutParams) scroll.getLayoutParams();
        if (at.width != width) {
            at.width = width;
            box.setLayoutParams(at);
        }
        if (scrolled.height != height) {
            scrolled.height = height;
            scroll.setLayoutParams(scrolled);
        }
        showMore();
    }

    /**
     * The most rows, with the lines between them, that the room holds, one at least. The
     * room varies with the height of the preview: a list cut at it would show a slice of a row.
     */
    private int wholeRows(int room) {
        int pitch = px(R.dimen.hud_panel_row_height) + divider();
        return Math.max(1, (room + divider()) / pitch) * pitch - divider();
    }

    /** The arrow down under rows that go on below what is seen. */
    private void showMore() {
        if (more.getVisibility() == View.GONE) return;
        more.setVisibility(scroll.canScrollVertically(1) ? View.VISIBLE : View.INVISIBLE);
    }

    /** Where the bar of the HUD stands from the top of the screen: its row, under its band's padding. */
    private int barTop() {
        View band = root.findViewById(R.id.media_hud_band);
        if (band == null || band.getHeight() == 0) {
            return root.getHeight() - px(R.dimen.hud_fit_captions_bottom)
                    + px(R.dimen.hud_captions_above_play);
        }
        int top = band.getTop() + band.getPaddingTop();
        for (View at = (View) band.getParent(); at != root && at != null;
                at = (View) at.getParent()) {
            top += at.getTop();
        }
        return top;
    }

    private FocusFrame tile(Context context, int glyph, int name) {
        FocusFrame tile = new FocusFrame(context, null);
        tile.focusedGround(resources.getColor(R.color.hud_focus_ground, null));
        tile.setFocusable(false);
        tile.setContentDescription(resources.getString(name));
        ImageView image = new ImageView(context);
        image.setImageResource(glyph);
        image.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        int inset = (px(R.dimen.hud_icon_box) - px(R.dimen.hud_panel_glyph)) / 2;
        image.setPadding(inset, inset, inset, inset);
        image.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        tile.addView(image, new FrameLayout.LayoutParams(-1, -1));
        return tile;
    }

    private View divider(Context context) {
        View line = new View(context);
        line.setBackgroundColor(resources.getColor(R.color.hud_panel_divider, null));
        return line;
    }

    /** 0.6 dp, never thinner than a pixel. */
    private int divider() {
        return Math.max(1, Math.round(resources.getDimension(R.dimen.hud_panel_divider_height)));
    }

    private LinearLayout.LayoutParams spaced(int width, int height) {
        LinearLayout.LayoutParams at = new LinearLayout.LayoutParams(width, height);
        at.topMargin = px(R.dimen.hud_panel_spacing);
        return at;
    }

    private int px(int id) { return resources.getDimensionPixelSize(id); }

    /**
     * The shape of the glass, opaque, at each size it takes, so that it casts the shadow of
     * its elevation: the outline of its background is see-through, as its fill is, and a
     * see-through outline casts none.
     */
    private static final class GlassOutline extends ViewOutlineProvider {
        private final float corner;

        GlassOutline(float corner) { this.corner = corner; }

        @Override public void getOutline(View view, Outline outline) {
            outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), corner);
            outline.setAlpha(1);
        }
    }
}
