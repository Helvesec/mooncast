package tv.mooncast.receiver.playback;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

public class ArrivalLatenessTest {
    private static final long MS = 1_000_000L;
    /** One picture every 60th of a second: six in each tenth of a second. */
    private static final long PICTURE_NS = 100 * MS / 6;
    /** The display of these tests wants a picture 30 ms before its deadline. */
    private static final long DISPLAY_LEAD_NS = 30 * MS;
    /** How long after their sender time the pictures of the iPhone of these tests are ready. */
    private static final long[] IPHONE_LAGS_MS = {30, 50, 70, 90, 40, 60};

    private final PlaybackDelay delay = new PlaybackDelay();
    private final ArrivalLateness arrivals = new ArrivalLateness(delay, DISPLAY_LEAD_NS);
    private long now = 77_000 * MS;
    private int raises;
    /** The instants at which the delay was lowered. */
    private final List<Long> loweredAt = new ArrayList<>();

    /** The next picture leaves the decoder, a 60th of a second after the one before. */
    private void ready(long lagNs) {
        now += PICTURE_NS;
        ArrivalLateness.Move move = arrivals.onReady(now, lagNs, 0);
        if (move == ArrivalLateness.Move.RAISED) raises++;
        if (move == ArrivalLateness.Move.LOWERED) loweredAt.add(now);
    }

    /** Pictures stamped 100 ms ahead that take 10 ms to decode, as those of a Mac. */
    private void fromAMac(int pictures) {
        for (int i = 0; i < pictures; i++) ready(-90 * MS);
    }

    /**
     * Pictures that come after the instant they are stamped with, by 20 to 80 ms as the
     * network has it, and take 10 ms to decode: in every tenth of a second the latest is
     * ready 90 ms after its sender time.
     */
    private void fromAnIphone(int pictures) {
        for (int i = 0; i < pictures; i++) ready(IPHONE_LAGS_MS[i % 6] * MS);
    }

    @Test public void picturesStampedAheadAsAMacStampsThemAskForNothing() {
        fromAMac(3_000);
        assertEquals(0, delay.currentNs());
    }

    @Test public void picturesThatKeepComingLateRaiseTheDelayOnceThatLasted() {
        // 26 tenths of a second of them are not yet the way the stream comes.
        fromAnIphone(156);
        assertEquals(0, delay.currentNs());
        // The first late picture of the 27th makes it: 90 ms for the latest picture of
        // a tenth of a second, 30 ms for the display and 20 ms of room.
        fromAnIphone(1);
        assertEquals(140 * MS, delay.currentNs());
        assertEquals(1, raises);
    }

    @Test public void onceRaisedTheDelayHoldsWhileThePicturesComeTheSameWay() {
        fromAnIphone(6_000);
        assertEquals(140 * MS, delay.currentNs());
        assertEquals(1, raises);
        assertEquals(List.of(), loweredAt);
    }

    @Test public void picturesInTimeAgainLetTheDelayGoBackSlowly() {
        fromAnIphone(600);
        assertEquals(140 * MS, delay.currentNs());
        long inTimeSinceNs = now;
        fromAMac(6_000);
        assertEquals(0, delay.currentNs());
        assertEquals(1, raises);
        // Fourteen steps. The first once the late pictures are all but out of the three
        // seconds kept, 2.6 s, and the room has lasted ten seconds more; then one every
        // four seconds: a little over a minute in all.
        assertEquals(14, loweredAt.size());
        assertEquals(12_600 * MS, loweredAt.get(0) - inTimeSinceNs, 20 * MS);
        for (int i = 1; i < 14; i++) {
            assertEquals(4_000 * MS, loweredAt.get(i) - loweredAt.get(i - 1), 20 * MS);
        }
    }

    @Test public void roomThatDoesNotLastTenSecondsGivesNothingBack() {
        fromAnIphone(600);
        // In time for nine seconds, late for one, again and again.
        for (int i = 0; i < 20; i++) {
            fromAMac(540);
            fromAnIphone(60);
        }
        assertEquals(140 * MS, delay.currentNs());
        assertEquals(1, raises);
    }

    @Test public void theDelayGoesBackOnlyAsFarAsThePicturesHaveRoom() {
        fromAnIphone(600);
        assertEquals(140 * MS, delay.currentNs());
        // The network now takes 40 ms less for every picture: ready 50 ms after their
        // sender time at the latest. With the display and the room they need 100 ms, and
        // a step is taken back as long as it leaves 20 ms more than that.
        for (int i = 0; i < 6_000; i++) ready((IPHONE_LAGS_MS[i % 6] - 40) * MS);
        assertEquals(120 * MS, delay.currentNs());
        assertEquals(2, loweredAt.size());
        assertEquals(1, raises);
    }

