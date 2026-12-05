package tv.mooncast.receiver.card;

import static org.junit.Assert.assertTrue;

import tv.mooncast.receiver.card.MusicScreenDrawing.Align;
import tv.mooncast.receiver.card.MusicScreenDrawing.Box;

/** Measures the actual text colour over every opaque ink pixel, not the box's empty top. */
final class MusicTextContrast {
    private MusicTextContrast() { }

    static void check(String name, AwtMusicPen.Picture ground, Box box,
            float size, int colour, boolean bold) {
        double minimum = minimum(ground, box, size, colour, bold);
        assertTrue(name + " ink contrast " + minimum, minimum >= 4.5);
    }

    static double minimum(AwtMusicPen.Picture ground, Box box,
            float size, int colour, boolean bold) {
        int left = (int) Math.floor(box.left()), top = (int) Math.floor(box.top());
        int width = (int) Math.ceil(box.right()) - left;
        int height = (int) Math.ceil(box.bottom()) - top;
        Box local = new Box(box.left() - left, box.top() - top,
                box.right() - left, box.bottom() - top);
        try (AwtMusicPen ink = new AwtMusicPen(width, height)) {
            ink.textWithoutShadow("Hg ".repeat(90), local, size, 0xffffffff, bold, Align.CENTER);
            int[] mask = ink.snapshot().pixels();
            int samples = 0;
            double minimum = Double.POSITIVE_INFINITY;
            for (int y = 0; y < height; y++) for (int x = 0; x < width; x++) {
                if ((mask[y * width + x] >>> 24) < 200) continue;
                int atX = left + x, atY = top + y;
                if (atX < 0 || atY < 0 || atX >= ground.width() || atY >= ground.height()) continue;
                int behind = ground.pixels()[atY * ground.width() + atX];
                minimum = Math.min(minimum, MusicScreenRenderingTest.contrast(colour, behind));
                samples++;
            }
            assertTrue("The font must leave ink to measure", samples > 0);
            return minimum;
        }
    }
}
