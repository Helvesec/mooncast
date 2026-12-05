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
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.media.FailureCause;

/**
 * The card that says why a video failed: when it is asked for, what it says, how long it
 * stays, and that the screen that comes back under it, the mirror of a session or its music,
 * leaves it in front. The timer is driven by hand.
 */
public class FailureBoardTest {
    /** A task due at a time of the hand clock. */
    private static final class Due {
        final long at;
        final Runnable task;

        Due(long at, Runnable task) {
            this.at = at;
            this.task = task;
        }
    }

    private final List<Due> timers = new ArrayList<>();
    private long now;
    private boolean interactive = true;
    /** What the host was asked, in order. */
    private final List<String> did = new ArrayList<>();
    /** What the host was told of the card saying why, in order. */
    private final List<Boolean> told = new ArrayList<>();
    private final FailureBoard board = new FailureBoard(new FailureBoard.Host() {
        @Override public void openCard() { did.add("card asked"); }

        @Override public boolean mayReopen() { return interactive; }

        @Override public void onSays(boolean says) { told.add(says); }

        @Override public void after(long delayMs, Runnable task) {
            timers.add(new Due(now + delayMs, task));
        }

        @Override public void cancel(Runnable task) {
            timers.removeIf(due -> due.task == task);
        }
    });

    private static final class Card implements FailureBoard.Screen {
        final List<FailureCause> said = new ArrayList<>();
        boolean over;

        @Override public void onFailure(FailureCause cause) { said.add(cause); }

        @Override public void onFailureOver() { over = true; }
    }

    private void pass(long ms) {
        long until = now + ms;
        while (true) {
            Due next = null;
            for (Due due : timers) {
                if (due.at <= until && (next == null || due.at < next.at)) next = due;
            }
            if (next == null) break;
            timers.remove(next);
            now = next.at;
            next.task.run();
        }
        now = until;
    }

    @Test public void aFailureAsksForItsCardWhichSaysWhyForEightSeconds() {
        board.say(FailureCause.REFUSED);
        assertEquals(List.of("card asked"), did);
        assertTrue(board.says());

        Card card = new Card();
        assertTrue(board.attach(card));
        assertEquals(List.of(FailureCause.REFUSED), card.said);
        pass(FailureBoard.SAID_MS - 1);
        assertFalse(card.over);
        pass(1);
        assertTrue(card.over);
        assertFalse(board.says());
    }

    /**
     * Eight seconds, written here as the study writes them ("un échec reste 8 s"), not read
     * from the board: the time the board keeps is what is tested.
     */
    @Test public void theCardStaysEightSecondsNeitherLessNorMore() {
        board.say(FailureCause.UNREACHABLE);
        Card card = new Card();
        board.attach(card);
        pass(7_999);
        assertFalse("still up a moment before eight seconds", card.over);
        assertTrue(board.says());
        pass(1);
        assertTrue("gone at eight seconds", card.over);
        assertFalse(board.says());
    }

    /** A card takes a moment to open: its words are read from the moment it is seen. */
    @Test public void aCardThatComesLateSaysWhyForTheWholeTime() {
        board.say(FailureCause.UNSUPPORTED);
        pass(700);
        Card card = new Card();
        assertTrue(board.attach(card));
        pass(FailureBoard.SAID_MS - 1);
        assertFalse(card.over);
        pass(1);
        assertTrue(card.over);
    }

    /** The card that never opens, for want of the permission: the words wait for nobody. */
    @Test public void withoutACardTheWordsAreOverOnceTheirTimeHasPassed() {
        board.say(FailureCause.UNSUPPORTED);
        pass(FailureBoard.SAID_MS);
        assertFalse(board.says());
        assertFalse("a card that comes then has nothing to say", board.attach(new Card()));
    }

    @Test public void aSecondFailureIsSaidOnTheSameCardForItsOwnTime() {
        board.say(FailureCause.NOT_FOUND);
        Card card = new Card();
        board.attach(card);
        pass(FailureBoard.SAID_MS - 1_000);
        board.say(FailureCause.PROTECTED);
        assertEquals("no second card", List.of("card asked"), did);
        assertEquals(List.of(FailureCause.NOT_FOUND, FailureCause.PROTECTED), card.said);
        pass(FailureBoard.SAID_MS - 1);
        assertFalse(card.over);
        pass(1);
        assertTrue(card.over);
    }

