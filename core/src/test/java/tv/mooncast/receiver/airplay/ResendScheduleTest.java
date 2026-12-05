package tv.mooncast.receiver.airplay;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

public final class ResendScheduleTest {
    private static final long MS = 1_000_000L;
    /** The instant the tests start at: any, and not zero. */
    private static final long START = 7_000_000 * MS;
    /** A sender on the same network, by its timing exchanges. */
    private static final long NEAR = 2 * MS;
    private static final long UNMEASURED = -1;
    /** What a telephone that plays music leaves between sending a frame and its due instant. */
    private static final long MUSIC_LEAD = 1_700 * MS;
    private static final long MIRRORING_LEAD = 150 * MS;

    private final ResendSchedule schedule = new ResendSchedule();

    @Test public void aMissingFrameIsAskedForAtOnce() {
        assertTrue(schedule.await(41, START + MUSIC_LEAD, START));

        List<ResendSchedule.Request> requests = schedule.due(START, NEAR);
        assertEquals(1, requests.size());
        assertEquals(41, requests.get(0).firstSequence);
        assertEquals(1, requests.get(0).count);
        assertEquals("the same instant asks once", 0, schedule.due(START, NEAR).size());
    }

    @Test public void aFrameWhoseFirstRequestWasLostIsServedByTheSecond() {
        schedule.await(41, START + MUSIC_LEAD, START);
        assertEquals(1, schedule.due(START, NEAR).size());
        // Nothing comes back. The request is not repeated at every look...
        for (long ms = 1; ms < 20; ms++) {
            assertEquals("at " + ms + " ms", 0, schedule.due(START + ms * MS, NEAR).size());
        }
        // ...but it is made again while the frame can still be played.
        List<ResendSchedule.Request> second = schedule.due(START + 20 * MS, NEAR);
        assertEquals(1, second.size());
        assertEquals(41, second.get(0).firstSequence);

        assertEquals("the frame that comes was asked for twice", 2, schedule.arrived(41));
        assertEquals(0, schedule.awaitedFrames());
        assertEquals(List.of(), requestTimesMs(21, 2_000, NEAR));
    }

    @Test public void theLeadOfMusicLeavesTimeForSeveralRequests() {
        schedule.await(41, START + MUSIC_LEAD, START);
        assertEquals("given up a quarter of a second before it is due",
                START + 1_450 * MS, schedule.waitedUntilNs(41, START));

        // Each interval twice the one before, up to 320 ms; an answer to a request made at
        // 1 580 ms would not be here by 1 450 ms.
        assertEquals(List.of(0L, 20L, 60L, 140L, 300L, 620L, 940L, 1_260L),
                requestTimesMs(0, 3_000, NEAR));
    }

    @Test public void theLeadOfMirroringLeavesTimeForOneRequestOrTwo() {
        schedule.await(41, START + MIRRORING_LEAD, START);
        assertEquals("the short wait, as when nothing tells the due instant",
                START + 60 * MS, schedule.waitedUntilNs(41, START));
        assertEquals(List.of(0L, 20L), requestTimesMs(0, 3_000, NEAR));

        // A sender that answered no timing exchange is taken to be 40 ms away, there and
        // back: a second request, 80 ms after the first, would be answered too late.
        ResendSchedule unmeasured = new ResendSchedule();
        unmeasured.await(41, START + MIRRORING_LEAD, START);
        assertEquals(List.of(0L), requestTimesMs(unmeasured, 0, 3_000, UNMEASURED));
    }

    @Test public void noRequestLeavesWhenItsAnswerWouldComeTooLate() {
        long trip = 30 * MS;
        schedule.await(41, START + MUSIC_LEAD, START);
        List<Long> times = requestTimesMs(0, 3_000, trip);
        // Twice the round trip between the first two, when that is more than 20 ms.
        assertEquals(List.of(0L, 60L, 180L, 420L, 740L, 1_060L, 1_380L), times);
        for (long ms : times) assertTrue(ms * MS + trip < 1_450 * MS);

        // A sender 100 ms away cannot fill a hole that is given up after 60 ms.
        ResendSchedule far = new ResendSchedule();
        far.await(41, ResendSchedule.DUE_UNKNOWN, START);
        assertEquals(List.of(), requestTimesMs(far, 0, 3_000, 100 * MS));
    }

    @Test public void aFrameWithoutAKnownDueInstantGetsTheShortWait() {
        schedule.await(1, ResendSchedule.DUE_UNKNOWN, START);
        schedule.await(2, START - 500 * MS, START);
        schedule.await(3, START + 300 * MS, START);
        // Timed by a synchronisation that no longer describes the stream: no player holds
        // sound for five seconds.
        schedule.await(4, START + 5_000 * MS, START);
        for (long sequence = 1; sequence <= 4; sequence++) {
            assertEquals("frame " + sequence, START + 60 * MS,
                    schedule.waitedUntilNs(sequence, START));
        }
        schedule.await(5, START + 4_000 * MS, START);
        assertEquals(START + 3_750 * MS, schedule.waitedUntilNs(5, START));
        assertEquals("a frame nobody follows", ResendSchedule.NOT_AWAITED,
                schedule.waitedUntilNs(6, START));
    }

