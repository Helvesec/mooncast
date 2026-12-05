package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

/**
 * How the home screen lays out its card, as its layout says it: a card centred on the
 * display, over the scene of MoonCast or over nothing, whose texts keep their lines centred,
 * and of which nothing the display has no room for is cut off.
 */
public class HomeLayoutTest {
    private static final String ANDROID = "http://schemas.android.com/apk/res/android";

    /** The layout of the home screen, read once for a test: a view is found again in it. */
    private Document layout;

    /**
     * The name of the receiver is the name of the device, which its user types: a long one
     * takes two lines on a television and more on a telephone held upright, and they used to
     * start at the left of their block, alone on a screen where all else is centred.
     */
    @Test public void aNameThatTakesSeveralLinesKeepsThemCentred() throws Exception {
        Element name = text("receiver_name");
        assertEquals("center", name.getAttributeNS(ANDROID, "gravity"));
        // As long as the device gives it: nothing cuts it to a line.
        assertEquals("", name.getAttributeNS(ANDROID, "maxLines"));
        assertEquals("", name.getAttributeNS(ANDROID, "singleLine"));
    }

    @Test public void everyTextOfTheHomeScreenCentresItsLines() throws Exception {
        List<Element> texts = texts();
        assertTrue(texts.size() > 1);
        for (Element text : texts) {
            if (text.getAttributeNS(ANDROID, "id").equals("@+id/home_steps")) continue;
            assertEquals(text.getAttributeNS(ANDROID, "id"), "center",
                    text.getAttributeNS(ANDROID, "gravity"));
        }
    }

    /**
     * The numbered steps of the card that offers the remote of the card line up on their
     * numbers: a block in the middle of the card, whose lines start at its left, under the
     * sentence. Centred, as every other text, the numbers would not stand in a column. The
     * block is no wider than the wide card holds between its margins, and its text larger
     * than the sentence, to be read from a sofa.
     */
    @Test public void theStepsLineUpOnTheirNumbers() throws Exception {
        Element steps = text("home_steps");
        assertEquals("start", steps.getAttributeNS(ANDROID, "gravity"));
        assertEquals("viewStart", steps.getAttributeNS(ANDROID, "textAlignment"));
        assertEquals("wrap_content", steps.getAttributeNS(ANDROID, "layout_width"));
        assertEquals("gone", steps.getAttributeNS(ANDROID, "visibility"));
        List<Element> texts = texts();
        assertEquals("@+id/home_sentence",
                texts.get(texts.indexOf(steps) - 1).getAttributeNS(ANDROID, "id"));
        double width = Double.parseDouble(madeOut("@dimen/home_steps_width").get(0)
                .replace("dp", ""));
        assertTrue(width <= 451.2 - 2 * 28.8);
        for (String size : madeOut("@dimen/home_steps_size")) {
            assertTrue(size, Double.parseDouble(size.replace("sp", "")) >= 15);
        }
        String views = source("java/tv/mooncast/receiver/HomeCardViews.java")
                .replaceAll("\\s+", " ");
        assertTrue(views, views.contains("list.setSpan(new LeadingMarginSpan.Standard(first, "
                + "Math.round(column)), bounds[each], bounds[each + 1], Spanned.SPAN_PARAGRAPH);"));
        assertTrue(views, views.contains("int first = Math.round(column - "
                + "paint.measureText(number(each, count)));"));
        assertTrue(views, views.contains("column = Math.max(column, "
                + "paint.measureText(number(each, count)));"));
        assertTrue(views, views.contains("int count = steps.size();"));
        assertEquals("1. ", HomeCardViews.number(0, 2));
        assertEquals("5. ", HomeCardViews.number(4, 5));
    }

