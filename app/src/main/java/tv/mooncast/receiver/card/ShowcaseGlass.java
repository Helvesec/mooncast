package tv.mooncast.receiver.card;

import tv.mooncast.receiver.card.MusicScreenDrawing.Box;
import tv.mooncast.receiver.card.MusicScreenDrawing.Pen;

/** The picture-in-picture showcase's translucent backing and fine white rim. */
final class ShowcaseGlass {
    private static final int TINT = 0xB3112535;
    private static final int SMOKED_TINT = 0xE0112535;
    private static final int RIM_COLOR = 0x4DFFFFFF;
    private static final float RIM_DP = .5f;

    private ShowcaseGlass() { }

    static void draw(Pen pen, Box box, float corner, float pixelsPerDp, boolean blurred) {
        pen.fill(box, blurred ? TINT : SMOKED_TINT, corner);
        float rim = Math.min(RIM_DP * pixelsPerDp, Math.min(box.width(), box.height()) / 2);
        pen.strokeInset(box, rim / 2, RIM_COLOR, RIM_COLOR, Math.max(0, corner - rim / 2), rim);
    }
}
