package tv.mooncast.receiver.music;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.view.KeyEvent;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.music.CardRemote.Act;
import tv.mooncast.receiver.music.CardRemote.Answer;
import tv.mooncast.receiver.music.CardRemote.Stop;
import tv.mooncast.receiver.media.ViewerKeys;

/**
 * The card of the music laid over the other apps, holding the remote: its three stops and
 * what each key does on each of them, one line of the table of {@link CardRemote} per test.
 */
public class CardRemoteTest {
    private static final int UP = KeyEvent.KEYCODE_DPAD_UP;
    private static final int DOWN = KeyEvent.KEYCODE_DPAD_DOWN;
    private static final int LEFT = KeyEvent.KEYCODE_DPAD_LEFT;
    private static final int RIGHT = KeyEvent.KEYCODE_DPAD_RIGHT;
    private static final int OK = KeyEvent.KEYCODE_DPAD_CENTER;
    private static final int ENTER = KeyEvent.KEYCODE_ENTER;
    private static final int BACK = KeyEvent.KEYCODE_BACK;
    private static final int HOME = KeyEvent.KEYCODE_HOME;
    /** Wait before the first repeat of a held key. */
    private static final long FIRST_REPEAT_MS = 400;

    /** Where the card drew its mark each time it changed: a stop, or null for none. */
    private final List<Stop> marks = new ArrayList<>();
    private long now = 1_000;
    /** What the card asked to be done later, after how long, and when it is due. */
    private final List<Runnable> later = new ArrayList<>();
    private final List<Long> delays = new ArrayList<>();
    private final List<Long> dues = new ArrayList<>();
    /** The jumps the card made by itself, a side held down, with when. */
    private final List<String> jumped = new ArrayList<>();
    private final CardRemote remote = new CardRemote(marks::add, (task, delayMs) -> {
        later.add(task);
        delays.add(delayMs);
        dues.add(now + delayMs);
    }, jump -> jumped.add(jump + " at " + now), FIRST_REPEAT_MS);
    /** How many of {@link #later} {@link #runTo} ran, in the order they are due. */
    private final java.util.Set<Integer> ran = new java.util.HashSet<>();

    /** Lets the time run to {@code until}, running what the card asked for and is due. */
    private void runTo(long until) {
        while (true) {
            int next = -1;
            for (int task = 0; task < later.size(); task++) {
                if (ran.contains(task) || dues.get(task) > until) continue;
                if (next < 0 || dues.get(task) < dues.get(next)) next = task;
            }
            if (next < 0) break;
            ran.add(next);
            now = Math.max(now, dues.get(next));
            later.get(next).run();
        }
        now = Math.max(now, until);
    }

    /** A key pressed once and let go, for a music: what its press answered. */
    private Answer press(int code) {
        return press(code, false);
    }

    private Answer press(int code, boolean clip) {
        now += 300;
        Answer pressed = remote.key(code, true, 0, now, clip);
        Answer released = remote.key(code, false, 0, now + 50, clip);
        Act release = !clip && pressed.kept && code == LEFT ? Act.BACK_UP
                : !clip && pressed.kept && code == RIGHT ? Act.ON_UP : Act.NONE;
        assertEquals(release, released.act);
        assertEquals(pressed.kept, released.kept);
        return pressed;
    }

    /** The card holds the remote anew, on the stop {@code at}. */
    private void heldOn(Stop at) {
        remote.release();
        remote.take();
        for (int moves = 0; moves < at.ordinal(); moves++) press(DOWN);
        assertEquals(at, remote.at());
        marks.clear();
    }

    @Test public void untakenTheCardHoldsNothingAndEveryKeyPasses() {
        assertFalse(remote.holds());
        assertNull(remote.at());
        for (int code : new int[] {UP, DOWN, LEFT, RIGHT, OK, ENTER, BACK, HOME}) {
            Answer passed = press(code);
            assertFalse(passed.kept);
            assertEquals(Act.NONE, passed.act);
        }
        assertTrue(marks.isEmpty());
    }