    /**
     * Just under the steps, a small line warns that the television will show a warning of
     * its own (HomeCard.warning): smaller than the steps and quieter, in the size and the
     * colour of the note of the lifetime, centred as every text but the steps, closer to them
     * than they are to the sentence, and gone on a card that does not say it. The views put
     * it there, under the steps, from what the card says, and break its lines balanced.
     */
    @Test public void aSmallLineUnderTheStepsSaysTheWarning() throws Exception {
        Element warning = text("home_warning");
        List<Element> texts = texts();
        assertEquals("@+id/home_steps",
                texts.get(texts.indexOf(warning) - 1).getAttributeNS(ANDROID, "id"));
        List<Element> lines = children(view("LinearLayout", "home_card"));
        assertEquals(lines.indexOf(text("home_steps")) + 1, lines.indexOf(warning));
        assertEquals("gone", warning.getAttributeNS(ANDROID, "visibility"));
        assertEquals("center", warning.getAttributeNS(ANDROID, "gravity"));
        assertEquals("wrap_content", warning.getAttributeNS(ANDROID, "layout_width"));
        Element lifetime = text("lifetime_note");
        for (String look : new String[] {"textSize", "textColor", "maxWidth"}) {
            assertEquals(look, lifetime.getAttributeNS(ANDROID, look),
                    warning.getAttributeNS(ANDROID, look));
        }
        double small = Double.parseDouble(madeOut(warning.getAttributeNS(ANDROID, "textSize"))
                .get(0).replace("sp", ""));
        for (String size : madeOut("@dimen/home_steps_size")) {
            assertTrue(size, small < Double.parseDouble(size.replace("sp", "")));
        }
        // Closer to the steps than they are to the sentence: the line is theirs.
        double stepsAbove = Double.parseDouble(madeOut(text("home_steps")
                .getAttributeNS(ANDROID, "layout_marginTop")).get(0).replace("dp", ""));
        for (String above : madeOut(warning.getAttributeNS(ANDROID, "layout_marginTop"))) {
            assertTrue(above, Double.parseDouble(above.replace("dp", "")) < stepsAbove);
        }
        String views = source("java/tv/mooncast/receiver/HomeCardViews.java")
                .replaceAll("\\s+", " ");
        assertTrue(views, views.contains("warningView = texts.findViewById(R.id.home_warning);"));
        assertTrue(views, views.contains(
                "warningView.setBreakStrategy(LineBreaker.BREAK_STRATEGY_BALANCED);"));
        assertTrue(views, views.contains("stepsView, warningView,"));
        int steps = views.indexOf("showSteps(next.steps);");
        assertTrue(views, steps >= 0);
        assertEquals(steps + "showSteps(next.steps); ".length(),
                views.indexOf("showText(warningView, next.warning);"));
    }

    /**
     * A step alone has no number: the card of the page of the setting itself says one step,
     * the existing "Activer" and its OK, after what leads to it.
     * Its paragraph is the step itself, with no column to line up on.
     */
    @Test public void aStepAloneHasNoNumber() {
        List<String> alone = Collections.singletonList("Choisissez « Activer », puis « OK »");
        assertEquals("", HomeCardViews.number(0, 1));
        assertEquals(alone.get(0), HomeCardViews.numbered(alone));
        int[] bounds = HomeCardViews.bounds(alone);
        assertEquals(2, bounds.length);
        assertEquals(0, bounds[0]);
        assertEquals(alone.get(0).length(), bounds[1]);
        assertEquals("1. A\n2. B", HomeCardViews.numbered(Arrays.asList("A", "B")));
    }

