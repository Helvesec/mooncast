package tv.mooncast.receiver.card;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.util.Arrays;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.Test;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;
import tv.mooncast.receiver.airplay.TrackInfo;
import tv.mooncast.receiver.card.MusicScreenDrawing.Box;
import tv.mooncast.receiver.card.MusicScreenDrawing.Content;
import tv.mooncast.receiver.card.MusicScreenDrawing.Controls;
import tv.mooncast.receiver.card.MusicScreenDrawing.Layout;
import tv.mooncast.receiver.music.ArtworkBlur;
import tv.mooncast.receiver.music.ArtworkBackdrop;
import tv.mooncast.receiver.music.MusicFace;

/** The production drawing commands rasterized on the JVM, with synthetic cover fixtures. */
public final class MusicScreenRenderingTest {
    private static final int WIDTH = 1920;
    private static final int HEIGHT = 1080;
    private static final Layout LAYOUT = MusicScreenDrawing.layout(WIDTH, HEIGHT, 2);

    @Test public void lightDarkPausedAndUnknownStatesRenderAtTelevisionSize() throws Exception {
        for (String state : new String[] {"light", "dark", "pause", "unknown"}) {
            try (AwtMusicPen pen = new AwtMusicPen(WIDTH, HEIGHT)) {
                render(pen, state);
                assertEquals("every frame covers the screen", 255, pen.pixel(0, 0) >>> 24);
                int x = Math.round(LAYOUT.panel().left() + 90);
                int rim = pen.pixel(x, Math.round(LAYOUT.panel().bottom() - 1));
                int inside = pen.pixel(x, Math.round(LAYOUT.panel().bottom() - 8));
                assertTrue("the clear rim stands out from the prepared backdrop",
                        blue(rim) > blue(inside) + 8);
                String output = System.getenv("MOONCAST_CAPTURE_DIR");
                if (output != null && !output.isBlank()) {
                    pen.write(new File(output, "screen-" + state + ".png"));
                }
            }
        }
    }

    @Test public void evenWhiteAndBlackCoversKeepTheTitleAndPanelCopyReadable() {
        for (int colour : new int[] {0xffffffff, 0xff000000}) {
            int[] pixels = new int[320 * 320];
            Arrays.fill(pixels, colour);
            ArtworkBlur.blur(pixels, 320, 320);
            ArtworkBackdrop.finish(pixels, 320, 320);
            try (AwtMusicPen pen = new AwtMusicPen(WIDTH, HEIGHT)) {
                backdrop(pen, new AwtMusicPen.Picture(320, 320, pixels));
                int titleGround = pen.pixel(WIDTH / 2, Math.round(LAYOUT.title().top()));
                assertTrue("title contrast over " + Integer.toHexString(colour),
                        contrast(MusicScreenDrawing.TEXT, titleGround) >= 4.5);
                assertTrue("artist contrast over " + Integer.toHexString(colour),
                        contrast(MusicScreenDrawing.SECONDARY, titleGround) >= 4.5);
                MusicScreenDrawing.drawGlass(pen, LAYOUT.panel(), LAYOUT.corner(), 1);
                int panelGround = pen.pixel(WIDTH / 2, Math.round(LAYOUT.panel().top() + 12));
                assertTrue("glass copy contrast over " + Integer.toHexString(colour),
                        contrast(MusicScreenDrawing.TEXT, panelGround) >= 4.5);
            }
        }
    }

    @Test public void preparedArtworkKeepsItsColourUnderTheFinishingVeil() {
        int[] pixels = new int[320 * 320];
        Arrays.fill(pixels, 0xffffffff);
        ArtworkBlur.blur(pixels, 320, 320);
        ArtworkBackdrop.finish(pixels, 320, 320);
        try (AwtMusicPen pen = new AwtMusicPen(WIDTH, HEIGHT)) {
            backdrop(pen, new AwtMusicPen.Picture(320, 320, pixels));
            int prepared = pixels[0] & 255;
            int shown = pen.pixel(WIDTH / 2, HEIGHT / 10) & 255;
            assertTrue("the finishing veil does not obscure the prepared colours",
                    shown >= prepared * .95);
            assertTrue("a pale cover remains a visible broad colour field", shown >= 80);
            assertTrue("local shading lowers the field behind the controls",
                    (pen.pixel(WIDTH / 2, HEIGHT * 3 / 4) & 255) < shown);
        }
    }

