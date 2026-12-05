package tv.mooncast.receiver;

import android.content.res.Resources;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import tv.mooncast.receiver.card.CardGlass;
import tv.mooncast.receiver.card.CardGlassDrawable;
import tv.mooncast.receiver.media.HudFocus;
import tv.mooncast.receiver.media.Overlay;
import tv.mooncast.receiver.media.TelevisionTracks;
import tv.mooncast.receiver.media.TrackMenu;
import tv.mooncast.receiver.media.VideoSpeeds;

/**
 * A glass list above the full HUD for quality, audio or speed. Subtitles have their own
 * side panel ({@link HudCaptionPanel}).
 */
final class HudChoices {
    private final FrameLayout root;
    private final Resources resources;
    private final TrackMenu menu = new TrackMenu();
    private final ScrollView scroll;
    private final LinearLayout list;
    private final List<TextView> rows = new ArrayList<>();
    private final Consumer<Float> chooseSpeed;
    private TelevisionTracks tracks;
    private Overlay shown;

    HudChoices(View view, Consumer<Float> chooseSpeed) {
        this.chooseSpeed = chooseSpeed;
        // Above the caption sibling too: text from the film cannot cross a menu row.
        root = view.findViewById(R.id.media_root);
        resources = view.getResources();
        scroll = new ScrollView(view.getContext());
        // The HUD owns remote focus. Android must not route OK to a different row.
        scroll.setFocusable(false);
        scroll.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        list = new LinearLayout(view.getContext());
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(dp(16), dp(16), dp(16), dp(16));
        scroll.addView(list, new ScrollView.LayoutParams(-1, -2));
        scroll.setBackground(new CardGlassDrawable(resources,
                resources.getDimension(R.dimen.card_corner), CardGlass.Form.WINDOW));
        scroll.setClipToOutline(true);
        scroll.setVisibility(View.GONE);
        root.addView(scroll, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
        root.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> fit());
    }

    void attach(TelevisionTracks next) {
        close();
        tracks = next;
        shown = null;
    }

    boolean open() { return menu.open(); }

    /** Closing a menu never commits its highlighted candidate. */
    boolean close() {
        boolean was = menu.open();
        menu.close();
        scroll.setVisibility(View.GONE);
        return was;
    }

    Overlay hold(Overlay shown) {
        this.shown = shown;
        boolean wasOpen = menu.open();
        Overlay held = menu.hold(shown);
        if (wasOpen && !menu.open()) close();
        return held;
    }

    boolean key(HudFocus.Control focus, int key, int repeat) {
        if (tracks == null) return false;
        if (menu.open()) {
            if (key == KeyEvent.KEYCODE_BACK) return false; // onBackPressed, on release
            if (repeat != 0 && (key == KeyEvent.KEYCODE_DPAD_CENTER
                    || key == KeyEvent.KEYCODE_ENTER)) return true;
            boolean used = menu.key(key);
            if (!menu.open()) close();
            else highlight();
            return used;
        }
        if (repeat != 0 || key != KeyEvent.KEYCODE_DPAD_CENTER && key != KeyEvent.KEYCODE_ENTER) {
            return false;
        }
        if (focus == HudFocus.Control.SPEED) {
            if (shown == null || !menu.openSpeed(shown, chooseSpeed)) return false;
            List<String> labels = new ArrayList<>();
            for (float rate : VideoSpeeds.OPTIONS) {
                labels.add(HudChoiceRows.speedLabel(resources, rate));
            }
            render(labels);
            return true;
        }
        TelevisionTracks.Kind kind = TrackMenu.kind(focus);
        if (kind == null || kind == TelevisionTracks.Kind.SUBTITLES) return false;
        if (!tracks.hasChoices(kind)) return true;
        TelevisionTracks.Menu entries = tracks.menu(kind);
        List<String> labels = new ArrayList<>();
        for (TelevisionTracks.Choice choice : entries.choices) {
            labels.add(HudChoiceRows.label(resources, choice, labels.size() + 1));
        }
        menu.open(entries, tracks);
        render(labels);
        return true;
    }

    private void render(List<String> labels) {
        list.removeAllViews();
        rows.clear();
        int index = 0;
        for (String label : labels) {
            TextView row = new TextView(root.getContext());
            row.setText(label);
            row.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,
                    resources.getDimension(R.dimen.hud_time_size));
            row.setTextColor(Color.WHITE);
            row.setPadding(dp(18), dp(10), dp(18), dp(10));
            // Android draws this mark rather than adding words to the interface.
            row.setCompoundDrawablePadding(dp(12));
            GradientDrawable mark = new GradientDrawable();
            mark.setShape(GradientDrawable.OVAL);
            mark.setStroke(dp(1), Color.WHITE);
            mark.setColor(index == menu.selected() ? Color.WHITE : Color.TRANSPARENT);
            mark.setBounds(0, 0, dp(10), dp(10));
            row.setCompoundDrawables(mark, null, null, null);
            int option = index;
            row.setOnClickListener(v -> {
                if (v.getParent() != list) return;
                menu.choose(option);
                close();
            });
            row.setFocusable(false);
            list.addView(row, new LinearLayout.LayoutParams(-1, -2));
            rows.add(row);
            index++;
        }
        scroll.setVisibility(View.VISIBLE);
        fit();
        highlight();
    }

    private void highlight() {
        for (int i = 0; i < rows.size(); i++) rows.get(i).setBackgroundColor(
                i == menu.cursor() ? resources.getColor(R.color.hud_focus_ground, null)
                        : Color.TRANSPARENT);
        if (!rows.isEmpty()) scroll.post(() -> {
            if (!menu.open() || rows.isEmpty()) return;
            View row = rows.get(menu.cursor());
            scroll.smoothScrollTo(0, Math.max(0, row.getTop() - scroll.getHeight() / 3));
        });
    }

    private void fit() {
        if (!menu.open() || root.getWidth() <= 0 || root.getHeight() <= 0) return;
        int width = Math.min(dp(520), root.getWidth() - dp(48));
        list.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        FrameLayout.LayoutParams size = (FrameLayout.LayoutParams) scroll.getLayoutParams();
        int height = Math.min(list.getMeasuredHeight(), root.getHeight() - dp(64));
        if (size.width != width || size.height != height) {
            size.width = width;
            size.height = height;
            scroll.setLayoutParams(size);
        }
    }

    private int dp(int dp) { return Math.round(dp * resources.getDisplayMetrics().density); }
}