    /**
     * Each step has its margin on its own paragraph, set once the whole list is written: set
     * as the list was written, the margin of step k stretched over steps k to N, and the
     * margins added up, a line that goes on 137 px right of its text at the 4th step and
     * "1." 7 px left of the other texts.
     */
    @Test public void eachStepHasItsMarginOnItsOwnParagraph() throws Exception {
        List<String> steps = Arrays.asList("Ouvrez A", "Choisissez B", "OK");
        String list = HomeCardViews.numbered(steps);
        assertEquals("1. Ouvrez A\n2. Choisissez B\n3. OK", list);
        int[] bounds = HomeCardViews.bounds(steps);
        assertEquals(steps.size() + 1, bounds.length);
        assertEquals(0, bounds[0]);
        assertEquals(list.length(), bounds[steps.size()]);
        for (int each = 0; each < steps.size(); each++) {
            String paragraph = list.substring(bounds[each], bounds[each + 1]);
            assertEquals(paragraph, HomeCardViews.number(each, steps.size()) + steps.get(each)
                    + (each < steps.size() - 1 ? "\n" : ""), paragraph);
        }
        assertEquals(1, HomeCardViews.bounds(Collections.emptyList()).length);
        String views = source("java/tv/mooncast/receiver/HomeCardViews.java")
                .replaceAll("\\s+", " ");
        int start = views.indexOf("private void showSteps(");
        String show = views.substring(start, views.indexOf("stepsView.setText(list);", start));
        assertTrue(show, show.contains(
                "SpannableStringBuilder list = new SpannableStringBuilder(numbered(steps));"));
        assertFalse(show, show.contains(".append("));
    }

    /**
     * The card lies over what is on screen, or over the scene of MoonCast where it cannot
     * (CardGround): the scene is the first view of the screen, under all else, as large
     * as the screen, and not drawn until the screen asks for it. Over it, the shadow of the
     * card, whose window lies over the screen (card/CardWindow).
     */
    @Test public void theSceneLiesUnderTheCardAndWaitsToBeAskedFor() throws Exception {
        Element root = parse("main_activity.xml").getDocumentElement();
        assertEquals("match_parent", root.getAttributeNS(ANDROID, "layout_height"));
        Element scene = children(root).get(0);
        assertEquals("tv.mooncast.receiver.card.CardScene", scene.getTagName());
        assertEquals("@+id/home_scene", scene.getAttributeNS(ANDROID, "id"));
        assertEquals("match_parent", scene.getAttributeNS(ANDROID, "layout_width"));
        assertEquals("match_parent", scene.getAttributeNS(ANDROID, "layout_height"));
        assertEquals("gone", scene.getAttributeNS(ANDROID, "visibility"));
        assertEquals(2, children(root).size());
        Element shade = children(root).get(1);
        assertEquals("tv.mooncast.receiver.card.CardShade", shade.getTagName());
        assertEquals("@+id/home_shade", shade.getAttributeNS(ANDROID, "id"));
        assertEquals("match_parent", shade.getAttributeNS(ANDROID, "layout_width"));
        assertEquals("match_parent", shade.getAttributeNS(ANDROID, "layout_height"));
    }

    /**
     * The halo of a focused button is drawn outside it: none of the views that hold the card
     * in its window may cut it off.
     */
    @Test public void nothingAroundTheCardCutsTheHaloOff() throws Exception {
        Element card = view("LinearLayout", "home_card");
        for (Node above = card.getParentNode(); above instanceof Element;
                above = above.getParentNode()) {
            Element holder = (Element) above;
            assertEquals(holder.getTagName(), "false",
                    holder.getAttributeNS(ANDROID, "clipChildren"));
        }
        assertEquals("false",
                view("ScrollView", "home_texts").getAttributeNS(ANDROID, "clipToPadding"));
    }