    @Test public void neighboursMissedTogetherGoInOneRequest() {
        for (long sequence = 10; sequence <= 12; sequence++) {
            schedule.await(sequence, START + MUSIC_LEAD, START);
        }
        schedule.await(20, START + MUSIC_LEAD, START);

        List<ResendSchedule.Request> requests = schedule.due(START, NEAR);
        assertEquals(2, requests.size());
        assertEquals(10, requests.get(0).firstSequence);
        assertEquals(3, requests.get(0).count);
        assertEquals(20, requests.get(1).firstSequence);
        assertEquals(1, requests.get(1).count);

        // The middle one comes, out of order or sent again: the two around it are no
        // longer neighbours, and it is not asked for with them.
        assertEquals(1, schedule.arrived(11));
        List<ResendSchedule.Request> again = schedule.due(START + 20 * MS, NEAR);
        assertEquals(3, again.size());
        assertEquals(10, again.get(0).firstSequence);
        assertEquals(1, again.get(0).count);
        assertEquals(12, again.get(1).firstSequence);
        assertEquals(1, again.get(1).count);
        assertEquals(20, again.get(2).firstSequence);
    }

    @Test public void aRequestNamesSixtyFourFramesAtMost() {
        for (long sequence = 500; sequence < 600; sequence++) {
            schedule.await(sequence, START + MUSIC_LEAD, START);
        }
        List<ResendSchedule.Request> requests = schedule.due(START, NEAR);
        assertEquals(2, requests.size());
        assertEquals(500, requests.get(0).firstSequence);
        assertEquals(64, requests.get(0).count);
        assertEquals(564, requests.get(1).firstSequence);
        assertEquals(36, requests.get(1).count);
    }

    @Test public void framesThatCameOrWereGivenUpAreNotAskedFor() {
        for (long sequence = 1; sequence <= 6; sequence++) {
            schedule.await(sequence, START + MUSIC_LEAD, START);
        }
        assertEquals("it came before anything was asked", 0, schedule.arrived(3));
        assertEquals("a frame nobody follows", 0, schedule.arrived(99));
        schedule.forgetBefore(3);

        List<ResendSchedule.Request> requests = schedule.due(START, NEAR);
        assertEquals(1, requests.size());
        assertEquals(4, requests.get(0).firstSequence);
        assertEquals(3, requests.get(0).count);

        schedule.clear();
        assertEquals(0, schedule.awaitedFrames());
        assertEquals(List.of(), requestTimesMs(1, 2_000, NEAR));
    }

    @Test public void noMoreFramesAreFollowedThanTheBound() {
        for (long sequence = 0; sequence < 2L * ResendSchedule.MAX_AWAITED_FRAMES; sequence += 2) {
            assertTrue(schedule.await(sequence, START + MUSIC_LEAD, START));
        }
        assertFalse("already followed", schedule.await(0, START + MUSIC_LEAD, START));
        assertFalse("one too many", schedule.await(10_001, START + MUSIC_LEAD, START));
        assertEquals(ResendSchedule.MAX_AWAITED_FRAMES, schedule.awaitedFrames());
        assertEquals(ResendSchedule.NOT_AWAITED, schedule.waitedUntilNs(10_001, START));

        schedule.forgetBefore(2);
        assertTrue("room again", schedule.await(10_001, START + MUSIC_LEAD, START));
    }

    @Test public void manyHolesAtOnceAreAskedForAtABoundedRate() {
        // A hundred frames missing with a frame between each two: a hundred requests to make.
        for (long sequence = 0; sequence < 200; sequence += 2) {
            schedule.await(sequence, START + MUSIC_LEAD, START);
        }
        List<ResendSchedule.Request> first = schedule.due(START, NEAR);
        assertEquals(ResendSchedule.REQUESTS_AT_ONCE, first.size());
        for (int i = 0; i < first.size(); i++) {
            assertEquals("the frames due first are asked for first", 2L * i,
                    first.get(i).firstSequence);
        }
        assertEquals(0, schedule.due(START, NEAR).size());
        assertEquals(0, schedule.due(START + 9 * MS, NEAR).size());
        assertEquals(1, schedule.due(START + 10 * MS, NEAR).size());

        // The sender answers all along. Whatever is due, a second sees a hundred requests
        // and the twenty-four that may leave in a row.
        int sent = first.size() + 1;
        for (long ms = 11; ms <= 1_000; ms++) {
            schedule.senderAnswered();
            sent += schedule.due(START + ms * MS, NEAR).size();
        }
        assertEquals(ResendSchedule.REQUESTS_AT_ONCE + 100, sent);
    }

