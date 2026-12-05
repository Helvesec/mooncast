package tv.mooncast.receiver;

import static org.junit.Assert.*;

import android.view.KeyEvent;
import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.media.ViewerCommand;

/** The OK window must not absorb neighbouring explicit transport or arrow commands. */
public final class KeyGuardNeighborhoodTest {
    @Test public void explicitPlayAndPauseStayDistinctInsideTheOkWindow() throws Exception {
        MediaKeyReceptionTest.Rig rig = new MediaKeyReceptionTest.Rig();
        rig.key(KeyEvent.KEYCODE_DPAD_CENTER, 0, 1_000);
        rig.key(KeyEvent.KEYCODE_MEDIA_PLAY, 0, 1_040);
        rig.key(KeyEvent.KEYCODE_MEDIA_PAUSE, 0, 1_080);
        assertEquals(List.of(ViewerCommand.PLAY_PAUSE, ViewerCommand.PLAY,
                ViewerCommand.PAUSE), rig.orders());
        assertTrue(rig.logs().isEmpty());
    }

    @Test public void anArrowDoesNotArmTheOkWindow() throws Exception {
        MediaKeyReceptionTest.Rig rig = new MediaKeyReceptionTest.Rig();
        rig.key(KeyEvent.KEYCODE_DPAD_RIGHT, 0, 1_000);
        rig.key(KeyEvent.KEYCODE_DPAD_CENTER, 0, 1_121);
        assertEquals(List.of(ViewerCommand.FORWARD, ViewerCommand.PLAY_PAUSE), rig.orders());
        assertTrue(rig.logs().isEmpty());
    }

    @Test public void explicitVideoPlayDoesNotArmTheToggleWindow() throws Exception {
        MediaKeyReceptionTest.Rig rig = new MediaKeyReceptionTest.Rig();
        rig.key(KeyEvent.KEYCODE_MEDIA_PLAY, 0, 1_000);
        rig.key(KeyEvent.KEYCODE_DPAD_CENTER, 0, 1_121);
        assertEquals(List.of(ViewerCommand.PLAY, ViewerCommand.PLAY_PAUSE), rig.orders());
        assertTrue(rig.logs().isEmpty());
    }
}
