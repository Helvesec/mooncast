package tv.mooncast.receiver.card;

import android.content.Context;
import android.graphics.Rect;
import android.util.AttributeSet;
import android.widget.LinearLayout;

/**
 * A small piece of glass laid over a picture: the pill of a wait, with its thin ring and
 * perhaps its words (.loader-wrap, the design), or the message that the network
 * is lost (.network-message, :119). Over a video or a mirrored screen nothing can be blurred,
 * the picture being on a surface of its own: the glass always takes its plain fill, 92 % to
 * 96 % opaque, with the rim, the gleam and the shadow of every card ({@link CardGlassDrawable}).
 *
 * <p>Its layout gives it the padding of what it holds; {@link #glaze} adds around it the room
 * of the shadow, so the glass itself is as large as in the design, and its shadow falls
 * beyond.
 */
public final class GlassPill extends LinearLayout {
    private Rect room = new Rect();

    public GlassPill(Context context) {
        this(context, null);
    }

    public GlassPill(Context context, AttributeSet attributes) {
        super(context, attributes);
        setFocusable(false);
    }

    /** Lays the glass under the pill, with corners of {@code corner}. Once. */
    public void glaze(float corner) {
        CardGlassDrawable glass = new CardGlassDrawable(getResources(), corner);
        glass.setFill(CardGlass.Fill.PLAIN);
        Rect inner = new Rect(getPaddingLeft(), getPaddingTop(), getPaddingRight(),
                getPaddingBottom());
        room = glass.margins();
        // A background that has a padding of its own would take the place of the layout's.
        setBackground(glass);
        setPadding(room.left + inner.left, room.top + inner.top, room.right + inner.right,
                room.bottom + inner.bottom);
    }

    /** The room the shadow takes around the glass, on each side. */
    public Rect room() {
        return new Rect(room);
    }
}
