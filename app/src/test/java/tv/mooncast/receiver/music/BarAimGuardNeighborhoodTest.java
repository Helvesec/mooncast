package tv.mooncast.receiver.music;

import static org.junit.Assert.*;
import org.junit.Test;

/** A paused BUSY restores both candidates still reachable by sender progress. */
public final class BarAimGuardNeighborhoodTest {
    @Test public void aStoppedLaneDoesNotAnnounceAnotherClockReturnWhenItBecomesImmobile() {
        MeasuredBarSender rig = new MeasuredBarSender();
        rig.silent();
        rig.onChanged = () -> rig.aim.shownPositionMs();
        rig.tap(0, true);
        rig.at(2_000);
        assertEquals(1, rig.journal.stream().filter(s ->
                s.startsWith("Bar aim clock reason=")).count());
        rig.delayedRefusal = tv.mooncast.receiver.airplay.MusicCommand.Result.CLOSED;
        rig.refusedAfterMs = 100;
        rig.down(3_000, true, 0);
        rig.at(3_100);
        assertEquals(BarAim.AppState.IMMOBILE, rig.aim.appState());
        assertEquals(rig.positionMs(), rig.aim.shownPositionMs());
        assertTrue(rig.journal.contains("Bar aim unavailable reason=closed"));
        assertTrue(rig.journal.stream().anyMatch(s ->
                s.startsWith("Bar aim expiration reason=transport_closed ")));
        assertEquals("the stopped lane already hid the target", 1,
                rig.journal.stream().filter(s -> s.startsWith("Bar aim clock reason=")).count());
        rig.up(3_200, true);
        rig.at(3_500);
        assertEquals(1, rig.journal.stream().filter(s ->
                s.startsWith("Bar aim clock reason=")).count());
    }

    @Test public void busyWhilePausedPreservesTheThirdOrderUntilTheReply() {
        MeasuredBarSender rig = new MeasuredBarSender();
        rig.silent();
        rig.pause(true);
        rig.tap(1_000, true);
        rig.tap(1_750, false);
        rig.busyUntil = 2_600;
        rig.down(2_500, true, 0);
        rig.at(2_520);
        rig.report(70_015);
        assertEquals(BarAim.AppState.MOVING, rig.aim.appState());
        assertFalse(rig.journal.stream().anyMatch(s -> s.contains("reason=superseded")));
    }
}