    /**
     * On a display where not everything fits (a telephone held on its side, a long name on
     * several lines, the warnings of the permission), the card scrolls, the command with it.
     */
    @Test public void whatDoesNotFitScrollsAndNothingIsCutOff() throws Exception {
        Element scroll = view("ScrollView", "home_texts");
        // The window of the card, and what it holds: no higher than the screen allows it.
        assertEquals(scroll, layout().getDocumentElement());
        assertEquals("wrap_content", scroll.getAttributeNS(ANDROID, "layout_height"));
        // The bar stays for as long as there is more to read than the display shows.
        assertEquals("false", scroll.getAttributeNS(ANDROID, "fadeScrollbars"));

        Element card = view("LinearLayout", "home_card");
        List<Element> said = new ArrayList<>(texts());
        said.addAll(views("tv.mooncast.receiver.card.CardButton"));
        for (Element view : said) {
            assertTrue(view.getAttributeNS(ANDROID, "id") + " is on the card",
                    isWithin(view, card));
        }
        assertTrue(isWithin(card, scroll));
        // No height is imposed on what scrolls, down to the command on the last line.
        for (Node above = card; above != scroll; above = above.getParentNode()) {
            assertEquals("wrap_content",
                    ((Element) above).getAttributeNS(ANDROID, "layout_height"));
        }
        // The card actions and privacy link follow the command and notes.
        List<Element> lines = children(card);
        assertEquals("@+id/home_actions",
                lines.get(lines.size() - 2).getAttributeNS(ANDROID, "id"));
        assertEquals("@+id/home_privacy_policy",
                lines.get(lines.size() - 1).getAttributeNS(ANDROID, "id"));
        for (Element line : lines) {
            assertEquals(line.getAttributeNS(ANDROID, "id"), "",
                    line.getAttributeNS(ANDROID, "layout_weight"));
        }
    }

    /**
     * A button of the card is the button of every card, which shows the focus by the halo of
     * the HUD and by nothing else (the focus and fallback-fill rule): one mark of the focus in the app.
     * It draws its own ground, the faint one or the light one, as the card sets it. The halo
     * is drawn outside the button, which nothing around it may cut off.
     */
    @Test public void theButtonsAreTheButtonsOfTheCards() throws Exception {
        Element row = view("LinearLayout", "home_actions");
        List<Element> buttons = children(row);
        assertEquals(7, buttons.size());
        buttons.add(view("tv.mooncast.receiver.card.CardButton", "home_privacy_policy"));
        // Every button uses the card's focus halo.
        assertTrue(views("Button").isEmpty());
        assertEquals(buttons, views("tv.mooncast.receiver.card.CardButton"));
        for (Element button : buttons) {
            assertEquals("", button.getAttributeNS(ANDROID, "background"));
            assertEquals("", button.getAttributeNS(ANDROID, "textColor"));
        }
        assertFalse(new File("src/main/res/drawable/home_button.xml").exists());
        assertFalse(new File("src/main/res/drawable/home_button_quiet.xml").exists());
        String views = source("java/tv/mooncast/receiver/HomeCardViews.java")
                .replaceAll("\\s+", " ");
        assertTrue(views, views.contains("each.getValue().setQuiet(action == HomeCard.Action.CLOSE"
                + " || action == HomeCard.Action.LATER);"));
        Element card = view("LinearLayout", "home_card");
        assertEquals("false", row.getAttributeNS(ANDROID, "clipChildren"));
        assertEquals("false", card.getAttributeNS(ANDROID, "clipChildren"));
        assertEquals("false", card.getAttributeNS(ANDROID, "clipToPadding"));
    }

    /**
     * The bar of the scroll is drawn at the right edge of the glass, in its margin, never
     * over the words; the card keeps a gutter on each side of the screen.
     */
    @Test public void theBarIsDrawnBesideTheCardAndNotOverIt() throws Exception {
        Element scroll = view("ScrollView", "home_texts");
        assertEquals("outsideOverlay", scroll.getAttributeNS(ANDROID, "scrollbarStyle"));
        assertEquals("match_parent", scroll.getAttributeNS(ANDROID, "layout_width"));
        for (String gutter : madeOut("@dimen/home_gutter")) {
            assertTrue(gutter, Float.parseFloat(gutter.replace("dp", "")) > 4);
        }
    }

