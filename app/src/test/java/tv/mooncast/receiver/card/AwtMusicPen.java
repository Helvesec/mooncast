package tv.mooncast.receiver.card;

import java.io.File;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;
import tv.mooncast.receiver.music.MusicGlassRecipe;

/**
 * A JVM raster backend for the production music drawing commands. Java2D is reflected:
 * it belongs to the host JVM, never to Android's compiled API or the application. Native
 * font hinting and shadow filtering remain device checks, as with QuestionDrawingTest.
 */
final class AwtMusicPen implements MusicScreenDrawing.Pen, AutoCloseable {
    record Picture(int width, int height, int[] pixels) {}

    private static final String ANDROID = "http://schemas.android.com/apk/res/android";
    private static final Class<?> IMAGE = type("java.awt.image.BufferedImage");
    private static final Class<?> GRAPHICS = type("java.awt.Graphics2D");
    private static final Class<?> COLOR = type("java.awt.Color");
    private static final Class<?> SHAPE = type("java.awt.Shape");
    private static final Class<?> FONT = type("java.awt.Font");
    private static final Class<?> PAINT = type("java.awt.Paint");
    private static final Class<?> COMPOSITE = type("java.awt.Composite");
    private final Object raster;
    private final Object canvas;
    private final Object font;
    private final int width;
    private final int height;
    private final ArrayDeque<Float> alphas = new ArrayDeque<>();
    private final ArrayDeque<Object> transforms = new ArrayDeque<>();
    private final Map<Picture, Object> bitmaps = new IdentityHashMap<>();
    private float alpha = 1;
    private boolean shadowText = true;

    AwtMusicPen(int width, int height) {
        this.width = width;
        this.height = height;
        raster = make(IMAGE, new Class<?>[] {int.class, int.class, int.class}, width, height, 2);
        canvas = call(raster, "createGraphics", new Class<?>[0]);
        Class<?> hints = type("java.awt.RenderingHints");
        hint(hints, "KEY_ANTIALIASING", "VALUE_ANTIALIAS_ON");
        hint(hints, "KEY_TEXT_ANTIALIASING", "VALUE_TEXT_ANTIALIAS_ON");
        hint(hints, "KEY_INTERPOLATION", "VALUE_INTERPOLATION_BILINEAR");
        font = callStatic(FONT, "createFont", new Class<?>[] {int.class, File.class}, 0,
                new File("src/main/res/font/instrument_sans.ttf"));
    }

    private void hint(Class<?> hints, String key, String value) {
        call(canvas, "setRenderingHint", new Class<?>[] {type("java.awt.RenderingHints$Key"),
                Object.class}, constant(hints, key), constant(hints, value));
    }

    @Override public void pushAlpha(float opacity) {
        alphas.push(alpha);
        alpha *= opacity;
        composite();
    }

    @Override public void popAlpha() {
        alpha = alphas.pop();
        composite();
    }

    private void composite() {
        Object value = callStatic(type("java.awt.AlphaComposite"), "getInstance",
                new Class<?>[] {int.class, float.class}, 3, Math.max(0, Math.min(1, alpha)));
        call(canvas, "setComposite", new Class<?>[] {COMPOSITE}, value);
    }

    void pushTransform(float x, float y, float scale) {
        transforms.push(call(canvas, "getTransform", new Class<?>[0]));
        call(canvas, "translate", new Class<?>[] {double.class, double.class},
                (double) x, (double) y);
        call(canvas, "scale", new Class<?>[] {double.class, double.class},
                (double) scale, (double) scale);
    }

    void popTransform() {
        call(canvas, "setTransform", new Class<?>[] {type("java.awt.geom.AffineTransform")},
                transforms.pop());
    }

    @Override public void pushTranslation(float y) { pushTransform(0, y, 1); }
    @Override public void popTranslation() { popTransform(); }

    @Override public void fill(MusicScreenDrawing.Box box, int colour, float corner) {
        colour(colour);
        call(canvas, "fill", new Class<?>[] {SHAPE}, shape(box, corner));
    }

    @Override public void gradient(MusicScreenDrawing.Box box, int top, int bottom,
            float corner) {
        gradientPaint(box, top, bottom);
        call(canvas, "fill", new Class<?>[] {SHAPE}, shape(box, corner));
    }

