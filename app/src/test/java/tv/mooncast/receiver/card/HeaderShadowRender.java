package tv.mooncast.receiver.card;

import tv.mooncast.receiver.card.MusicScreenDrawing.Box;

/** The production halo geometry and pixels, with the actual outline and host font metrics. */
final class HeaderShadowRender {
    private HeaderShadowRender() {}

    static AwtMusicPen.Picture marks(int width, int height) throws Exception {
        return marks(width, height, 1);
    }

    static AwtMusicPen.Picture marks(int width, int height, float fontScale) throws Exception {
        try (AwtMusicPen ink = new AwtMusicPen(width, height)) {
            MusicScreenRenderingTest.drawLogo(ink, width, height);
            Box clock = boxes(ink, width, height, fontScale)[1];
            float size = MusicScreenRenderingTest.dimension("card_clock_size")
                    * width / 960f * fontScale;
            ink.textWithoutShadow("20:41", clock, size, 0xffffffff, false,
                    MusicScreenDrawing.Align.RIGHT);
            return ink.snapshot();
        }
    }

    static Box[] boxes(AwtMusicPen pen, int width, int height, float fontScale) throws Exception {
        float logoHeight = MusicScreenRenderingTest.dimension("card_logo_height") * width / 960f;
        float left = width * MusicScreenRenderingTest.fraction("card_logo_left");
        float top = height * MusicScreenRenderingTest.fraction("card_logo_top");
        Box logo = new Box(left, top, left + CardHeaderLogo.width(logoHeight), top + logoHeight);
        float right = width * (1 - MusicScreenRenderingTest.fraction("card_clock_right"));
        top = height * MusicScreenRenderingTest.fraction("card_clock_top");
        float size = MusicScreenRenderingTest.dimension("card_clock_size")
                * width / 960f * fontScale;
        float[] metrics = pen.textMetrics("20:41", size);
        return new Box[] {logo, new Box(right - metrics[0], top, right,
                top + metrics[2] - metrics[1])};
    }

    static void shadows(AwtMusicPen pen, AwtMusicPen.Picture marks) throws Exception {
        shadows(pen, marks.width(), marks.height(), 1);
    }

    static void shadows(AwtMusicPen pen, int width, int height, float fontScale) throws Exception {
        Box[] boxes = boxes(pen, width, height, fontScale);
        for (int index = 0; index < boxes.length; index++) {
            Box box = boxes[index];
            CardArtworkHeader.Raster raster = CardArtworkHeader.raster(
                    box.right() - box.left(), box.bottom() - box.top(),
                    index == 0 ? CardArtworkHeader.LOGO_OPACITY : CardArtworkHeader.CLOCK_OPACITY);
            float left = box.left() - raster.margin(), top = box.top() - raster.margin();
            pen.image(new AwtMusicPen.Picture(raster.width(), raster.height(),
                    CardArtworkHeader.shadow(raster)), new Box(left, top,
                    left + raster.width() / raster.scale(), top + raster.height() / raster.scale()),
                    0, 1);
        }
    }

    static double contrast(int ink, int ground) {
        int alpha = ink >>> 24;
        int composed = 0xff000000;
        for (int shift : new int[] {0, 8, 16}) {
            int channel = (((ink >>> shift) & 255) * alpha
                    + ((ground >>> shift) & 255) * (255 - alpha) + 127) / 255;
            composed |= channel << shift;
        }
        return MusicScreenRenderingTest.contrast(composed, ground);
    }

    static void draw(AwtMusicPen pen, int width, int height, boolean artwork) throws Exception {
        AwtMusicPen.Picture marks = marks(width, height);
        if (artwork) shadows(pen, marks);
        pen.image(marks, new Box(0, 0, width, height), 0, 1);
    }
}
