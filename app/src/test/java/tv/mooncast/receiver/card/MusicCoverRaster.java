package tv.mooncast.receiver.card;

/** Host-only triangle rasterizer; geometry, texture coordinates and glints come from production. */
final class MusicCoverRaster {
    private MusicCoverRaster() { }

    static AwtMusicPen.Picture cover(AwtMusicPen.Picture source, int width, int height,
            float corner, float degrees) {
        AwtMusicPen.Picture texture;
        try (AwtMusicPen pen = new AwtMusicPen(width, height)) {
            pen.image(source, new MusicScreenDrawing.Box(0, 0, width, height), corner, 1);
            texture = pen.snapshot();
        }
        MusicCoverMesh mesh = new MusicCoverMesh(width, height);
        mesh.project(degrees);
        return draw(mesh, texture, true);
    }

    static AwtMusicPen.Picture draw(MusicCoverMesh mesh, AwtMusicPen.Picture texture,
            boolean sheen) {
        int width = Math.round(mesh.width), height = Math.round(mesh.height);
        int highWidth = width * 2, highHeight = height * 2;
        int[] high = new int[highWidth * highHeight];
        for (int i = 0; i < mesh.indexCount; i += 3) {
            int a = mesh.indices[i], b = mesh.indices[i + 1], c = mesh.indices[i + 2];
            float ax = mesh.positions[2 * a], ay = mesh.positions[2 * a + 1];
            float bx = mesh.positions[2 * b], by = mesh.positions[2 * b + 1];
            float cx = mesh.positions[2 * c], cy = mesh.positions[2 * c + 1];
            float area = (by - cy) * (ax - cx) + (cx - bx) * (ay - cy);
            if (Math.abs(area) < 1e-7f) continue;
            int left = Math.max(0, (int) Math.floor(Math.min(ax, Math.min(bx, cx)) * 2));
            int top = Math.max(0, (int) Math.floor(Math.min(ay, Math.min(by, cy)) * 2));
            int right = Math.min(highWidth, (int) Math.ceil(Math.max(ax, Math.max(bx, cx)) * 2));
            int bottom = Math.min(highHeight, (int) Math.ceil(Math.max(ay, Math.max(by, cy)) * 2));
            for (int y = top; y < bottom; y++) for (int x = left; x < right; x++) {
                float px = (x + .5f) / 2, py = (y + .5f) / 2;
                float u = ((by - cy) * (px - cx) + (cx - bx) * (py - cy)) / area;
                float v = ((cy - ay) * (px - cx) + (ax - cx) * (py - cy)) / area;
                float w = 1 - u - v;
                if (u < -1e-5f || v < -1e-5f || w < -1e-5f) continue;
                float tx = u * mesh.textures[2 * a] + v * mesh.textures[2 * b]
                        + w * mesh.textures[2 * c];
                float ty = u * mesh.textures[2 * a + 1] + v * mesh.textures[2 * b + 1]
                        + w * mesh.textures[2 * c + 1];
                int pixel = sample(texture, tx - .5f, ty - .5f);
                float glint = sheen ? u * (mesh.glints[a] >>> 24)
                        + v * (mesh.glints[b] >>> 24) + w * (mesh.glints[c] >>> 24) : 0;
                high[y * highWidth + x] = add(pixel, glint);
            }
        }
        int[] pixels = new int[width * height];
        for (int y = 0; y < height; y++) for (int x = 0; x < width; x++) {
            int at = y * 2 * highWidth + x * 2;
            pixels[y * width + x] = mix(high[at], high[at + 1],
                    high[at + highWidth], high[at + highWidth + 1], .5f, .5f);
        }
        return new AwtMusicPen.Picture(width, height, pixels);
    }

    private static int sample(AwtMusicPen.Picture source, float x, float y) {
        x = Math.max(0, Math.min(source.width() - 1, x));
        y = Math.max(0, Math.min(source.height() - 1, y));
        int x0 = (int) x, y0 = (int) y;
        int x1 = Math.min(x0 + 1, source.width() - 1);
        int y1 = Math.min(y0 + 1, source.height() - 1);
        return mix(source.pixels()[y0 * source.width() + x0],
                source.pixels()[y0 * source.width() + x1],
                source.pixels()[y1 * source.width() + x0],
                source.pixels()[y1 * source.width() + x1], x - x0, y - y0);
    }

    private static int mix(int a, int b, int c, int d, float x, float y) {
        float wa = (1 - x) * (1 - y), wb = x * (1 - y), wc = (1 - x) * y, wd = x * y;
        float aa = (a >>> 24) * wa, ab = (b >>> 24) * wb;
        float ac = (c >>> 24) * wc, ad = (d >>> 24) * wd;
        float alpha = aa + ab + ac + ad;
        if (alpha <= 0) return 0;
        int pixel = Math.min(255, Math.round(alpha)) << 24;
        for (int shift = 0; shift <= 16; shift += 8) {
            int value = Math.round(((a >>> shift & 255) * aa + (b >>> shift & 255) * ab
                    + (c >>> shift & 255) * ac + (d >>> shift & 255) * ad) / alpha);
            pixel |= Math.min(255, value) << shift;
        }
        return pixel;
    }

    private static int add(int colour, float glint) {
        int alpha = colour >>> 24;
        float added = alpha * Math.max(0, glint) / 255;
        int outAlpha = Math.min(255, Math.round(alpha + added));
        if (outAlpha == 0) return 0;
        int result = outAlpha << 24;
        for (int shift = 0; shift <= 16; shift += 8) {
            int value = Math.round(((colour >>> shift & 255) * alpha + 255 * added) / outAlpha);
            result |= Math.min(255, value) << shift;
        }
        return result;
    }
}