    @Test public void aDelayTakenBackIsRaisedAgainWhenThePicturesComeLateAgain() {
        fromAnIphone(600);
        fromAMac(6_000);
        assertEquals(0, delay.currentNs());
        fromAnIphone(600);
        assertEquals(140 * MS, delay.currentNs());
        assertEquals(2, raises);
    }

    /** Pictures of a Mac whose network is busy now and then: ready 60 ms after their time. */
    private void fromABusyNetwork(int pictures) {
        for (int i = 0; i < pictures; i++) ready(60 * MS);
    }

    @Test public void aNetworkBusyEveryHalfMinuteMovesTheDelayAFewTimesAndNoMore() {
        fromAMac(600);
        // Three seconds of late pictures every thirty seconds, for ten minutes.
        long steadySinceNs = 0;
        for (int spell = 0; spell < 20; spell++) {
            fromABusyNetwork(180);
            long before = delay.currentNs();
            int raisesBefore = raises;
            fromAMac(1_620);
            if (spell == 3) steadySinceNs = now;
            if (spell > 3) {
                // From the fifth busy moment on, nothing moves any more.
                assertEquals(110 * MS, before);
                assertEquals(110 * MS, delay.currentNs());
                assertEquals(raisesBefore, raises);
            }
        }
        // Raised at the first busy moment; taken back too soon with ten seconds of room,
        // and again with twenty; the forty seconds asked for next never come.
        assertEquals(3, raises);
        assertTrue(loweredAt.get(loweredAt.size() - 1) < steadySinceNs);
    }

    @Test public void aNetworkBusyEveryMinuteIsLeftItsDelayAfterAFewMoves() {
        fromAMac(600);
        for (int spell = 0; spell < 30; spell++) {
            fromABusyNetwork(180);
            fromAMac(3_420);
        }
        // Room of 10, 20 and 40 seconds was found between two busy moments, 80 was not.
        assertEquals(4, raises);
        assertEquals(110 * MS, delay.currentNs());
    }

    @Test public void aStillScreenGivesNothingBack() {
        fromAnIphone(600);
        // Pictures in time, but one every ten seconds: a minute passes with six of them.
        for (int i = 0; i < 6; i++) {
            now += 10_000 * MS;
            arrivals.onReady(now, -90 * MS, 0);
        }
        assertEquals(140 * MS, delay.currentNs());
        assertTrue(loweredAt.isEmpty());
    }

    @Test public void theDelayRaisedPutsEveryPictureAheadOfTheLeadOfTheDisplay() {
        fromAnIphone(600);
        for (long lagMs : IPHONE_LAGS_MS) {
            // Ready at its lag, due at the delay: what is left is more than the display wants.
            assertEquals(true, delay.currentNs() - lagMs * MS >= DISPLAY_LEAD_NS);
        }
    }

    @Test public void theDelayIsRaisedInWholeStepsToWhatThePicturesNeed() {
        // Every picture ready 3 ms after its sender time: 3 + 30 + 20 = 53 ms, and no more
        // than the next step above that.
        for (int i = 0; i < 600; i++) ready(3 * MS);
        assertEquals(60 * MS, delay.currentNs());
    }

    @Test public void aBurstOfPicturesHeldBackByAFreezeAsksForNothing() {
        fromAMac(600);
        // Nothing for three seconds, then the 180 pictures of those seconds within 30 ms,
        // the first of them three seconds late.
        now += 3_000 * MS;
        for (int i = 0; i < 180; i++) {
            now += MS / 6;
            arrivals.onReady(now, 3_000 * MS - i * PICTURE_NS, 0);
        }
        fromAMac(600);
        assertEquals(0, delay.currentNs());
    }

    @Test public void aFreezeAtTheVeryStartAsksForNothing() {
        // The screen took a second to open: the pictures sent meanwhile come at once.
        for (int i = 0; i < 60; i++) {
            now += MS / 6;
            arrivals.onReady(now, 1_000 * MS - i * PICTURE_NS, 0);
        }
        fromAMac(600);
        assertEquals(0, delay.currentNs());
    }

    @Test public void twoSecondsOfLatePicturesAskForNothing() {
        fromAMac(600);
        fromAnIphone(120);
        fromAMac(600);
        assertEquals(0, delay.currentNs());
    }

