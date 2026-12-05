package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.graphics.text.LineBreaker;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.Test;

/**
 * What the views of the home card show of a {@link HomeCard}: the pictogram it names, the
 * small lines of the command (the helper-text rule), and the focus on its last button.
 */
public class HomeCardViewsTest {
    /** Card 40 has the bell of the design; "Connexion" the wifi; every other one AirPlay. */
    @Test public void eachCardHasThePictogramItNames() {
        assertEquals(R.drawable.card_bell, HomeCardViews.icon(HomeCard.Icon.BELL));
        assertEquals(R.drawable.card_wifi, HomeCardViews.icon(HomeCard.Icon.WIFI));
        assertEquals(R.drawable.card_airplay, HomeCardViews.icon(HomeCard.Icon.AIRPLAY));
    }

    @Test public void theViewsShowWhatTheCardSays() throws Exception {
        String draw = body("void paint(");
        assertTrue(draw, draw.contains("iconView.setImageResource(icon(next.icon));"));
        assertTrue(draw, draw.contains("showText(commandHintView, next.commandHint);"));
        assertTrue(draw, draw.contains("showText(commandView, next.command);"));
        assertTrue(draw, draw.contains("showSteps(next.steps);"));
        assertTrue(body("private void showSteps(").contains(
                "stepsView.setVisibility(steps.isEmpty() ? View.GONE : View.VISIBLE);"));
        assertTrue(draw, draw.contains("actions = next.actions;"));
        String text = body("void showText(");
        assertTrue(text, text.contains("view.setVisibility(text == null ? View.GONE : View.VISIBLE);"));
    }

    @Test public void allReceiverAndStatusChangesUseTheCommittedContentSwap() throws Exception {
        String draw = body("void draw(");
        assertTrue(draw, draw.contains("contentChanged = last != null && !anew;"));
        assertTrue(draw, draw.contains("changes.replace(() -> paint(next, lifetime), contentChanged);"));
        assertTrue(body("void sizePainted(").contains("painted.wide"));
        assertTrue(body("void paint(").contains("painted = next;\n        sizePainted();"));
        String hidden = body("void hide(");
        assertTrue(hidden.indexOf("changes.cover();") < hidden.indexOf("window.stepAside();"));
        assertTrue(body("void leave(").contains("changes.close();"));
        assertTrue(body("void close(").contains("changes.close();"));
    }

    @Test public void aCardEnteringAnewAlreadyHoldsItsOwnMessage() throws Exception {
        String activity = new String(Files.readAllBytes(new File(
                "src/main/java/tv/mooncast/receiver/MainActivity.java").toPath()),
                StandardCharsets.UTF_8);
        int draw = activity.indexOf("views.draw(next,");
        int end = activity.indexOf(';', draw);
        assertTrue(activity.substring(draw, end).contains("first || otherMessage"));
        assertTrue(body("void draw(").contains("last != null && !anew"));
    }

    /**
     * The cards of the remote of the card balance the lines of their title and of their
     * sentence: the title of 37 letters of the card that tells steps left its last word alone
     * on a second line, and the line before its steps "puis :". Every other card breaks its lines as before, Android's default for
     * a text.
     */
    @Test public void onlyTheCardsOfTheRemoteBalanceTheirLines() throws Exception {
        List<HomeCard.Action> later = Collections.singletonList(HomeCard.Action.LATER);
        assertEquals(LineBreaker.BREAK_STRATEGY_BALANCED, HomeCardViews.lines(HomeCard.steps(
                HomeCard.Icon.AIRPLAY, "Contrôler la musique depuis l’accueil", "Phrase",
                Arrays.asList("Un", "Deux"), "Note", later)));
        assertEquals(LineBreaker.BREAK_STRATEGY_HIGH_QUALITY, HomeCardViews.lines(HomeCard.message(
                HomeCard.Icon.AIRPLAY, "Titre", "Phrase", later, true, null, null)));
        // The card that says the setting is on has no steps: its sentence of 124 letters left
        // "Retour le cache." alone on its third line.
        for (String folder : new String[] {"values-fr", "values"}) {
            assertEquals(folder, LineBreaker.BREAK_STRATEGY_BALANCED,
                    HomeCardViews.lines(RemoteWords.on(RemoteWordsTest.texts(folder))));
        }
        // The other cards of the home screen, the permission among them, look as before.
        HomeCard.Texts french = RemoteWordsTest.texts("values-fr");
        for (HomeMessages.Message other : new HomeMessages.Message[] {
            HomeMessages.Message.ALLOW, HomeMessages.Message.KEEP_OPEN,
            HomeMessages.Message.OPEN_FIRST, HomeMessages.Message.NOTIFICATIONS}) {
            assertEquals(other.toString(), LineBreaker.BREAK_STRATEGY_HIGH_QUALITY,
                    HomeCardViews.lines(HomeMessages.card(other, french,
                            ForegroundPlace.Note.NONE, null, null, "adb", null, null)));
        }
        String draw = body("void paint(");
        assertTrue(draw, draw.contains("nameView.setBreakStrategy(lines(next));"));
        assertTrue(draw, draw.contains("sentenceView.setBreakStrategy(lines(next));"));
        assertTrue(draw, draw.indexOf("sentenceView.setBreakStrategy(")
                < draw.indexOf("showText(sentenceView, next.sentence);"));
        // A step that takes two lines (a text of the system at 1.15) leaves no word alone.
        assertTrue(body("HomeCardViews(Activity screen,").contains(
                "stepsView.setBreakStrategy(LineBreaker.BREAK_STRATEGY_BALANCED);"));
        // The steps as wide as the wide card holds between its margins: 451.2 dp less twice
        // 28.8 dp, 393.6 dp.
        String dimens = new String(Files.readAllBytes(new File(
                "src/main/res/values/home_dimens.xml").toPath()), StandardCharsets.UTF_8);
        assertTrue(dimens, dimens.contains("<dimen name=\"home_steps_width\">393dp</dimen>"));
    }

