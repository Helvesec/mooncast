package tv.mooncast.receiver.playback;

import static org.junit.Assert.assertTrue;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.Test;
import tv.mooncast.receiver.airplay.MusicCommand;
import tv.mooncast.receiver.airplay.ReceiverLog;

/** An order taken is told to the sound without waiting for the renderer. */
public class AudioRendererOrderTest {
    @Test public void anOrderIsToldWhileThePlayerIsBeingClosed() throws Exception {
        AudioRenderer renderer = new AudioRenderer(new PlaybackDelay(),
                new PlaybackStats(false), ReceiverLog.NONE, new AudioPlayer.Devices() {});
        CountDownLatch told = new CountDownLatch(1);
        Thread answer = new Thread(() -> {
            renderer.onOrderTaken(MusicCommand.PLAY);
            told.countDown();
        });
        // Closing a player holds the renderer for up to a second.
        synchronized (renderer) {
            answer.start();
            assertTrue("the answer to the order waits", told.await(2, TimeUnit.SECONDS));
        }
        answer.join();
    }
}
