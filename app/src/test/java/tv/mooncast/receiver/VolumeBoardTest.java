package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.Before;
import org.junit.Test;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.volume.VolumeFace;
import tv.mooncast.receiver.volume.VolumeNotice;
import tv.mooncast.receiver.volume.VolumeShown;

/** What the faces that draw the volume are told, and when; the rule has its own tests. */
public class VolumeBoardTest {
    private final FakeTimer timer = new FakeTimer();
    private final List<String> logged = new ArrayList<>();
    private final ReceiverLog log = new ReceiverLog() {
        @Override public void info(String message) { logged.add(message); }

        @Override public void warn(String message, Throwable cause) { logged.add(message); }
    };
    private final VolumeBoard board = new VolumeBoard(timer, timer::now, log);

    /** A session opened a minute ago: its opening is long over. */
    @Before public void openASession() {
        board.onSessionOpened();
        timer.pass(60_000);
    }

    @Test public void aFaceIsToldTheLevelThenNothingTwoSecondsAfterTheLastChange() {
        NotingFace face = new NotingFace();
        board.read(face);
        assertEquals(Collections.singletonList(null), face.told);

        board.onSessionVolume(-1.875, true, 0);
        assertEquals(Arrays.asList(null, VolumeShown.of(-1.875)), face.told);
        timer.pass(VolumeNotice.SHOWN_MS - 1);
        assertEquals(2, face.told.size());
        timer.pass(1);
        assertEquals(Arrays.asList(null, VolumeShown.of(-1.875), null), face.told);
        assertEquals(0, timer.waiting());
    }

    @Test public void aFaceThatComesWhileALevelShowsIsToldItAtOnce() {
        board.onSessionVolume(-15, true, 0);
        timer.pass(500);

        NotingFace face = new NotingFace();
        board.read(face);
        assertEquals(List.of(VolumeShown.of(-15)), face.told);
        timer.pass(VolumeNotice.SHOWN_MS);
        assertEquals(Arrays.asList(VolumeShown.of(-15), null), face.told);

        // And nothing once it went.
        NotingFace later = new NotingFace();
        board.read(later);
        assertEquals(Collections.singletonList(null), later.told);
    }

    @Test public void aFaceThatLeftIsToldNothingMore() {
        NotingFace face = new NotingFace();
        board.read(face);
        board.leave(face);

        board.onSessionVolume(-1.875, true, 0);
        timer.pass(VolumeNotice.SHOWN_MS);
        assertEquals(Collections.singletonList(null), face.told);
    }

    @Test public void eachFaceIsToldOncePerChange() {
        NotingFace one = new NotingFace();
        NotingFace twice = new NotingFace();
        board.read(one);
        board.read(twice);
        board.read(twice);
        one.told.clear();
        twice.told.clear();

        board.onSessionVolume(-1.875, true, 0);
        board.onSessionVolume(-3.75, true, 0);
        timer.pass(VolumeNotice.SHOWN_MS);
        List<VolumeShown> expected = Arrays.asList(VolumeShown.of(-1.875), VolumeShown.of(-3.75),
                null);
        assertEquals(expected, one.told);
        assertEquals(expected, twice.told);

        // A twice-read face that leaves once is gone.
        board.leave(twice);
        board.onSessionVolume(-5.625, true, 0);
        assertEquals(expected, twice.told);
    }

    @Test public void aNewChangePutsOffTheEnd() {
        NotingFace face = new NotingFace();
        board.read(face);
        board.onSessionVolume(-1.875, true, 0);
        timer.pass(1_500);
        board.onSessionVolume(-3.75, true, 0);
        assertEquals(1, timer.waiting());

        timer.pass(1_999);
        assertEquals(VolumeShown.of(-3.75), face.last());
        timer.pass(1);
        assertNull(face.last());
        assertEquals(0, timer.waiting());
    }

    /** A clock that runs ahead of the timer: the level goes at its own end, not before. */
    @Test public void aTimerThatComesEarlyLooksAgainAtTheEnd() {
        long[] lag = {0};
        FakeTimer early = new FakeTimer();
        VolumeBoard skewed = new VolumeBoard(early, () -> early.now() - lag[0], log);
        skewed.onSessionOpened();
        early.pass(60_000);
        NotingFace face = new NotingFace();
        skewed.read(face);

        skewed.onSessionVolume(-1.875, true, 0);
        lag[0] = 300;
        early.pass(VolumeNotice.SHOWN_MS);
        assertEquals(VolumeShown.of(-1.875), face.last());
        assertEquals(1, early.waiting());
        early.pass(300);
        assertNull(face.last());
        assertEquals(0, early.waiting());
    }