    /** Asked for once: a second failure before the card is up asks for no other. */
    @Test public void aCardOnItsWayIsAskedForOnce() {
        board.say(FailureCause.NOT_FOUND);
        board.say(FailureCause.UNREACHABLE);
        assertEquals(List.of("card asked"), did);
        Card card = new Card();
        board.attach(card);
        assertEquals(List.of(FailureCause.UNREACHABLE), card.said);
    }

    /** What is shown next, a video, a photo, a stop of its sender, takes the card away. */
    @Test public void whatComesNextTakesTheCardAwayAtOnce() {
        board.say(FailureCause.NOT_FOUND);
        Card card = new Card();
        board.attach(card);
        board.over();
        assertTrue(card.over);
        assertFalse(board.says());
        assertTrue("its time ends nothing more", timers.isEmpty());
    }

    @Test public void theViewerWhoClosesTheCardEndsItsWords() {
        board.say(FailureCause.NOT_FOUND);
        Card card = new Card();
        board.attach(card);
        board.detach(card);
        assertFalse(board.says());
        assertTrue(timers.isEmpty());
        assertFalse("not told by the board what it did itself", card.over);
        // The next failure asks for a card of its own.
        board.say(FailureCause.OTHER);
        assertEquals(List.of("card asked", "card asked"), did);
    }

    @Test public void aCardLetGoAlreadyIsNotDetached() {
        board.say(FailureCause.NOT_FOUND);
        Card first = new Card();
        board.attach(first);
        board.over();
        board.say(FailureCause.OTHER);
        Card second = new Card();
        board.attach(second);
        board.detach(first);
        assertTrue(board.says());
    }

    /**
     * Home on the card: it went behind the launcher, and the board held it for up until its
     * eight seconds were over, the card of the music with it, and nothing was on screen
     * while the music played. A viewer who goes elsewhere ends its words, as one who closes it.
     */
    @Test public void theViewerWhoLeavesTheCardForElsewhereEndsItsWords() {
        board.say(FailureCause.NOT_FOUND);
        Card card = new Card();
        board.attach(card);

        assertTrue(board.hidden(card, true));

        assertFalse(board.says());
        assertEquals(List.of(true, false), told);
        assertTrue(timers.isEmpty());
        assertFalse("not told by the board what it did itself", card.over);
    }

    /**
     * A card hidden by anything but its viewer, a television that sleeps or a screen
     * brought in front for a moment before the card follows it, keeps its eight seconds.
     */
    @Test public void aCardHiddenWithoutItsViewerKeepsItsTime() {
        board.say(FailureCause.NOT_FOUND);
        Card card = new Card();
        board.attach(card);

        assertFalse(board.hidden(card, false));
        assertTrue(board.says());
        assertEquals(List.of(true), told);

        pass(FailureBoard.SAID_MS);
        assertTrue(card.over);
        assertEquals(List.of(true), told);
        board.detach(card);
        assertEquals(List.of(true, false), told);
    }

    /** A card the board let go already goes when its viewer left, and ends nothing more. */
    @Test public void aCardLetGoAlreadyThatIsLeftEndsNothingMore() {
        board.say(FailureCause.NOT_FOUND);
        Card first = new Card();
        board.attach(first);
        board.over();
        board.say(FailureCause.OTHER);
        board.attach(new Card());

        assertTrue(board.hidden(first, true));
        assertTrue(board.says());
    }

