package tv.mooncast.receiver.playback;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.airplay.SenderClock;

public class PictureDelayRulesTest {
    private static final long MS = 1_000_000L;
    private static final long PICTURE_NS = 100 * MS / 6;
    private static final long DISPLAY_LEAD_NS = 30 * MS;
    private static final long T0 = 3_000_000 * MS;
    /** What the sender's clock shows when the local one shows T0. */
    private static final long SENDER_T0 = 8_000_000 * MS;
    private static final PlaybackDelay.Medium SOUND = PlaybackDelay.Medium.SOUND;

    private final List<String> lines = new ArrayList<>();
    private final ReceiverLog log = new ReceiverLog() {
        @Override public void info(String message) { lines.add(message); }
        @Override public void warn(String message, Throwable cause) { lines.add(message); }
    };
    private final SenderClock clock = new SenderClock();
    private final PlaybackDelay delay = new PlaybackDelay();
    private final PictureDelayRules rules = new PictureDelayRules(delay, DISPLAY_LEAD_NS, log);
    private long now = T0;

    private void measureClock() {
        clock.onExchange(T0, SENDER_T0, SENDER_T0, T0);
    }

    /**
     * The next picture, a 60th of a second after the one before, leaves the decoder
     * {@code lagNs} after the instant its sender time stands for here; the decoder took it
     * at once and worked {@code decodeNs} on it.
     */
    private void decoded(long lagNs, long decodeNs) {
        now += PICTURE_NS;
        rules.onDecoded(clock, SENDER_T0 + (now - lagNs - T0), now - decodeNs, 0, now);
    }

    private void decoded(int pictures, long lagNs, long decodeNs) {
        for (int i = 0; i < pictures; i++) decoded(lagNs, decodeNs);
    }

    @Test public void picturesStampedAheadMoveNothingAndSayNothing() {
        measureClock();
        decoded(3_000, -90 * MS, 10 * MS);
        assertEquals(0, delay.currentNs());
        assertEquals(List.of(), lines);
    }

    @Test public void picturesThatComeLateRaiseTheDelayAndTheLogTellsWhatFor() {
        measureClock();
        // Ready 60 ms after their sender time, having come 50 ms after it.
        decoded(600, 60 * MS, 10 * MS);
        assertEquals(110 * MS, delay.currentNs());
        assertEquals(List.of("Playback delay raised to 110 ms: pictures are ready 60 ms from "
                + "their sender time and the display wants them 30 ms ahead"), lines);
    }

    @Test public void picturesInTimeAgainLowerTheDelayAndTheLogTellsEachStep() {
        measureClock();
        decoded(600, 60 * MS, 10 * MS);
        lines.clear();
        // Twenty seconds: a first step after 12.6 s, a second four seconds later.
        decoded(1_200, -90 * MS, 10 * MS);
        assertEquals(90 * MS, delay.currentNs());
        assertEquals(List.of(
                "Playback delay lowered to 100 ms: pictures have long been ready with time to spare",
                "Playback delay lowered to 90 ms: pictures have long been ready with time to spare"),
                lines);
    }

    @Test public void aSenderTimeIsCountedOnTheClockOfTheSenderAsItIsWhenThePictureIsReady() {
        measureClock();
        decoded(120, -90 * MS, 10 * MS);
        // The clock of the sender is found to be 150 ms ahead of what was measured: the
        // same sender times stand for instants 150 ms earlier here, and the pictures are
        // ready 60 ms after them.
        clock.onExchange(now, SENDER_T0 + (now - T0) + 150 * MS,
                SENDER_T0 + (now - T0) + 150 * MS, now);
        for (int i = 0; i < 600; i++) {
            now += PICTURE_NS;
            rules.onDecoded(clock, SENDER_T0 + (now + 90 * MS - T0), now - 10 * MS, 0, now);
        }
        assertEquals(110 * MS, delay.currentNs());
    }

    @Test public void whileTheClockOfTheSenderIsUnknownArrivalsTellNothing() {
        // No exchange yet: sender times mean nothing here, however late they look.
        assertFalse(clock.known());
        for (int i = 0; i < 600; i++) {
            now += PICTURE_NS;
            rules.onDecoded(clock, now - 60 * MS, now - 10 * MS, 0, now);
        }
        assertEquals(0, delay.currentNs());
        assertFalse(delay.requireForAudio(-120 * MS, 60 * MS));
        // Once it is known they are counted from the first.
        measureClock();
        decoded(156, 60 * MS, 10 * MS);
        assertEquals(0, delay.currentNs());
        decoded(1, 60 * MS, 10 * MS);
        assertEquals(110 * MS, delay.currentNs());
    }

    @Test public void aSlowDecoderRaisesTheDelayOnceForAllThePicturesNeed() {
        measureClock();
        // Stamped 100 ms ahead and 110 ms in the decoder: out 10 ms after their deadline.
        // The rule of the decoder speaks first, after two seconds, and asks for 30 ms; the
        // pictures are known by then to need 10 + 30 + 20 ms as they come.
        decoded(3_000, 10 * MS, 110 * MS);
        assertEquals(60 * MS, delay.currentNs());
        assertEquals(List.of("Playback delay raised to 60 ms: pictures left the decoder 10 ms "
                + "after their deadline"), lines);
    }

    @Test public void aNewDecoderIsMeasuredFromItsFirstPicture() {
        measureClock();
        // A second and a half of pictures the decoder gave back late, then another decoder:
        // its pictures are not added to the run of the one before, which would have been
        // two seconds long after half a second more.
        decoded(90, 10 * MS, 110 * MS);
        rules.onDecoderStarted();
        decoded(60, 10 * MS, 110 * MS);
        assertEquals(List.of(), lines);
        assertEquals(0, delay.currentNs());
    }

    @Test public void aNewSessionForgetsThePicturesOfTheOneBefore() {
        measureClock();
        decoded(150, 60 * MS, 10 * MS);
        rules.onSessionOpened();
        delay.reset();
        decoded(156, 60 * MS, 10 * MS);
        assertEquals(0, delay.currentNs());
        decoded(1, 60 * MS, 10 * MS);
        assertEquals(110 * MS, delay.currentNs());
    }

    @Test public void aStreamOfPicturesThatEndedHoldsTheDelayNoLonger() {
        measureClock();
        decoded(600, 60 * MS, 10 * MS);
        assertEquals(110 * MS, delay.currentNs());
        // The delay was raised for the pictures: the sound cannot take it back.
        assertFalse(delay.giveBack(SOUND, -40 * MS, now));
        rules.onStreamClosed();
        assertTrue(delay.giveBack(SOUND, -40 * MS, now));
        assertEquals(100 * MS, delay.currentNs());
        // Nor is what they told they need counted in a raise made afterwards.
        assertTrue(delay.requireForAudio(20 * MS, 60 * MS));
        assertEquals(120 * MS, delay.currentNs());
    }
}
