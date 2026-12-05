package tv.mooncast.receiver.card;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;
import tv.mooncast.receiver.card.MusicScreenDrawing.Align;
import tv.mooncast.receiver.card.MusicScreenDrawing.Box;
import tv.mooncast.receiver.card.MusicScreenDrawing.Pen;
import tv.mooncast.receiver.music.MusicFace;
import tv.mooncast.receiver.music.MusicGlassRecipe;
import tv.mooncast.receiver.music.MusicBubbleGlassRecipe;

/**
 * The real bubble surface with its packaged XML content geometry, rendered on the JVM.
 * Android's TextView measurement, native font hinting and window composition remain TV checks.
 */
public final class MusicBubbleRenderingTest {
    private static final int WIDTH = 1920;
    private static final int HEIGHT = 1080;
    private static final float DENSITY = 2;

    @Test public void theRasterUsesThePaletteAndOriginIconInstalledOnTheAndroidBubble()
            throws Exception {
        String bubble = CardSource.body("MusicCard", "public MusicCardGlassDrawable dressForBubble(");
        assertTrue(bubble.contains("button.setColor(0x3AFFFFFF)"));
        assertTrue(bubble.contains("signView.setImageTintList(ColorStateList.valueOf("
                + "MusicScreenDrawing.TEXT))"));
        assertTrue(bubble.contains("progressView.colours(MusicBubbleGlassRecipe.PROGRESS, "
                + "MusicBubbleGlassRecipe.TRACK, MusicBubbleGlassRecipe.THUMB)"));
        assertTrue(bubble.contains("int icon = Math.round(originView.getTextSize())"));
        assertTrue(bubble.contains("5 * getResources().getDisplayMetrics().density"));
        assertTrue(bubble.contains("originView.setCompoundDrawablesRelative(airplay, null, null, null)"));
        assertTrue(bubble.contains("text.setShadowLayer(size * .04f, 0, size * .02f, 0x26000000)"));
        assertTrue(bubble.contains("new int[] {0x33202020, 0x55202020}"));
        assertTrue(bubble.contains("positionView.setTypeface(CardFont.TITLE.typeface(getResources()))"));
        assertTrue(bubble.contains("durationView.setTypeface(CardFont.TITLE.typeface(getResources()))"));
        assertEquals(550, CardFont.TITLE.weight);
    }

    @Test public void bubbleStatesKeepTheirExistingCornerPositionArtworkAndTypeSizes()
            throws Exception {
        for (String state : new String[] {"light", "dark", "pause", "unknown"}) {
            try (AwtMusicPen pen = new AwtMusicPen(WIDTH, HEIGHT)) {
                Box card = render(pen, state);
                assertEquals("left edge remains at five percent", WIDTH * .05f, card.left(), .001f);
                assertEquals("bottom remains twelve percent from screen edge", HEIGHT * .88f,
                        card.bottom(), .001f);
                assertEquals(dimension("card_audio_width"), card.width(), .01f);
                assertEquals("all captures cover the television", 255, pen.pixel(0, 0) >>> 24);
                int rim = pen.pixel(Math.round(card.left() + card.width() / 2),
                        Math.round(card.bottom() - 1));
                int inside = pen.pixel(Math.round(card.left() + card.width() / 2),
                        Math.round(card.bottom() - 8));
                assertTrue("the clear lower rim is visible above the host-tinted glass",
                        (rim & 255) > (inside & 255) + 10);
                String output = System.getenv("MOONCAST_CAPTURE_DIR");
                if (output != null && !output.isBlank()) {
                    pen.write(new File(output, "bubble-" + state + ".png"));
                }
            }
        }
    }

    private static Box render(AwtMusicPen pen, String state) throws Exception {
        return render(pen, state, null, null, null, null);
    }

    static Box renderReference(AwtMusicPen pen, AwtMusicPen.Picture cover, Box target)
            throws Exception {
        return render(pen, "light", cover, target, null, null);
    }

    static Box renderReference(AwtMusicPen pen, AwtMusicPen.Picture cover, Box target,
            AwtMusicPen.Picture blurredHost) throws Exception {
        return render(pen, "light", cover, target, blurredHost, null);
    }

    /** An explicitly labelled visual experiment; the production recipe is not modified. */
    static Box renderTintPreview(AwtMusicPen pen, AwtMusicPen.Picture cover, Box target,
            AwtMusicPen.Picture blurredHost, int tint) throws Exception {
        return render(pen, "light", cover, target, blurredHost, tint);
    }