    @Test public void takenTheCardHoldsTheRemoteOnItsFrame() {
        remote.take();
        assertTrue(remote.holds());
        assertEquals(Stop.FRAME, remote.at());
        assertEquals(List.of(Stop.FRAME), marks);
    }

    @Test public void downOnTheFrameGoesToTheBar() {
        heldOn(Stop.FRAME);
        Answer down = press(DOWN);
        assertTrue(down.kept);
        assertEquals(Act.NONE, down.act);
        assertEquals(Stop.BAR, remote.at());
        assertEquals(List.of(Stop.BAR), marks);
    }

    @Test public void downOnTheBarGoesToTheButton() {
        heldOn(Stop.BAR);
        assertTrue(press(DOWN).kept);
        assertEquals(Stop.BUTTON, remote.at());
    }

    @Test public void aMirroredBarKeepsTheDirectionOfThePressThroughRepeatAndRelease() {
        heldOn(Stop.BAR);
        assertEquals(Act.JUMP_ON, remote.key(LEFT, true, 0, now, false, true).act);
        runTo(now + FIRST_REPEAT_MS);
        assertEquals(List.of("JUMP_ON at " + now), jumped);
        assertEquals(Act.ON_UP, remote.key(LEFT, false, 0, now + 1, false, false).act);
        assertEquals(Act.JUMP_ON, press(RIGHT).act);
        assertEquals(Act.JUMP_BACK, remote.key(RIGHT, true, 0, now, false, true).act);
        assertEquals(Act.BACK_UP, remote.key(RIGHT, false, 0, now + 1, false, true).act);
        assertTrue(press(DOWN).kept);
        assertEquals(Act.PLAY_PAUSE, press(OK).act);
    }

    @Test public void downOnTheButtonDoesNothing() {
        heldOn(Stop.BUTTON);
        Answer down = press(DOWN);
        assertTrue(down.kept);
        assertEquals(Act.NONE, down.act);
        assertEquals(Stop.BUTTON, remote.at());
        assertTrue(marks.isEmpty());
    }

    @Test public void upOnTheFrameGivesTheRemoteBackToTheLauncher() {
        heldOn(Stop.FRAME);
        Answer up = press(UP);
        assertTrue(up.kept);
        assertEquals(Act.RELEASED, up.act);
        assertFalse(remote.holds());
        assertNull(remote.at());
        assertEquals(java.util.Collections.singletonList((Stop) null), marks);
    }

    @Test public void upOnTheBarGoesToTheFrame() {
        heldOn(Stop.BAR);
        assertTrue(press(UP).kept);
        assertEquals(Stop.FRAME, remote.at());
    }

    @Test public void upOnTheButtonGoesToTheBar() {
        heldOn(Stop.BUTTON);
        assertTrue(press(UP).kept);
        assertEquals(Stop.BAR, remote.at());
    }

    /**
     * Back gives the remote back as it goes down, and hides the card as it is let go: the owner went down to the card "puis
     * cliquer sur <- pour cacher". Both are kept: the launcher hears neither.
     */
    @Test public void backOnAnyStopGivesTheRemoteBackAndHidesAsItIsLetGo() {
        for (Stop at : Stop.values()) {
            heldOn(at);
            now += 300;
            Answer back = remote.key(BACK, true, 0, now, false);
            assertTrue(at.name(), back.kept);
            assertEquals(at.name(), Act.RELEASED, back.act);
            assertFalse(remote.holds());
            Answer letGo = remote.key(BACK, false, 0, now + 50, false);
            assertTrue(at.name(), letGo.kept);
            assertEquals(at.name(), Act.HIDE, letGo.act);
        }
    }

    /** Held down, Back hides once, as it is let go; its repeats are kept and do nothing. */
    @Test public void backHeldDownHidesOnceAsItIsLetGo() {
        heldOn(Stop.FRAME);
        assertEquals(Act.RELEASED, remote.key(BACK, true, 0, 2_000, false).act);
        for (int repeat = 1; repeat <= 10; repeat++) {
            Answer again = remote.key(BACK, true, repeat, 2_400 + 50 * repeat, false);
            assertTrue(again.kept);
            assertEquals(Act.NONE, again.act);
        }
        assertEquals(Act.HIDE, remote.key(BACK, false, 0, 4_000, false).act);
        assertEquals(Act.NONE, remote.key(BACK, false, 0, 4_100, false).act);
    }

