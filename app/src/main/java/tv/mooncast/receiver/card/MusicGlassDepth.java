package tv.mooncast.receiver.card;

/** Soft light inside the glass edge, drawn without an offscreen bitmap or native blur. */
public final class MusicGlassDepth {
    private MusicGlassDepth() { }

    public static void draw(MusicScreenDrawing.Pen pen, MusicScreenDrawing.Box box,
            float corner, float topDepth, float bottomDepth, int top, int bottom) {
        float depth = Math.min(Math.max(topDepth, bottomDepth),
                Math.min(box.width(), box.height()) / 2);
        for (int i = 1; i < Math.ceil(depth); i++) {
            float inset = i + .5f;
            pen.strokeInset(box, inset, fade(top, inset, topDepth),
                    fade(bottom, inset, bottomDepth), Math.max(0, corner - inset), 1);
        }
    }

    private static int fade(int colour, float inset, float depth) {
        float left = depth <= 0 ? 0 : Math.max(0, 1 - inset / depth);
        int alpha = Math.round((colour >>> 24) * left * left);
        return alpha << 24 | colour & 0xFFFFFF;
    }
}