    private static Box render(AwtMusicPen pen, String state, AwtMusicPen.Picture external,
            Box target, AwtMusicPen.Picture blurredHost, Integer tint) throws Exception {
        MusicFace face = MusicScreenRenderingTest.face(state);
        AwtMusicPen.Picture cover = external != null ? external : face.unknown ? null
                : MusicScreenRenderingTest.painting(state.equals("dark"));
        Document xml = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(
                new File("src/main/res/layout/music_card.xml"));
        // A neutral host-app scene: no copied app artwork, logo, title or personal metadata.
        if (target == null) {
            pen.gradient(new Box(0, 0, WIDTH, HEIGHT), 0xff142027, 0xff354650, 0);
            pen.fill(new Box(1000, 145, 1810, 600), 0xff3e535b, 24);
            pen.fill(new Box(1040, 630, 1590, 650), 0xff596972, 10);
            pen.fill(new Box(1040, 680, 1390, 695), 0xff475c66, 7);
        }

        float width = dimension("card_audio_width");
        MusicBubbleLayout layout = MusicBubbleLayout.at(width);
        float art = layout.cover;
        float button = layout.round;
        String title = face.unknown ? MusicScreenRenderingTest.word("music_card_untitled")
                : face.title;
        String origin = MusicScreenRenderingTest.word("music_card_origin")
                .replace("%1$s", face.sender);
        String description = state.equals("pause")
                ? MusicScreenRenderingTest.word("music_card_paused")
                : face.unknown ? MusicScreenRenderingTest.word("music_card_streaming") : "";
        float originHeight = lineHeight(pen, xml, "music_origin", origin);
        float titleHeight = lineHeight(pen, xml, "music_title", title);
        float artistHeight = face.artist.isEmpty() ? 0
                : lineHeight(pen, xml, "music_artist", face.artist);
        float progressHeight = face.progress ? layout.dot
                + lineHeight(pen, xml, "music_position", "1:23")
                + dimension("card_times_above") : 0;
        float stateHeight = description.isEmpty() ? 0
                : lineHeight(pen, xml, "music_state", description);
        float columnHeight = originHeight + value(xml, "music_title", "layout_marginTop")
                + titleHeight + (artistHeight == 0 ? 0
                : value(xml, "music_artist", "layout_marginTop") + artistHeight)
                + (face.progress ? dimension("card_artist_below") + progressHeight : 0)
                + (stateHeight == 0 ? 0 : dimension("card_state_above") + stateHeight);
        float contentHeight = Math.max(art, Math.max(button, columnHeight));
        float height = contentHeight + layout.verticalPadding(contentHeight) * 2;
        assertTrue("a state row keeps a clear inset from both glass rims",
                (height - columnHeight) / 2 >= layout.minimumVerticalPadding - .01f);
        float left = WIDTH * .05f, bottom = HEIGHT * .88f;
        Box card = new Box(left, bottom - height, left + width, bottom);
        float scale = target == null ? 1 : target.width() / card.width();
        if (target != null) pen.pushTransform(target.left() - card.left() * scale,
                target.top() - card.top() * scale, scale);
        float corner = MusicBubbleGlassRecipe.CORNER_DP * DENSITY;
        pen.windowShadow(card, corner, dimension("card_glass_shadow_blur"),
                dimension("card_glass_shadow_y"),
                MusicScreenRenderingTest.colour("card_glass_shadow"));
        if (blurredHost != null) {
            Box shown = new Box(target.left(), target.top(), target.right(),
                    target.top() + height * scale);
            pen.image(WindowBlurPreview.crop(blurredHost, shown), card, corner, 1);
        }
        MusicCardGlassDrawable.drawGlass(tint == null ? pen : tintPreview(pen, card, tint),
                card, corner,
                MusicGlassRecipe.RIM_DP * DENSITY, blurredHost != null);

        float middle = (card.top() + card.bottom()) / 2;
        Box artwork = new Box(left + layout.paddingStart, middle - art / 2,
                left + layout.paddingStart + art,
                middle + art / 2);
        float artCorner = dimension("card_artwork_corner");
        if (cover == null) {
            pen.gradient(artwork, 0x33202020, 0x55202020, artCorner);
            float note = dimension("card_artwork_note_size");
            pen.glyph("question", centered(artwork, note),
                    MusicScreenDrawing.TEXT);
        } else pen.image(cover, artwork, artCorner, 1);
        float rise = layout.roundRise(face.progress && stateHeight > 0
                ? stateHeight + dimension("card_state_above") : 0);
        Box round = new Box(card.right() - layout.paddingEnd - button,
                middle - button / 2 - rise, card.right() - layout.paddingEnd,
                middle + button / 2 - rise);
        pen.fill(round, 0x3AFFFFFF, button / 2);
        pen.glyph(face.sign == MusicFace.Sign.PLAY ? "play" : "music_pause", centered(round,
                layout.sign), MusicScreenDrawing.TEXT);

        float textLeft = card.left() + layout.textLeft();
        float textRight = card.left() + layout.textRight();
        float y = middle - columnHeight / 2;
        float airplay = value(xml, "music_origin", "textSize");
        pen.glyph("airplay", new Box(textLeft, y + (originHeight - airplay) / 2,
                textLeft + airplay, y + (originHeight + airplay) / 2), 0xffffffff);
        text(pen, xml, "music_origin", origin, textLeft + airplay + 5 * DENSITY,
                textRight, y, originHeight);
        y += originHeight + value(xml, "music_title", "layout_marginTop");
        text(pen, xml, "music_title", title, textLeft, textRight, y, titleHeight);
        y += titleHeight;
        if (artistHeight > 0) {
            y += value(xml, "music_artist", "layout_marginTop");
            text(pen, xml, "music_artist", face.artist, textLeft, textRight, y, artistHeight);
            y += artistHeight;
        }
        if (face.progress) {
            y += dimension("card_artist_below");
            float knob = layout.dot;
            float track = layout.barHeight;
            float centerY = y + knob / 2;
            float start = textLeft + layout.barStartOffset;
            float finish = card.left() + layout.progressRight();
            float end = start + (finish - start) * (target == null ? 83f / 241 : 175f / 213);
            Box bar = new Box(start, centerY - track / 2, finish, centerY + track / 2);
            assertTrue("the rail below the round remains separate during a pause",
                    bar.top() - round.bottom() >= layout.dot / 2);
            pen.fill(bar, MusicBubbleGlassRecipe.TRACK, track / 2);
            pen.fill(new Box(start, bar.top(), end, bar.bottom()),
                    MusicBubbleGlassRecipe.PROGRESS, track / 2);
            pen.fill(new Box(end - knob / 2, y, end + knob / 2, y + knob),
                    MusicBubbleGlassRecipe.THUMB, knob / 2);
            y += knob + dimension("card_times_above");
            float times = value(xml, "music_position", "textSize");
            float timeHeight = lineHeight(pen, xml, "music_position", "1:23");
            Box line = new Box(textLeft, y, card.left() + layout.progressRight(), y + timeHeight);
            pen.textWeight(target == null ? "1:23" : "2:55", line, times,
                    MusicScreenDrawing.TEXT, CardFont.TITLE.weight, Align.LEFT);
            pen.textWeight(target == null ? "4:01" : "3:33", line, times,
                    MusicScreenDrawing.TEXT, CardFont.TITLE.weight, Align.RIGHT);
            y += timeHeight;
        }
        if (!description.isEmpty()) {
            y += dimension("card_state_above");
            text(pen, xml, "music_state", description, textLeft, textRight, y, stateHeight);
        }
        if (target == null) return card;
        pen.popTransform();
        return new Box(target.left(), target.top(), target.right(), target.top() + height * scale);
    }