    /**
     * A video started just after a failure ends its words, and is refused on the spot: the
     * second failure asks for the card while the first goes, and the card that comes back
     * for it, the same screen, says it for its eight seconds.
     */
    @Test public void aFailureSaidWhileTheCardGoesIsSaidByTheCardThatComesBack() {
        Card card = new Card();
        board.say(FailureCause.REFUSED);
        assertTrue(board.attach(card));
        pass(3_000);
        board.over();
        assertTrue(card.over);
        board.say(FailureCause.UNREACHABLE);
        assertEquals("the card is asked for again", List.of("card asked", "card asked"), did);
        assertTrue(board.attach(card));
        assertEquals(List.of(FailureCause.REFUSED, FailureCause.UNREACHABLE), card.said);
        pass(FailureBoard.SAID_MS - 1);
        assertTrue(board.says());
        pass(1);
        assertFalse(board.says());
    }

    /**
     * The card hears what the system says of its viewer and asks the board when it is no
     * longer shown, as the screen of the music does: read from its source, as the system
     * alone calls it.
     */
    @Test public void theCardAsksTheBoardWhenItIsNoLongerShown() throws Exception {
        String card = new String(Files.readAllBytes(new File(
                "src/main/java/tv/mooncast/receiver/FailureCardActivity.java").toPath()),
                StandardCharsets.UTF_8).replaceAll("\\s+", " ");
        assertTrue(card.contains("@Override protected void onUserLeaveHint() {"
                + " super.onUserLeaveHint(); viewer.onLeaveHint(); }"));
        assertTrue(card.contains("@Override protected void onResume() { super.onResume();"
                + " viewer.onBeforeViewer(); }"));
        assertTrue(card.contains("@Override protected void onStop() {"
                + " boolean elsewhere = viewer.wentElsewhere();"
                + " boolean told = attached && service != null;"
                + " boolean gone = told ? service.failures().hidden(this, elsewhere) : elsewhere;"
                + " if (told && gone) service.music().onCardLeftForElsewhere();"
                + " if (gone && stage.close()) { attached = false; finish(); }"
                + " super.onStop(); }"));
    }

    /**
     * The host hears each time the board starts or stops saying why, however its words end:
     * the card of the music, which floats over every other screen, goes under the card of
     * the failure meanwhile and comes back after it. The board ends its words by itself at
     * eight seconds and when the viewer closes
     * the card: nobody else would tell.
     */
    @Test public void theHostHearsWhenTheWordsBeginAndWhenTheirTimeIsOver() {
        board.say(FailureCause.NOT_FOUND);
        assertEquals(List.of(true), told);
        Card card = new Card();
        board.attach(card);
        board.say(FailureCause.PROTECTED);
        assertEquals("a second failure on the card changes nothing", List.of(true), told);

        pass(FailureBoard.SAID_MS);
        assertEquals("the exit still covers the music", List.of(true), told);
        board.detach(card);

        assertEquals(List.of(true, false), told);
    }

    @Test public void theHostHearsWhenTheViewerClosesTheCard() {
        board.say(FailureCause.NOT_FOUND);
        Card card = new Card();
        board.attach(card);

        board.detach(card);

        assertEquals(List.of(true, false), told);
        board.detach(card);
        assertEquals("told once", List.of(true, false), told);
    }

    @Test public void theHostHearsWhenWhatComesNextTakesTheCardAway() {
        board.say(FailureCause.UNREACHABLE);

        board.over();
        board.over();

        assertEquals(List.of(true, false), told);
    }

    @Test public void theHostHearsBeforeTheCardIsAskedFor() {
        board.say(FailureCause.UNSUPPORTED);
        assertEquals(List.of(true), told);
        assertEquals(List.of("card asked"), did);
        board.over();

        board.say(FailureCause.UNSUPPORTED);

        assertEquals(List.of(true, false, true), told);
    }

    /** A screen brought in front while the card says why goes under it: the card follows. */
    @Test public void aScreenBroughtInFrontWhileTheCardSaysWhyGoesUnderIt() {
        board.under(() -> did.add("mirror screen asked"));
        assertEquals("nothing to keep in front", List.of("mirror screen asked"), did);

        board.say(FailureCause.NOT_FOUND);
        board.attach(new Card());
        did.clear();
        board.under(() -> did.add("mirror screen asked"));
        assertEquals(List.of("mirror screen asked", "card asked"), did);
    }