    @Test public void androidAndRasterUseTheSameSoftTextShadow() throws Exception {
        String text = CardSource.body("AndroidMusicPen", "@Override public void text(");
        assertTrue(text, text.contains("text.setShadowLayer(size * .04f, 0, size * .02f, "
                + "faded(0x26000000));"));
    }

    @Test public void aTrackFadeRemovesItsContentWhileTheControlsStayInPlace() {
        AwtMusicPen.Picture cover = painting(false);
        Controls controls = controls(face("pause"));
        try (AwtMusicPen pen = new AwtMusicPen(WIDTH, HEIGHT)) {
            pen.fill(LAYOUT.screen(), 0xff112233, 0);
            MusicScreenDrawing.drawPanel(pen, LAYOUT, controls);
            int panelBefore = pen.pixel(Math.round(LAYOUT.round().left() + 2),
                    Math.round((LAYOUT.round().top() + LAYOUT.round().bottom()) / 2));
            MusicScreenDrawing.drawContent(pen, LAYOUT,
                    new Content(cover, "Lumière du soir", "Ensemble", "Horizons", false), 0);
            assertEquals("old cover and shadow have faded away", 0xff112233,
                    pen.pixel(WIDTH / 2, Math.round(LAYOUT.cover().top() + 20)));
            assertEquals("the permanent control panel does not fade", panelBefore,
                    pen.pixel(Math.round(LAYOUT.round().left() + 2),
                            Math.round((LAYOUT.round().top() + LAYOUT.round().bottom()) / 2)));
        }
    }

    @Test public void theFallbackLandscapeKeepsTheUnidentifiedTitleReadableEvenOnWhite() {
        try (AwtMusicPen pen = new AwtMusicPen(WIDTH, HEIGHT)) {
            pen.fill(LAYOUT.screen(), 0xffffffff, 0);
            pen.fill(LAYOUT.screen(), MusicScreenDrawing.FALLBACK_VEIL, 0);
            int behind = pen.pixel(WIDTH / 2, Math.round(LAYOUT.title().top()));
            assertTrue(contrast(MusicScreenDrawing.TEXT, behind) >= 4.5);
            assertTrue(contrast(MusicScreenDrawing.SECONDARY, behind) >= 4.5);
        }
    }

    @Test public void theFaceStillDistinguishesPausedMusicAndAnUnidentifiedStream() {
        MusicFace pause = face("pause");
        assertEquals(MusicFace.State.PAUSED, pause.state);
        assertEquals(MusicFace.Sign.PLAY, pause.sign);
        assertTrue(pause.progress);
        MusicFace unknown = face("unknown");
        assertTrue(unknown.unknown);
        assertFalse(unknown.progress);
        assertEquals(MusicFace.State.STREAMING, unknown.state);
    }

    static void render(AwtMusicPen pen, String state) throws Exception {
        MusicFace face = face(state);
        AwtMusicPen.Picture cover = face.unknown ? null : painting(state.equals("dark"));
        if (cover != null) backdrop(pen, blurred(cover));
        else landscape(pen);
        header(pen, cover != null);
        MusicScreenDrawing.drawContent(pen, LAYOUT, new Content(cover,
                face.unknown ? word("music_card_untitled") : face.title,
                face.artist, face.album, face.unknown), 1);
        MusicScreenDrawing.drawPanel(pen, LAYOUT, controls(face));
    }

    static MusicFace face(String state) {
        TrackInfo track = state.equals("unknown") ? new TrackInfo("", "", "")
                : new TrackInfo("Lumière du soir", "Ensemble", "Horizons");
        return MusicFace.of(track, "Émetteur", !state.equals("pause"), false, false,
                83_000, 241_000);
    }

    private static Controls controls(MusicFace face) {
        try {
            String state = switch (face.state) {
                case PAUSED -> word("music_card_paused");
                case STREAMING -> word("music_card_streaming");
                default -> "";
            };
            return new Controls(word("music_card_origin").replace("%1$s", face.sender), state,
                    "1:23", "4:01", 83f / 241, face.progress,
                    face.sign.name().toLowerCase(java.util.Locale.ROOT));
        } catch (Exception failed) {
            throw new AssertionError(failed);
        }
    }