    /** Every size of the card has a value on every screen. */
    @Test public void everySizeOfTheCardIsMadeOutOnEveryScreen() throws Exception {
        NodeList declared = layout().getElementsByTagName("*");
        assertEquals(0, parse("main_activity.xml").getDocumentElement()
                .getElementsByTagName("TextView").getLength());
        for (int i = 0; i < declared.getLength(); i++) {
            Element view = (Element) declared.item(i);
            for (String attribute : new String[] {"layout_width", "layout_height",
                    "layout_marginTop", "layout_marginBottom", "textSize", "maxWidth"}) {
                String value = view.getAttributeNS(ANDROID, attribute);
                if (value.startsWith("@dimen/")) assertFalse(madeOut(value).isEmpty());
            }
        }
    }

    /**
     * What {@code value} is made out at: itself, or each value a size of the resources it
     * names has, under every qualifier of the screen that gives it one.
     */
    private static List<String> madeOut(String value) throws Exception {
        List<String> values = new ArrayList<>();
        if (!value.startsWith("@dimen/")) {
            values.add(value);
            return values;
        }
        Pattern size = Pattern.compile("<dimen name=\"" + value.substring("@dimen/".length())
                + "\">([^<]+)</dimen>");
        boolean byDefault = false;
        File[] directories = new File("src/main/res").listFiles(
                (parent, name) -> name.equals("values") || name.startsWith("values-"));
        for (File directory : directories) {
            File[] files = directory.listFiles((parent, name) -> name.endsWith(".xml"));
            for (File file : files) {
                Matcher found = size.matcher(new String(Files.readAllBytes(file.toPath()),
                        StandardCharsets.UTF_8));
                while (found.find()) {
                    values.add(found.group(1).trim());
                    byDefault |= directory.getName().equals("values");
                }
            }
        }
        assertTrue(value + " has a size on every screen", byDefault);
        return values;
    }

    /** The source {@code path} of the module, under src/main. */
    private static String source(String path) throws Exception {
        return new String(Files.readAllBytes(new File("src/main/" + path).toPath()),
                StandardCharsets.UTF_8);
    }

    private Element text(String id) throws Exception {
        return view("TextView", id);
    }

    /** The texts of the home screen, from first to last. */
    private List<Element> texts() throws Exception {
        return views("TextView");
    }

    /** The view of the home screen of the class {@code tag} that has the name {@code id}. */
    private Element view(String tag, String id) throws Exception {
        for (Element view : views(tag)) {
            if (view.getAttributeNS(ANDROID, "id").equals("@+id/" + id)) return view;
        }
        throw new AssertionError("no " + tag + " " + id + " on the home screen");
    }

    /** The views of the home screen of the class {@code tag}, from first to last. */
    private List<Element> views(String tag) throws Exception {
        NodeList declared = layout().getElementsByTagName("*");
        List<Element> views = new ArrayList<>();
        for (int i = 0; i < declared.getLength(); i++) {
            Element view = (Element) declared.item(i);
            if (view.getTagName().equals(tag) || (tag.equals("TextView")
                    && view.getTagName().equals(HomeSentenceView.class.getName()))) views.add(view);
        }
        return views;
    }

    /** The card of the home screen, which its window holds. */
    private Document layout() throws Exception {
        if (layout == null) layout = parse("home_card.xml");
        return layout;
    }

    private static Document parse(String file) throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        // Unit tests run in the directory of the module.
        return factory.newDocumentBuilder().parse(new File("src/main/res/layout/" + file));
    }

    /** The views {@code parent} holds itself, from first to last. */
    private static List<Element> children(Element parent) {
        List<Element> children = new ArrayList<>();
        for (Node child = parent.getFirstChild(); child != null; child = child.getNextSibling()) {
            if (child instanceof Element) children.add((Element) child);
        }
        return children;
    }

    private static boolean isWithin(Element view, Element ancestor) {
        for (Node above = view.getParentNode(); above != null; above = above.getParentNode()) {
            if (above == ancestor) return true;
        }
        return false;
    }
}
