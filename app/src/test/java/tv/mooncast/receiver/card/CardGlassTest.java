package tv.mooncast.receiver.card;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import tv.mooncast.receiver.R;

/**
 * The glass of a card: which fill it takes where (the focus and fallback-fill rule), the line of its
 * gradient of 135 degrees, and how a blur of CSS is told to Android.
 */
public class CardGlassTest {
    private static final float NEAR = 1e-3f;

    @Test public void theGlassIsBlurredOnlyWhereAndroidBlursBehindAWindow() {
        assertEquals(CardGlass.Fill.PLAIN, CardGlass.fill(30, true));
        assertEquals(CardGlass.Fill.PLAIN, CardGlass.fill(30, false));
        assertEquals(CardGlass.Fill.PLAIN, CardGlass.fill(31, false));
        assertEquals(CardGlass.Fill.BLURRED, CardGlass.fill(31, true));
        assertEquals(CardGlass.Fill.BLURRED, CardGlass.fill(35, true));
        assertEquals(CardGlass.Fill.PLAIN, CardGlass.fill(35, false));
    }

    /**
     * Each fill takes its own colours, those card.xml gives for it (CardValuesTest holds
     * them to the design): 77 % and 87 % over a blur, 92 % and 96 %
     * over nothing.
     */
    @Test public void eachFillTakesItsOwnColours() {
        assertEquals(R.color.card_glass_start_blurred, CardGlass.Fill.BLURRED.start);
        assertEquals(R.color.card_glass_end_blurred, CardGlass.Fill.BLURRED.end);
        assertEquals(R.color.card_glass_start, CardGlass.Fill.PLAIN.start);
        assertEquals(R.color.card_glass_end, CardGlass.Fill.PLAIN.end);
    }

    /** "linear-gradient(135deg, #263a4fc4, #101e2bde 70%)": darkest from 70 % on. */
    @Test public void theGradientIsDarkestFromWhereItEnds() {
        assertArrayEquals(new int[] {0xC4263A4F, 0xDE101E2B, 0xDE101E2B},
                CardGlass.gradientColours(0xC4263A4F, 0xDE101E2B));
        assertArrayEquals(new float[] {0, 0.7f, 1}, CardGlass.gradientStops(0.7f), 0);
    }

    /** In a square, 135 degrees runs from one corner to the other. */
    @Test public void inASquareTheGradientRunsCornerToCorner() {
        assertArrayEquals(new float[] {0, 0, 100, 100},
                CardGlass.gradientLine(100, 100, 135), NEAR);
    }

    /** 180 degrees runs down the middle, from the top edge to the bottom one. */
    @Test public void atOneHundredAndEightyTheGradientRunsDown() {
        assertArrayEquals(new float[] {200, 0, 200, 90},
                CardGlass.gradientLine(400, 90, 180), NEAR);
    }

    /**
     * In a card wider than high, the line is longer than the box is wide at 45 degrees:
     * the top left corner is where it starts, the bottom right where it ends.
     */
    @Test public void theFirstAndTheLastColourAreInTheCorners() {
        float width = 768;
        float height = 446;
        float[] line = CardGlass.gradientLine(width, height, 135);
        assertEquals(0, along(line, 0, 0), NEAR);
        assertEquals(1, along(line, width, height), NEAR);
        // It goes down and right at 45 degrees, through the middle.
        assertEquals(line[2] - line[0], line[3] - line[1], NEAR);
        assertEquals(width / 2, (line[0] + line[2]) / 2, NEAR);
        assertEquals(height / 2, (line[1] + line[3]) / 2, NEAR);
    }

    /** Where a point falls along the line, 0 at its start, 1 at its end. */
    private static float along(float[] line, float x, float y) {
        float dx = line[2] - line[0];
        float dy = line[3] - line[1];
        return ((x - line[0]) * dx + (y - line[1]) * dy) / (dx * dx + dy * dy);
    }

    /**
     * The view of a card holds its shadow, so
     * that a card faded in or out, which Android draws apart within its bounds, fades with
     * its shadow. On a television, 46 px down, blurred 96 px: 144 px beside
     * the card, 190 px above and below.
     */
    @Test public void theRoomOfTheShadowHoldsAllOfItThatIsSeen() {
        assertEquals(144, CardGlass.shadowBeside(96), NEAR);
        assertEquals(190, CardGlass.shadowAboveAndBelow(46, 96), NEAR);
        // What is left of the shadow beyond is under half a level of 255: never seen.
        double deviation = 96 / 2.0;
        double left = 0x55 * gaussianTail(CardGlass.shadowBeside(96) / deviation);
        assertTrue(left + " of 255", left < 0.5);
    }

