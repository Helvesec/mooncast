package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.view.KeyEvent;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.media.ViewerCommand;
import tv.mooncast.receiver.music.CardRemote.Stop;

/**
 * What the card laid over other apps does with its remote: the music button requests
 * play/pause with the local fallback; for a clip heard alone, the button and the bar give
 * the clip the orders its media session gives it; the frame opens the screen of the music.
 * Then that the card laid takes them, read from the sources.
 */
public class LaidCardRemoteTest {
    private static final int DOWN = KeyEvent.KEYCODE_DPAD_DOWN;
    private static final int OK = KeyEvent.KEYCODE_DPAD_CENTER;
    private static final int RIGHT = KeyEvent.KEYCODE_DPAD_RIGHT;
    private static final int LEFT = KeyEvent.KEYCODE_DPAD_LEFT;

    /** What the card did, in order. */
    private final List<String> done = new ArrayList<>();
    private final List<String> gestures = new ArrayList<>();
    private final List<String> logged = new ArrayList<>();
    private final List<String> cancelled = new ArrayList<>();
    private final List<Stop> marks = new ArrayList<>();
    private final List<Runnable> later = new ArrayList<>();
    private boolean clip;
    private long now = 1_000;
    private final LaidCardRemote card = new LaidCardRemote(marks::add,
            (task, delayMs) -> later.add(task), () -> clip, new LaidCardRemote.Orders() {
                @Override public void open() {
                    done.add("open");
                }

                public void musicSeekCancelled(String reason) { cancelled.add(reason); }

                @Override public void musicPlayPause() {
                    done.add("music play/pause");
                }

                @Override public void musicMove(boolean forward, boolean held) {
                    done.add("music move " + (forward ? "on" : "back") + (held ? " held" : ""));
                }

                @Override public void musicMove(boolean forward, int repeats) {
                    gestures.add("DOWN " + forward + " " + repeats);
                    musicMove(forward, repeats > 0);
                }

                @Override public void musicMoveReleased(boolean forward, int repeats) {
                    gestures.add("UP " + forward + " " + repeats);
                }

                @Override public void musicBarLeft() { gestures.add("left"); }

                @Override public void clipOrder(ViewerCommand order) {
                    done.add("clip " + order);
                }

                @Override public void hide() {
                    done.add("hide");
                }
            }, new ReceiverLog() {
                @Override public void info(String message) {
                    logged.add(message);
                }

                @Override public void warn(String message, Throwable cause) {
                    logged.add(message);
                }
            }, 400);

    private boolean press(int code) {
        now += 300;
        boolean kept = card.key(code, true, 0, now);
        assertEquals(kept, card.key(code, false, 0, now + 40));
        return kept;
    }

    @Test public void okOnTheButtonOfAMusicRequestsPlayPause() {
        card.take();
        assertTrue(press(DOWN));
        assertTrue(press(DOWN));
        assertTrue(press(OK));
        assertTrue(press(OK));
        assertEquals(List.of("music play/pause", "music play/pause"), done);
        assertTrue(card.holds());
    }

    @Test public void backAndHomeCancelTheMusicSeekAtThePress() {
        for (int key : new int[] {KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_HOME}) {
            card.take();
            press(DOWN);
            card.key(RIGHT, true, 0, 5_000);
            cancelled.clear();
            card.key(key, true, 0, 5_100);
            assertEquals(List.of(key == KeyEvent.KEYCODE_BACK ? "back" : "home"), cancelled);
            card.key(RIGHT, false, 0, 5_200);
        }
    }

    @Test public void evenAnIgnoredCardOkReleasesTheMusicSeekSilence() {
        card.take();
        press(DOWN);
        press(DOWN);
        card.key(OK, true, 0, 2_000);
        card.key(OK, false, 0, 2_040);
        card.key(OK, true, 0, 2_121);
        assertEquals(List.of("ok", "ok"), cancelled);
        assertEquals(List.of("music play/pause"), done);
    }