    /** Another key pressed before Back is let go: the viewer did something else, nothing hides. */
    @Test public void anotherKeyBeforeBackIsLetGoHidesNothing() {
        for (int code : new int[] {DOWN, UP, OK, HOME, KeyEvent.KEYCODE_VOLUME_UP}) {
            heldOn(Stop.BAR);
            remote.key(BACK, true, 0, 2_000, false);
            remote.key(code, true, 0, 2_100, false);
            Answer letGo = remote.key(BACK, false, 0, 2_200, false);
            assertTrue(code + "", letGo.kept);
            assertEquals(code + "", Act.NONE, letGo.act);
            remote.key(code, false, 0, 2_300, false);
        }
    }

    /** A press of Back whose release never came: the next Back pressed hides nothing. */
    @Test public void aBackPressedAgainWithoutItsReleaseHidesNothing() {
        heldOn(Stop.FRAME);
        remote.key(BACK, true, 0, 2_000, false);
        assertFalse(remote.key(BACK, true, 0, 3_000, false).kept);
        assertEquals(Act.NONE, remote.key(BACK, false, 0, 3_050, false).act);
    }

    /** The card taken away before Back is let go (a code came, the music ended): nothing hides. */
    @Test public void theCardTakenAwayBeforeBackIsLetGoHidesNothing() {
        heldOn(Stop.FRAME);
        remote.key(BACK, true, 0, 2_000, false);
        remote.stop();
        assertEquals(Act.NONE, remote.key(BACK, false, 0, 2_100, false).act);
    }

    /** The release of a Back pressed before the card took the remote is the launcher's. */
    @Test public void theReleaseOfABackPressedBeforeTheTakingPassesAndHidesNothing() {
        remote.take();
        Answer letGo = remote.key(BACK, false, 0, 2_000, false);
        assertFalse(letGo.kept);
        assertEquals(Act.NONE, letGo.act);
        assertTrue(remote.holds());
    }

    /** Up from the frame, Home and the twenty seconds give the remote back and hide nothing. */
    @Test public void upOnTheFrameHomeAndTheTwentySecondsNeverHide() {
        heldOn(Stop.FRAME);
        assertEquals(Act.RELEASED, remote.key(UP, true, 0, 2_000, false).act);
        assertEquals(Act.NONE, remote.key(UP, false, 0, 2_050, false).act);
        heldOn(Stop.FRAME);
        assertEquals(Act.RELEASED, remote.key(HOME, true, 0, 3_000, false).act);
        assertEquals(Act.NONE, remote.key(HOME, false, 0, 3_050, false).act);
        heldOn(Stop.FRAME);
        runTo(now + CardRemote.IDLE_MS);
        assertFalse(remote.holds());
        assertEquals(Act.NONE, remote.key(BACK, false, 0, now + 50, false).act);
    }

    /**
     * Back on the card of a clip heard alone gives the remote back and hides nothing: that
     * card is not hidden until MoonCast opened again brings the video back to its screen.
     */
    @Test public void backOnTheCardOfAClipHidesNothing() {
        heldOn(Stop.BAR);
        assertEquals(Act.RELEASED, remote.key(BACK, true, 0, 2_000, true).act);
        Answer letGo = remote.key(BACK, false, 0, 2_050, true);
        assertTrue(letGo.kept);
        assertEquals(Act.NONE, letGo.act);
    }

    /** Home gives the remote back and goes on to the system: the launcher comes up. */
    @Test public void homeOnAnyStopGivesTheRemoteBackAndPasses() {
        for (Stop at : Stop.values()) {
            heldOn(at);
            now += 300;
            Answer home = remote.key(HOME, true, 0, now, false);
            assertFalse(at.name(), home.kept);
            assertEquals(at.name(), Act.RELEASED, home.act);
            assertFalse(remote.holds());
            assertFalse(remote.key(HOME, false, 0, now + 50, false).kept);
        }
    }