    /**
     * In a view, the card is the bounds less the room of its shadow, in their middle. As the
     * background of a window that is the card, it is the whole of the bounds: Android blurs
     * behind the window the whole of its background, so the blur stops at the edge of the
     * card only when the window is the card.
     */
    @Test public void theBoxOfTheCardInItsBoundsDependsOnItsForm() {
        int[] inAView = CardGlass.shadowRoom(CardGlass.Form.VIEW, 46, 96);
        assertArrayEquals(new int[] {144, 190, 144, 190}, inAView);
        assertArrayEquals(new float[] {144, 190, 912, 690},
                CardGlass.cardBox(0, 0, 1056, 880, inAView), 0);
        assertTrue(CardGlass.Form.VIEW.shadowed);

        int[] asAWindow = CardGlass.shadowRoom(CardGlass.Form.WINDOW, 46, 96);
        assertArrayEquals(new int[] {0, 0, 0, 0}, asAWindow);
        assertArrayEquals(new float[] {0, 0, 768, 500},
                CardGlass.cardBox(0, 0, 768, 500, asAWindow), 0);
        assertFalse(CardGlass.Form.WINDOW.shadowed);
        // Bounds that do not start at nothing.
        assertArrayEquals(new float[] {10, 20, 778, 520},
                CardGlass.cardBox(10, 20, 778, 520, asAWindow), 0);
    }

    /**
     * The drawable takes its room and its box from those sums, draws its shadow only in a
     * view, and gives its box as its outline; the glass of a window is in the form of a
     * window. Read from the source of CardGlassDrawable.
     */
    @Test public void theGlassIsDrawnInItsForm() throws Exception {
        assertTrue(CardSource.body("CardGlassDrawable", "public CardGlassDrawable(Resources "
                + "resources, float corner) {").contains(
                "this(resources, corner, CardGlass.Form.VIEW);"));
        String built = CardSource.body("CardGlassDrawable",
                "public CardGlassDrawable(Resources resources, float corner, CardGlass.Form form,");
        assertTrue(built.contains("room = CardGlass.shadowRoom(form, shadowDrop, cssBlur);"));
        assertTrue(built.contains("margins.set(room[0], room[1], room[2], room[3]);"));
        assertTrue(CardSource.body("CardWindow", "private CardWindow(").contains(
                "new CardWindowSurface(resources, windows, window, look.corner, "
                        + "look.scale, ownGlass);"));
        assertTrue(CardSource.body("CardWindowSurface", "CardWindowSurface(").contains(
                "new CardGlassDrawable(resources, corner, CardGlass.Form.WINDOW, scale);"));
        assertTrue(CardSource.body("CardGlassDrawable", "@Override protected void "
                + "onBoundsChange(").contains("CardGlass.cardBox(bounds.left, bounds.top, "
                + "bounds.right, bounds.bottom, room); box.set(cardBox[0], cardBox[1], "
                + "cardBox[2], cardBox[3]);"));
        String draw = CardSource.body("CardGlassDrawable", "@Override public void draw(");
        assertTrue(draw.contains("if (form.shadowed) {"));
        int shadowed = draw.indexOf("if (form.shadowed) {");
        int shadow = draw.indexOf("canvas.drawPath(card, shadow);");
        int glass = draw.indexOf("canvas.drawPath(card, glass);");
        assertTrue(shadowed < shadow && shadow < glass);
        assertTrue(draw.substring(shadowed, glass).contains("}"));
        assertTrue(CardSource.body("CardGlassDrawable", "@Override public void getOutline(")
                .contains("outline.setRoundRect(Math.round(box.left), Math.round(box.top), "
                        + "Math.round(box.right), Math.round(box.bottom), corner);"));
    }

    /**
     * The card of the screen of the music, drawn 1.5 times as large: its glass is as CSS
     * would draw a card 1.5 times as large, its corners, its rim, its gleam and the drop and
     * the blur of its shadow 1.5 times as large, and so the room of that shadow, 216 px
     * beside it and 285 px above and below it on the television of the bench. At its own
     * size, as before. Read from the source of CardGlassDrawable.
     */
    @Test public void aLargerCardHasALargerGlass() throws Exception {
        assertTrue(CardSource.body("CardGlassDrawable", "public CardGlassDrawable(Resources "
                + "resources, float corner, CardGlass.Form form) {").contains(
                "this(resources, corner, form, 1);"));
        String built = CardSource.body("CardGlassDrawable",
                "public CardGlassDrawable(Resources resources, float corner, CardGlass.Form form,");
        for (String scaled : new String[] {"this.corner = corner * scale;",
                "getDimension(R.dimen.card_glass_shadow_y) * scale;",
                "getDimension(R.dimen.card_glass_gleam_width) * scale;",
                "getDimension(R.dimen.card_glass_rim_width) * scale;",
                "getDimension(R.dimen.card_glass_shadow_blur) * scale;"}) {
            assertTrue(scaled, built.contains(scaled));
        }
        assertArrayEquals(new int[] {216, 285, 216, 285},
                CardGlass.shadowRoom(CardGlass.Form.VIEW, 46 * 1.5f, 96 * 1.5f));
        assertArrayEquals(new int[] {144, 190, 144, 190},
                CardGlass.shadowRoom(CardGlass.Form.VIEW, 46 * 1f, 96 * 1f));
        assertEquals(28.8f * 1.5f - 1.5f, CardGlass.innerCorner(28.8f * 1.5f, 1.5f), NEAR);
    }

