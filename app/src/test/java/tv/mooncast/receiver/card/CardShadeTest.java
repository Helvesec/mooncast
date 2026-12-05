package tv.mooncast.receiver.card;

import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * The shadow of a card alone ({@link CardShade}), which draws with Android and is read from
 * its source: what it draws is the glass of a view, around the box of the card, less that
 * box, which the window of the glass draws.
 */
public class CardShadeTest {
    @Test public void theBoxOfTheCardIsTakenOutBeforeTheGlassIsDrawn() throws Exception {
        String draw = CardSource.body("CardShade", "@Override protected void onDraw(");
        int clip = draw.indexOf("canvas.clipOutPath(card);");
        int glass = draw.indexOf("glass.draw(canvas);");
        assertTrue(draw, clip > 0 && glass > clip);
        String place = CardSource.body("CardShade", "private void place(");
        assertTrue(place, place.contains("card.addRoundRect(box.left, box.top, box.right, "
                + "box.bottom, corner, corner, Path.Direction.CW);"));
    }

    /** The shadow moves with the card, fades with it, and its hole with it. */
    @Test public void theShadowMovesAndFadesWithTheCard() throws Exception {
        String draw = CardSource.body("CardShade", "@Override protected void onDraw(");
        int moved = draw.indexOf("canvas.translate(0, below);");
        assertTrue(draw, moved > 0 && moved < draw.indexOf("canvas.clipOutPath(card);"));
        assertTrue(draw, draw.contains("Math.round(255 * alpha)"));
        assertTrue(draw, draw.contains("alpha <= 0) return;"));
    }

    @Test public void theGainGoesToTheColourOfTheShadow() throws Exception {
        String shape = CardSource.body("CardShade", "public void shape(");
        assertTrue(shape, shape.contains("darker.setScale(1, 1, 1, gain);"));
        assertTrue(shape, shape.contains("glass.setColorFilter(new ColorMatrixColorFilter(darker));"));
        assertTrue(shape, shape.contains("glass = new CardGlassDrawable(getResources(), corner, "
                + "CardGlass.Form.VIEW, scale);"));
        assertTrue(shape, shape.contains("this.corner = corner * scale;"));
    }

    @Test public void theShadowIsDrawnInTheBoxOfCardLayers() throws Exception {
        String place = CardSource.body("CardShade", "private void place(");
        assertTrue(place, place.contains("CardLayers.shadeBox(new int[] {box.left, box.top, "
                + "box.right, box.bottom}, room);"));
        assertTrue(place, place.contains("glass.setBounds(shade[0], shade[1], shade[2], shade[3]);"));
    }
}
