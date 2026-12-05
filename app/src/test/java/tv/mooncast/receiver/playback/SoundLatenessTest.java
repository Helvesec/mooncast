package tv.mooncast.receiver.playback;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.Test;
import tv.mooncast.receiver.airplay.ReceiverLog;

public class SoundLatenessTest {
    private static final long MS = 1_000_000L;
    private static final int RATE = 44100;

    private static final class FakeLog implements ReceiverLog {
        final List<String> lines = new ArrayList<>();

        @Override public void info(String message) { lines.add(message); }
        @Override public void warn(String message, Throwable cause) { lines.add(message); }
    }

    private final PlaybackDelay delay = new PlaybackDelay();
    private final SpareRoom spare = new SpareRoom(delay, PlaybackDelay.Medium.SOUND);
    private final AudioOutputTimeline timeline = new AudioOutputTimeline(RATE);
    private final PlaybackStats stats = new PlaybackStats(false);
    private final FakeLog log = new FakeLog();
    private final SoundLateness lateness =
            new SoundLateness(delay, spare, timeline, stats, log);
    private long now = 31_000 * MS;
    /** What the output counts of the times it had nothing to play. */
    private int underruns;

    /** The output reports that it presents a sample 80 ms after it takes it. */
    private void outputMeasured() {
        timeline.onReport(0, now, RATE * 80 / 1000, 10 * RATE, now);
        assertTrue(timeline.latencyMeasured());
        assertEquals(80 * MS, timeline.latencyNs());
    }

    /** 70 ms for the pictures, which have room since; the sound had told it had room too. */
    private void raisedForThePicturesThatHaveRoomSince() {
        assertTrue(delay.requireForLatePictures(50 * MS, 0));
        assertEquals(70 * MS, delay.currentNs());
        assertFalse(delay.giveBack(PlaybackDelay.Medium.SOUND, -46 * MS, now));
    }

    /** Sound handed over {@code lagNs} after its sender time is cut, {@code afterNs} on. */
    private void cut(long afterNs, long lagNs) {
        now += afterNs;
        lateness.onCut(now, lagNs, underruns);
    }

    private long lateAtOutput() {
        Matcher field = Pattern.compile(" late_at_output=(\\d+)")
                .matcher(stats.report(delay.currentNs()));
        assertTrue(field.find());
        return Long.parseLong(field.group(1));
    }

    private int linesStartingWith(String start) {
        int count = 0;
        for (String line : log.lines) {
            if (line.startsWith(start)) count++;
        }
        return count;
    }

    @Test public void soundCutThoughHandedOverInTimeHoldsTheDelayAndIsLateAtTheOutput() {
        outputMeasured();
        raisedForThePicturesThatHaveRoomSince();
        // It is cut all the same, at the output: -166 + 80 ms is well within 70 ms.
        cut(0, -166 * MS);
        cut(1_500 * MS, -166 * MS);
        cut(1_500 * MS, -166 * MS);
        assertEquals(70 * MS, delay.currentNs());
        // The pictures have room now, but the sound's word was taken back.
        assertFalse(delay.giveBack(PlaybackDelay.Medium.PICTURES, 0, now));
        assertEquals(70 * MS, delay.currentNs());
        assertEquals(3, lateAtOutput());
    }

    @Test public void soundHandedOverTooLateHoldsTheDelayAndIsNotLateAtTheOutput() {
        outputMeasured();
        raisedForThePicturesThatHaveRoomSince();
        // Three moments of sound handed over 30, 90 and 50 ms after its sender time: a delay
        // of 170 ms would have had it on time. It is not raised for it, and the output is not
        // the one that was late.
        cut(0, 30 * MS);
        cut(1_500 * MS, 90 * MS);
        cut(1_500 * MS, 50 * MS);
        assertEquals(70 * MS, delay.currentNs());
        assertFalse(delay.giveBack(PlaybackDelay.Medium.PICTURES, 0, now));
        // Nor for sound later than any delay reaches.
        cut(1_500 * MS, 450 * MS);
        assertFalse(delay.giveBack(PlaybackDelay.Medium.PICTURES, 0, now += 5_000 * MS));
        assertEquals(70 * MS, delay.currentNs());
        assertEquals(0, lateAtOutput());
        assertEquals(List.of(), log.lines);
    }

    @Test public void soundHandedOverJustInTimeIsLateAtTheOutput() {
        outputMeasured();
        raisedForThePicturesThatHaveRoomSince();
        // 10 ms ahead of its sender time, on an output that takes 80 ms: just in time on 70.
        cut(0, -10 * MS);
        assertEquals(1, lateAtOutput());
        assertEquals("Sound is late at the output though it was handed over 0 ms sooner than"
                + " it had to be, and the output did not run dry since the look before: it"
                + " lost that time itself, after this app, 1 so far: no delay makes up for that",
                log.lines.get(0));
    }

