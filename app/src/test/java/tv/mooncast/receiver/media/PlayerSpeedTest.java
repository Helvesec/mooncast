package tv.mooncast.receiver.media;

import static org.junit.Assert.assertEquals;

import java.util.Arrays;
import org.junit.Test;
import tv.mooncast.receiver.airplay.ReceiverLog;

public class PlayerSpeedTest {
    /** A player plays at 1 from its start: only another speed is passed on, once. */
    @Test public void onlyAChangeOfSpeedReachesThePlayer() {
        NotingPlayer player = new NotingPlayer(null);
        PlayerSpeed speed = new PlayerSpeed();
        speed.apply(player, 1, ReceiverLog.NONE);
        speed.apply(player, 2, ReceiverLog.NONE);
        speed.apply(player, 2, ReceiverLog.NONE);
        speed.apply(player, 1, ReceiverLog.NONE);
        assertEquals(Arrays.asList(2f, 1f), player.speeds);
    }

    /** A speed the player refuses is asked again: it still plays at the one it had. */
    @Test public void aRefusedSpeedIsAskedAgain() {
        NotingPlayer player = new NotingPlayer(null);
        PlayerSpeed speed = new PlayerSpeed();
        player.refusesSpeed = true;
        speed.apply(player, 2, ReceiverLog.NONE);
        player.refusesSpeed = false;
        speed.apply(player, 2, ReceiverLog.NONE);
        assertEquals(Arrays.asList(2f), player.speeds);
    }
}