    @Test public void aRefusedScreenCannotBringTheFailureCardBack() {
        board.say(FailureCause.NOT_FOUND);
        did.clear();
        board.under(() -> false);
        assertTrue(board.says());
        assertEquals(List.of(), did);
    }

    @Test public void sleepDuringTheScreenRequestPreventsTheFailureCardFromFollowing() {
        board.say(FailureCause.NOT_FOUND);
        did.clear();
        board.under(() -> {
            did.add("music screen asked");
            interactive = false;
            return true;
        });
        assertTrue(board.says());
        assertEquals(List.of("music screen asked"), did);
        pass(FailureBoard.SAID_MS);
        assertFalse("the original deadline is unchanged", board.says());
    }

    // ---- The screen of the session under the video, with the card over it ----

    private final SessionScreen screens = new SessionScreen();
    /** As the service brings the screens of its session back, and says a failure. */
    private final ScreensUnderCard underCard = new ScreensUnderCard(board,
            (screen, name) -> did.add(name + " screen asked"));
    private final ScreenLoan loan = new ScreenLoan(new ScreenLoan.Host() {
        @Override public void hidePictures(boolean hidden) {
            did.add(hidden ? "pictures hidden" : "pictures shown");
        }

        @Override public void silenceSound(boolean silenced) {
            did.add(silenced ? "sound silenced" : "sound heard");
        }

        // As the service does: whatever comes back goes under the card that says why.
        @Override public void openMirrorScreen() {
            underCard.openMirror();
        }

        @Override public void lendMusicScreen() { did.add("music screen lent"); }

        // Through the music it lent, which opens its screen again: see NowPlaying.
        @Override public void returnMusicScreen() {
            underCard.openMusic();
        }

        @Override public void endCoveredSession() { did.add("session ended"); }

        @Override public boolean sessionOver() { return false; }
    }, screens, ReceiverLog.NONE);

    private static final class Mirror implements ReceiverService.Screen {
        @Override public void onPictureSize(int width, int height) {}

        @Override public void onSessionEnded() {}
    }

    /**
     * A video of the sender that mirrors fails. Its screen closes at once and the card says
     * why over what was under it: the mirror is back, its pictures shown and its sound heard,
     * as soon as the core gives the session back, under the card, which leaves after its
     * eight seconds and leaves the mirror in front.
     */
    @Test public void theMirrorUnderAVideoThatFailedComesBackUnderTheCard() {
        Mirror mirror = new Mirror();
        loan.onSessionChanged();
        screens.onSessionOpened();
        screens.onPictureSize(498, 1080);
        assertTrue(screens.attach(mirror));
        loan.onCovered(true, 1);
        loan.onMediaShowing(true);
        assertTrue(screens.staysUnder(mirror));
        did.clear();

        // What the media presenter does of a failure: its screen closes, the card is asked.
        loan.onMediaShowing(false);
        underCard.sayFailure(FailureCause.UNREACHABLE);
        Card card = new Card();
        board.attach(card);
        // The core heard of the failure as well, and gives the session back.
        loan.onUncovered(1);

        assertEquals(List.of("card asked", "sound heard", "pictures shown",
                "mirror screen asked", "card asked"), did);
        pass(FailureBoard.SAID_MS);
        assertTrue(card.over);
        did.clear();
        board.under(() -> did.add("mirror screen asked"));
        assertEquals("the card is gone for good", List.of("mirror screen asked"), did);
    }

    /** The same for the music of a phone whose track had a video, whichever end comes first. */
    @Test public void theMusicUnderAVideoThatFailedComesBackUnderTheCard() {
        loan.onSessionChanged();
        screens.onSessionOpened();
        loan.onCovered(true, 1);
        loan.onMediaShowing(true);
        did.clear();

        loan.onUncovered(1);
        loan.onMediaShowing(false);
        underCard.sayFailure(FailureCause.NOT_FOUND);

        assertEquals(List.of("sound heard", "pictures shown", "music screen asked",
                "card asked"), did);
        Card card = new Card();
        assertTrue(board.attach(card));
        pass(FailureBoard.SAID_MS);
        assertTrue(card.over);
        assertTrue("nothing else is due", timers.isEmpty());
    }
}