    private static void backdrop(AwtMusicPen pen, AwtMusicPen.Picture picture) {
        MusicScreenDrawing.drawBackdrop(pen, LAYOUT.screen(), picture, 1);
        pen.fill(LAYOUT.screen(), MusicScreenDrawing.BACKDROP_VEIL, 0);
    }

    static AwtMusicPen.Picture blurred(AwtMusicPen.Picture cover) {
        return blurred(cover, LAYOUT.title().top() / HEIGHT);
    }

    static AwtMusicPen.Picture blurred(AwtMusicPen.Picture cover, float titleTop) {
        int[] copy = cover.pixels().clone();
        ArtworkBlur.blur(copy, cover.width(), cover.height());
        ArtworkBackdrop.finish(copy, cover.width(), cover.height(), titleTop);
        return new AwtMusicPen.Picture(cover.width(), cover.height(), copy);
    }

    /** Deterministic geometric paintings: no external artwork or private sender metadata. */
    static AwtMusicPen.Picture painting(boolean dark) {
        int width = 320;
        int[] pixels = new int[width * width];
        int[] sky = dark ? new int[] {15, 30, 52} : new int[] {241, 223, 184};
        int[] water = dark ? new int[] {15, 85, 97} : new int[] {51, 160, 166};
        int[] sun = dark ? new int[] {210, 143, 83} : new int[] {239, 124, 98};
        for (int y = 0; y < width; y++) for (int x = 0; x < width; x++) {
            double waterline = 160 + 15 * Math.sin(x / 64.0);
            int[] shade = y < waterline ? sky : water;
            double texture = .97 + .03 * Math.sin(x / 9.0 + y / 15.0);
            if (Math.hypot(x - 224, y - 94) < 47) shade = sun;
            int red = (int) (shade[0] * texture);
            int green = (int) (shade[1] * texture);
            int blue = (int) (shade[2] * texture);
            pixels[y * width + x] = 0xff000000 | red << 16 | green << 8 | blue;
        }
        return new AwtMusicPen.Picture(width, width, pixels);
    }

    private static void landscape(AwtMusicPen pen) throws Exception {
        drawLandscape(pen, true);
    }

    static void drawLandscape(AwtMusicPen pen, boolean musicShade) throws Exception {
        String file = System.getenv("MOONCAST_CAPTURE_LANDSCAPE");
        // Captures use the packaged lake, converted locally from WebP to PNG. The ordinary
        // test does not require a host image decoder and checks the same landscape branch.
        AwtMusicPen.Picture image = file == null || file.isBlank() ? painting(true)
                : AwtMusicPen.read(new File(file));
        pen.image(image, LAYOUT.screen(), 0, 1);
        float clear = fraction("card_scene_clear_at");
        pen.gradientStops(LAYOUT.screen(), new int[] {colour("card_scene_top"),
                colour("card_scene_clear_above"), colour("card_scene_clear_below"),
                colour("card_scene_lower"), colour("card_scene_bottom")},
                new float[] {0, clear, Math.nextUp(clear), fraction("card_scene_lower_at"), 1});
        pen.fill(LAYOUT.screen(), colour("card_scene_veil"), 0);
        if (musicShade) pen.fill(LAYOUT.screen(), MusicScreenDrawing.FALLBACK_VEIL, 0);
        float margin = dimension("card_credit_margin") * 2;
        float size = dimension("card_credit_size") * 2;
        float inset = dimension("card_credit_inset") * 2;
        float[] metrics = pen.textMetrics(CardLandscape.LAKE.credit, size);
        CardLandscapeCredit.Placement at = CardLandscapeCredit.place(WIDTH, HEIGHT,
                metrics[0], metrics[1], metrics[2], margin, inset);
        Box credit = new Box(at.left(), at.top(), at.right(), at.bottom());
        pen.fill(credit, colour("card_credit_ground"), dimension("card_credit_radius") * 2);
        pen.text(CardLandscape.LAKE.credit, new Box(at.textLeft(), at.baseline() + metrics[1],
                at.right() - inset, at.baseline() + metrics[2]), size, colour("card_credit_text"),
                false, MusicScreenDrawing.Align.LEFT);
    }

