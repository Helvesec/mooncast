package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.nio.file.Files;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.card.CardMotion;
import tv.mooncast.receiver.media.FailureCause;

/** Coverage follows the real window completion, including Android's duration scale. */
public final class CardDepartureCoverageTest {
    private final List<Boolean> music = new ArrayList<>();
    private final FailureBoard failures = new FailureBoard(new FailureBoard.Host() {
        @Override public void openCard() {}
        @Override public void onSays(boolean says) { cards.onFailure(says); }
        @Override public void after(long delay, Runnable task) {}
        @Override public void cancel(Runnable task) {}
    });
    private final OneCardAtATime cards = new OneCardAtATime(failures::over, music::add);
    private final PairingCodeBoard codes = new PairingCodeBoard(code -> {}, cards::onCode);

    private static final class Code implements PairingCodeBoard.Screen {
        @Override public void onCode(String code) {}
        @Override public void onCodeGone() {}
    }

    private static final class Failure implements FailureBoard.Screen {
        @Override public void onFailure(FailureCause cause) {}
        @Override public void onFailureOver() {}
    }

    @Test public void bothCardsKeepTheWordsCoveredThroughEveryVisibleDepartureFrame() {
        for (float scale : new float[] {0, .5f, 1, 3}) {
            for (boolean failure : new boolean[] {false, true}) {
                music.clear();
                Code code = new Code();
                Failure card = new Failure();
                if (failure) {
                    failures.say(FailureCause.NOT_FOUND);
                    failures.attach(card);
                    failures.over();
                } else {
                    codes.show("4071");
                    codes.attach(code);
                    codes.hide();
                }
                assertEquals(List.of(true), music);
                CardMotion.Move move = failure ? CardMotion.Move.LEAVE
                        : CardMotion.Move.SOFT_LEAVE;
                float duration = 180 * scale;
                for (int ms = 0; ms < duration; ms++) {
                    if (move.alpha(ms / duration) > 0) {
                        assertEquals("no uncovered frame before completion at scale " + scale,
                                List.of(true), music);
                    }
                }
                // The production CardWindow callback follows its final alpha=0 frame.
                if (failure) failures.detach(card); else codes.detach(code);
                assertEquals(List.of(true, false), music);
            }
        }
    }

    @Test public void aMissedCodeRestoresTheWordsAndALateScreenCoversThemAgain() {
        Code card = new Code();
        codes.show("4071");
        codes.onMissed(PairingCodeActivity.class);
        assertTrue("the pairing remains valid", codes.showsCode());
        assertEquals(List.of(true, false), music);
        assertTrue(codes.attach(card));
        assertEquals(List.of(true, false, true), music);
        codes.onMissed(PairingCodeActivity.class);
        assertEquals("a late watchdog cannot uncover an attached card", 3, music.size());
        codes.detach(card);
        assertEquals(List.of(true, false, true, false), music);
    }

    @Test public void anOldDepartureCannotUncoverANewerCodeOrFailure() {
        Code oldCode = new Code(), nextCode = new Code();
        codes.show("4071");
        codes.attach(oldCode);
        codes.hide();
        codes.show("0038");
        codes.attach(nextCode);
        codes.detach(oldCode);
        assertEquals(List.of(true), music);
        codes.detach(nextCode);
        assertEquals(List.of(true, false), music);

        music.clear();
        Failure oldFailure = new Failure(), nextFailure = new Failure();
        failures.say(FailureCause.NOT_FOUND);
        failures.attach(oldFailure);
        failures.over();
        failures.say(FailureCause.UNSUPPORTED);
        failures.attach(nextFailure);
        failures.detach(oldFailure);
        assertEquals(List.of(true), music);
        failures.detach(nextFailure);
        assertEquals(List.of(true, false), music);
    }

    @Test public void aCardCalledBackWhileLeavingDoesNotKeepStaleCoverage() {
        Code code = new Code();
        codes.show("4071");
        codes.attach(code);
        codes.hide();
        codes.show("0038");
        codes.attach(code);
        codes.detach(code);
        assertFalse(codes.showsCode());
        assertEquals(List.of(true, false), music);

        music.clear();
        Failure failure = new Failure();
        failures.say(FailureCause.NOT_FOUND);
        failures.attach(failure);
        failures.over();
        failures.say(FailureCause.UNSUPPORTED);
        failures.attach(failure);
        failures.detach(failure);
        assertFalse(failures.says());
        assertEquals(List.of(true, false), music);
    }

    @Test public void activitiesTellTheBoardsAfterTheWindowsFinalFrame() throws Exception {
        for (String name : new String[] {"PairingCodeActivity", "FailureCardActivity"}) {
            String source = read(name).replaceAll("\\s+", " ");
            String departure = source.substring(source.indexOf("window.leave(() -> {"));
            assertTrue(name, departure.indexOf("if (stage.gone()) {")
                    < departure.indexOf(".detach(this)"));
            assertTrue(name, departure.indexOf(".detach(this)") < departure.indexOf("finish()"));
        }
        String failure = read("FailureCardActivity");
        String close = failure.substring(failure.indexOf("private void closedByViewer()"),
                failure.indexOf("@Override protected void onNewIntent"));
        assertTrue(close.contains("service.failures().over()"));
        assertFalse("Back and Close must not uncover before leaving", close.contains(".detach("));
    }
    private static String read(String name) throws Exception {
        return new String(Files.readAllBytes(Path.of("src/main/java/tv/mooncast/receiver/"
                + name + ".java")), StandardCharsets.UTF_8);
    }
}
