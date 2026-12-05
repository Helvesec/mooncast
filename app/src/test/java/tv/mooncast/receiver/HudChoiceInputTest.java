package tv.mooncast.receiver;

import static org.junit.Assert.assertTrue;
import java.io.File;
import java.nio.file.Files;
import org.junit.Test;

/** Pins the Android focus boundary also in the SDK-only unit gate. */
public final class HudChoiceInputTest {
    @Test public void knownEmptyCatalogsShowDefaultsWithoutOpeningLists() throws Exception {
        String source = new String(Files.readAllBytes(new File(
                "src/main/java/tv/mooncast/receiver/HudChoices.java").toPath()),
                java.nio.charset.StandardCharsets.UTF_8);
        assertTrue(source.contains("if (!tracks.hasChoices(kind)) return true;"));
        String rows = new String(Files.readAllBytes(new File(
                "src/main/java/tv/mooncast/receiver/HudChoiceRows.java").toPath()),
                java.nio.charset.StandardCharsets.UTF_8);
        // An absent known type may show Auto/Off; only real tracks open a list.
        assertTrue(rows.contains("if (tracks.catalogKnown(kind))"));
    }

    @Test public void listsUseTheApplicationGlassAndHudFocusColour() throws Exception {
        String source = new String(Files.readAllBytes(new File(
                "src/main/java/tv/mooncast/receiver/HudChoices.java").toPath()),
                java.nio.charset.StandardCharsets.UTF_8);
        assertTrue(source.contains("new CardGlassDrawable(resources,"));
        assertTrue(source.contains("R.dimen.card_corner"));
        assertTrue(source.contains("CardGlass.Form.WINDOW"));
        assertTrue(source.contains("resources.getColor(R.color.hud_focus_ground, null)"));
    }

    @Test public void thePressThatOpensAListCannotAlsoCommitItsChoice() throws Exception {
        String source = new String(Files.readAllBytes(new File(
                "src/main/java/tv/mooncast/receiver/HudChoices.java").toPath()),
                java.nio.charset.StandardCharsets.UTF_8);
        String opened = source.substring(source.indexOf("if (menu.open()) {"),
                source.indexOf("boolean used = menu.key"));
        assertTrue(opened.contains("repeat != 0"));
        assertTrue(opened.contains("KeyEvent.KEYCODE_DPAD_CENTER"));
        assertTrue(opened.contains("KeyEvent.KEYCODE_ENTER"));
    }

    @Test public void onlyTheHudRoutesRemoteKeysToTheHighlightedRow() throws Exception {
        String source = new String(Files.readAllBytes(new File(
                "src/main/java/tv/mooncast/receiver/HudChoices.java").toPath()),
                java.nio.charset.StandardCharsets.UTF_8);
        assertTrue(source.contains("scroll.setFocusable(false)"));
        assertTrue(source.contains(
                "scroll.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS)"));
        assertTrue(source.contains("row.setFocusable(false)"));
    }
}