    /** The volume, the media keys and any other key are the system's, as they are today. */
    @Test public void theVolumeTheMediaKeysAndAnyOtherKeyPass() {
        for (Stop at : Stop.values()) {
            heldOn(at);
            for (int code : new int[] {KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN,
                KeyEvent.KEYCODE_VOLUME_MUTE, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
                KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE,
                KeyEvent.KEYCODE_MEDIA_FAST_FORWARD, KeyEvent.KEYCODE_MENU,
                KeyEvent.KEYCODE_SEARCH, KeyEvent.KEYCODE_A}) {
                Answer passed = press(code);
                assertFalse(at + " " + code, passed.kept);
                assertEquals(Act.NONE, passed.act);
            }
            assertTrue(remote.holds());
            assertEquals(at, remote.at());
        }
    }

    @Test public void aDuplicateMediaKeyOnTheBarOrButtonIsKeptThroughRelease() {
        int playPause = KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE;
        int play = KeyEvent.KEYCODE_MEDIA_PLAY;
        for (Stop stop : List.of(Stop.BAR, Stop.BUTTON)) {
            for (boolean clip : new boolean[] {false, true}) {
                for (int media : new int[] {playPause, play}) {
                    heldOn(stop);
                    assertEquals(stop == Stop.BUTTON ? Act.PLAY_PAUSE : Act.NONE,
                            press(OK, clip).act);
                    boolean kept = !clip || media == playPause;
                    assertMediaKey(media, true, 0, 121, clip, kept);
                    assertMediaKey(media, true, 1, 421, clip, kept);
                    assertMediaKey(media, false, 0, 471, clip, kept);
                    assertMediaKey(media, true, 0, 621, clip, false);
                    assertMediaKey(media, false, 0, 671, clip, false);
                    now += 671;
                }
            }
        }
    }

    private void assertMediaKey(int code, boolean down, int repeats, long offset, boolean clip,
            boolean kept) {
        Answer answer = remote.key(code, down, repeats, now + offset, clip);
        assertEquals("Media key at OK + " + offset + " ms", kept, answer.kept);
        assertEquals(Act.NONE, answer.act);
    }

    /** A key of the table held down repeats: all of it is kept, and it moves once. */
    @Test public void aKeyHeldDownMovesOnceAndIsKeptToItsRelease() {
        heldOn(Stop.FRAME);
        assertTrue(remote.key(DOWN, true, 0, 2_000, false).kept);
        for (int repeat = 1; repeat <= 10; repeat++) {
            assertTrue(remote.key(DOWN, true, repeat, 2_400 + 50 * repeat, false).kept);
        }
        assertTrue(remote.key(DOWN, false, 0, 3_000, false).kept);
        assertEquals(Stop.BAR, remote.at());
    }

    /**
     * The release of the key that gives the remote back is kept too, with its repeats: the
     * launcher never hears half a key.
     */
    @Test public void theReleaseOfTheKeyThatGivesTheRemoteBackIsKept() {
        for (int code : new int[] {UP, BACK}) {
            heldOn(Stop.FRAME);
            assertEquals(Act.RELEASED, remote.key(code, true, 0, 2_000, false).act);
            assertFalse(remote.holds());
            assertTrue(remote.key(code, true, 1, 2_500, false).kept);
            assertTrue(remote.key(code, false, 0, 2_600, false).kept);
            // The next press of that key is the launcher's again.
            assertFalse(remote.key(code, true, 0, 3_000, false).kept);
            assertFalse(remote.key(code, false, 0, 3_050, false).kept);
        }
    }

    /**
     * A press whose release was lost (the remote given back otherwise in between) does not
     * keep the next press of that key from the launcher.
     */
    @Test public void aReleaseThatNeverCameKeepsNothingAfterIt() {
        heldOn(Stop.BAR);
        assertTrue(remote.key(UP, true, 0, 2_000, false).kept);
        remote.release();
        assertFalse(remote.key(UP, true, 0, 3_000, false).kept);
    }

    /** The release of a key whose press went to the launcher before the card took it passes. */
    @Test public void theReleaseOfAKeyPressedBeforeTheTakingPasses() {
        remote.take();
        assertFalse(remote.key(DOWN, false, 0, 2_000, false).kept);
        assertEquals(Stop.FRAME, remote.at());
    }

