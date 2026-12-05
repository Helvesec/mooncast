package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.Test;
import tv.mooncast.receiver.card.CardFit;

/**
 * The card of a pairing code is the card of the design (state 15,
 * the design): "Code AirPlay" with its pictogram, four figures, a sentence,
 * in the glass of the cards. Its sizes are those of card.xml, the matter of the cards; this
 * holds the sums of where they put each line, against the sums of the style sheet of the
 * design, on the television of the bench (1920 by 1080, 2 px a dp), and that the card
 * holds on a telephone. The sizes are read from the resource files and the font file as
 * they are in the sources: the test runs from the directory of the app module. What the
 * card then looks like is the proof of a capture on the bench.
 */
public class PairingCodeLayoutTest {
    /** The television of the bench: a dp is two pixels, a cqw of the design 19.2. */
    private static final double PX_PER_DP = 2;
    private static final double CQW = 19.2;
    private static final double SCREEN_HEIGHT = 1080;
    /** A position may differ from capture 15 by at most two pixels. */
    private static final double PLACE = 2;
    /** What this test allows its own sums, far under a place. */
    private static final double SUMS = 1;
    /** A telephone: 360 dp wide held upright, 360 dp high on its side. */
    private static final double TELEPHONE = 360;
    private static final Pattern SIZE = Pattern.compile(
            "<dimen name=\"([a-z_0-9]+)\">(-?[0-9.]+)(sp|dp)</dimen>");
    private static final Pattern FLOAT = Pattern.compile(
            "<item name=\"([a-z_0-9]+)\" format=\"float\" type=\"dimen\">(-?[0-9.]+)</item>");

    private static String source(String file) throws Exception {
        return new String(Files.readAllBytes(new File("src/main/res/" + file).toPath()),
                StandardCharsets.UTF_8);
    }

    private static Map<String, Double> values(String file) throws Exception {
        Map<String, Double> values = new HashMap<>();
        String text = source(file);
        for (Pattern pattern : new Pattern[] {SIZE, FLOAT}) {
            Matcher found = pattern.matcher(text);
            while (found.find()) values.put(found.group(1), Double.valueOf(found.group(2)));
        }
        return values;
    }

    private static double value(Map<String, Double> values, String name) {
        Double value = values.get(name);
        assertTrue("no " + name, value != null);
        return value;
    }

    private static String string(String directory, String name) throws Exception {
        Matcher found = Pattern.compile("<string name=\"" + name + "\">([^<]*)</string>")
                .matcher(source(directory + "/strings.xml"));
        assertTrue("no " + name + " in " + directory, found.find());
        return found.group(1);
    }

    /**
     * Where CSS puts the top of the font of a line of a size, in a line box of a height
     * starting at {@code lineTop}: in the middle of the box, what the box has more than the
     * font shared above and below it.
     */
    private static double cssFontTop(FontFileMetrics font, double lineTop, double size,
            double lineHeight) {
        return lineTop + (lineHeight - font.line()) * size / 2;
    }

    /**
     * The edges of the fonts and the baselines of the card, from its top, in px, in the order
     * drawn: the label, the font of the figures, that of the sentence, the bottom of the card.
     */
    private static final String[] EDGES = {"label top", "label bottom", "figures font top",
            "figures baseline", "figures font bottom", "sentence font top",
            "sentence baseline", "sentence font bottom", "card bottom"};

    /** The card as the style sheet of the design lays it, in px at 1920 by 1080. */
    private static double[] design(FontFileMetrics font) {
        double border = 1;
        double label = Math.max(2 * CQW, font.line() * 1.45 * CQW); // :87, :88
        double figuresSize = 7.1 * CQW; // :89, line-height 1
        double sentenceSize = 1.37 * CQW; // :82
        double labelTop = border + 3 * CQW; // :78
        double figuresTop = labelTop + label + 2.3 * CQW;
        double figuresBottom = figuresTop + 1 * figuresSize;
        double sentenceTop = figuresBottom + Math.max(1.9 * CQW, 1.15 * CQW);
        double sentenceBottom = sentenceTop + 1.55 * sentenceSize;
        double figuresFont = cssFontTop(font, figuresTop, figuresSize, 1);
        double sentenceFont = cssFontTop(font, sentenceTop, sentenceSize, 1.55);
        return new double[] {labelTop, labelTop + label, figuresFont,
                figuresFont + font.ascent * figuresSize,
                figuresFont + font.line() * figuresSize, sentenceFont,
                sentenceFont + font.ascent * sentenceSize,
                sentenceFont + font.line() * sentenceSize,
                sentenceBottom + 2.7 * CQW + border};
    }

