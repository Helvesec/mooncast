package tv.mooncast.receiver.media;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.lang.reflect.Proxy;
import org.junit.Test;

/** What a player says of where its video may be moved, as whoever moves it reads it. */
public class MovesTest {
    private static NotingPlayer player(long earliestMs, long latestMs) {
        NotingPlayer player = new NotingPlayer(null);
        player.earliestMs = earliestMs;
        player.latestMs = latestMs;
        return player;
    }

    /** A player that refuses whatever it is asked, as one that broke does. */
    private static PlatformPlayer refusing() {
        return (PlatformPlayer) Proxy.newProxyInstance(PlatformPlayer.class.getClassLoader(),
                new Class<?>[] {PlatformPlayer.class}, (proxy, method, arguments) -> {
                    throw new IllegalStateException("the player is in no state to say");
                });
    }

    @Test public void aVideoMayBeMovedWhenItsPlayerNamesAPlaceToMoveTo() {
        assertTrue(Moves.possible(player(0, 45_000)));
        assertTrue(Moves.possible(player(600_000, 648_000)));
        // A stream that keeps one place only still names it.
        assertTrue(Moves.possible(player(600_000, 600_000)));
    }

    /** A file the player has no index for, and a stream it gives no edges of. */
    @Test public void aVideoIsNotMovedWhenItsPlayerNamesNoPlace() {
        assertFalse(Moves.possible(player(0, -1)));
        assertFalse(Moves.possible(player(600_000, -1)));
    }

    @Test public void aPlayerThatRefusesToSayIsNotMovedOnAGuess() {
        assertFalse(Moves.possible(refusing()));
        assertEquals(14_900, Moves.jump(refusing(), true, 14_900, true));
        assertEquals(14_900, Moves.jump(refusing(), false, 14_900, true));
    }

    /** A touch of the bar the same: the video stays where it is. */
    @Test public void aTouchOfTheBarOfAPlayerThatRefusesToSayGoesNowhere() {
        assertEquals(14_900, Moves.at(refusing(), 500, 14_900, 45_000));
        assertEquals(14_900, Moves.at(refusing(), 0, 14_900, 45_000));
    }

    @Test public void aJumpGoesWhereTheRuleOfTheJumpsSaysWithinWhatThePlayerSays() {
        assertEquals(24_900, Moves.jump(player(0, 45_000), true, 14_900, true));
        assertEquals(4_900, Moves.jump(player(0, 45_000), false, 14_900, true));
        assertEquals(44_000, Moves.jump(player(0, 45_000), true, 40_000, true));
        assertEquals(648_000, Moves.jump(player(600_000, 648_000), true, 641_000, false));
        assertEquals(14_900, Moves.jump(player(0, -1), true, 14_900, true));
        assertEquals(14_900, Moves.jump(player(0, -1), false, 14_900, true));
    }
}
