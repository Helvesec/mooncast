package tv.mooncast.receiver;

import android.content.Context;
import android.util.AttributeSet;
import android.widget.TextView;

/** Gives a centred, wrapping sentence a little room beyond its measured glyph advances. */
public final class HomeSentenceView extends TextView {
    public HomeSentenceView(Context context, AttributeSet attributes) {
        super(context, attributes);
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        super.onMeasure(widthSpec, heightSpec);
        if (MeasureSpec.getMode(widthSpec) != MeasureSpec.AT_MOST) return;
        int width = widthWithInkRoom(getMeasuredWidth(), getTextSize(),
                getMaxWidth(), MeasureSpec.getSize(widthSpec));
        if (width > getMeasuredWidth()) {
            // Enlarge the layout itself: padding can be outside TextView's text clip.
            super.onMeasure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), heightSpec);
        }
    }

    static int widthWithInkRoom(int measured, float textSize, int maximum, int available) {
        int room = 2 * (int) Math.ceil(textSize / 8);
        int limit = Math.min(maximum, available);
        return Math.max(measured, Math.min(limit, measured + room));
    }
}