    @Test public void aHardwareDuplicateOkOnTheButtonActsOnceAndLogsNoKey() {
        card.take();
        press(DOWN);
        press(DOWN);
        card.key(OK, true, 0, 2_000);
        card.key(OK, false, 0, 2_040);
        card.key(KeyEvent.KEYCODE_ENTER, true, 0, 2_121);
        card.key(KeyEvent.KEYCODE_ENTER, false, 0, 2_161);
        assertEquals(List.of("music play/pause"), done);
        assertEquals(List.of("The card of the music takes the remote",
                "Key duplicate_ok interval_ms=121"), logged);
        card.key(OK, true, 0, 2_621);
        assertEquals(List.of("music play/pause", "music play/pause"), done);
    }

    @Test public void frameOpeningKeepsTheDuplicateAfterTheFirstRelease() {
        frameDuplicate(OK, true);
    }

    @Test public void frameOpeningKeepsTheDuplicateWithoutTheFirstRelease() {
        frameDuplicate(OK, false);
    }

    @Test public void frameOpeningKeepsAnEnterDuplicate() {
        frameDuplicate(KeyEvent.KEYCODE_ENTER, true);
    }

    @Test public void frameOpeningKeepsAMediaToggleDuplicate() {
        frameDuplicate(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, true);
    }

    private void frameDuplicate(int duplicate, boolean released) {
        card.take();
        assertTrue(card.key(OK, true, 0, 10_000));
        if (released) assertTrue(card.key(OK, false, 0, 10_060));
        assertFalse(card.holds());
        assertTrue(card.key(duplicate, true, 0, 10_121));
        assertTrue(card.key(duplicate, false, 0, 10_181));
        assertFalse(card.key(duplicate, true, 0, 10_500));
        assertEquals(List.of("open"), done);
        assertEquals(List.of("The card of the music takes the remote",
                "The card of the music gives the remote back",
                "Key duplicate_ok interval_ms=121"), logged);
    }

    @Test public void okOnTheButtonOfAClipHeardAloneIsItsPlayPause() {
        clip = true;
        card.take();
        press(DOWN);
        press(DOWN);
        press(OK);
        assertEquals(List.of("clip PLAY_PAUSE"), done);
    }

    @Test public void aClipCardLeavesExplicitPlayToTheMediaSessionAfterOk() {
        clip = true;
        card.take();
        press(DOWN);
        press(DOWN);
        assertTrue(card.key(OK, true, 0, 10_000));
        assertTrue(card.key(OK, false, 0, 10_060));
        assertFalse(card.key(KeyEvent.KEYCODE_MEDIA_PLAY, true, 0, 10_121));
        assertFalse(card.key(KeyEvent.KEYCODE_MEDIA_PLAY, false, 0, 10_181));
        assertEquals(List.of("clip PLAY_PAUSE"), done);
        assertEquals(List.of("The card of the music takes the remote"), logged);
    }

    @Test public void theBarOfAClipHeardAloneJumpsIt() {
        clip = true;
        card.take();
        press(DOWN);
        press(LEFT);
        press(RIGHT);
        assertEquals(List.of("clip BACK", "clip FORWARD"), done);
    }

    /**
     * A side held down on the bar of a clip gives it a jump again, though the service hears
     * only its press and its release; none once the clip is no longer heard alone.
     */
    @Test public void aSideHeldDownOnTheBarOfAClipJumpsItAgain() {
        clip = true;
        card.take();
        press(DOWN);
        done.clear();
        int before = later.size();
        assertTrue(card.key(RIGHT, true, 0, 5_000));
        assertEquals(List.of("clip FORWARD"), done);
        // The jump again, after Android's wait, is the one task the press asked for.
        later.get(before + 1).run();
        assertEquals(List.of("clip FORWARD", "clip FORWARD"), done);
        clip = false;
        later.get(later.size() - 1).run();
        assertEquals(2, done.size());
        assertTrue(card.key(RIGHT, false, 0, 5_500));
    }