    @Test public void twoSecondsOfLatePicturesAtTheVeryStartAskForNothing() {
        fromAnIphone(120);
        fromAMac(600);
        assertEquals(0, delay.currentNs());
    }

    @Test public void latePicturesRaiseTheDelayWhileTheyLastAndNotAfterwards() {
        fromAMac(600);
        // Short for nine tenths of the last three seconds, 2.7 s after the first of them.
        fromAnIphone(6 * 26);
        assertEquals(0, delay.currentNs());
        fromAnIphone(6);
        assertEquals(140 * MS, delay.currentNs());
    }

    @Test public void latePicturesThatComeBackWithinHalfAMinuteRaiseTheDelay() {
        // Two seconds of late pictures, three in time, then late ones again: the seventh
        // tenth of a second of these is the 27th late one of the last thirty seconds.
        fromAnIphone(120);
        fromAMac(180);
        fromAnIphone(36);
        assertEquals(0, delay.currentNs());
        fromAnIphone(1);
        assertEquals(140 * MS, delay.currentNs());
        // The same two seconds in every five from then on are covered.
        for (int i = 0; i < 20; i++) {
            fromAnIphone(120);
            fromAMac(180);
        }
        assertEquals(140 * MS, delay.currentNs());
        assertEquals(1, raises);
    }

    @Test public void lateSlices25SecondsApartCountTogether() {
        fromAnIphone(120);
        fromAMac(1_500);
        fromAnIphone(36);
        assertEquals(0, delay.currentNs());
        fromAnIphone(1);
        assertEquals(140 * MS, delay.currentNs());
    }

    @Test public void aSecondOfPicturesFarLaterThanTheOthersIsNotLeftAside() {
        fromAMac(600);
        // Late pictures, 1.7 s of them ready 60 ms after their sender time and a second
        // 200 ms after it: ten slices, one more than a raise leaves aside.
        for (int i = 0; i < 60; i++) ready(200 * MS);
        for (int i = 0; i < 96; i++) ready(60 * MS);
        assertEquals(0, delay.currentNs());
        ready(60 * MS);
        assertEquals(250 * MS, delay.currentNs());
    }

    @Test public void nineTenthsOfASecondOfPicturesFarLaterThanTheOthersAreLeftAside() {
        fromAMac(600);
        for (int i = 0; i < 54; i++) ready(200 * MS);
        for (int i = 0; i < 102; i++) ready(60 * MS);
        assertEquals(0, delay.currentNs());
        ready(60 * MS);
        assertEquals(110 * MS, delay.currentNs());
    }

    @Test public void twoSecondsOfLatePicturesAreForgottenAfterThirtySecondsOfPictures() {
        for (int i = 0; i < 10; i++) {
            fromAnIphone(120);
            fromAMac(1_800);
        }
        assertEquals(0, delay.currentNs());
    }

    @Test public void picturesLateInOneSliceOutOfFiveGetADelayThatCoversThem() {
        // Ready 60 ms before their sender time, but in every fifth tenth of a second,
        // where something holds them 160 ms: most pictures are in time, and one slice in
        // five never is.
        int late = 0;
        for (int slice = 1; slice <= 1_200; slice++) {
            long lagNs = (slice % 5 == 0 ? 100 : -60) * MS;
            for (int i = 0; i < 6; i++) {
                ready(lagNs);
                if (slice > 600 && lagNs + DISPLAY_LEAD_NS > delay.currentNs()) late++;
            }
        }
        // Raised once, at the 27th late slice, to what the late slices need: 100 + 30 + 20.
        assertEquals(150 * MS, delay.currentNs());
        assertEquals(1, raises);
        assertEquals(List.of(), loweredAt);
        assertEquals(0, late);
    }

    @Test public void slicesAFirstRaiseLeftAsideGetASecondOneWhenTheyKeepComingLate() {
        // Ready 5 ms after their sender time, 100 ms in every fifth tenth of a second.
        for (int slice = 1; slice <= 26; slice++) {
            for (int i = 0; i < 6; i++) ready((slice % 5 == 0 ? 100 : 5) * MS);
        }
        assertEquals(0, delay.currentNs());
        // Every slice is late, and five of the 27 by far more than the others: these
        // are among the nine left aside. 5 + 30 + 20 ms.
        for (int i = 0; i < 6; i++) ready(5 * MS);
        assertEquals(60 * MS, delay.currentNs());
        // The slices held back are still late, one in five: 27 of them later the delay
        // goes to what they need, and no slice is late any more.
        int late = 0;
        for (int slice = 28; slice <= 1_200; slice++) {
            long lagNs = (slice % 5 == 0 ? 100 : 5) * MS;
            for (int i = 0; i < 6; i++) {
                ready(lagNs);
                if (slice > 600 && lagNs + DISPLAY_LEAD_NS > delay.currentNs()) late++;
            }
        }
        assertEquals(150 * MS, delay.currentNs());
        assertEquals(2, raises);
        assertEquals(0, late);
    }