    /** OK or Enter on the frame opens the screen of the music, which takes the remote. */
    @Test public void okOnTheFrameOpensTheScreenAndGivesTheRemoteBack() {
        for (int code : new int[] {OK, ENTER}) {
            for (boolean clip : new boolean[] {false, true}) {
                heldOn(Stop.FRAME);
                Answer ok = press(code, clip);
                assertTrue(ok.kept);
                assertEquals(Act.OPEN, ok.act);
                assertFalse(remote.holds());
            }
        }
    }

    /** The bar commands nothing with OK. */
    @Test public void okOnTheBarDoesNothing() {
        for (int code : new int[] {OK, ENTER}) {
            for (boolean clip : new boolean[] {false, true}) {
                heldOn(Stop.BAR);
                Answer ok = press(code, clip);
                assertTrue(ok.kept);
                assertEquals(Act.NONE, ok.act);
                assertEquals(Stop.BAR, remote.at());
            }
        }
    }

    /**
     * OK or Enter on the button requests play/pause for the music sender or local clip.
     * The card keeps the remote.
     */
    @Test public void okOnTheButtonIsPlayPause() {
        for (int code : new int[] {OK, ENTER}) {
            for (boolean clip : new boolean[] {false, true}) {
                heldOn(Stop.BUTTON);
                Answer ok = press(code, clip);
                assertTrue(ok.kept);
                assertEquals(Act.PLAY_PAUSE, ok.act);
                assertEquals(Stop.BUTTON, remote.at());
            }
        }
    }

    /** OK held down on the button requests play/pause once. */
    @Test public void okHeldDownOnTheButtonActsOnce() {
        heldOn(Stop.BUTTON);
        assertEquals(Act.PLAY_PAUSE, remote.key(OK, true, 0, 2_000, false).act);
        for (int repeat = 1; repeat <= 5; repeat++) {
            Answer again = remote.key(OK, true, repeat, 2_400 + 50 * repeat, false);
            assertTrue(again.kept);
            assertEquals(Act.NONE, again.act);
        }
        assertTrue(remote.key(OK, false, 0, 3_000, false).kept);
    }

    /** The bar of a music moves back and on, as that of a clip: its sender is asked. */
    @Test public void leftAndRightOnTheBarOfAMusicMoveIt() {
        heldOn(Stop.BAR);
        Answer left = press(LEFT, false);
        assertTrue(left.kept);
        assertEquals(Act.JUMP_BACK, left.act);
        Answer right = press(RIGHT, false);
        assertTrue(right.kept);
        assertEquals(Act.JUMP_ON, right.act);
        assertEquals(Stop.BAR, remote.at());
    }

    @Test public void aMusicSideReleaseIsReportedOnceWithNoExtraJump() {
        heldOn(Stop.BAR);
        remote.key(RIGHT, true, 0, 2_000, false);
        Answer up = remote.key(RIGHT, false, 3, 2_900, false);
        assertTrue(up.kept);
        assertEquals(Act.ON_UP, up.act);
        assertFalse(remote.key(RIGHT, false, 3, 2_950, false).kept);
        runTo(4_000);
        assertTrue(jumped.isEmpty());
        remote.key(LEFT, true, 0, 4_100, false);
        assertEquals(Act.BACK_UP, remote.key(LEFT, false, 0, 4_150, false).act);
    }

    /** The bar of a clip heard alone jumps 10 s back and on: MoonCast plays it. */
    @Test public void leftAndRightOnTheBarOfAClipJump() {
        heldOn(Stop.BAR);
        Answer left = press(LEFT, true);
        assertTrue(left.kept);
        assertEquals(Act.JUMP_BACK, left.act);
        Answer right = press(RIGHT, true);
        assertTrue(right.kept);
        assertEquals(Act.JUMP_ON, right.act);
        assertEquals(Stop.BAR, remote.at());
    }