    @Test public void aSenderThatAnswersNothingIsAskedOnceASecondAndNotWaitedFor() {
        // A new hole every 10 ms for ten seconds, each given up when its wait is over.
        int[] sentInSecond = new int[10];
        for (long ms = 0; ms < 10_000; ms++) {
            long now = START + ms * MS;
            if (ms % 10 == 0) schedule.await(ms / 10 * 2, now + MUSIC_LEAD, now);
            if (ms >= 1_450) schedule.forgetBefore((ms - 1_450) / 10 * 2);
            sentInSecond[(int) (ms / 1_000)] += schedule.due(now, NEAR).size();
        }
        assertTrue("asked " + sentInSecond[0] + " times in the first second: it is not "
                + "known yet that the sender answers nothing", sentInSecond[0] > 16);
        for (int second = 2; second < 10; second++) {
            assertTrue(sentInSecond[second] + " requests in second " + second,
                    sentInSecond[second] <= 1);
        }
        long now = START + 10_000 * MS;
        assertTrue(schedule.senderSilent(now));
        schedule.await(5_000, now + MUSIC_LEAD, now);
        assertEquals("the stream is not held back for a sender that sends nothing again",
                now + 60 * MS, schedule.waitedUntilNs(5_000, now));

        // One frame sent again: the sender answers after all, and is asked as any other.
        schedule.senderAnswered();
        assertFalse(schedule.senderSilent(now));
        assertEquals(now + 1_450 * MS, schedule.waitedUntilNs(5_000, now));
        assertTrue(schedule.due(now, NEAR).size() > 1);
    }

    @Test public void aSenderIsNotTakenForSilentBeforeItHadTimeToAnswer() {
        for (long sequence = 0; sequence < 40; sequence += 2) {
            schedule.await(sequence, START + MUSIC_LEAD, START);
        }
        assertEquals(20, schedule.due(START, NEAR).size());
        // Twenty requests left in one instant and no answer can be here yet.
        assertFalse(schedule.senderSilent(START));
        assertFalse(schedule.senderSilent(START + 999 * MS));
        assertEquals(START + 1_450 * MS, schedule.waitedUntilNs(0, START + 999 * MS));
        assertTrue("a second later it had", schedule.senderSilent(START + 1_000 * MS));
        // The frames that were awaited until then are all past the short wait, whichever
        // of them is looked at first: none starts a wait of its own now.
        for (long sequence = 0; sequence < 40; sequence += 2) {
            assertEquals("frame " + sequence, START + 60 * MS,
                    schedule.waitedUntilNs(sequence, START + 1_000 * MS));
        }
    }

    /**
     * A burst of 190 frames of music, seen when the frame behind it comes: the first of
     * them is due 184 ms later, each of the others 8 ms after the one before.
     */
    @Test public void eachFrameOfAHoleIsWorthItsOwnWait() {
        for (long i = 0; i < 190; i++) {
            schedule.await(100 + i, START + (184 + 8 * i) * MS, START);
        }

        assertEquals("nothing is given up before the short wait is over", 100,
                schedule.firstWorthTheWait(100, 290, START + 60 * MS));
        // Frames 100 to 115 are due less than 310 ms after they were missed: the short
        // wait is all they get. Frame 116 is awaited until 62 ms, 117 until 70 ms.
        assertEquals(116, schedule.firstWorthTheWait(100, 290, START + 61 * MS));
        assertEquals(117, schedule.firstWorthTheWait(116, 290, START + 63 * MS));
        assertEquals("the last frame is awaited until 250 ms before it is due", 289,
                schedule.firstWorthTheWait(100, 290, START + 1_446 * MS));
        assertEquals("then none is", 290,
                schedule.firstWorthTheWait(100, 290, START + 1_447 * MS));
        assertEquals("a frame that is not followed is worth no wait", 300,
                schedule.firstWorthTheWait(290, 300, START));
    }

    /** The frames of a sender that answers nothing are all given up after the short wait. */
    @Test public void noFrameOfAHoleIsWorthAWaitOnceTheSenderIsSilent() {
        for (long i = 0; i < 190; i++) {
            schedule.await(100 + i, START + (184 + 8 * i) * MS, START);
        }
        assertEquals("a sender that may still answer: the last frames are awaited", 284,
                schedule.firstWorthTheWait(100, 290, START + 1_400 * MS));
        // It is asked for a second, and sends nothing again.
        for (long ms = 0; ms <= 1_000; ms++) schedule.due(START + ms * MS, NEAR);

        assertTrue(schedule.senderSilent(START + 1_400 * MS));
        assertEquals(290, schedule.firstWorthTheWait(100, 290, START + 1_400 * MS));
    }

    private List<Long> requestTimesMs(long fromMs, long toMs, long roundTripNs) {
        return requestTimesMs(schedule, fromMs, toMs, roundTripNs);
    }

    /** Looks at the schedule every millisecond; the milliseconds at which a request left. */
    private static List<Long> requestTimesMs(ResendSchedule schedule, long fromMs, long toMs,
            long roundTripNs) {
        List<Long> times = new ArrayList<>();
        for (long ms = fromMs; ms <= toMs; ms++) {
            for (ResendSchedule.Request request : schedule.due(START + ms * MS, roundTripNs)) {
                times.add(ms);
            }
        }
        return times;
    }
}