    @Test public void fewerLateSlicesThan27InThirtySecondsAskForNothing() {
        // One tenth of a second in twelve has late pictures: 25 in three hundred.
        for (int slice = 1; slice <= 3_000; slice++) {
            for (int i = 0; i < 6; i++) ready((slice % 12 == 0 ? 100 : -60) * MS);
        }
        assertEquals(0, delay.currentNs());
    }

    @Test public void slicesLateBeforeARaiseMadeForTheSoundWereAnsweredByIt() {
        // Two seconds of late pictures, then the sound raises the delay, and the raise
        // covers what the pictures told they need: 140 ms.
        fromAnIphone(120);
        assertTrue(delay.requireForAudio(-20 * MS, 60 * MS));
        assertEquals(140 * MS, delay.currentNs());
        // Pictures 30 ms later than before are late again. Seven tenths of a second of
        // them are seven late slices, not 27 with the twenty the raise answered.
        for (int i = 0; i < 42; i++) ready((IPHONE_LAGS_MS[i % 6] + 30) * MS);
        assertEquals(140 * MS, delay.currentNs());
        for (int i = 0; i < 120; i++) ready((IPHONE_LAGS_MS[i % 6] + 30) * MS);
        assertEquals(170 * MS, delay.currentNs());
        assertEquals(1, raises);
    }

    @Test public void picturesNoDelayReachesDoNotHideWhatThoseAfterThemNeed() {
        fromAMac(600);
        // A network choked for five seconds, then one that is merely late.
        for (int i = 0; i < 300; i++) ready(900 * MS);
        fromAnIphone(156);
        assertEquals(0, delay.currentNs());
        fromAnIphone(1);
        assertEquals(140 * MS, delay.currentNs());
    }

    @Test public void picturesThatWaitedForTheDecoderSayNothingHoweverLate() {
        // The device is behind: every picture waits its turn and comes out a second late.
        for (int i = 0; i < 2_000; i++) {
            now += PICTURE_NS;
            arrivals.onReady(now, 960 * MS, 900 * MS);
        }
        assertEquals(0, delay.currentNs());
    }

    /**
     * The pictures of a Mac, stamped 100 ms ahead, on a decoder that holds 300 ms of them.
     * A delay that has them wait longer than that for the display fills the decoder: each
     * picture then waits its turn, and comes out 200 ms before the display wants it.
     */
    private void fromAMacThroughADecoderThatHolds300Ms(int pictures) {
        for (int i = 0; i < pictures; i++) {
            long heldNs = 100 * MS + delay.currentNs() - DISPLAY_LEAD_NS;
            if (heldNs <= 300 * MS) {
                ready(-90 * MS);
                continue;
            }
            now += PICTURE_NS;
            ArrivalLateness.Move move = arrivals.onReady(now,
                    delay.currentNs() - DISPLAY_LEAD_NS - 200 * MS, heldNs - 300 * MS);
            if (move == ArrivalLateness.Move.RAISED) raises++;
            if (move == ArrivalLateness.Move.LOWERED) loweredAt.add(now);
        }
    }

    @Test public void aDelayThatFillsTheDecoderWithEarlyPicturesIsTakenBackAllTheSame() {
        // Six seconds of pictures 350 ms late take the delay to its maximum.
        for (int i = 0; i < 360; i++) ready(350 * MS);
        assertEquals(PlaybackDelay.MAXIMUM_NS, delay.currentNs());
        long inTimeSinceNs = now;
        // The pictures then come 100 ms ahead again, 467 ms before the display wants
        // them: more than the decoder holds, so that each of them waits for it.
        fromAMacThroughADecoderThatHolds300Ms(12_000);
        assertEquals(0, delay.currentNs());
        assertEquals(40, loweredAt.size());
        assertEquals(12_600 * MS, loweredAt.get(0) - inTimeSinceNs, 20 * MS);
        assertEquals(1, raises);
    }