    /** The sides of the bar of a music ask its sender to move; OK on the bar does nothing. */
    @Test public void theBarOfAMusicAsksItsSenderToMoveAndOkDoesNothing() {
        card.take();
        press(DOWN);
        assertTrue(press(LEFT));
        assertTrue(press(RIGHT));
        assertTrue(press(OK));
        assertEquals(List.of("music move back", "music move on"), done);
    }

    /**
     * A side held down on the bar of a music asks again, as a held side; never once a clip is
     * heard alone.
     */
    @Test public void aSideHeldDownOnTheBarOfAMusicAsksAgain() {
        card.take();
        press(DOWN);
        done.clear();
        int before = later.size();
        assertTrue(card.key(LEFT, true, 0, 5_000));
        later.get(before + 1).run();
        assertEquals(List.of("music move back", "music move back held"), done);
        clip = true;
        later.get(later.size() - 1).run();
        assertEquals(2, done.size());
        assertTrue(card.key(LEFT, false, 0, 5_500));
    }

    @Test public void musicReleasesKeepTheDirectionAndRepeatCount() {
        card.take();
        press(DOWN);
        assertTrue(card.key(RIGHT, true, 0, 5_000));
        assertTrue(card.key(RIGHT, false, 7, 5_900));
        assertTrue(card.key(LEFT, true, 0, 6_000));
        assertTrue(card.key(LEFT, false, 0, 6_050));
        assertEquals(List.of("DOWN true 0", "UP true 7", "DOWN false 0", "UP false 0"),
                gestures);
    }

    @Test public void synthesizedMusicRepeatsRetainTheirCount() {
        card.take();
        press(DOWN);
        int before = later.size();
        card.key(RIGHT, true, 0, 5_000);
        later.get(before + 1).run();
        later.get(later.size() - 1).run();
        card.key(RIGHT, false, 0, 5_700);
        assertEquals(List.of("DOWN true 0", "DOWN true 1", "DOWN true 2", "UP true 0"),
                gestures);
    }

    @Test public void leavingTheMusicBarEndsItsGestureOnce() {
        card.take();
        press(DOWN);
        card.key(RIGHT, true, 0, 5_000);
        press(DOWN);
        assertEquals(List.of("DOWN true 0", "left"), gestures);
        card.release();
        assertEquals(2, gestures.size());
    }

    @Test public void liftingTheMusicCardEndsItsGesture() {
        card.take();
        press(DOWN);
        card.key(LEFT, true, 0, 5_000);
        card.lifted();
        assertEquals(List.of("DOWN false 0", "left"), gestures);
    }

    @Test public void clipReleasesAndMarkLossAddNoMusicAction() {
        clip = true;
        card.take();
        press(DOWN);
        press(RIGHT);
        card.lifted();
        assertEquals(List.of("clip FORWARD"), done);
        assertTrue(gestures.isEmpty());
    }

    @Test public void okOnTheFrameOpensTheScreenOfTheMusic() {
        for (boolean heardAlone : new boolean[] {false, true}) {
            clip = heardAlone;
            done.clear();
            card.take();
            assertTrue(press(OK));
            assertEquals(List.of("open"), done);
            assertFalse(card.holds());
        }
    }

    /** The card lifted gives the remote back, and never takes it again. */
    @Test public void theCardLiftedGivesTheRemoteBackForGood() {
        card.take();
        card.lifted();
        assertFalse(card.holds());
        card.take();
        assertFalse(card.holds());
        assertFalse(press(DOWN));
    }

    /**
     * Back let go hides the card, once, a turn of the main thread after the answer of its key:
     * the card goes, and the service gives up the keys, once Android has the answer.
     */
    @Test public void backLetGoHidesTheCardOnce() {
        card.take();
        press(DOWN);
        int before = later.size();
        assertTrue(press(KeyEvent.KEYCODE_BACK));
        assertTrue("not while the key is answered", done.isEmpty());
        for (Runnable task : new ArrayList<>(later.subList(before, later.size()))) task.run();
        assertEquals(List.of("hide"), done);
        assertFalse(card.holds());
    }

