package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Queue;
import org.junit.Test;

/**
 * A code a sender asks for opens the screen of the code, on the main thread, unless the
 * service has ended by then; a code that served leaves the board. Taken out of the service
 * with the cards of the sessions, where nothing held
 * these lines.
 */
public class CodesAskedTest {
    /** What the main thread will run, run when the test says. */
    private final Queue<Runnable> main = new ArrayDeque<>();
    private final List<String> opened = new ArrayList<>();
    private final List<Boolean> told = new ArrayList<>();
    private final PairingCodeBoard codes = new PairingCodeBoard(code -> {}, told::add);
    private boolean ended;
    private final CodesAsked asked = new CodesAsked(main::add, () -> ended, codes,
            (screen, name) -> opened.add(screen.getSimpleName() + " " + name));

    @Test public void aCodeAskedOpensItsScreenOnTheMainThread() {
        asked.onCodeShown("4071");
        assertTrue("nothing on the thread of the core", opened.isEmpty());
        assertFalse(codes.showsCode());
        runMain();
        assertEquals(List.of("PairingCodeActivity pairing code"), opened);
        assertTrue(codes.showsCode());
    }

    /** The screen asked for has not come yet: one screen for the two codes. */
    @Test public void aSecondCodeOpensNoSecondScreen() {
        asked.onCodeShown("4071");
        asked.onCodeShown("0038");
        runMain();
        assertEquals(1, opened.size());
    }

    /**
     * The screen of the first code did not come, another app in front without the
     * permission; the viewer opens MoonCast and asks for the code again, as the home screen
     * and the notification tell: the second code opens the screen again. It opened nothing
     * while the first code was good.
     */
    @Test public void aCodeAskedAgainAfterItsScreenDidNotComeOpensItAgain() {
        List<Runnable> due = new ArrayList<>();
        ScreenWatch watch = new ScreenWatch(new ScreenWatch.Host() {
            @Override public void after(long delayMs, Runnable task) {
                due.add(task);
            }

            @Override public void cancel(Runnable task) {
                due.remove(task);
            }

            @Override public MirrorScreenAccess access() {
                return MirrorScreenAccess.CAN_BE_GRANTED;
            }

            @Override public void tell(Unshown unshown) {}

            @Override public void takeBack() {}
        }, codes, tv.mooncast.receiver.airplay.ReceiverLog.NONE);
        CodesAsked watched = new CodesAsked(main::add, () -> false, codes, (screen, name) -> {
            opened.add(screen.getSimpleName() + " " + name);
            watch.onAsked(screen, name, null);
            return true;
        });
        watched.onCodeShown("4071");
        runMain();
        watched.onCodeShown("0038");
        runMain();
        assertEquals("on its way: asked for once", 1, opened.size());
        // Its time passes: the system dropped it.
        new ArrayList<>(due).forEach(Runnable::run);
        watched.onCodeShown("5512");
        runMain();
        assertEquals(2, opened.size());
    }

    /** The service has the board of the code hear of the screens that did not come. */
    @Test public void theBoardOfTheCodeHearsOfTheScreensThatDidNotCome() throws Exception {
        String service = new String(Files.readAllBytes(new File(
                "src/main/java/tv/mooncast/receiver/ReceiverService.java").toPath()),
                StandardCharsets.UTF_8).replaceAll("\\s+", " ");
        assertTrue(service.contains("new ScreenAlerts(this, main, log, cards.codes());"));
        assertTrue(service.indexOf("cards = new SessionCards(")
                < service.indexOf("new ScreenAlerts("));
        String alerts = new String(Files.readAllBytes(new File(
                "src/main/java/tv/mooncast/receiver/ScreenAlerts.java").toPath()),
                StandardCharsets.UTF_8);
        assertTrue(alerts.contains("watch = new ScreenWatch(this, missed, log);"));
    }

    @Test public void aCodeAskedAsTheServiceEndsOpensNothing() {
        asked.onCodeShown("4071");
        ended = true;
        runMain();
        assertTrue(opened.isEmpty());
        assertFalse(codes.showsCode());
    }

    @Test public void aCodeThatServedLeavesTheBoardOnTheMainThread() {
        asked.onCodeShown("4071");
        runMain();
        asked.onCodeHidden();
        assertTrue("still on the thread of the core", codes.showsCode());
        runMain();
        assertFalse(codes.showsCode());
        assertEquals(List.of(true, false), told);
    }

    /**
     * The cards of the sessions hear the codes through this class, on their handler, and end
     * the words of a failure when the service ends.
     */
    @Test public void theCardsOfTheSessionsAreWiredSo() throws Exception {
        String cards = new String(Files.readAllBytes(new File(
                "src/main/java/tv/mooncast/receiver/SessionCards.java").toPath()),
                StandardCharsets.UTF_8).replaceAll("\\s+", " ");
        assertTrue(cards, cards.contains("PairingCodeListener codesAsked(BooleanSupplier ended)"
                + " { return new CodesAsked(main::post, ended, codes, door); }"));
        assertTrue(cards, cards.contains("void close() { failures.over(); }"));
        String service = new String(Files.readAllBytes(new File(
                "src/main/java/tv/mooncast/receiver/ReceiverService.java").toPath()),
                StandardCharsets.UTF_8).replaceAll("\\s+", " ");
        assertTrue(service.contains("cards.codesAsked(() -> destroyed)"));
        assertTrue(service.contains("cards.close();"));
    }

    private void runMain() {
        for (Runnable next; (next = main.poll()) != null; ) next.run();
    }
}