    @Test public void picturesLateBehindABusyDecoderTakeBackTheRoomTheyTold() {
        fromAnIphone(600);
        assertEquals(140 * MS, delay.currentNs());
        // In time for long enough to give a step back, and to tell the delay so.
        fromAMac(790);
        assertEquals(130 * MS, delay.currentNs());
        // Then the device falls behind: the pictures wait their turn and come out late.
        for (int i = 0; i < 60; i++) {
            now += PICTURE_NS;
            arrivals.onReady(now, 960 * MS, 900 * MS);
        }
        // The sound has all the room it wants, but the pictures no longer agree.
        assertEquals(false, delay.giveBack(PlaybackDelay.Medium.SOUND, -50 * MS,
                now + PlaybackDelay.LOWER_INTERVAL_NS));
        assertEquals(130 * MS, delay.currentNs());
    }

    @Test public void fewPicturesLateForLongAreNotEnough() {
        // A still screen: one late picture every second, each a slice of its own. The
        // 27th makes them the way the stream comes.
        for (int i = 0; i < 26; i++) {
            now += 1_000 * MS;
            arrivals.onReady(now, 60 * MS, 0);
        }
        assertEquals(0, delay.currentNs());
        now += 1_000 * MS;
        arrivals.onReady(now, 60 * MS, 0);
        assertEquals(110 * MS, delay.currentNs());
    }

    @Test public void picturesThatNeedMoreThanTheMaximumRaiseTheDelayToItAndNoFurther() {
        for (int i = 0; i < 6_000; i++) ready(390 * MS);
        assertEquals(PlaybackDelay.MAXIMUM_NS, delay.currentNs());
        assertEquals(1, raises);
    }

    @Test public void aNetworkChokedForSecondsRaisesNothing() {
        fromAMac(600);
        // Five seconds of pictures ready 900 ms after their sender time: the maximum
        // would not show one of them on time.
        for (int i = 0; i < 300; i++) ready(900 * MS);
        assertEquals(0, delay.currentNs());
        fromAMac(600);
        assertEquals(0, delay.currentNs());
        assertEquals(0, raises);
    }

    @Test public void aRaiseMadeMeanwhileCoversThePicturesOnceTwoSecondsOfThemAreKnown() {
        // Two seconds of late pictures, all but one: the pictures have told nothing yet,
        // and a raise for a decoder 10 ms late is that raise alone.
        fromAnIphone(114);
        assertTrue(delay.requireForVideo(10 * MS));
        assertEquals(30 * MS, delay.currentNs());
        // One more picture and the two seconds are there. They are not yet the three the
        // pictures raise the delay on, but a raise made for the sound serves them too:
        // 90 + 30 + 20 ms, and nothing is left for them to ask a second later.
        fromAnIphone(1);
        assertEquals(30 * MS, delay.currentNs());
        assertTrue(delay.requireForAudio(-20 * MS, 60 * MS));
        assertEquals(140 * MS, delay.currentNs());
        fromAnIphone(600);
        assertEquals(140 * MS, delay.currentNs());
        assertEquals(0, raises);
    }

    @Test public void thePicturesOfASessionBeforeTellNothingToARaiseOfTheNext() {
        fromAnIphone(120);
        arrivals.clear();
        assertTrue(delay.requireForAudio(-20 * MS, 60 * MS));
        assertEquals(80 * MS, delay.currentNs());
    }

    @Test public void picturesTheDisplayGetsByItsLeadAskForNothingThoughTheyLackTheRoom() {
        // Ready 30 ms before their sender time for a display that wants them 30 ms ahead:
        // none is late. The 20 ms of room are what a raise adds, not what makes one.
        for (int i = 0; i < 6_000; i++) ready(-30 * MS);
        assertEquals(0, delay.currentNs());
        assertEquals(0, raises);
    }

    @Test public void picturesReadyLaterThanTheDisplayWantsThemGetItsLeadAndTheRoom() {
        // Ready 29 ms before their sender time: 1 ms short of the lead of the display.
        for (int i = 0; i < 600; i++) ready(-29 * MS);
        assertEquals(30 * MS, delay.currentNs());
        assertEquals(1, raises);
    }

    @Test public void aSlowDecoderCountsAsTheWayThePicturesCome() {
        // Stamped 100 ms ahead, and 95 ms in a decoder that took each at once: ready 5 ms
        // before their sender time, with nothing left of the lead the display wants.
        for (int i = 0; i < 600; i++) ready(-5 * MS);
        assertEquals(50 * MS, delay.currentNs());
    }

    @Test public void aNewSessionStartsFromNothing() {
        fromAMac(600);
        fromAnIphone(150);
        arrivals.clear();
        // The late slices are counted again from the first picture of the new session.
        fromAnIphone(156);
        assertEquals(0, delay.currentNs());
        fromAnIphone(1);
        assertEquals(140 * MS, delay.currentNs());
    }
}