    /**
     * Held down on the bar of a clip, a side jumps as over the video: at its press, again
     * once Android's wait before the first repeat is over, then once every 200 ms. The
     * service hears only the press and release for a key it consumes. The card repeats it itself.
     */
    @Test public void aSideHeldDownOnTheBarOfAClipJumpsAfterTheWaitThenEvery200Ms() {
        heldOn(Stop.BAR);
        runTo(2_000);
        Answer pressed = remote.key(RIGHT, true, 0, 2_000, true);
        assertEquals(Act.JUMP_ON, pressed.act);
        assertTrue(pressed.kept);
        runTo(3_500);
        assertEquals(List.of("JUMP_ON at 2400", "JUMP_ON at 2600", "JUMP_ON at 2800",
                "JUMP_ON at 3000", "JUMP_ON at 3200", "JUMP_ON at 3400"), jumped);
        assertTrue(remote.key(RIGHT, false, 0, 3_500, true).kept);
        runTo(5_000);
        assertEquals(6, jumped.size());
        assertTrue(remote.holds());
        assertEquals(200, ViewerKeys.HELD_JUMP_EVERY_MS);
    }

    /** Held down on the bar of a music, a side repeats as on that of a clip. */
    @Test public void aSideHeldDownOnTheBarOfAMusicRepeatsAsOnAClip() {
        heldOn(Stop.BAR);
        runTo(2_000);
        Answer pressed = remote.key(LEFT, true, 0, 2_000, false);
        assertEquals(Act.JUMP_BACK, pressed.act);
        assertTrue(pressed.kept);
        runTo(2_900);
        assertEquals(List.of("JUMP_BACK at 2400", "JUMP_BACK at 2600", "JUMP_BACK at 2800"),
                jumped);
        assertTrue(remote.key(LEFT, false, 0, 2_900, false).kept);
        runTo(5_000);
        assertEquals(3, jumped.size());
        assertTrue(remote.holds());
    }

    /**
     * A press of 200 ms or more let go before Android's wait jumps once, as over the video.
     */
    @Test public void aPressLetGoBeforeTheWaitOnTheBarOfAClipJumpsOnce() {
        for (long heldMs : new long[] {200, 300, FIRST_REPEAT_MS - 1}) {
            jumped.clear();
            heldOn(Stop.BAR);
            long at = now + 300;
            runTo(at);
            assertEquals(Act.JUMP_ON, remote.key(RIGHT, true, 0, at, true).act);
            runTo(at + heldMs);
            assertTrue(remote.key(RIGHT, false, 0, at + heldMs, true).kept);
            runTo(at + 2_000);
            assertTrue(heldMs + " ms: " + jumped, jumped.isEmpty());
        }
    }

    /**
     * Left held down jumps back the same way; a repeat that comes anyway, Android's first
     * among them, adds nothing.
     */
    @Test public void aRepeatThatComesAnywayAddsNoJump() {
        heldOn(Stop.BAR);
        runTo(2_000);
        assertEquals(Act.JUMP_BACK, remote.key(LEFT, true, 0, 2_000, true).act);
        runTo(2_400);
        Answer repeat = remote.key(LEFT, true, 1, 2_400, true);
        assertTrue(repeat.kept);
        assertEquals(Act.NONE, repeat.act);
        runTo(2_650);
        assertEquals(List.of("JUMP_BACK at 2400", "JUMP_BACK at 2600"), jumped);
    }

    /**
     * A side held down stops jumping as another key goes down, as the card leaves the bar or
     * gives the remote back, and as it is taken away.
     */
    @Test public void aSideHeldDownStopsWithTheHold() {
        heldOn(Stop.BAR);
        runTo(2_000);
        remote.key(RIGHT, true, 0, 2_000, true);
        runTo(2_450);
        remote.key(KeyEvent.KEYCODE_VOLUME_UP, true, 0, 2_450, true);
        runTo(3_000);
        assertEquals(List.of("JUMP_ON at 2400"), jumped);
        remote.key(RIGHT, false, 0, 3_000, true);

        for (Runnable end : new Runnable[] {
                () -> remote.key(UP, true, 0, now, true), remote::release, remote::stop}) {
            jumped.clear();
            heldOn(Stop.BAR);
            remote.key(RIGHT, true, 0, now, true);
            runTo(now + FIRST_REPEAT_MS + 50);
            end.run();
            runTo(now + 1_000);
            assertEquals(1, jumped.size());
            remote.key(RIGHT, false, 0, now, true);
        }
    }