    /** A remote control lands on the button that does what the card is for: the last one. */
    @Test public void theFocusGoesToTheLastButton() throws Exception {
        assertTrue(body("void focusTheLastButton(").contains(
                "if (!actions.isEmpty()) buttons.get(actions.get(actions.size() - 1)).requestFocus();"));
    }

    /**
     * The card is a window of its own over the home screen, with the buttons and the keys;
     * Back reaches the home screen, which closes it. What HomeCover says of the card goes to
     * its window: in anew, hidden from Android, away; and it goes with the screen.
     */
    @Test public void theCardIsAWindowThatDoesWhatTheScreenSays() throws Exception {
        String made = body("HomeCardViews(Activity screen,").replaceAll("\\s+", " ");
        assertTrue(made, made.contains("window = CardWindow.inActivity(screen, texts, shade, new "
                + "CardWindow.Look( resources.getDimension(R.dimen.card_corner), 1, true,"));
        assertTrue(made, made.contains("window.setOnBack(screen::onBackPressed);"));
        String enter = body("void enter(");
        assertTrue(enter.contains("window.comeInPrepared(changes::uncover, this::focusTheLastButton);"));
        String hide = body("void hide(");
        assertTrue(hide.indexOf("window.holdSize();") > hide.indexOf("changes.cover();"));
        assertTrue(hide.indexOf("window.stepAside();") > hide.indexOf("window.holdSize();"));
        assertTrue(body("void leave(").contains("window.leave(gone);"));
        assertTrue(body("void close(").contains("window.close();"));
        String onDestroy = new String(Files.readAllBytes(new File(
                "src/main/java/tv/mooncast/receiver/MainActivity.java").toPath()),
                StandardCharsets.UTF_8);
        int destroyed = onDestroy.indexOf("protected void onDestroy(");
        assertTrue(onDestroy.substring(destroyed, onDestroy.indexOf("\n    }\n", destroyed))
                .contains("views.close();"));
    }

    /**
     * On the scene the card stays under the row of the name and the clock where it is too
     * high to stand in the middle, and is never higher than the rest of the screen: what it
     * holds beyond scrolls in its glass (card/CardLayers.middleY, card/CardFit.tallest).
     */
    @Test public void theCardStaysUnderTheRowOfTheScene() throws Exception {
        assertTrue(body("void keepClear(").contains("placeWindow();"));
        assertTrue(body("void size(").contains("sizePainted();"));
        assertTrue(body("void sizePainted(").contains("placeWindow();"));
    }

    private static String body(String declared) throws Exception {
        String source = new String(Files.readAllBytes(new File(
                "src/main/java/tv/mooncast/receiver/HomeCardViews.java").toPath()),
                StandardCharsets.UTF_8);
        int start = source.indexOf(declared);
        assertTrue("no method " + declared, start >= 0);
        int end = source.indexOf("\n    }\n", start);
        return source.substring(start, end);
    }
}
