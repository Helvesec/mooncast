package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

/**
 * What the card of a failure owes the manifest, its theme and its layout, read from the
 * sources as the system reads them, before the card runs a line of its own: a task of its
 * own, laid over what the screen of the video covered, which stays visible; its words never
 * cut; "Close" first. Unit tests run in the directory of the module. How the card then looks
 * is the proof of the bench.
 */
public class FailureCardLayoutTest {
    private static final String ANDROID = "http://schemas.android.com/apk/res/android";

    private static Document parse(String path) throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        return factory.newDocumentBuilder().parse(new File("src/main/" + path));
    }

    private static List<Element> elements(Document document, String tag) {
        NodeList found = document.getElementsByTagName(tag);
        List<Element> elements = new ArrayList<>();
        for (int i = 0; i < found.getLength(); i++) elements.add((Element) found.item(i));
        return elements;
    }

    private static Element activity(Document manifest, String name) {
        for (Element activity : elements(manifest, "activity")) {
            if (activity.getAttributeNS(ANDROID, "name").equals(name)) return activity;
        }
        return null;
    }

    /**
     * In a task of its own, the card is laid over the task of the mirror, of the music, or
     * over another app, and leaves them as they are when it goes; it is not one more app in
     * the recent ones, and a second failure finds the card that is up.
     */
    @Test public void theCardIsATaskOfItsOwnOpenedOnce() throws Exception {
        Document manifest = parse("AndroidManifest.xml");
        Element card = activity(manifest, "." + FailureCardActivity.class.getSimpleName());
        assertNotNull(card);
        String affinity = card.getAttributeNS(ANDROID, "taskAffinity");
        assertFalse("a task of its own", affinity.isEmpty());
        Set<String> others = new HashSet<>();
        for (Element activity : elements(manifest, "activity")) {
            if (activity != card) others.add(activity.getAttributeNS(ANDROID, "taskAffinity"));
        }
        assertFalse("shared with " + affinity, others.contains(affinity));
        assertNotEquals("tv.mooncast.receiver", affinity);
        assertEquals("singleTask", card.getAttributeNS(ANDROID, "launchMode"));
        assertEquals("true", card.getAttributeNS(ANDROID, "excludeFromRecents"));
        assertEquals("false", card.getAttributeNS(ANDROID, "exported"));
        assertEquals("@style/FailureCardTheme", card.getAttributeNS(ANDROID, "theme"));
        // A telephone that turns keeps the card, which fits its new width itself.
        String changes = card.getAttributeNS(ANDROID, "configChanges");
        assertTrue(changes, List.of(changes.replaceAll("\\s+", "").split("\\|")).containsAll(
                List.of("orientation", "screenSize")));
    }

    /** What the screen of the video covered stays visible around the card, undimmed. */
    @Test public void theThemeOfTheCardLetsWhatIsUnderItThrough() throws Exception {
        assertNotNull(StyleSheet.said("values", "FailureCardTheme"));
        assertEquals("true", StyleSheet.resolved("values", "FailureCardTheme",
                "android:windowIsTranslucent"));
        assertEquals("@android:color/transparent", StyleSheet.resolved("values",
                "FailureCardTheme", "android:windowBackground"));
        assertEquals("false", StyleSheet.resolved("values", "FailureCardTheme",
                "android:backgroundDimEnabled"));
    }

    /**
     * The card finds the screen of a remedy where the home card finds its own, in
     * SettingScreens, which the manifest names screen by screen: none is named here, nor in
     * FailureWords.
     */
    @Test public void theCardFindsTheSettingsOfARemedyAsTheHomeCardDoes() throws Exception {
        String activity = source("FailureCardActivity.java");
        assertTrue(activity, activity.contains("case NETWORK: return SettingScreens.network(this);"));
        assertTrue(activity, activity.contains("case DATE: return SettingScreens.date(this);"));
        assertFalse(activity, activity.contains("android.settings."));
        assertFalse(source("FailureWords.java").contains("android.settings."));
    }

    /** "Close" first, then the remedy of two causes ("Fermer", "Connexion": state 45). */
    @Test public void closeComesBeforeTheRemedy() throws Exception {
        Element buttons = byId(parse("res/layout/failure_card.xml"), "failure_buttons");
        List<String> order = new ArrayList<>();
        for (Node child = buttons.getFirstChild(); child != null;
                child = child.getNextSibling()) {
            if (child instanceof Element) {
                order.add(((Element) child).getAttributeNS(ANDROID, "id"));
            }
        }
        assertEquals(List.of("@+id/failure_close", "@+id/failure_remedy"), order);
        assertEquals("@string/card_close",
                byId(parse("res/layout/failure_card.xml"), "failure_close")
                        .getAttributeNS(ANDROID, "text"));
    }

    /**
     * The card is as wide as the design draws a failure, the wide card, and no wider
     * than a narrow screen allows ({@link tv.mooncast.receiver.card.CardFit#box}). Read from
     * the source of the activity: the narrow card of the code went through every other test.
     */
    @Test public void theCardIsTheWideCardOfTheDesign() throws Exception {
        String activity = new String(Files.readAllBytes(new File(
                "src/main/java/tv/mooncast/receiver/FailureCardActivity.java").toPath()),
                StandardCharsets.UTF_8);
        assertTrue(activity.contains(
                "wide = resources.getDimensionPixelSize(R.dimen.card_width_wide);"));
        assertFalse(activity.contains("R.dimen.card_width)"));
        assertTrue(activity.contains("int box = CardFit.box(wide, screen, margin);"));
    }

    /**
     * The card is a window of its own over the screen, which draws its shadow and the scene
     * where nothing else may show; it has the buttons and the keys, and Back closes it as
     * "Close" does. The window goes with the screen. Read from the source of the activity.
     */
    @Test public void theCardIsAWindowOverItsShadow() throws Exception {
        String activity = new String(Files.readAllBytes(new File(
                "src/main/java/tv/mooncast/receiver/FailureCardActivity.java").toPath()),
                StandardCharsets.UTF_8).replaceAll("\\s+", " ");
        assertTrue(activity.contains("window = CardWindow.inActivity(this, held, shade, new "
                + "CardWindow.Look( resources.getDimension(R.dimen.card_corner), 1, true,"));
        assertTrue(activity.contains("window.setOnBack(this::closedByViewer);"));
        assertTrue(activity.contains("@Override protected void onDestroy() { window.close();"));
        assertTrue(activity.contains("window.placeInMiddle(box, margin, margin);"));
        assertTrue(activity.contains(
                "scene.setVisibility(lies == CardGround.SCENE ? View.VISIBLE : View.GONE);"));
        for (String gone : new String[] {"InsetDrawable", "WindowBlur", "setBackgroundDrawable",
                "getDecorView", "setLayout("}) {
            assertFalse(gone, activity.contains(gone));
        }
    }

    /**
     * A telephone that turns keeps the card ({@link #theCardIsATaskOfItsOwnOpenedOnce}),
     * which fits its new width itself. Read from the source of the activity: without that
     * call the card kept the width of the screen it opened on, and every other test stayed
     * green.
     */
    @Test public void aTurnedCardFitsTheNewWidth() throws Exception {
        String activity = new String(Files.readAllBytes(new File(
                "src/main/java/tv/mooncast/receiver/FailureCardActivity.java").toPath()),
                StandardCharsets.UTF_8).replaceAll("\\s+", " ");
        assertTrue(activity.contains(
                "@Override public void onConfigurationChanged(Configuration changed) {"
                        + " super.onConfigurationChanged(changed); fit(); }"));
    }

    /**
     * The card is laid once, as the board tells it why the video failed, after its words are
     * set; a second failure it is told changes its words and lays no second card. Without that
     * call no card of a failure showed, and every test stayed green.
     */
    @Test public void theCardIsLaidOnceItIsToldWhy() throws Exception {
        String activity = new String(Files.readAllBytes(new File(
                "src/main/java/tv/mooncast/receiver/FailureCardActivity.java").toPath()),
                StandardCharsets.UTF_8).replaceAll("\\s+", " ");
        int told = activity.indexOf("@Override public void onFailure(FailureCause cause) {");
        int end = activity.indexOf("@Override public void onFailureOver()", told);
        assertTrue(told > 0 && end > told);
        String onFailure = activity.substring(told, end);
        int words = onFailure.indexOf(
                "title.setText(getString(FailureWords.title(cause), DeviceWord.of(this)));");
        int once = onFailure.indexOf("if (shown) return; shown = true; window.show();");
        assertTrue(onFailure, words > 0 && once > words);
        assertEquals(onFailure, told + once + "if (shown) return; shown = true; ".length(),
                activity.indexOf("window.show();", told));
        assertEquals("laid nowhere else", activity.indexOf("window.show();"),
                activity.lastIndexOf("window.show();"));
    }

    /**
     * Home on the card laid over the screen of the music leaves that screen too, which hears
     * nothing of it under the card: the music has its card after the failure. It had neither
     * card nor screen until the end of the session. Only when the board says the card is left: "Close", Back and
     * a remedy, which detach it first, leave the screen of the music as it is.
     */
    @Test public void homeOnTheCardLeavesTheScreenOfTheMusicUnderIt() throws Exception {
        String activity = new String(Files.readAllBytes(new File(
                "src/main/java/tv/mooncast/receiver/FailureCardActivity.java").toPath()),
                StandardCharsets.UTF_8).replaceAll("\\s+", " ");
        assertTrue(activity, activity.contains("boolean elsewhere = viewer.wentElsewhere(); "
                + "boolean told = attached && service != null; "
                + "boolean gone = told ? service.failures().hidden(this, elsewhere) : elsewhere; "
                + "if (told && gone) service.music().onCardLeftForElsewhere();"));
        assertEquals(activity.indexOf("onCardLeftForElsewhere()"),
                activity.lastIndexOf("onCardLeftForElsewhere()"));
    }

    /**
     * A failure said while the card goes asks for its screen, still up, which the system
     * hands the request: the card comes back for it from where it is, and the end of the
     * move it left closes nothing ({@link FailureCardStage}). Without it the card went, and
     * the failure was said by no card for eight seconds. Read from the source of the activity, as the system alone calls it.
     */
    @Test public void aFailureSaidWhileTheCardGoesBringsItBack() throws Exception {
        String activity = new String(Files.readAllBytes(new File(
                "src/main/java/tv/mooncast/receiver/FailureCardActivity.java").toPath()),
                StandardCharsets.UTF_8).replaceAll("\\s+", " ");
        assertTrue(activity, activity.contains("@Override protected void onNewIntent(Intent"
                + " intent) { super.onNewIntent(intent); if (service == null"
                + " || !stage.comeBack()) return; attached = service.failures().attach(this);"
                + " if (attached) window.comeBack(); else leave(); }"));
        assertTrue(activity, activity.contains("if (!stage.go()) return; window.leave(() -> {"
                + " if (stage.gone()) { if (service != null) service.failures().detach(this);"
                + " finish(); } });"));
        assertFalse(activity, activity.contains("window.leave(this::finish)"));
        assertFalse(activity, activity.contains("leaving ="));
    }

    @Test public void failureHidesSystemBarsAfterInstallingItsContent() throws Exception {
        String activity = source("FailureCardActivity.java");
        int content = activity.indexOf("setContentView(ground);");
        int controller = activity.indexOf("getWindow().getInsetsController()");
        int hidden = activity.indexOf("insets.hide(WindowInsets.Type.systemBars());");
        assertTrue(activity, content >= 0 && controller > content && hidden > controller);
        assertTrue(activity.contains("if (insets != null)"));
        assertTrue(activity.contains("BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE"));
    }

    /** The title, the sentence and the second line of a refusal wrap as far as they need. */
    @Test public void noWordsOfTheCardAreCut() throws Exception {
        Document layout = parse("res/layout/failure_card.xml");
        for (String id : List.of("failure_title", "failure_hint", "failure_more")) {
            Element words = byId(layout, id);
            for (String cut : List.of("maxLines", "lines", "singleLine", "ellipsize",
                    "maxHeight", "layout_height")) {
                if (cut.equals("layout_height")) {
                    assertEquals(id, "wrap_content", words.getAttributeNS(ANDROID, cut));
                    continue;
                }
                assertFalse(id + " has " + cut, words.hasAttributeNS(ANDROID, cut));
            }
        }
    }

    /** A source of the app under src/main/java/tv/mooncast/receiver. */
    private static String source(String file) throws Exception {
        return new String(Files.readAllBytes(new File(
                "src/main/java/tv/mooncast/receiver/" + file).toPath()), StandardCharsets.UTF_8);
    }

    private static Element byId(Document layout, String id) {
        NodeList all = layout.getElementsByTagName("*");
        for (int i = 0; i < all.getLength(); i++) {
            Element element = (Element) all.item(i);
            if (element.getAttributeNS(ANDROID, "id").equals("@+id/" + id)) return element;
        }
        throw new AssertionError("no " + id);
    }
}