    /** Back on the card of a clip heard alone gives the remote back and hides nothing. */
    @Test public void backOnTheCardOfAClipHidesNothing() {
        clip = true;
        card.take();
        assertTrue(press(KeyEvent.KEYCODE_BACK));
        for (Runnable task : new ArrayList<>(later)) task.run();
        assertTrue(done.isEmpty());
    }

    /**
     * The log says when the card takes the remote and gives it back, what it opens, and that
     * the viewer hid it; never a key.
     */
    @Test public void theLogSaysTheHoldTheHideAndNoKey() {
        card.take();
        press(DOWN);
        press(KeyEvent.KEYCODE_VOLUME_UP);
        press(KeyEvent.KEYCODE_BACK);
        assertEquals(List.of("The card of the music takes the remote",
                "The card of the music gives the remote back",
                "The viewer hid the card of the music"), logged);
        assertEquals(java.util.Arrays.asList(Stop.FRAME, Stop.BAR, null), marks);
    }

    private static String source(String name) throws Exception {
        return new String(Files.readAllBytes(new File(
                "src/main/java/tv/mooncast/receiver/" + name + ".java").toPath()),
                StandardCharsets.UTF_8).replaceAll("\\s+", " ");
    }

    /**
     * The card laid over the other apps is given to the meeting point of the service once it
     * is shown, and taken from it as it goes, before anything else of it stops.
     */
    @Test public void theCardLaidMeetsTheServiceUntilItGoes() throws Exception {
        String window = source("MusicCardWindow");
        int shown = window.indexOf("if (!window.show()) {");
        int made = window.indexOf("LaidCardRemote remote = new LaidCardRemote(card::mark,");
        int laid = window.indexOf("link.laid(remote);");
        int ended = window.indexOf("@Override public void onMusicEnded() {");
        int lifted = window.indexOf("link.lifted(remote); remote.lifted(); keys.close();");
        assertTrue(shown > 0 && made > shown && laid > made);
        assertTrue(ended > laid && lifted > ended);
        assertTrue(window.contains("() -> !music.takesPlayPause()"));
    }

    /**
     * A side held down jumps again after the wait of Android before the first repeat of a key,
     * as over the video: a press let go before it jumps once.
     */
    @Test public void theCardLaidRepeatsAfterTheWaitOfAndroid() throws Exception {
        String window = source("MusicCardWindow");
        assertTrue(window.contains(
                "() -> !music.takesPlayPause(), orders, log, ViewConfiguration.getKeyRepeatTimeout(), "
                + "android.os.SystemClock::uptimeMillis);"));
    }

    /**
     * The orders of the card are those of the keys of today: the play/pause of the music, the
     * media session of a clip, the device awake as a key of its remote comes; and the app
     * opened as its icon opens it.
     */
    @Test public void theOrdersOfTheCardAreThoseOfTheKeys() throws Exception {
        String cards = source("SessionCards");
        assertTrue(cards.contains("context.startActivity(CardTouch.launch(context));"));
        assertTrue(cards.contains("music.onViewerKey(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE);"));
        assertFalse(cards.contains("music.onViewerJump("));
        assertTrue(cards.contains("@Override public void musicMove(boolean forward, int repeats) "
                + "{ music.barAim().side(forward, repeats, uptimeMs.getAsLong(), false); }"));
        assertTrue(cards.contains("music.barAim().up(forward, repeats, uptimeMs.getAsLong(), false);"));
        assertTrue(cards.contains("music.barAim().endGesture();"));
        assertTrue(cards.contains("media.onSessionOrder(order, true);"));
        assertTrue(cards.contains("@Override public void hide() { music.onViewerHidTheCard(); }"));
    }
}