    /** A line of the card in the font of the app, at a size of card.xml. */
    private static PairingCodeCard.Line line(FontFileMetrics font, double size,
            double lineHeight) {
        return new PairingCodeCard.Line((float) size, (float) lineHeight,
                (float) (-font.ascent * size), (float) (font.descent * size));
    }

    /**
     * The card as the layout lays it from card.xml, in px at 2 px a dp, with the margins
     * PairingCodeActivity takes from {@link PairingCodeCard#margins}: each TextView as high
     * as its font, the views one under the other in a LinearLayout, which adds the margins
     * of two views that touch.
     */
    private static double[] android(FontFileMetrics font) throws Exception {
        Map<String, Double> card = values("values/card.xml");
        double rim = value(card, "card_glass_rim_width");
        double labelSize = value(card, "card_code_label_size");
        double figuresSize = value(card, "card_code_digits_size");
        double sentenceSize = value(card, "card_sentence_size");
        PairingCodeCard.Margins placed = PairingCodeCard.margins(
                line(font, figuresSize, value(card, "card_code_digits_line")),
                line(font, sentenceSize, value(card, "card_sentence_line")),
                (float) value(card, "card_code_digits_above"),
                (float) value(card, "card_code_digits_below"),
                (float) value(card, "card_sentence_above"));

        double labelTop = rim + value(card, "card_padding");
        double label = Math.max(value(card, "card_code_label_icon"), font.line() * labelSize);
        double figuresView = labelTop + label + placed.figuresAbove;
        double figuresViewBottom = figuresView + font.line() * figuresSize;
        double sentenceView = figuresViewBottom + placed.figuresBelow + placed.sentenceAbove;
        double sentenceViewBottom = sentenceView + font.line() * sentenceSize;
        double[] dp = {labelTop, labelTop + label, figuresView,
                figuresView + font.ascent * figuresSize, figuresViewBottom, sentenceView,
                sentenceView + font.ascent * sentenceSize, sentenceViewBottom,
                sentenceViewBottom + placed.sentenceBelow + value(card, "card_padding_bottom")
                        + rim};
        double[] px = new double[dp.length];
        for (int i = 0; i < dp.length; i++) px[i] = dp[i] * PX_PER_DP;
        return px;
    }

    /** The layouts ask card.xml for each size of the card, and write none themselves. */
    @Test public void theCardTakesItsSizesFromTheMatterOfTheCards() throws Exception {
        String layout = source("layout/pairing_code_activity.xml")
                + source("layout/pairing_code_card.xml");
        for (String name : new String[] {"card_code_label_icon", "card_code_label_gap",
                "card_code_label_size", "card_code_digits_size", "card_code_digits_gap",
                "card_sentence_size", "card_sentence_width"}) {
            assertTrue(name, layout.contains("@dimen/" + name + "\""));
        }
        for (String name : new String[] {"card_code_label", "card_text", "card_sentence",
                "card_code_veil"}) {
            assertTrue(name, layout.contains("@color/" + name + "\""));
        }
        assertTrue("the pictogram of AirPlay", layout.contains("@drawable/card_airplay\""));
        assertFalse("no size is written in the layout itself", layout.matches(
                "(?s).*android:(textSize|padding[A-Za-z]*|layout_margin[A-Za-z]*|layout_width"
                        + "|layout_height|maxWidth)=\"[0-9].*"));
        assertFalse("no colour is written in the layout itself", layout.contains("\"#"));
    }

    /** The attributes of the element of the layout whose id is {@code id}. */
    private static String element(String layout, String id) {
        Matcher found = Pattern.compile("<[A-Za-z.]+\\s([^>]*android:id=\"@\\+id/" + id
                + "\"[^>]*)>").matcher(layout);
        assertTrue("no " + id, found.find());
        return found.group(1);
    }