    @Override public void gradientAcross(MusicScreenDrawing.Box box, int left, int right) {
        Object gradient = make(type("java.awt.GradientPaint"),
                new Class<?>[] {float.class, float.class, COLOR, float.class, float.class, COLOR},
                box.left(), box.top(), color(left), box.right(), box.top(), color(right));
        call(canvas, "setPaint", new Class<?>[] {PAINT}, gradient);
        call(canvas, "fill", new Class<?>[] {SHAPE}, shape(box, 0));
    }

    @Override public void stroke(MusicScreenDrawing.Box box, int top, int bottom,
            float corner, float width) {
        gradientPaint(box, top, bottom);
        stroke(width);
        call(canvas, "draw", new Class<?>[] {SHAPE}, shape(box, corner));
    }

    private void gradientPaint(MusicScreenDrawing.Box box, int top, int bottom) {
        Object gradient = make(type("java.awt.GradientPaint"),
                new Class<?>[] {float.class, float.class, COLOR, float.class, float.class, COLOR},
                box.left(), box.top(), color(top), box.left(), box.bottom(), color(bottom));
        call(canvas, "setPaint", new Class<?>[] {PAINT}, gradient);
    }

    @Override public void sheen(MusicScreenDrawing.Box box, float corner) {
        sheen(box, corner, MusicGlassRecipe.SHEEN_TOP);
    }

    @Override public void sheen(MusicScreenDrawing.Box box, float corner, int top) {
        Object before = call(canvas, "getClip", new Class<?>[0]);
        call(canvas, "clip", new Class<?>[] {SHAPE}, shape(box, corner));
        MusicScreenDrawing.Box depth = new MusicScreenDrawing.Box(box.left(), box.top(),
                box.right(), box.top() + box.height() * MusicGlassRecipe.SHEEN_DEPTH);
        gradient(depth, top, 0x00ffffff, 0);
        call(canvas, "setClip", new Class<?>[] {SHAPE}, before);
    }

    void gradientStops(MusicScreenDrawing.Box box, int[] colors, float[] stops) {
        Object values = java.lang.reflect.Array.newInstance(COLOR, colors.length);
        for (int i = 0; i < colors.length; i++) {
            java.lang.reflect.Array.set(values, i, color(colors[i]));
        }
        Object paint = make(type("java.awt.LinearGradientPaint"), new Class<?>[] {float.class,
                float.class, float.class, float.class, float[].class, values.getClass()},
                box.left(), box.top(), box.left(), box.bottom(), stops, values);
        call(canvas, "setPaint", new Class<?>[] {PAINT}, paint);
        call(canvas, "fill", new Class<?>[] {SHAPE}, shape(box, 0));
    }

    @Override public void radial(MusicScreenDrawing.Box box, int center, float x, float y,
            float radius, float corner) {
        Object colors = java.lang.reflect.Array.newInstance(COLOR, 2);
        java.lang.reflect.Array.set(colors, 0, color(center));
        java.lang.reflect.Array.set(colors, 1, color(center & 0xffffff));
        Object paint = make(type("java.awt.RadialGradientPaint"), new Class<?>[] {float.class,
                float.class, float.class, float[].class, colors.getClass()},
                x, y, radius, new float[] {0, 1}, colors);
        call(canvas, "setPaint", new Class<?>[] {PAINT}, paint);
        call(canvas, "fill", new Class<?>[] {SHAPE}, shape(box, corner));
    }

    @Override public void ellipse(MusicScreenDrawing.Box box, int center, float x, float y,
            float rx, float ry) {
        Object before = call(canvas, "getTransform", new Class<?>[0]);
        call(canvas, "translate", new Class<?>[] {double.class, double.class}, (double) x, (double) y);
        call(canvas, "scale", new Class<?>[] {double.class, double.class}, (double) rx, (double) ry);
        radial(new MusicScreenDrawing.Box((box.left() - x) / rx, (box.top() - y) / ry,
                (box.right() - x) / rx, (box.bottom() - y) / ry), center, 0, 0, 1, 0);
        call(canvas, "setTransform", new Class<?>[] {type("java.awt.geom.AffineTransform")}, before);
    }

