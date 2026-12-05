package tv.mooncast.receiver.media;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.Timeout;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.airplay.TestPhotos;

/**
 * The photos a sender asks for while a picture is being decoded. Each is answered at once
 * and may be 32 MiB; they waited one behind the other, each holding its bytes, for a
 * decoding that takes seconds when a picture is very large: as many as a sender sent
 * meanwhile, and all the memory there is. Only the last asked is ever shown, so only the
 * last waits.
 */
public class PhotoBacklogTest {
    @Rule public final Timeout limit = Timeout.seconds(30);

    private final HandRunThread thread = new HandRunThread();
    private final List<Integer> read = new ArrayList<>();
    private final CountDownLatch firstBegun = new CountDownLatch(1);
    private final CountDownLatch firstMayEnd = new CountDownLatch(1);
    private final MediaPresenter presenter = new MediaPresenter(thread, reports -> null,
            SenderRelay.relays(thread, ReceiverLog.NONE), new MediaPresenter.Host() {
                @Override public void openMediaScreen() {}
                @Override public void onViewerLeft() {}
            }, ReceiverLog.NONE, 1920, 1080, data -> {
                // The length of a photo is its number here; none of them is a picture.
                synchronized (read) {
                    read.add(data.length);
                    read.notifyAll();
                }
                if (data.length == 1) {
                    firstBegun.countDown();
                    try {
                        firstMayEnd.await();
                    } catch (InterruptedException stopped) {
                        Thread.currentThread().interrupt();
                    }
                }
                return null;
            });

    private List<Integer> readOnce(int count) throws InterruptedException {
        long deadline = System.nanoTime() + 10_000_000_000L;
        synchronized (read) {
            while (read.size() < count && System.nanoTime() < deadline) read.wait(100);
            return new ArrayList<>(read);
        }
    }

    @Test public void photosAskedWhileOneIsDecodedDoNotWaitOneBehindTheOther()
            throws Exception {
        presenter.onPhoto(TestPhotos.of(new byte[1], "1"));
        assertTrue(firstBegun.await(10, TimeUnit.SECONDS));
        // The first is slow to decode, and its sender, or another, goes on sending.
        for (int number = 2; number <= 50; number++) {
            presenter.onPhoto(TestPhotos.of(new byte[number], String.valueOf(number)));
        }
        firstMayEnd.countDown();
        assertEquals(List.of(1, 50), readOnce(2));
        // Nothing else was waiting: a photo asked now is the next one read.
        presenter.onPhoto(TestPhotos.of(new byte[51], "51"));
        assertEquals("the first, the last of those that waited, and the next",
                List.of(1, 50, 51), readOnce(3));
        Thread.sleep(200);
        assertEquals(List.of(1, 50, 51), readOnce(3));
        presenter.shutdown();
    }
}
