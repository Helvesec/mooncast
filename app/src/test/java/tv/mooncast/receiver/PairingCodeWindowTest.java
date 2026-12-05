package tv.mooncast.receiver;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import org.junit.Test;

/**
 * How the screen of the code lays its card as a window of its own (card/CardWindow), read
 * from the source of PairingCodeActivity: the lines that hand on to the window what the
 * classes without Android decide.
 */
public class PairingCodeWindowTest {
    private static String source() throws Exception {
        return new String(Files.readAllBytes(new File(
                "src/main/java/tv/mooncast/receiver/PairingCodeActivity.java").toPath()),
                StandardCharsets.UTF_8);
    }

    /** The member that starts with {@code signature}, every run of blanks made one space. */
    private static String body(String signature) throws Exception {
        String source = source();
        int start = source.indexOf(signature);
        assertTrue(signature, start >= 0);
        return source.substring(start, source.indexOf("\n    }", start)).replaceAll("\\s+", " ");
    }

    /** The code must not reveal a status-bar window above the full-screen music underneath. */
    @Test public void theCodeUsesTheSameFullScreenInsetsAsTheMusic() throws Exception {
        String created = body("@Override protected void onCreate(");
        int content = created.indexOf("setContentView(R.layout.pairing_code_activity)");
        int controller = created.indexOf("getWindow().getInsetsController()");
        int hide = created.indexOf("insets.hide(WindowInsets.Type.systemBars());");
        int card = created.indexOf("window = CardWindow.inActivity(");
        assertTrue(created, content >= 0 && controller > content && hide > controller && card > hide);
        assertTrue(created, created.contains("if (insets != null) {"));
        assertTrue(created, created.contains("insets.setSystemBarsBehavior( "
                + "WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);"));
    }

    /** No button: the card takes no key, and Back reaches the screen, which sends it away. */
    @Test public void theCardTakesNoKeyAndBackSendsItAway() throws Exception {
        String created = body("@Override protected void onCreate(");
        assertTrue(created, created.contains("window = CardWindow.inActivity(this, card, shade, "
                + "new CardWindow.Look( getResources().getDimension(R.dimen.card_corner), 1, false,"));
        assertTrue(body("public void onBackPressed(").contains("leave();"));
        assertTrue(body("private void leave(").contains("window.leave(() -> {"));
    }

    /**
     * Home on the card of a code over the screen of the music leaves that screen too, which
     * hears nothing of it under the card: the music has its card after the code. It had
     * neither card nor screen until the end of the session. Back and a code that served leave it in front.
     */
    @Test public void homeOnTheCardLeavesTheScreenOfTheMusicUnderIt() throws Exception {
        String stopped = body("@Override protected void onStop(");
        int detached = stopped.indexOf("if (codes != null) codes.detach(this);");
        int left = stopped.indexOf(
                "service.music().onCardLeftForElsewhere();");
        assertTrue(stopped, detached > 0 && left > detached);
        assertTrue(stopped, stopped.indexOf("window.close();") < detached);
        int viewer = stopped.indexOf("if (service != null && attached && viewer.wentElsewhere())");
        assertTrue(stopped, viewer > detached && viewer < left);
        assertTrue(body("@Override protected void onUserLeaveHint(").contains(
                "viewer.onLeaveHint();"));
        assertTrue(body("@Override protected void onResume(").contains(
                "viewer.onBeforeViewer();"));
        assertFalse(body("private void leave(").contains("onCardLeftForElsewhere"));
    }

    /** The window goes with the screen, which closes when it is no longer seen. */
    @Test public void theWindowGoesWithTheScreen() throws Exception {
        assertTrue(body("@Override protected void onStop(").contains("window.close();"));
        assertTrue(body("@Override protected void onDestroy(").contains("window.close();"));
    }

    /** A code that comes back while the card goes brings the card back from where it is. */
    @Test public void aCodeThatComesBackBringsTheCardBack() throws Exception {
        assertTrue(body("@Override protected void onNewIntent(").contains("enter();"));
        assertTrue(body("private void enter(").contains("window.comeBack();"));
    }

    /**
     * The veil and the scene come and go with the card, frame by frame, on its own animator:
     * a fade of their own started before the window of the card had drawn, and ended apart.
     */
    @Test public void theVeilComesAndGoesWithTheCard() throws Exception {
        assertTrue(body("@Override protected void onCreate(").contains(
                "window.setAlongside((alpha, below) -> cardFrame(alpha));"));
        assertTrue(body("private void cardFrame(").contains("ground.setAlpha(alpha);"));
        assertFalse(source().contains("ground.animate()"));
    }

    /** The window is the card alone: its padding only, and its width, in the middle. */
    @Test public void theWindowIsTheCardAlone() throws Exception {
        String fit = body("private void fit(");
        assertTrue(fit, fit.contains("card.setPadding(side, side, side, bottom);"));
        assertTrue(fit, fit.contains("window.placeInMiddle(width, 0, 0);"));
        assertFalse(fit, fit.contains("margins()"));
        assertFalse(fit, fit.contains("setBackground"));
    }
}
