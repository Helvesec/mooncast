package tv.mooncast.receiver.card;

import tv.mooncast.receiver.card.MusicScreenDrawing.Box;

/** Host-only three-box approximation of a Gaussian; it does not prove Android's blur. */
final class WindowBlurPreview {
    private WindowBlurPreview() {}

    static AwtMusicPen.Picture soften(AwtMusicPen.Picture picture, float sigma) {
        if (!(sigma > 0)) throw new IllegalArgumentException("Positive preview sigma required");
        int lower = (int) Math.floor(Math.sqrt(4 * sigma * sigma + 1));
        if (lower % 2 == 0) lower--;
        lower = Math.max(1, lower);
        int small = Math.round((12 * sigma * sigma - 3 * lower * lower - 12 * lower - 9)
                / (-4 * lower - 4));
        int[] pixels = picture.pixels().clone(), scratch = new int[pixels.length];
        for (int pass = 0; pass < 3; pass++) {
            int radius = ((pass < small ? lower : lower + 2) - 1) / 2;
            box(pixels, scratch, picture.width(), picture.height(), radius, true);
            box(scratch, pixels, picture.width(), picture.height(), radius, false);
        }
        return new AwtMusicPen.Picture(picture.width(), picture.height(), pixels);
    }

    private static void box(int[] source, int[] target, int width, int height, int radius,
            boolean horizontal) {
        int lines = horizontal ? height : width, length = horizontal ? width : height;
        int stride = horizontal ? 1 : width, count = 2 * radius + 1;
        for (int line = 0; line < lines; line++) {
            int base = horizontal ? line * width : line;
            int red = 0, green = 0, blue = 0;
            for (int at = -radius; at <= radius; at++) {
                int pixel = source[base + Math.max(0, Math.min(length - 1, at)) * stride];
                red += pixel >>> 16 & 255; green += pixel >>> 8 & 255; blue += pixel & 255;
            }
            for (int at = 0; at < length; at++) {
                target[base + at * stride] = 0xff000000
                        | ((red + count / 2) / count) << 16
                        | ((green + count / 2) / count) << 8 | (blue + count / 2) / count;
                int before = source[base + Math.max(0, at - radius) * stride];
                int after = source[base + Math.min(length - 1, at + radius + 1) * stride];
                red += (after >>> 16 & 255) - (before >>> 16 & 255);
                green += (after >>> 8 & 255) - (before >>> 8 & 255);
                blue += (after & 255) - (before & 255);
            }
        }
    }

    static AwtMusicPen.Picture crop(AwtMusicPen.Picture picture, Box box) {
        int left = Math.round(box.left()), top = Math.round(box.top());
        int width = Math.round(box.width()), height = Math.round(box.height());
        if (left < 0 || top < 0 || left + width > picture.width()
                || top + height > picture.height()) throw new IllegalArgumentException("Empty host");
        int[] pixels = new int[width * height];
        for (int y = 0; y < height; y++) System.arraycopy(picture.pixels(),
                (top + y) * picture.width() + left, pixels, y * width, width);
        return new AwtMusicPen.Picture(width, height, pixels);
    }
}
