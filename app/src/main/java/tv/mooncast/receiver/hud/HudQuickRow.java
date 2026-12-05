package tv.mooncast.receiver.hud;

import android.content.Context;
import android.util.AttributeSet;
import android.view.View;
import android.widget.LinearLayout;
import tv.mooncast.receiver.R;

/** Full-sized choices share one TV row whenever their measured words fit. */
public final class HudQuickRow extends LinearLayout {
    public HudQuickRow(Context context, AttributeSet attributes) { super(context, attributes); }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int available = MeasureSpec.getSize(widthSpec) - getPaddingLeft() - getPaddingRight();
        int count = 0, width = 0;
        int free = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED);
        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);
            if (child.getVisibility() == GONE) continue;
            child.measure(free, free);
            width += child.getMeasuredWidth();
            count++;
        }
        int gap = getResources().getDimensionPixelSize(R.dimen.hud_quick_row_spacing);
        boolean narrow = getResources().getInteger(R.integer.hud_fit_quick_orientation) == VERTICAL;
        setOrientation(orientation(narrow, available, width, count, gap));
        super.onMeasure(widthSpec, heightSpec);
    }

    static int orientation(boolean narrow, int available, int words, int count, int gap) {
        return narrow || words + Math.max(0, count - 1) * gap > available
                ? VERTICAL : HORIZONTAL;
    }
}
