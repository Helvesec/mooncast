package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.view.KeyEvent;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.media.ViewerCommand;
import tv.mooncast.receiver.music.CardRemote;

/** The direct clip uses the same remote navigation as a clip over a music session. */
public class ClipCardOrdersTest {
    private final List<String> done = new ArrayList<>();
    private final List<Runnable> later = new ArrayList<>();
    private final List<CardRemote.Stop> marks = new ArrayList<>();
    private final ClipCardOrders orders = new ClipCardOrders(() -> done.add("open"),
            order -> done.add(order.name()), () -> done.add("hide"));
    private final LaidCardRemote remote = new LaidCardRemote(marks::add,
            (task, delayMs) -> later.add(task), () -> true, orders, ReceiverLog.NONE, 400);
    private long now;

    private void press(int key) {
        now += 100;
        assertTrue(remote.key(key, true, 0, now));
        assertTrue(remote.key(key, false, 0, now + 20));
    }

    @Test public void theFrameReopensTheClipAndReturnsTheRemote() {
        remote.take();
        press(KeyEvent.KEYCODE_DPAD_CENTER);
        assertEquals(List.of("open"), done);
        assertFalse(remote.holds());
        assertEquals(java.util.Arrays.asList(CardRemote.Stop.FRAME, null), marks);
    }

    @Test public void theBarAndButtonCommandTheClipPlayer() {
        remote.take();
        press(KeyEvent.KEYCODE_DPAD_DOWN);
        press(KeyEvent.KEYCODE_DPAD_LEFT);
        press(KeyEvent.KEYCODE_DPAD_RIGHT);
        press(KeyEvent.KEYCODE_DPAD_DOWN);
        press(KeyEvent.KEYCODE_DPAD_CENTER);
        assertEquals(List.of("BACK", "FORWARD", "PLAY_PAUSE"), done);
    }

    @Test public void backLeavesTheClipCardAvailableToReopenItsPicture() {
        remote.take();
        press(KeyEvent.KEYCODE_BACK);
        for (Runnable task : new ArrayList<>(later)) task.run();
        assertTrue(done.isEmpty());
        assertFalse(remote.holds());
    }

    @Test public void liftingTheCardStopsPendingRepeatsAndItsLinkToTheService() {
        CardRemoteLink link = new CardRemoteLink();
        List<Boolean> visible = new ArrayList<>();
        link.connected(visible::add);
        link.laid(remote);
        link.card().take();
        press(KeyEvent.KEYCODE_DPAD_DOWN);
        assertTrue(remote.key(KeyEvent.KEYCODE_DPAD_RIGHT, true, 0, 300));
        assertEquals(List.of("FORWARD"), done);
        link.lifted(remote);
        remote.lifted();
        for (Runnable task : new ArrayList<>(later)) task.run();
        remote.take();
        assertFalse(remote.holds());
        assertEquals(List.of("FORWARD"), done);
        assertEquals(List.of(false, true, false), visible);
        assertEquals(null, link.card());
    }

    @Test public void everyOrderBindingHasOneDestination() {
        orders.musicPlayPause();
        orders.clipOrder(ViewerCommand.PAUSE);
        orders.hide();
        assertEquals(List.of("PLAY_PAUSE", "PAUSE", "hide"), done);
    }
}