    private static Pen tintPreview(Pen pen, Box card, int tint) {
        return (Pen) Proxy.newProxyInstance(Pen.class.getClassLoader(), new Class<?>[] {Pen.class},
                (proxy, method, args) -> {
                    if (method.getName().equals("gradient") && args[0] == card) {
                        args[1] = tint;
                        args[2] = tint;
                    }
                    try { return method.invoke(pen, args); }
                    catch (InvocationTargetException failure) { throw failure.getCause(); }
                });
    }

    private static void text(AwtMusicPen pen, Document xml, String id, String word,
            float left, float right, float top, float height) throws Exception {
        float size = value(xml, id, "textSize");
        assertTrue("existing minimum text size", size >= 12 * DENSITY);
        pen.text(word, new Box(left, top, right, top + height), size,
                id.equals("music_title") ? MusicScreenDrawing.TEXT : MusicScreenDrawing.SECONDARY,
                id.equals("music_title"), Align.LEFT);
    }

    private static Box centered(Box box, float size) {
        return new Box((box.left() + box.right() - size) / 2,
                (box.top() + box.bottom() - size) / 2,
                (box.left() + box.right() + size) / 2,
                (box.top() + box.bottom() + size) / 2);
    }

    private static float lineHeight(AwtMusicPen pen, Document xml, String id, String text)
            throws Exception {
        float[] metrics = pen.textMetrics(text, value(xml, id, "textSize"),
                id.equals("music_position") || id.equals("music_duration") ? CardFont.TITLE.weight : 400);
        return metrics[2] - metrics[1];
    }

    private static float dimension(String name) throws Exception {
        return MusicScreenRenderingTest.dimension(name) * DENSITY;
    }

    private static float value(Document xml, String id, String attribute) throws Exception {
        NodeList nodes = xml.getElementsByTagName("*");
        for (int i = 0; i < nodes.getLength(); i++) {
            Element node = (Element) nodes.item(i);
            // The parser deliberately has no Android runtime or inflation dependency.
            if (!("@+id/" + id).equals(node.getAttribute("android:id"))) continue;
            String value = node.getAttribute("android:" + attribute);
            if (value.startsWith("@dimen/")) {
                float size = dimension(value.substring(7));
                if (attribute.equals("textSize") && (id.equals("music_origin")
                        || id.equals("music_artist") || id.equals("music_position")
                        || id.equals("music_duration"))) size *= MusicBubbleLayout.TEXT_SCALE;
                return size;
            }
            throw new AssertionError("Unexpected geometry for " + id + ": " + value);
        }
        throw new AssertionError("No card child " + id);
    }
}
