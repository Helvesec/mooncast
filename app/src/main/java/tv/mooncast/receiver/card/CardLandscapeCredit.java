package tv.mooncast.receiver.card;

/** The credit's pill and text share one bottom-right placement, including narrow screens. */
final class CardLandscapeCredit {
    record Placement(float left, float top, float right, float bottom,
            float textLeft, float baseline, float scale) {}

    private CardLandscapeCredit() {}

    static Placement place(float width, float height, float textWidth, float ascent,
            float descent, float margin, float inset) {
        float available = Math.max(1, width - 2 * (margin + inset));
        float scale = Math.min(1, available / textWidth);
        float right = width - margin;
        float bottom = height - margin;
        float drawnWidth = textWidth * scale;
        float line = (descent - ascent) * scale;
        return new Placement(right - drawnWidth - 2 * inset, bottom - line - inset,
                right, bottom, right - inset - drawnWidth, bottom - inset / 2 - descent * scale,
                scale);
    }
}