    /** A side held down outside the bar never jumps. */
    @Test public void aSideHeldDownElsewhereNeverJumps() {
        heldOn(Stop.FRAME);
        runTo(2_000);
        assertEquals(Act.NONE, remote.key(RIGHT, true, 0, 2_000, false).act);
        runTo(3_000);
        remote.key(RIGHT, false, 0, 3_000, false);
        heldOn(Stop.BUTTON);
        remote.key(LEFT, true, 0, 3_100, true);
        runTo(4_000);
        assertTrue(jumped.isEmpty());
    }

    /** The jumps of a side held down count as keys: the twenty seconds start again. */
    @Test public void aSideHeldDownKeepsTheRemote() {
        heldOn(Stop.BAR);
        runTo(2_000);
        remote.key(RIGHT, true, 0, 2_000, true);
        runTo(2_000 + CardRemote.IDLE_MS + 1_000);
        assertTrue(remote.holds());
        remote.key(RIGHT, false, 0, now, true);
        runTo(now + CardRemote.IDLE_MS + 1_000);
        assertFalse(remote.holds());
    }

    @Test public void leftAndRightOnTheFrameAndTheButtonDoNothing() {
        for (Stop at : new Stop[] {Stop.FRAME, Stop.BUTTON}) {
            for (boolean clip : new boolean[] {false, true}) {
                heldOn(at);
                for (int code : new int[] {LEFT, RIGHT}) {
                    Answer side = press(code, clip);
                    assertTrue(side.kept);
                    assertEquals(Act.NONE, side.act);
                    assertEquals(at, remote.at());
                }
            }
        }
    }

    @Test public void givenBackTheCardDrawsNoMark() {
        heldOn(Stop.BUTTON);
        remote.release();
        assertFalse(remote.holds());
        assertEquals(java.util.Collections.singletonList((Stop) null), marks);
        remote.release();
        assertEquals(1, marks.size());
    }

    @Test public void takenAgainTheCardStartsOnItsFrame() {
        heldOn(Stop.BUTTON);
        remote.release();
        remote.take();
        assertEquals(Stop.FRAME, remote.at());
    }

    /** Twenty seconds without a key, the card gives the remote back by itself. */
    @Test public void twentySecondsWithoutAKeyGiveTheRemoteBack() {
        heldOn(Stop.BAR);
        later.get(later.size() - 1).run();
        assertFalse(remote.holds());
        assertEquals(java.util.Collections.singletonList((Stop) null), marks);
        assertEquals(Long.valueOf(20_000), delays.get(delays.size() - 1));
        assertEquals(20_000, CardRemote.IDLE_MS);
    }

    /** Each key, of the table or not, starts the twenty seconds again. */
    @Test public void eachKeyStartsTheTwentySecondsAgain() {
        heldOn(Stop.FRAME);
        for (int code : new int[] {DOWN, KeyEvent.KEYCODE_VOLUME_UP}) {
            int before = later.size();
            press(code);
            assertTrue(later.size() > before);
            for (int task = 0; task < later.size() - 1; task++) later.get(task).run();
            assertTrue(remote.holds());
        }
        later.get(later.size() - 1).run();
        assertFalse(remote.holds());
    }

    /** The twenty seconds of an earlier hold never end a later one. */
    @Test public void theTimeOfAnEarlierHoldNeverEndsALaterOne() {
        remote.take();
        Runnable first = later.get(later.size() - 1);
        remote.release();
        remote.take();
        first.run();
        assertTrue(remote.holds());
    }

    /**
     * The card taken away (one card at a time, the music over, MoonCast opened) gives the
     * remote back, and is never given it again.
     */
    @Test public void theCardTakenAwayGivesTheRemoteBackForGood() {
        heldOn(Stop.BUTTON);
        remote.stop();
        assertFalse(remote.holds());
        assertEquals(java.util.Collections.singletonList((Stop) null), marks);
        remote.take();
        assertFalse(remote.holds());
        assertFalse(press(DOWN).kept);
    }
}
