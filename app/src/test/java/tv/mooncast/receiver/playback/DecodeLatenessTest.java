package tv.mooncast.receiver.playback;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class DecodeLatenessTest {
    private static final long MS = 1_000_000L;
    /** One picture every 60th of a second. */
    private static final long PICTURE_NS = 16_666_667L;
    /** Pictures in the two seconds a run of late ones must last. */
    private static final int LASTING = 120;

    private final DecodeLateness lateness = new DecodeLateness();
    private long now = 77_000 * MS;

    /**
     * The next picture leaves the decoder, a 60th of a second after the one before. The
     * decoder had been given it at once, 80 ms before its deadline.
     */
    private long decoded(long afterDeadlineNs) {
        now += PICTURE_NS;
        return late(afterDeadlineNs);
    }

    /** A picture leaves the decoder now; it had been given at once, 80 ms before it was due. */
    private long late(long afterDeadlineNs) {
        long deadline = now - afterDeadlineNs;
        return lateness.onDecoded(deadline, deadline - 80 * MS, 0, now);
    }

    @Test public void picturesInTimeAskForNothing() {
        for (int i = 0; i < 500; i++) assertEquals(0, decoded(-40 * MS));
    }

    @Test public void aBacklogWorkedOffWithinASecondAsksForNothing() {
        // The screen took half a second to open: sixty pictures waited and come out late,
        // each a little less than the one before, then the decoder is back in time.
        for (int i = 0; i < 60; i++) assertEquals(0, decoded(500 * MS - i * 8 * MS));
        for (int i = 0; i < 500; i++) assertEquals(0, decoded(-40 * MS));
    }

    @Test public void aRunOfLatePicturesBrokenByOneInTimeStartsAgain() {
        for (int i = 0; i < LASTING - 1; i++) assertEquals(0, decoded(12 * MS));
        assertEquals(0, decoded(-5 * MS));
        // These are not added to the ones before the break.
        for (int i = 0; i < LASTING - 1; i++) assertEquals(0, decoded(12 * MS));
    }

    @Test public void aLongLastingRunTellsHowLateItsLastPicturesTypicallyWere() {
        for (int i = 0; i < LASTING; i++) {
            // One picture in ten is much later than the others; it must not set the figure.
            assertEquals(0, decoded(i % 10 == 0 ? 90 * MS : 12 * MS));
        }
        assertEquals(12 * MS, decoded(12 * MS));
    }

    @Test public void aDeviceThatFallsFurtherAndFurtherBehindIsNotHelpedByADelay() {
        // The device is too busy to keep up: each picture is later than the one before,
        // for seconds. Showing pictures later would not bring them back.
        for (int i = 0; i < 600; i++) assertEquals(0, decoded(5 * MS + i * 4 * MS));
    }

    @Test public void aStallThatLastsSecondsAndIsThenWorkedOffAsksForNothing() {
        // Two and a half seconds during which pictures come out up to 600 ms late.
        for (int i = 0; i < 150; i++) assertEquals(0, decoded(i * 4 * MS + MS));
        for (int i = 0; i < 100; i++) assertEquals(0, decoded(600 * MS - i * 6 * MS));
        for (int i = 0; i < 200; i++) assertEquals(0, decoded(-30 * MS));
    }

    @Test public void aSteadyDecoderThatIsSlowSpeaksOnceTheUnsteadyPicturesAreBehind() {
        // A backlog first, then pictures 15 ms late, every one: the figure is theirs.
        for (int i = 0; i < 60; i++) assertEquals(0, decoded(500 * MS - i * 8 * MS));
        long asked = 0;
        int pictures = 0;
        while (asked == 0 && pictures < 200) {
            asked = decoded(15 * MS + (pictures % 3) * MS);
            pictures++;
        }
        assertEquals(16 * MS, asked);
        // The backlog is long out of the last thirty pictures by then: what was waited
        // for is the two seconds the run must last, counted from its first late picture.
        assertEquals(61, pictures);
    }

    @Test public void picturesThatWaitedForTheDecoderSayNothingHoweverSteadilyLate() {
        // What the emulator showed while the Mac was busy: the decoder a second behind for
        // minutes, every picture waiting its turn and coming out about 960 ms late. No delay
        // cures that, and the 400 ms it once got stayed for the rest of the session.
        for (int i = 0; i < 2_000; i++) {
            now += PICTURE_NS;
            long deadline = now - 960 * MS - (i % 5) * MS;
            assertEquals(0, lateness.onDecoded(deadline, now - 40 * MS, 900 * MS, now));
        }
    }

    @Test public void picturesGivenToTheDecoderWhenAlreadyDueSayNothing() {
        // They came late from the network; the decoder took 15 ms over each.
        for (int i = 0; i < 500; i++) {
            now += PICTURE_NS;
            long deadline = now - 50 * MS;
            assertEquals(0, lateness.onDecoded(deadline, now - 15 * MS, 0, now));
        }
    }

    @Test public void picturesThatSayNothingDoNotBreakARunOfLateOnes() {
        for (int i = 0; i < LASTING; i++) {
            assertEquals(0, decoded(12 * MS));
            // One that waited behind the others, in between.
            assertEquals(0, lateness.onDecoded(now - 300 * MS, now - 20 * MS, 200 * MS, now));
        }
        assertEquals(12 * MS, decoded(12 * MS));
    }

    @Test public void fewPicturesLateForLongAreNotEnough() {
        // A still screen: one picture every 200 ms. Two seconds pass with eleven of them.
        for (int i = 0; i < DecodeLateness.SUSTAINED_PICTURES - 1; i++) {
            now += 200 * MS;
            assertEquals(0, late(12 * MS));
        }
        now += 200 * MS;
        assertEquals(12 * MS, late(12 * MS));
    }

    @Test public void afterItSpokeTheRunStartsAgain() {
        for (int i = 0; i <= LASTING; i++) decoded(12 * MS);
        for (int i = 0; i < LASTING; i++) assertEquals(0, decoded(4 * MS));
        assertEquals(4 * MS, decoded(4 * MS));
    }
}
