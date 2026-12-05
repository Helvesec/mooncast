package tv.mooncast.receiver.card;

import tv.mooncast.receiver.card.MusicScreenDrawing.Box;
import tv.mooncast.receiver.card.MusicScreenDrawing.Pen;

/** Nine adjoining gradients soften the cover's shadow without an intermediate bitmap. */
public final class MusicCoverShadow {
    private Box source;
    private final Box[] patches = new Box[9];
    private float corner, blur, drop, left, right, top, bottom, radius;

    MusicCoverShadow() { }

    /** Geometry is prepared once per cover size; opacity never changes its patches. */
    void paint(Pen pen, Box box, float corner, float blur, float drop, int colour) {
        if (!box.equals(source) || this.corner != corner || this.blur != blur || this.drop != drop) {
            prepare(box, corner, blur, drop);
        }
        int shade = Math.round((colour >>> 24) * .5f) << 24 | colour & 0xFFFFFF;
        int clear = colour & 0xFFFFFF;
        pen.fill(patches[0], shade, 0);
        pen.gradient(patches[1], clear, shade, 0);
        pen.gradient(patches[2], shade, clear, 0);
        pen.gradientAcross(patches[3], clear, shade);
        pen.gradientAcross(patches[4], shade, clear);
        pen.radial(patches[5], shade, left, top, radius, 0);
        pen.radial(patches[6], shade, right, top, radius, 0);
        pen.radial(patches[7], shade, left, bottom, radius, 0);
        pen.radial(patches[8], shade, right, bottom, radius, 0);
    }

    private void prepare(Box box, float corner, float blur, float drop) {
        source = box; this.corner = corner; this.blur = blur; this.drop = drop;
        float inset = Math.max(0, Math.min(corner, Math.min(box.width(), box.height()) / 2));
        radius = Math.max(1, blur + inset);
        left = box.left() + inset; right = box.right() - inset;
        top = box.top() + drop + inset; bottom = box.bottom() + drop - inset;
        patches[0] = new Box(left, top, right, bottom);
        patches[1] = new Box(left, top - radius, right, top);
        patches[2] = new Box(left, bottom, right, bottom + radius);
        patches[3] = new Box(left - radius, top, left, bottom);
        patches[4] = new Box(right, top, right + radius, bottom);
        patches[5] = new Box(left - radius, top - radius, left, top);
        patches[6] = new Box(right, top - radius, right + radius, top);
        patches[7] = new Box(left - radius, bottom, left, bottom + radius);
        patches[8] = new Box(right, bottom, right + radius, bottom + radius);
    }

    public static void draw(Pen pen, Box box, float corner, float blur, float drop, int colour) {
        new MusicCoverShadow().paint(pen, box, corner, blur, drop, colour);
    }
}