    @Test public void soundLateOnAnOutputThatRanDryIsTheDoingOfThisDevice() {
        outputMeasured();
        // The output had nothing to play twice since the sound was last measured: the time
        // was lost before it, by a writer held up, as when the app is stopped for 300 ms.
        underruns = 3;
        lateness.looked(1);
        cut(0, -166 * MS);
        assertEquals(1, lateAtOutput());
        assertEquals("Sound is late at the output though it was handed over 86 ms sooner than"
                + " it had to be, and the output ran dry 2 times since the look before: this"
                + " device was late to write it, 1 so far: no delay makes up for that",
                log.lines.get(0));
        // Once only, said so.
        lateness.looked(3);
        underruns = 4;
        for (int i = 0; i < 3; i++) cut(1_000 * MS, -166 * MS);
        assertEquals("Sound is late at the output though it was handed over 86 ms sooner than"
                + " it had to be, and the output ran dry once since the look before: this"
                + " device was late to write it, 2 so far: no delay makes up for that",
                log.lines.get(1));
    }

    @Test public void soundLateOnAnOutputThatDidNotRunDryIsTheDoingOfTheOutput() {
        outputMeasured();
        // The output counted underruns long ago, and none since the last look: it had its
        // sound, and lost the time after this app, as the emulator's on 19 November.
        underruns = 5;
        lateness.looked(5);
        cut(0, -1_767 * MS);
        assertEquals(List.of("Sound is late at the output though it was handed over 1687 ms"
                + " sooner than it had to be, and the output did not run dry since the look"
                + " before: it lost that time itself, after this app, 1 so far: no delay makes"
                + " up for that"), log.lines);
    }

    @Test public void anOutputOpenedAnewCountsItsUnderrunsFromZero() {
        outputMeasured();
        lateness.looked(7);
        underruns = 1;
        cut(0, -166 * MS);
        assertTrue(log.lines.get(0), log.lines.get(0).contains("ran dry once"));
    }

    @Test public void aMomentOfSoundLateAtTheOutputLastsASecondFromItsFirstCut() {
        outputMeasured();
        // Cut ten times in less than a second: one moment.
        for (int i = 0; i < 10; i++) cut(i == 0 ? 0 : 99 * MS, -166 * MS);
        assertEquals(1, lateAtOutput());
        // Cuts 0.7 s apart: a moment begins at every other one.
        for (int i = 0; i < 4; i++) cut(700 * MS, -166 * MS);
        assertEquals(3, lateAtOutput());
    }

    @Test public void soundLateAtTheOutputIsToldAtEachPowerOfTwo() {
        outputMeasured();
        assertTrue(delay.requireForLatePictures(50 * MS, 0));
        for (int i = 0; i < 9; i++) cut(1_000 * MS, -166 * MS);
        assertEquals(9, lateAtOutput());
        assertEquals(4, linesStartingWith("Sound is late at the output"));
        assertEquals("Sound is late at the output though it was handed over 156 ms sooner"
                + " than it had to be, and the output did not run dry since the look before:"
                + " it lost that time itself, after this app, 8 so far: no delay makes up for"
                + " that", log.lines.get(3));
        assertEquals(70 * MS, delay.currentNs());
    }

    @Test public void theRoomOfTheSoundIsCountedAfreshFromTheLastCut() {
        outputMeasured();
        raisedForThePicturesThatHaveRoomSince();
        // The sound looks at its room once every slice of 100 ms; it is cut at the 60th.
        long slice = 0;
        for (; slice < 60; slice++) {
            assertFalse(spare.look(0, slice, now += 100 * MS));
            assertFalse(delay.giveBack(PlaybackDelay.Medium.PICTURES, 0, now));
        }
        cut(0, -166 * MS);
        // Ten seconds of room after it, and not before, a step is taken back.
        for (; slice < 160; slice++) {
            assertFalse("slice " + slice, spare.look(0, slice, now += 100 * MS));
            assertFalse(delay.giveBack(PlaybackDelay.Medium.PICTURES, 0, now));
        }
        assertEquals(70 * MS, delay.currentNs());
        assertTrue(spare.look(0, slice, now += 100 * MS));
        assertEquals(60 * MS, delay.currentNs());
    }

    @Test public void onAnOutputNotMeasuredYetACutHoldsNothing() {
        raisedForThePicturesThatHaveRoomSince();
        // When it presents a sample is not known: whether the sound was handed over in time
        // is not either. Its cut takes back nothing it told.
        cut(0, -166 * MS);
        assertTrue(delay.giveBack(PlaybackDelay.Medium.PICTURES, 0, now));
        assertEquals(60 * MS, delay.currentNs());
        // Nor is it counted as late at the output.
        assertEquals(0, lateAtOutput());
        assertEquals(List.of(), log.lines);
        // Once it is measured, a cut holds the delay.
        outputMeasured();
        cut(1_500 * MS, -166 * MS);
        assertFalse(delay.giveBack(PlaybackDelay.Medium.PICTURES, 0, now += 5_000 * MS));
        assertEquals(60 * MS, delay.currentNs());
    }
}