    @Override public void image(Object image, MusicScreenDrawing.Box box, float corner,
            float opacity) {
        if (!(image instanceof Picture picture)) throw new AssertionError("Missing fixture image");
        Object bitmap = bitmaps.computeIfAbsent(picture, AwtMusicPen::bitmap);
        Object before = call(canvas, "getClip", new Class<?>[0]);
        call(canvas, "clip", new Class<?>[] {SHAPE}, shape(box, corner));
        float scale = Math.max((box.right() - box.left()) / picture.width,
                (box.bottom() - box.top()) / picture.height);
        int w = Math.round(picture.width * scale);
        int h = Math.round(picture.height * scale);
        int x = Math.round((box.left() + box.right() - w) / 2);
        int y = Math.round((box.top() + box.bottom() - h) / 2);
        pushAlpha(opacity);
        call(canvas, "drawImage", new Class<?>[] {type("java.awt.Image"), int.class, int.class,
                int.class, int.class, type("java.awt.image.ImageObserver")},
                bitmap, x, y, w, h, null);
        popAlpha();
        call(canvas, "setClip", new Class<?>[] {SHAPE}, before);
    }

    @Override public void coverImage(Object image, MusicScreenDrawing.Box box, float corner,
            float degrees) {
        if (degrees == 0) { image(image, box, corner, 1); return; }
        if (!(image instanceof Picture picture)) throw new AssertionError("Missing cover image");
        Picture turned = MusicCoverRaster.cover(picture, Math.round(box.width()),
                Math.round(box.height()), corner, degrees);
        image(turned, box, 0, 1);
    }

    @Override public void text(String text, MusicScreenDrawing.Box box, float size, int colour,
            boolean bold, MusicScreenDrawing.Align align) {
        Object sized = call(font, "deriveFont", new Class<?>[] {int.class, float.class},
                bold ? 1 : 0, size);
        drawText(text, box, size, colour, align, sized);
    }

    /** Host interpolation only: Android uses the packaged variable font's real weight. */
    void textWeight(String text, MusicScreenDrawing.Box box, float size, int colour,
            int weight, MusicScreenDrawing.Align align) {
        drawText(text, box, size, colour, align, weightedFont(size, weight));
    }

    private Object weightedFont(float size, int weight) {
        Class<?> attribute = type("java.awt.font.TextAttribute");
        Map<Object, Object> values = Map.of(constant(attribute, "SIZE"), size,
                constant(attribute, "WEIGHT"), 1 + (weight - 400) / 300f);
        return call(font, "deriveFont", new Class<?>[] {Map.class}, values);
    }

    private void drawText(String text, MusicScreenDrawing.Box box, float size, int colour,
            MusicScreenDrawing.Align align, Object sized) {
        if (text == null || text.isEmpty()) return;
        call(canvas, "setFont", new Class<?>[] {FONT}, sized);
        Object metrics = call(canvas, "getFontMetrics", new Class<?>[] {FONT}, sized);
        Class<?> measured = type("java.awt.FontMetrics");
        float available = box.right() - box.left();
        String shown = text;
        while (!shown.isEmpty() && textWidth(measured, metrics, shown) > available) {
            int end = shown.endsWith("…") ? shown.length() - 1 : shown.length();
            if (end == 0) break;
            shown = shown.substring(0, shown.offsetByCodePoints(end, -1)) + "…";
        }
        float length = textWidth(measured, metrics, shown);
        float x = switch (align) {
            case LEFT -> box.left();
            case CENTER -> (box.left() + box.right() - length) / 2;
            case RIGHT -> box.right() - length;
        };
        int ascent = (int) invoke(measured, metrics, "getAscent", new Class<?>[0]);
        int descent = (int) invoke(measured, metrics, "getDescent", new Class<?>[0]);
        float y = (box.top() + box.bottom() + ascent - descent) / 2;
        if (shadowText) textShadow(shown, sized, x, y, length, ascent, descent, size);
        Object before = call(canvas, "getClip", new Class<?>[0]);
        call(canvas, "clip", new Class<?>[] {SHAPE}, shape(box, 0));
        colour(colour);
        call(canvas, "drawString", new Class<?>[] {String.class, float.class, float.class},
                shown, x, y);
        call(canvas, "setClip", new Class<?>[] {SHAPE}, before);
    }

    void textWithoutShadow(String text, MusicScreenDrawing.Box box, float size, int colour,
            boolean bold, MusicScreenDrawing.Align align) {
        shadowText = false;
        try { text(text, box, size, colour, bold, align); }
        finally { shadowText = true; }
    }

