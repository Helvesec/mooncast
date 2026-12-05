package tv.mooncast.receiver.card;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import org.junit.Test;

/**
 * The one button of the cards, on the home card as on the card of a failure. Its halo breathes as the halo of the HUD does, while the button
 * has the focus and can be seen: a screen left under Home keeps the focus of Android, and a
 * halo that went on breathing woke the main thread of the receiver a hundred times a second
 * for as long as the service ran.
 */
public class CardButtonTest {
    /** Android says when the window, the card or the button is hidden or shown again. */
    @Test public void theHaloBreathesOnlyWhileTheButtonCanBeSeen() throws Exception {
        String heard = CardSource.body("CardButton", "public void onVisibilityAggregated(");
        assertTrue(heard, heard.contains("super.onVisibilityAggregated(visible); shown = visible;"
                + " if (HaloPulse.breathes(isFocused(), shown, durationScale)) {"
                + " startBreathing(); } else { rest(); }"));
        String start = CardSource.body("CardButton", "private void startBreathing(");
        assertTrue(start, start.contains("!HaloPulse.breathes(isFocused(), shown, durationScale)"));
        String focus = CardSource.body("CardButton", "protected void onFocusChanged(");
        assertTrue(focus, focus.contains("startBreathing(); } else { rest(); }"));
        String detached = CardSource.body("CardButton", "protected void onDetachedFromWindow(");
        assertTrue(detached, detached.contains("rest();"));
    }

    /**
     * The breath is asked of the display, frame by frame, and stops there: nothing the
     * button draws asks for the next frame by itself, as it did when it drew its halo again
     * from onDraw, a hidden window aside.
     */
    @Test public void theBreathIsNotAskedFromTheDrawing() throws Exception {
        String draw = CardSource.body("CardButton", "protected void onDraw(");
        assertFalse(draw, draw.contains("postInvalidate"));
        assertFalse(draw, draw.contains("invalidate("));
        assertTrue(draw, draw.contains("halo.behind(canvas, width, height, corner, light, 1);"));
        assertTrue(draw, draw.contains("halo.rim(canvas, width, height, corner, light, 1);"));
    }

    /**
     * The button draws its own ground, light for the one that does what the card is for and
     * faint for the other, with words and a weight to match: the buttons of the home card
     * lost their grounds of XML for this one (C7). "Fermer" and "Plus tard" on the light
     * ground would have light words on a light ground.
     */
    @Test public void aQuietButtonHasTheFaintGroundWordsAndWeight() throws Exception {
        String quiet = CardSource.body("CardButton", "public void setQuiet(");
        assertTrue(quiet, quiet.contains("ground.setColor(resources.getColor("
                + " quiet ? R.color.card_button_quiet : R.color.card_button, null));"));
        assertTrue(quiet, quiet.contains("setTextColor(resources.getColor("
                + " quiet ? R.color.card_button_quiet_text : R.color.card_button_text, null));"));
        assertTrue(quiet, quiet.contains(
                "setTypeface((quiet ? CardFont.BOOK : CardFont.BUTTON).typeface(resources));"));
        String made = CardSource.body("CardButton",
                "public CardButton(Context context, AttributeSet attributes)");
        assertTrue(made, made.contains("setBackground(null);"));
        assertTrue(made, made.contains("setQuiet(false);"));
        String draw = CardSource.body("CardButton", "protected void onDraw(");
        assertTrue(draw, draw.contains("canvas.drawRoundRect(0, 0, width, height, corner, corner, ground);"));
    }

    /**
     * The lines of the button are set from the font it has: Android sets a line as the
     * height asked less the line of the font in place, and does not set it again when the
     * font changes. The constructor set them on the font of the system, before setQuiet
     * gave the button Instrument Sans.
     */
    @Test public void theLinesOfTheButtonAreSetAfterItsFont() throws Exception {
        String quiet = CardSource.body("CardButton", "public void setQuiet(");
        int font = quiet.indexOf("setTypeface(");
        int line = quiet.indexOf("CardLine.set(this, resources.getFloat(R.dimen.card_button_line));");
        assertTrue(quiet, font >= 0 && line > font);
        String made = CardSource.body("CardButton",
                "public CardButton(Context context, AttributeSet attributes)");
        assertFalse(made, made.contains("CardLine.set("));
        int size = made.indexOf("setTextSize(");
        assertTrue(made, size >= 0 && size < made.indexOf("setQuiet(false);"));
    }

    /**
     * The halo is the one mark of the focus (the focus and fallback-fill rule): none of Android's over
     * it. Read as a button, as the buttons of the home card were.
     */
    @Test public void theButtonHasTheHaloAloneAndReadsAsAButton() throws Exception {
        String button = new String(Files.readAllBytes(new File(
                "src/main/java/tv/mooncast/receiver/card/CardButton.java").toPath()),
                StandardCharsets.UTF_8);
        assertTrue(button.contains("setDefaultFocusHighlightEnabled(false);"));
        assertTrue(button.contains("return Button.class.getName();"));
        assertFalse("one button of the cards",
                new File("src/main/java/tv/mooncast/receiver/card/HaloButton.java").exists());
    }
}
