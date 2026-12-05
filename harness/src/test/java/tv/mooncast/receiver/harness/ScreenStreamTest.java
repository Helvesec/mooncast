package tv.mooncast.receiver.harness;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.TreeSet;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.Timeout;
import tv.mooncast.receiver.airplay.VideoFormat;
import tv.mooncast.receiver.airplay.VideoFrame;

public final class ScreenStreamTest {
    @Rule public final Timeout limit = Timeout.seconds(30);

    private ReceiverFixture fixture;
    private H264Clip clip;

    @Before public void start() throws Exception {
        fixture = new ReceiverFixture();
        clip = TestClip.load();
    }

    @After public void stop() {
        fixture.close();
    }

    @Test public void clipIsCutIntoOneAccessUnitPerPicture() {
        assertEquals(TestClip.FRAMES, clip.accessUnits().size());
        int keyFrames = 0;
        for (H264Clip.AccessUnit unit : clip.accessUnits()) if (unit.keyFrame) keyFrames++;
        assertEquals(3, keyFrames);
        assertTrue(clip.accessUnits().get(0).keyFrame);
    }

    @Test public void everyPictureArrivesInOrderByteForByte() throws Exception {
        FakeSender sender = fixture.streamingSender(new FakeSender.Options());
        // A second and a half of stream, so that the packet a sender writes every second to
        // show it is alive passes between two pictures.
        sender.startScreen(clip, 60, TestClip.FRAMES);

        assertTrue("sender finished", sender.screen().awaitFinished(10_000));
        assertNull(sender.screen().failure());
        assertTrue("a packet without picture was sent", sender.screen().heartbeatsSent() >= 1);
        assertTrue("all frames received\n" + fixture.log(),
                fixture.sink.await(() -> fixture.sink.videoFrameCount() == TestClip.FRAMES, 10_000));

        List<VideoFormat> formats = fixture.sink.videoFormats();
        assertEquals(1, formats.size());
        assertEquals(TestClip.WIDTH, formats.get(0).width);
        assertEquals(TestClip.HEIGHT, formats.get(0).height);
        assertArrayEquals(clip.spsAnnexB(), formats.get(0).sps);
        assertArrayEquals(clip.ppsAnnexB(), formats.get(0).pps);

        List<VideoFrame> frames = fixture.sink.videoFrames();
        long previousTime = Long.MIN_VALUE;
        for (int i = 0; i < TestClip.FRAMES; i++) {
            H264Clip.AccessUnit sent = clip.accessUnits().get(i);
            assertArrayEquals("picture " + i, sent.annexB(), frames.get(i).annexB);
            assertEquals("key frame flag of picture " + i, sent.keyFrame, frames.get(i).keyFrame);
            assertTrue("sender time of picture " + i + " goes forward",
                    frames.get(i).senderTimeNs > previousTime);
            previousTime = frames.get(i).senderTimeNs;
        }
        // The format is announced before the first picture, and nothing closed meanwhile.
        assertEquals(List.of("opened Fake Sender", "audioFormat PCM 44100 352",
                "videoFormat 640x360"), fixture.sink.events());
    }

    @Test public void picturesAreStampedAheadByTheLeadOfTheSender() throws Exception {
        FakeSender sender = fixture.streamingSender(new FakeSender.Options().screenLeadMs(100));
        sender.startScreen(clip, 60, 30);
        assertTrue("all frames received\n" + fixture.log(),
                fixture.sink.await(() -> fixture.sink.videoFrameCount() == 30, 10_000));

        // On loopback a picture arrives within a few milliseconds of being sent: what the
        // sender's clock showed at its arrival is that much past the instant it was stamped
        // at, and the stamp is 100 ms ahead of that instant.
        for (VideoFrame frame : fixture.sink.videoFrames()) {
            long aheadNs = frame.senderTimeNs - sender.clock().at(frame.arrivalNanoTime);
            assertTrue("stamped " + aheadNs + " ns ahead of its arrival",
                    aheadNs > 50_000_000L && aheadNs <= 100_000_000L);
        }
    }

    @Test public void blockedSinkHoldsTheSenderBackAndNothingIsLost() throws Exception {
        // Far more than the connection can buffer, so the sender must wait for the sink.
        long total = 100L * TestClip.FRAMES;
        int blockedAt = 5;
        CountDownLatch release = new CountDownLatch(1);
        AtomicInteger firstMismatch = new AtomicInteger(-1);
        List<byte[]> expected = new ArrayList<>();
        for (H264Clip.AccessUnit unit : clip.accessUnits()) expected.add(unit.annexB());
        fixture.sink.discardVideoFrames();
        fixture.sink.videoHook((index, frame) -> {
            if (index == blockedAt) release.await();
            if (!Arrays.equals(expected.get(index % expected.size()), frame.annexB)) {
                firstMismatch.compareAndSet(-1, index);
            }
        });
        FakeSender sender = fixture.streamingSender(
                new FakeSender.Options().screenSendBufferBytes(32 * 1024));
        sender.startScreen(clip, 0, total);

        // The sender is held back when its count stops moving short of the total.
        long stalledAt = -1;
        long deadline = System.nanoTime() + 15_000_000_000L;
        while (System.nanoTime() < deadline) {
            long before = sender.screen().framesSent();
            Thread.sleep(300);
            if (sender.screen().framesSent() == before) {
                stalledAt = before;
                break;
            }
        }
        assertTrue("sender stalled", stalledAt >= 0);
        assertTrue("sender stalled short of the total, at " + stalledAt, stalledAt < total);
        assertEquals(blockedAt, fixture.sink.videoFrameCount());

        release.countDown();
        assertTrue("sender finished", sender.screen().awaitFinished(20_000));
        assertNull(sender.screen().failure());
        assertTrue("all frames received, got " + fixture.sink.videoFrameCount(),
                fixture.sink.await(() -> fixture.sink.videoFrameCount() == total, 20_000));
        assertEquals("first frame that differs from what was sent", -1, firstMismatch.get());
    }

    @Test public void blockedSinkIsReleasedWhenTheSessionEnds() throws Exception {
        CountDownLatch blocked = new CountDownLatch(1);
        CountDownLatch interrupted = new CountDownLatch(1);
        fixture.sink.videoHook((index, frame) -> {
            if (index != 3) return;
            blocked.countDown();
            try {
                new CountDownLatch(1).await();
            } catch (InterruptedException released) {
                interrupted.countDown();
                throw released;
            }
        });
        FakeSender sender = fixture.streamingSender(new FakeSender.Options());
        sender.startScreen(clip, 0, TestClip.FRAMES);
        assertTrue("sink blocked on a frame", blocked.await(10, TimeUnit.SECONDS));

        assertTrue("receiver closed the connection", sender.teardownSession(5_000));

        assertTrue("blocked frame released", interrupted.await(5, TimeUnit.SECONDS));
        assertTrue(fixture.sink.awaitEvent("closed Fake Sender", 5_000));
        assertEquals("frames delivered", 3, fixture.sink.videoFrameCount());
        assertEquals(new TreeSet<>(), ReceiverFixture.awaitOnlyThreads(5_000, "airplay-accept"));
    }
}