    @Test public void theCardOfACodeOrOfAFailureTakesTheLevelAway() {
        NotingFace face = new NotingFace();
        board.read(face);
        board.onSessionVolume(-1.875, true, 0);

        board.onOtherCard(true);
        assertNull(face.last());
        assertEquals(0, timer.waiting());
        board.onSessionVolume(-3.75, true, 0);
        assertNull(face.last());
        board.onOtherCard(false);
        assertNull(face.last());
        assertEquals(Arrays.asList(null, VolumeShown.of(-1.875), null), face.told);
    }

    @Test public void theEndOfTheSessionTakesTheLevelAway() {
        NotingFace face = new NotingFace();
        board.read(face);
        board.onSessionVolume(-1.875, true, 0);

        board.onSessionClosed();
        assertNull(face.last());
        assertEquals(0, timer.waiting());
        board.onSessionVolume(-3.75, true, 0);
        assertNull(face.last());
    }

    /** A sender that takes over from another, without an end in between, takes its level away. */
    @Test public void aSessionThatTakesOverTakesTheLevelAway() {
        NotingFace face = new NotingFace();
        board.read(face);
        board.onSessionVolume(-1.875, true, 0);

        board.onSessionOpened();
        assertEquals(Arrays.asList(null, VolumeShown.of(-1.875), null), face.told);
        assertEquals(0, timer.waiting());
    }

    /** Under a video of its own sender, the change is shown as that video follows it. */
    @Test public void aChangeNotHeardIsShownWhenItsVideoFollowsIt() {
        NotingFace face = new NotingFace();
        board.read(face);

        board.onSessionVolume(-1.875, false, 7);
        assertNull(face.last());
        board.onVideoVolume(7);
        assertEquals(VolumeShown.of(-1.875), face.last());

        // The volume said again to the next video that starts.
        timer.pass(VolumeNotice.SHOWN_MS);
        board.onVideoVolume(8);
        assertNull(face.last());
    }

    @Test public void eachLevelShownIsWrittenInTheLog() {
        board.onSessionVolume(-1.875, true, 0);
        board.onSessionVolume(-1.875, true, 0);
        board.onSessionVolume(-144, true, 0);
        board.onSessionVolume(-5, false, 3);

        assertEquals(List.of("Volume shown: 15 of 16", "Volume shown: silent"), logged);
    }

    /** The lowest step of the volume keys of an iPhone, then "muted": one and the same silence. */
    @Test public void theLowestStepIsSilentAndMutedAfterItIsNotShownAnew() {
        board.onSessionVolume(-28.125, true, 0);
        board.onSessionVolume(-30, true, 0);
        board.onSessionVolume(-144, true, 0);

        assertEquals(List.of("Volume shown: 1 of 16", "Volume shown: silent"), logged);
    }

    private static final class NotingFace implements VolumeFace {
        final List<VolumeShown> told = new ArrayList<>();

        @Override public void onVolume(VolumeShown shown) { told.add(shown); }

        VolumeShown last() {
            assertTrue("told nothing yet", !told.isEmpty());
            return told.get(told.size() - 1);
        }
    }

    /** Runs what is due as its time passes; the time is the clock of the board as well. */
    private static final class FakeTimer implements WhileInFront.Timer {
        private final List<Runnable> tasks = new ArrayList<>();
        private final List<Long> dueAt = new ArrayList<>();
        private long now;

        @Override public void after(long delayMs, Runnable task) {
            tasks.add(task);
            dueAt.add(now + delayMs);
        }

        @Override public void cancel(Runnable task) {
            for (int i = tasks.size() - 1; i >= 0; i--) {
                if (tasks.get(i) == task) {
                    tasks.remove(i);
                    dueAt.remove(i);
                }
            }
        }

        long now() {
            return now;
        }

        int waiting() {
            return tasks.size();
        }

        /** Runs each task as its time comes, in the order of their times. */
        void pass(long millis) {
            long end = now + millis;
            while (true) {
                int next = -1;
                for (int i = 0; i < tasks.size(); i++) {
                    if (dueAt.get(i) <= end && (next < 0 || dueAt.get(i) < dueAt.get(next))) next = i;
                }
                if (next < 0) break;
                now = Math.max(now, dueAt.get(next));
                Runnable due = tasks.remove(next);
                dueAt.remove(next);
                due.run();
            }
            now = end;
        }
    }
}
