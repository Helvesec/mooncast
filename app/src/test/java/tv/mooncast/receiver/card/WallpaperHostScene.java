package tv.mooncast.receiver.card;

/** Local neutral shading applied only to the external wallpaper fixture. */
final class WallpaperHostScene {
    private WallpaperHostScene() {}

    static AwtMusicPen.Picture shade(AwtMusicPen.Picture picture) {
        int width = picture.width(), height = picture.height();
        int[] source = picture.pixels(), result = new int[source.length];
        float[] baseStops = {0, .43f, .72f, 1}, baseAlpha = {.79f, .65f, .31f, 0};
        float[] titleStops = {0, .55f, 1}, titleAlpha = {.48f, .22f, 0};
        for (int y = 0; y < height; y++) for (int x = 0; x < width; x++) {
            float base = radial(x, y, width * .19f, height * .98f, width * .65f, .43f);
            float title = radial(x, y, width * .08f, height * .79f, width * .37f, .40f);
            float gain = (1 - interpolate(base, baseStops, baseAlpha))
                    * (1 - interpolate(title, titleStops, titleAlpha));
            int pixel = source[y * width + x];
            result[y * width + x] = 0xff000000 | Math.round((pixel >>> 16 & 255) * gain) << 16
                    | Math.round((pixel >>> 8 & 255) * gain) << 8
                    | Math.round((pixel & 255) * gain);
        }
        return new AwtMusicPen.Picture(width, height, result);
    }

    private static float radial(float x, float y, float cx, float cy, float radius,
            float squash) {
        return (float) Math.hypot(x - cx, (y - cy) / squash) / radius;
    }

    private static float interpolate(float at, float[] stops, float[] values) {
        for (int i = 1; i < stops.length; i++) if (at < stops[i]) {
            float share = (at - stops[i - 1]) / (stops[i] - stops[i - 1]);
            return values[i - 1] + (values[i] - values[i - 1]) * share;
        }
        return 0;
    }
}
