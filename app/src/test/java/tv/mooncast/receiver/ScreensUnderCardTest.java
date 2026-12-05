package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.media.FailureCause;

/**
 * The mirror and the music of a session, brought back by the service under the card that
 * says why a video failed: the card follows them in front, and goes when something else is
 * shown. The timer of the card is never due here.
 */
public class ScreensUnderCardTest {
    /** What was asked, in order: a screen by its class, or the card. */
    private final List<String> did = new ArrayList<>();
    private final FailureBoard board = new FailureBoard(new FailureBoard.Host() {
        @Override public void openCard() { did.add("card"); }

        @Override public void onSays(boolean says) {}

        @Override public void after(long delayMs, Runnable task) {}

        @Override public void cancel(Runnable task) {}
    });
    private final ScreensUnderCard screens = new ScreensUnderCard(board,
            (screen, name) -> did.add(screen.getSimpleName() + " as " + name));

    private static final class Card implements FailureBoard.Screen {
        boolean over;

        @Override public void onFailure(FailureCause cause) {}

        @Override public void onFailureOver() { over = true; }
    }

    @Test public void withoutAFailureTheScreensOpenAlone() {
        screens.openMirror();
        screens.openMusic();
        assertEquals(List.of("MirrorActivity as mirror", "MusicActivity as music"), did);
    }

    @Test public void theMirrorComesBackUnderTheCardOfAFailure() {
        screens.sayFailure(FailureCause.UNREACHABLE);
        board.attach(new Card());
        did.clear();
        screens.openMirror();
        assertEquals(List.of("MirrorActivity as mirror", "card"), did);
    }

    @Test public void theMusicComesBackUnderTheCardOfAFailure() {
        screens.sayFailure(FailureCause.NOT_FOUND);
        did.clear();
        screens.openMusic();
        assertEquals("before the card is up as well",
                List.of("MusicActivity as music", "card"), did);
    }

    @Test public void refusedMusicDoesNotReopenTheFailureCard() {
        ScreensUnderCard refused = new ScreensUnderCard(board, (screen, name) -> {
            did.add("refused " + name);
            return false;
        });
        refused.sayFailure(FailureCause.NOT_FOUND);
        did.clear();
        refused.openMusic();
        assertEquals(List.of("refused music"), did);
    }

    /** A video, a photo, a stop of its sender: the card goes, and stays gone. */
    @Test public void whatIsShownNextTakesTheCardAway() {
        screens.sayFailure(FailureCause.PROTECTED);
        Card card = new Card();
        board.attach(card);
        screens.endFailure();
        assertTrue(card.over);
        assertFalse(board.says());
        did.clear();
        screens.openMirror();
        assertEquals(List.of("MirrorActivity as mirror"), did);
    }

    /**
     * The service brings the mirror and the music of a session through this class, under
     * the card while one says why. Read from the source of the service: a mirror opened
     * straight, which would hide the card, went through every other test.
     */
    @Test public void theServiceBringsItsScreensBackThroughThisClass() throws Exception {
        String service = source("ReceiverService");
        String desk = source("SessionDesk");
        assertTrue(desk.contains(
                "@Override public void openMirrorScreen() { cards.get().openMirror(); }"));
        assertTrue(desk.contains(
                "@Override public void openMusicScreen() { musicReturn.musicAsked(); "
                        + "cards.get().openMusic(); }"));
        String cards = source("SessionCards");
        assertTrue(cards.contains("void openMirror() { underCard.openMirror(); }"));
        assertTrue(cards.contains("void openMusic() { underCard.openMusic(); }"));
        for (String holder : new String[] {service, desk, cards}) {
            assertFalse(holder.contains("MirrorActivity.class"));
            assertFalse(holder.contains("MusicActivity.class"));
        }
    }

    private static String source(String name) throws Exception {
        return new String(Files.readAllBytes(new File(
                "src/main/java/tv/mooncast/receiver/" + name + ".java").toPath()),
                StandardCharsets.UTF_8).replaceAll("\\s+", " ");
    }
}