    /** Same shadow radius, offset and colour as Android; Gaussian rasterization is host-side. */
    private void textShadow(String shown, Object sized, float x, float baseline, float length,
            int ascent, int descent, float size) {
        float radius = size * .04f, drop = size * .02f;
        double sigma = radius * .57735 + .5;
        int pad = (int) Math.ceil(sigma * 3);
        int w = Math.max(1, (int) Math.ceil(length) + pad * 2);
        int h = Math.max(1, ascent + descent + pad * 2);
        Object mask = make(IMAGE, new Class<?>[] {int.class, int.class, int.class}, w, h, 2);
        Object drawing = call(mask, "createGraphics", new Class<?>[0]);
        call(drawing, "setFont", new Class<?>[] {FONT}, sized);
        call(drawing, "setColor", new Class<?>[] {COLOR}, color(0xffffffff));
        call(drawing, "drawString", new Class<?>[] {String.class, float.class, float.class},
                shown, (float) pad, (float) (pad + ascent));
        call(drawing, "dispose", new Class<?>[0]);
        int[] pixels = (int[]) call(mask, "getRGB", new Class<?>[] {int.class, int.class,
                int.class, int.class, int[].class, int.class, int.class}, 0, 0, w, h, null, 0, w);
        float[] horizontal = new float[pixels.length];
        double[] kernel = new double[pad * 2 + 1];
        double total = 0;
        for (int i = -pad; i <= pad; i++) {
            kernel[i + pad] = Math.exp(-i * i / (2 * sigma * sigma));
            total += kernel[i + pad];
        }
        for (int i = 0; i < kernel.length; i++) kernel[i] /= total;
        for (int yy = 0; yy < h; yy++) for (int xx = 0; xx < w; xx++) {
            for (int d = -pad; d <= pad; d++) if (xx + d >= 0 && xx + d < w) {
                horizontal[yy * w + xx] += (pixels[yy * w + xx + d] >>> 24) * kernel[d + pad];
            }
        }
        for (int yy = 0; yy < h; yy++) for (int xx = 0; xx < w; xx++) {
            double opacity = 0;
            for (int d = -pad; d <= pad; d++) if (yy + d >= 0 && yy + d < h) {
                opacity += horizontal[(yy + d) * w + xx] * kernel[d + pad];
            }
            pixels[yy * w + xx] = (int) Math.round(opacity * (0x26 / 255.0)) << 24;
        }
        Object shadow = bitmap(new Picture(w, h, pixels));
        call(canvas, "drawImage", new Class<?>[] {type("java.awt.Image"), int.class, int.class,
                type("java.awt.image.ImageObserver")}, shadow, Math.round(x - pad),
                Math.round(baseline - ascent - pad + drop), null);
    }

    private static int textWidth(Class<?> type, Object metrics, String text) {
        return (int) invoke(type, metrics, "stringWidth", new Class<?>[] {String.class}, text);
    }

