package tv.mooncast.receiver.music;

import static org.junit.Assert.*;
import java.util.List;
import org.junit.Test;

/** Exact targets for the measured remote: first repeat at 394 ms, then every 50 ms. */
public final class BarAimAccelerationTest {
    @Test public void exactHoldsOnShortAndLongTracksWhilePlayingAndPaused() {
        long[] lengths = {240_000, 4_560_000};
        long[] durations = {1_000, 2_000, 3_000, 5_000};
        long[][] pausedTargets = {{110_000, 210_000, 239_000, 239_000},
                {110_000, 210_000, 360_000, 960_000}};
        for (int length = 0; length < lengths.length; length++) {
            for (boolean paused : new boolean[] {false, true}) {
                for (int hold = 0; hold < durations.length; hold++) {
                    MeasuredBarSender rig = new MeasuredBarSender();
                    rig.duration = lengths[length];
                    rig.silent();
                    rig.pause(paused);
                    rig.down(0, true, 0);
                    int repeats = 0;
                    for (long at = 394; at <= durations[hold]; at += 50)
                        rig.down(at, true, ++repeats);
                    rig.up(durations[hold], true);
                    long expected = Math.min(lengths[length] - 1_000,
                            pausedTargets[length][hold] + (paused ? 0 : durations[hold]));
                    assertEquals(length + "/" + paused + "/" + durations[hold],
                            expected, rig.aim.shownPositionMs());
                    rig.at(durations[hold] + 300);
                    long finalTarget = Math.min(lengths[length] - 1_000,
                            expected + (paused ? 0 : 300));
                    assertEquals(List.of(70_000L, finalTarget), rig.targets());
                }
            }
        }
    }

    @Test public void everyStepOfAShortHoldIsCappedAtOneTenthEvenAfterThreeSeconds() {
        MeasuredBarSender rig = new MeasuredBarSender(-230, 120_000);
        rig.duration = 240_000;
        rig.silent();
        rig.pause(true);
        rig.down(0, false, 0);
        rig.down(1_000, true, 1);
        assertEquals(130_000, rig.aim.shownPositionMs());
        rig.down(2_000, false, 2);
        assertEquals(106_000, rig.aim.shownPositionMs());
        rig.down(3_000, true, 3);
        assertEquals(130_000, rig.aim.shownPositionMs());
        rig.down(4_000, false, 4);
        assertEquals(106_000, rig.aim.shownPositionMs());
        rig.down(5_000, true, 5);
        assertEquals(130_000, rig.aim.shownPositionMs());
    }

    @Test public void aFreshPressAfterAHoldAndThreeDistinctPressesStillStepTenSeconds() {
        MeasuredBarSender rig = new MeasuredBarSender();
        rig.pause(true);
        rig.down(0, true, 0);
        rig.down(1_000, true, 1);
        rig.down(1_100, true, 0);
        assertEquals(100_000, rig.aim.shownPositionMs());
        rig = new MeasuredBarSender();
        rig.pause(true);
        rig.tap(0, true);
        rig.tap(115, true);
        rig.tap(230, true);
        assertEquals(90_000, rig.aim.shownPositionMs());
    }

    @Test public void processingDelayDoesNotChangeTheHeldDuration() {
        MeasuredBarSender rig = new MeasuredBarSender();
        rig.pause(true);
        rig.at(1_900);
        rig.aim.side(true, 0, 0);
        rig.aim.side(true, 1, 394);
        rig.aim.side(true, 2, 594);
        rig.aim.side(true, 3, 994);
        assertEquals(100_000, rig.aim.shownPositionMs());
        rig.aim.side(true, 4, 1_194);
        assertEquals(120_000, rig.aim.shownPositionMs());
    }
}