    /**
     * Each line of the card is a TextView as high as its font, which the margins of
     * {@link PairingCodeCard#margins} count on; and what lies under the card is unseen until
     * it comes in with the card, whose window is laid at nothing (card/CardWindow), so that
     * nothing shows before its move starts.
     */
    @Test public void eachLineIsAsHighAsItsFontAndTheCardStartsUnseen() throws Exception {
        String layout = source("layout/pairing_code_card.xml");
        Matcher text = Pattern.compile("(?s)<TextView(.*?)/>").matcher(layout);
        int lines = 0;
        while (text.find()) {
            lines++;
            assertTrue("line " + lines + " pads its font",
                    text.group(1).contains("android:includeFontPadding=\"false\""));
        }
        assertEquals("the label, the four figures and the sentence", 6, lines);
        assertTrue(element(source("layout/pairing_code_activity.xml"), "pairing_code_ground")
                .contains("android:alpha=\"0\""));
        assertFalse("the window of the card fades, not its view",
                element(layout, "pairing_code_card").contains("android:alpha"));
    }

    /**
     * The screen of the code is the veil and the shadow of the card; the card is a window of
     * its own over it, so that Android blurs under it the veil and what is under the veil.
     * The shadow is no child of what fades with the veil: it would fade twice.
     */
    @Test public void theCardIsAWindowOverTheVeilAndItsShadow() throws Exception {
        String screen = source("layout/pairing_code_activity.xml");
        assertFalse(screen.contains("@+id/pairing_code_card\""));
        int ground = screen.indexOf("@+id/pairing_code_ground");
        int veilEnds = screen.indexOf("</FrameLayout>", ground);
        int shade = screen.indexOf("<tv.mooncast.receiver.card.CardShade");
        assertTrue(ground > 0 && veilEnds > ground && shade > veilEnds);
        assertTrue(element(screen, "pairing_code_shade").contains(
                "android:layout_width=\"match_parent\""));
    }

    /** The words of the design in French, and the same in English. */
    @Test public void theCardSaysWhatTheDesignSays() throws Exception {
        assertEquals("Code AirPlay", string("values-fr", "pairing_code_title"));
        assertEquals("Saisissez ce code sur votre appareil.",
                string("values-fr", "pairing_code_hint"));
        assertEquals("AirPlay code", string("values", "pairing_code_title"));
        assertEquals("Enter this code on your device.", string("values", "pairing_code_hint"));
    }

    /** Four figures, each a view of its own, as the design sets each in its span. */
    @Test public void theFourFiguresStandApart() throws Exception {
        String layout = source("layout/pairing_code_card.xml");
        for (int figure = 1; figure <= 4; figure++) {
            assertTrue("figure " + figure, layout.contains("@+id/pairing_code_digit_" + figure
                    + "\""));
        }
        assertEquals("a gap before each figure but the first", 3,
                layout.split("@dimen/card_code_digits_gap\"", -1).length - 1);
    }

    /**
     * On the television of the bench, each edge and baseline of the card stands where the
     * style sheet of the design puts it, within a pixel; and the card, in the middle of
     * the screen, starts where capture 15 has it start, within a place.
     */
    @Test public void onATelevisionTheLinesStandWhereTheDesignPutsThem() throws Exception {
        FontFileMetrics font = FontFileMetrics.instrumentSans();
        double[] design = design(font);
        double[] android = android(font);
        for (int i = 0; i < EDGES.length; i++) {
            assertEquals(EDGES[i], design[i], android[i], SUMS);
        }
        double cardHeight = design[design.length - 1];
        // Capture 15: the rim of the card at the rows 337 and 743.
        assertEquals("the top of the card", 337, (SCREEN_HEIGHT - cardHeight) / 2, PLACE);
        assertEquals("the bottom of the card", 743, (SCREEN_HEIGHT + cardHeight) / 2, PLACE);
    }

    /** As wide as the design, 40 cqw, on a television and on a telephone on its side. */
    @Test public void aWideScreenHasTheWidthOfTheDesign() throws Exception {
        Map<String, Double> card = values("values/card.xml");
        int width = (int) Math.round(value(card, "card_width"));
        assertEquals(768, width * PX_PER_DP, 0);
        for (String directory : new String[] {"values", "values-w640dp-h480dp"}) {
            int room = (int) Math.round(value(values(directory + "/pairing_code_dimens.xml"),
                    "pairing_code_side_room"));
            assertEquals(directory, width, CardFit.box(width, 960, room));
            assertEquals(directory, width, CardFit.box(width, 800, room));
        }
    }