    @Override public void glyph(String name, MusicScreenDrawing.Box box, int colour) {
        String file = name.equals("airplay") ? "music_airplay"
                : name.equals("pause") ? "music_pause"
                : (name.startsWith("card_") || name.startsWith("music_")
                || name.equals("mooncast_logo")) ? name : "card_" + name;
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setNamespaceAware(true);
            Element vector = factory.newDocumentBuilder().parse(new File(
                    "src/main/res/drawable/" + file + ".xml")).getDocumentElement();
            glyph(vector, box, colour);
        } catch (Exception failed) {
            throw new AssertionError("Cannot draw packaged glyph " + name, failed);
        }
    }

    /** Exercises the same raster path with in-memory variants of a packaged vector. */
    void glyph(Element vector, MusicScreenDrawing.Box box, int colour) throws Exception {
        float vw = Float.parseFloat(attribute(vector, "viewportWidth"));
        float vh = Float.parseFloat(attribute(vector, "viewportHeight"));
        Object before = call(canvas, "getTransform", new Class<?>[0]);
        call(canvas, "translate", new Class<?>[] {double.class, double.class},
                (double) box.left(), (double) box.top());
        call(canvas, "scale", new Class<?>[] {double.class, double.class},
                (box.right() - box.left()) / (double) vw,
                (box.bottom() - box.top()) / (double) vh);
        NodeList paths = vector.getElementsByTagName("path");
        for (int i = 0; i < paths.getLength(); i++) {
            Element path = (Element) paths.item(i);
            Object pathTransform = call(canvas, "getTransform", new Class<?>[0]);
            groupTransform(path);
            Object drawn = vectorPath(attribute(path, "pathData"));
            if (path.hasAttributeNS(ANDROID, "fillColor")) {
                colour(pathColour(path, "fill", colour));
                call(canvas, "fill", new Class<?>[] {SHAPE}, drawn);
            }
            if (path.hasAttributeNS(ANDROID, "strokeColor")) {
                colour(pathColour(path, "stroke", colour));
                stroke(Float.parseFloat(attribute(path, "strokeWidth")));
                call(canvas, "draw", new Class<?>[] {SHAPE}, drawn);
            }
            call(canvas, "setTransform", new Class<?>[] {type("java.awt.geom.AffineTransform")},
                    pathTransform);
        }
        call(canvas, "setTransform", new Class<?>[] {type("java.awt.geom.AffineTransform")},
                before);
    }

    private static int pathColour(Element path, String paint, int tint) throws Exception {
        String source = attribute(path, paint + "Color");
        int value;
        if (source.startsWith("@color/")) {
            value = MusicScreenRenderingTest.colour(source.substring("@color/".length()));
        } else if (source.startsWith("#")) {
            String hex = source.substring(1);
            if (hex.length() == 3 || hex.length() == 4) {
                StringBuilder expanded = new StringBuilder();
                for (char digit : hex.toCharArray()) expanded.append(digit).append(digit);
                hex = expanded.toString();
            }
            if (hex.length() == 6) hex = "ff" + hex;
            if (hex.length() != 8) throw new AssertionError("Unsupported vector colour " + source);
            value = (int) Long.parseLong(hex, 16);
        } else throw new AssertionError("Unsupported vector colour " + source);
        int opacity = (int) Math.round((tint >>> 24) * (value >>> 24) / 255.0
                * number(path, paint + "Alpha", 1));
        return Math.max(0, Math.min(255, opacity)) << 24 | tint & 0xffffff;
    }

    @Override public void shadow(MusicScreenDrawing.Box box, float corner, float blur,
            float drop, int colour) {
        Class<?> hints = type("java.awt.RenderingHints");
        hint(hints, "KEY_ANTIALIASING", "VALUE_ANTIALIAS_OFF");
        try { MusicCoverShadow.draw(this, box, corner, blur, drop, colour); }
        finally { hint(hints, "KEY_ANTIALIASING", "VALUE_ANTIALIAS_ON"); }
    }

    /** Host approximation of the unchanged window shadow, independent of the cover recipe. */
    void windowShadow(MusicScreenDrawing.Box box, float corner, float blur,
            float drop, int colour) {
        int opacity = colour >>> 24;
        for (int i = 12; i >= 1; i--) {
            float spread = blur * i / 12;
            MusicScreenDrawing.Box rim = new MusicScreenDrawing.Box(box.left() - spread,
                    box.top() + drop - spread, box.right() + spread, box.bottom() + drop + spread);
            fill(rim, Math.max(1, opacity / 24) << 24 | colour & 0xffffff, corner + spread);
        }
    }

    float[] textMetrics(String value, float size) {
        return textMetrics(value, size, 400);
    }

    float[] textMetrics(String value, float size, int weight) {
        Object sized = weightedFont(size, weight);
        Object metrics = call(canvas, "getFontMetrics", new Class<?>[] {FONT}, sized);
        Class<?> measured = type("java.awt.FontMetrics");
        return new float[] {textWidth(measured, metrics, value),
                -(int) invoke(measured, metrics, "getAscent", new Class<?>[0]),
                (int) invoke(measured, metrics, "getDescent", new Class<?>[0])};
    }

    Picture snapshot() {
        int[] pixels = (int[]) call(raster, "getRGB", new Class<?>[] {int.class, int.class,
                int.class, int.class, int[].class, int.class, int.class},
                0, 0, width, height, null, 0, width);
        return new Picture(width, height, pixels);
    }

    int pixel(int x, int y) {
        return (int) call(raster, "getRGB", new Class<?>[] {int.class, int.class}, x, y);
    }

    static Picture read(File file) {
        Object image = callStatic(type("javax.imageio.ImageIO"), "read",
                new Class<?>[] {File.class}, file);
        if (image == null) throw new AssertionError("Unsupported fixture image");
        int width = (int) call(image, "getWidth", new Class<?>[0]);
        int height = (int) call(image, "getHeight", new Class<?>[0]);
        int[] pixels = (int[]) call(image, "getRGB", new Class<?>[] {int.class, int.class,
                int.class, int.class, int[].class, int.class, int.class},
                0, 0, width, height, null, 0, width);
        return new Picture(width, height, pixels);
    }

    void write(File file) {
        File parent = file.getParentFile();
        if (!parent.isDirectory() && !parent.mkdirs()) {
            throw new AssertionError("No capture folder");
        }
        boolean written = (boolean) callStatic(type("javax.imageio.ImageIO"), "write",
                new Class<?>[] {type("java.awt.image.RenderedImage"), String.class, File.class},
                raster, "png", file);
        if (!written) throw new AssertionError("No PNG writer");
    }

    @Override public void close() { call(canvas, "dispose", new Class<?>[0]); }

    private static Object bitmap(Picture picture) {
        Object image = make(IMAGE, new Class<?>[] {int.class, int.class, int.class},
                picture.width, picture.height, 2);
        call(image, "setRGB", new Class<?>[] {int.class, int.class, int.class, int.class,
                int[].class, int.class, int.class}, 0, 0, picture.width, picture.height,
                picture.pixels, 0, picture.width);
        return image;
    }

    private void colour(int value) {
        call(canvas, "setColor", new Class<?>[] {COLOR}, color(value));
    }
    private static Object color(int value) {
        return make(COLOR, new Class<?>[] {int.class, boolean.class}, value, true);
    }

    private void stroke(float width) {
        Object line = make(type("java.awt.BasicStroke"), new Class<?>[] {float.class,
                int.class, int.class}, width, 1, 1);
        call(canvas, "setStroke", new Class<?>[] {type("java.awt.Stroke")}, line);
    }

    private static Object shape(MusicScreenDrawing.Box box, float corner) {
        return make(type("java.awt.geom.RoundRectangle2D$Float"), new Class<?>[] {float.class,
                float.class, float.class, float.class, float.class, float.class}, box.left(),
                box.top(), box.width(), box.height(), corner * 2, corner * 2);
    }

    private static String attribute(Element element, String name) {
        return element.getAttributeNS(ANDROID, name);
    }

    private void groupTransform(Element element) {
        if (!(element.getParentNode() instanceof Element parent)) return;
        groupTransform(parent);
        if (!parent.getTagName().equals("group")) return;
        if (parent.hasAttributeNS(ANDROID, "rotation")) {
            throw new AssertionError("Unsupported vector rotation");
        }
        call(canvas, "translate", new Class<?>[] {double.class, double.class},
                number(parent, "translateX", 0), number(parent, "translateY", 0));
        call(canvas, "scale", new Class<?>[] {double.class, double.class},
                number(parent, "scaleX", 1), number(parent, "scaleY", 1));
    }

    private static double number(Element element, String name, double fallback) {
        return element.hasAttributeNS(ANDROID, name)
                ? Double.parseDouble(attribute(element, name)) : fallback;
    }

    private static Object vectorPath(String data) {
        Matcher tokens = Pattern.compile("[A-Za-z]|[-+]?(?:\\d*\\.)?\\d+(?:[eE][-+]?\\d+)?")
                .matcher(data);
        List<String> values = new ArrayList<>();
        while (tokens.find()) values.add(tokens.group());
        Object path = make(type("java.awt.geom.Path2D$Double"), new Class<?>[0]);
        double x = 0, y = 0, startX = 0, startY = 0, controlX = 0, controlY = 0;
        char command = 0;
        char previous = 0;
        for (int at = 0; at < values.size();) {
            if (Character.isLetter(values.get(at).charAt(0))) command = values.get(at++).charAt(0);
            char absolute = Character.toUpperCase(command);
            if (absolute == 'Z') {
                call(path, "closePath", new Class<?>[0]);
                x = startX;
                y = startY;
                command = 0;
                previous = 'Z';
                continue;
            }
            int count = switch (absolute) { case 'M', 'L' -> 2; case 'C' -> 6; case 'A' -> 7;
                case 'S' -> 4;
                default -> throw new AssertionError("Unsupported packaged vector " + command); };
            double[] point = new double[count];
            for (int i = 0; i < count; i++) point[i] = Double.parseDouble(values.get(at++));
            if (Character.isLowerCase(command)) {
                for (int i = absolute == 'A' ? 5 : 0; i < count; i += 2) {
                    point[i] += x;
                    point[i + 1] += y;
                }
            }
            if (absolute == 'A') arc(path, x, y, point);
            else if (absolute == 'C') call(path, "curveTo", sixDoubles(),
                    point[0], point[1], point[2], point[3], point[4], point[5]);
            else if (absolute == 'S') call(path, "curveTo", sixDoubles(),
                    previous == 'C' || previous == 'S' ? 2 * x - controlX : x,
                    previous == 'C' || previous == 'S' ? 2 * y - controlY : y,
                    point[0], point[1], point[2], point[3]);
            else call(path, absolute == 'M' ? "moveTo" : "lineTo",
                    new Class<?>[] {double.class, double.class}, point[0], point[1]);
            x = point[count - 2];
            y = point[count - 1];
            if (absolute == 'C' || absolute == 'S') {
                controlX = point[count - 4];
                controlY = point[count - 3];
            }
            previous = absolute;
            if (absolute == 'M') {
                startX = x;
                startY = y;
                command = Character.isLowerCase(command) ? 'l' : 'L';
            }
        }
        return path;
    }

    /** Elliptic arcs in the shipped icons have no axis rotation. */
    private static void arc(Object path, double x, double y, double[] a) {
        if (a[2] != 0) throw new AssertionError("Rotated vector arc");
        double rx = a[0], ry = a[1], endX = a[5], endY = a[6];
        double dx = (x - endX) / 2, dy = (y - endY) / 2;
        double ratio = dx * dx / (rx * rx) + dy * dy / (ry * ry);
        if (ratio > 1) { double scale = Math.sqrt(ratio); rx *= scale; ry *= scale; }
        double factor = Math.sqrt(Math.max(0, (rx * rx * ry * ry - rx * rx * dy * dy
                - ry * ry * dx * dx) / (rx * rx * dy * dy + ry * ry * dx * dx)));
        if (a[3] == a[4]) factor = -factor;
        double cx = factor * rx * dy / ry + (x + endX) / 2;
        double cy = -factor * ry * dx / rx + (y + endY) / 2;
        double start = Math.atan2((y - cy) / ry, (x - cx) / rx);
        double sweep = Math.atan2((endY - cy) / ry, (endX - cx) / rx) - start;
        if (a[4] == 0 && sweep > 0) sweep -= Math.PI * 2;
        if (a[4] != 0 && sweep < 0) sweep += Math.PI * 2;
        int segments = Math.max(1, (int) Math.ceil(Math.abs(sweep) / (Math.PI / 2)));
        for (int i = 0; i < segments; i++) {
            double t0 = start + sweep * i / segments;
            double t1 = start + sweep * (i + 1) / segments;
            double k = 4.0 / 3 * Math.tan((t1 - t0) / 4);
            call(path, "curveTo", sixDoubles(), cx + rx * (Math.cos(t0) - k * Math.sin(t0)),
                    cy + ry * (Math.sin(t0) + k * Math.cos(t0)),
                    cx + rx * (Math.cos(t1) + k * Math.sin(t1)),
                    cy + ry * (Math.sin(t1) - k * Math.cos(t1)),
                    cx + rx * Math.cos(t1), cy + ry * Math.sin(t1));
        }
    }

    private static Class<?>[] sixDoubles() {
        return new Class<?>[] {double.class, double.class, double.class, double.class,
                double.class, double.class};
    }

    private static Class<?> type(String name) {
        try { return Class.forName(name); }
        catch (Exception failed) { throw new AssertionError(failed); }
    }

    private static Object constant(Class<?> owner, String field) {
        try { return owner.getField(field).get(null); }
        catch (Exception failed) { throw new AssertionError(failed); }
    }

    private static Object make(Class<?> owner, Class<?>[] types, Object... arguments) {
        try {
            Constructor<?> constructor = owner.getConstructor(types);
            return constructor.newInstance(arguments);
        }
        catch (Exception failed) { throw new AssertionError(owner.getName(), failed); }
    }

    private static Object callStatic(Class<?> owner, String name, Class<?>[] types,
            Object... args) {
        return invoke(owner, null, name, types, args);
    }

    private static Object call(Object target, String name, Class<?>[] types, Object... args) {
        Class<?> owner = GRAPHICS.isInstance(target) ? GRAPHICS : target.getClass();
        return invoke(owner, target, name, types, args);
    }

    private static Object invoke(Class<?> owner, Object target, String name, Class<?>[] types,
            Object... args) {
        try { Method method = owner.getMethod(name, types); return method.invoke(target, args); }
        catch (Exception failed) { throw new AssertionError(owner.getName() + "." + name, failed); }
    }
}