    /**
     * The view whose background the glass becomes is padded by the room of the shadow, and
     * told so only in a view: a window has no room for it. Read from the source of
     * CardGlassDrawable; a padding of nothing went through every other test.
     */
    @Test public void theGlassPadsItsViewByTheRoomOfItsShadow() throws Exception {
        assertEquals("{ padding.set(margins); return form.shadowed;",
                CardSource.body("CardGlassDrawable", "@Override public boolean getPadding(")
                        .replaceFirst("^[^{]*", ""));
        assertTrue(CardGlass.Form.VIEW.shadowed);
        assertFalse(CardGlass.Form.WINDOW.shadowed);
    }

    /** What a Gaussian leaves beyond {@code deviations} of its deviations, on one side. */
    private static double gaussianTail(double deviations) {
        // Abramowitz and Stegun 7.1.26, to 1.5e-7: enough for half a level.
        double x = deviations / Math.sqrt(2);
        double t = 1 / (1 + 0.3275911 * x);
        double erfc = t * (0.254829592 + t * (-0.284496736 + t * (1.421413741
                + t * (-1.453152027 + t * 1.061405429)))) * Math.exp(-x * x);
        return erfc / 2;
    }

    /**
     * The gleam is an inset shadow, which CSS draws inside the rim of 1 px: within it, the
     * corners are rounder by less.
     */
    @Test public void insideTheRimTheCornersAreTheWidthOfTheRimLess() {
        // 2 cqw on a television, 38.4 px, inside a rim of 1 px.
        assertEquals(37.4f, CardGlass.innerCorner(38.4f, 1), NEAR);
        assertEquals(0, CardGlass.innerCorner(0.5f, 1), 0);
    }

    /**
     * The gleam, "inset 0 1px #e9f6ff1a", is drawn within the rim:
     * the box within it less itself lowered by the width of the gleam, a band as high as
     * the gleam under the top of the rim, nothing at the bottom. On a television, a rim and
     * a gleam of 1 px around a card at 144, 190.
     */
    @Test public void theGleamIsTheBoxWithinTheRimLessItselfLowered() throws Exception {
        float[] card = {144, 190, 912, 690};
        float[] within = CardGlass.withinRim(card, 1);
        assertArrayEquals(new float[] {145, 191, 911, 689}, within, 0);
        float[] below = CardGlass.lowered(within, 1);
        assertArrayEquals(new float[] {145, 192, 911, 690}, below, 0);
        // The drawable draws the gleam from those boxes, the first less the second.
        String bounded = CardSource.body("CardGlassDrawable",
                "@Override protected void onBoundsChange(");
        // Its corners: those of the card less the width of the rim (the test above).
        assertTrue(bounded.contains("float inner = CardGlass.innerCorner(corner, rimWidth);"));
        assertTrue(bounded.contains("float[] within = CardGlass.withinRim(cardBox, rimWidth);"));
        assertTrue(bounded.contains("float[] below = CardGlass.lowered(within, gleamWidth);"));
        assertTrue(bounded.contains("inside.addRoundRect(within[0], within[1], within[2], "
                + "within[3], inner, inner, Path.Direction.CW);"));
        assertTrue(bounded.contains("lower.addRoundRect(below[0], below[1], below[2], below[3], "
                + "inner, inner, Path.Direction.CW);"));
        assertTrue(bounded.contains("gleamPath.op(inside, lower, Path.Op.DIFFERENCE);"));
        assertTrue(CardSource.body("CardGlassDrawable", "@Override public void draw(")
                .contains("canvas.drawPath(gleamPath, gleam);"));
    }

    /**
     * The glass is drawn in the colours of the fill it is told, along its line of 135
     * degrees. Read from the source of CardGlassDrawable.
     */
    @Test public void theGlassIsShadedInTheColoursOfItsFill() throws Exception {
        assertTrue(CardSource.body("CardGlassDrawable",
                "public CardGlassDrawable(Resources resources, float corner, CardGlass.Form form,")
                .contains("colours.put(each, CardGlass.gradientColours(resources.getColor("
                        + "each.start, null), resources.getColor(each.end, null)));"));
        String shade = CardSource.body("CardGlassDrawable", "private void shade()");
        assertTrue(shade.contains("CardGlass.gradientLine(box.width(), box.height(), angle);"));
        assertTrue(shade.contains("new LinearGradient(box.left + line[0], box.top + line[1], "
                + "box.left + line[2], box.top + line[3], colours.get(fill), "
                + "CardGlass.gradientStops(endAt), Shader.TileMode.CLAMP)"));
    }

    /** A blur of CSS is a Gaussian of half its length; Skia makes one of 0.57735 r + 0.5. */
    @Test public void aBlurOfCssHasTheSameGaussianOnAndroid() {
        // The shadow of the glass, 96 px of the design on a television.
        float radius = CardGlass.blurRadius(96);
        assertEquals(48, 0.57735f * radius + 0.5f, NEAR);
        assertEquals(0, CardGlass.blurRadius(0), 0);
        assertEquals(0, CardGlass.blurRadius(1), 0);
    }
}