    /**
     * Held upright, a telephone is narrower than the card of the design: the card leaves
     * its room on each side, the four figures hold on one line, and the sentence on two at
     * the most, in French and in English. On its side, the card is on screen.
     */
    @Test public void onATelephoneTheCardHoldsOnScreen() throws Exception {
        FontFileMetrics font = FontFileMetrics.instrumentSans();
        Map<String, Double> card = values("values/card.xml");
        int room = (int) Math.round(value(values("values/pairing_code_dimens.xml"),
                "pairing_code_side_room"));
        int width = CardFit.box((int) Math.round(value(card, "card_width")),
                (int) TELEPHONE, room);
        assertTrue("room is left on each side", width + 2 * room <= TELEPHONE);
        double inside = width - 2 * (value(card, "card_padding")
                + value(card, "card_glass_rim_width"));
        double widest = 0;
        for (char figure = '0'; figure <= '9'; figure++) {
            widest = Math.max(widest, font.width(String.valueOf(figure)));
        }
        double figures = 4 * widest * value(card, "card_code_digits_size")
                + 3 * value(card, "card_code_digits_gap");
        assertTrue("the figures are " + figures + " dp wide in " + inside, figures <= inside);
        for (String directory : new String[] {"values", "values-fr"}) {
            double sentence = font.width(string(directory, "pairing_code_hint"))
                    * value(card, "card_sentence_size");
            assertTrue(directory + ": the sentence is " + sentence + " dp long",
                    sentence <= 2 * inside * 0.9);
        }
        double high = android(font)[EDGES.length - 1] / PX_PER_DP;
        assertTrue("the card is " + high + " dp high", high <= TELEPHONE);
    }

    @Test public void largePrintKeepsAllFourDigitsInsideTheActualCard() throws Exception {
        FontFileMetrics font = FontFileMetrics.instrumentSans();
        Map<String, Double> card = values("values/card.xml");
        int side = (int) Math.ceil(PX_PER_DP * (value(card, "card_padding")
                + value(card, "card_glass_rim_width")));
        for (float scale : new float[] {1, 1.3f, 1.5f, 1.75f, 2}) {
            float widest = 0;
            for (char digit = '0'; digit <= '9'; digit++) {
                widest = Math.max(widest, (float) (font.width(String.valueOf(digit))
                        * value(card, "card_code_digits_size") * PX_PER_DP * scale));
            }
            float gap = (float) (value(card, "card_code_digits_gap") * PX_PER_DP);
            int desired = PairingCodeCard.widthForFigures(768, widest, gap, side);
            int width = CardFit.box(desired, 1920, 48);
            assertTrue("all digits at font scale " + scale,
                    width - 2 * side >= 4 * widest + 3 * gap);
        }
        String activity = new String(Files.readAllBytes(Path.of(
                "src/main/java/tv/mooncast/receiver/PairingCodeActivity.java")),
                StandardCharsets.UTF_8);
        assertTrue(activity.contains("PairingCodeCard.widthForFigures("));
        assertTrue(activity.contains("CardFit.box(desired, screen,"));
    }

    /**
     * On a television the sentence holds on one line, as in capture 15, in French and in
     * English, with a tenth of the line to spare for what kerning and weight change.
     */
    @Test public void onATelevisionTheSentenceHoldsOnOneLine() throws Exception {
        FontFileMetrics font = FontFileMetrics.instrumentSans();
        Map<String, Double> card = values("values/card.xml");
        double inside = Math.min(value(card, "card_sentence_width"), value(card, "card_width")
                - 2 * (value(card, "card_padding") + value(card, "card_glass_rim_width")));
        for (String directory : new String[] {"values", "values-fr"}) {
            double sentence = font.width(string(directory, "pairing_code_hint"))
                    * value(card, "card_sentence_size");
            assertTrue(directory + ": the sentence is " + sentence + " dp long in " + inside,
                    sentence <= inside * 0.9);
        }
    }
}