    @Test public void theOfficialLogoRendersItsUnstretchedRedOutlineAtBothCaptureSizes()
            throws Exception {
        for (int width : new int[] {1672, WIDTH}) {
            int height = width == WIDTH ? HEIGHT : 941;
            try (AwtMusicPen pen = new AwtMusicPen(width, height)) {
                Box logo = drawLogo(pen, width, height);
                int minX = width, minY = height, maxX = -1, maxY = -1, ink = 0;
                for (int y = (int) logo.top() - 2; y <= logo.bottom() + 2; y++) {
                    for (int x = (int) logo.left() - 2; x <= logo.right() + 2; x++) {
                        int pixel = pen.pixel(x, y);
                        if ((pixel >>> 24) == 0) continue;
                        minX = Math.min(minX, x); minY = Math.min(minY, y);
                        maxX = Math.max(maxX, x); maxY = Math.max(maxY, y);
                        if ((pixel >>> 24) == 255) {
                            assertEquals("the wordmark keeps its official red", 0xFA093E,
                                    pixel & 0xffffff);
                            ink++;
                        }
                    }
                }
                assertTrue("the supplied outline is drawn", ink > 200);
                assertEquals(logo.left(), minX, 2);
                assertEquals(logo.top(), minY, 2);
                assertEquals(logo.right(), maxX + 1, 2);
                assertEquals(logo.bottom(), maxY + 1, 2);
            }
        }
    }

    static Box drawLogo(AwtMusicPen pen, int width, int height) throws Exception {
        float x = width * fraction("card_logo_left");
        float y = height * fraction("card_logo_top");
        float logoHeight = dimension("card_logo_height") * width / 960f;
        Box logo = new Box(x, y, x + CardHeaderLogo.width(logoHeight), y + logoHeight);
        pen.glyph("mooncast_logo", logo, 0xFFFA093E);
        return logo;
    }

    static void header(AwtMusicPen pen) throws Exception {
        header(pen, true);
    }

    static void header(AwtMusicPen pen, boolean artwork) throws Exception {
        HeaderShadowRender.draw(pen, WIDTH, HEIGHT, artwork);
    }

    static String word(String name) throws Exception {
        return resource("src/main/res/values-fr/strings.xml", name);
    }

    static float dimension(String name) throws Exception {
        String value = resource("src/main/res/values/card.xml", name);
        return Float.parseFloat(value.substring(0, value.length() - 2));
    }

    static float fraction(String name) throws Exception {
        String value = resource("src/main/res/values/card.xml", name);
        return Float.parseFloat(value.substring(0, value.length() - 1)) / 100;
    }

    static int colour(String name) throws Exception {
        String value = resource("src/main/res/values/card.xml", name).substring(1);
        return (int) Long.parseLong(value.length() == 6 ? "ff" + value : value, 16);
    }

    private static String resource(String file, String name) throws Exception {
        NodeList values = DocumentBuilderFactory.newInstance().newDocumentBuilder()
                .parse(new File(file)).getDocumentElement().getChildNodes();
        for (int i = 0; i < values.getLength(); i++) {
            if (values.item(i) instanceof Element entry
                    && entry.getAttribute("name").equals(name)) {
                return entry.getTextContent().trim();
            }
        }
        throw new AssertionError("No resource " + name);
    }

    static double contrast(int foreground, int background) {
        int shown = tv.mooncast.receiver.music.MusicGlassRecipe.composite(foreground, background);
        double a = luminance(shown), b = luminance(background);
        return (Math.max(a, b) + .05) / (Math.min(a, b) + .05);
    }

    private static double luminance(int colour) {
        return .2126 * linear(colour >>> 16 & 255) + .7152 * linear(colour >>> 8 & 255)
                + .0722 * linear(colour & 255);
    }

    private static double linear(int component) {
        double value = component / 255.0;
        return value <= .04045 ? value / 12.92 : Math.pow((value + .055) / 1.055, 2.4);
    }

    private static int blue(int colour) { return colour & 255; }
}
