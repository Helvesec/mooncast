package tv.mooncast.receiver.harness;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.Timeout;
import tv.mooncast.receiver.airplay.SenderClock;

/** The receiver's idea of the sender's clock, against the clock the sender really has. */
public final class SenderClockTest {
    private static final long MEASURED_TOLERANCE_NS = 3_000_000L;
    private static final long ESTIMATED_TOLERANCE_NS = 5_000_000L;

    @Rule public final Timeout limit = Timeout.seconds(20);

    private ReceiverFixture fixture;
    private H264Clip clip;

    @Before public void start() throws Exception {
        fixture = new ReceiverFixture();
        clip = TestClip.load();
    }

    @After public void stop() {
        fixture.close();
    }

    @Test public void offsetIsMeasuredWithCompactTimingReplies() throws Exception {
        assertMeasured(new FakeSender.Options().clock(5_000_000_000_000L, 0));
    }

    @Test public void offsetIsMeasuredWithNtpTimingReplies() throws Exception {
        assertMeasured(new FakeSender.Options().timing(TimingLayout.NTP)
                .clock(123_456_789_000L, 0));
    }

    @Test public void offsetFollowsAClockThatDrifts() throws Exception {
        // 500 ppm is ten times what a poor crystal does; in the second this test lasts the
        // offset moves by half a millisecond, well inside the tolerance.
        assertMeasured(new FakeSender.Options().clock(40_000_000_000L, 500));
    }

    @Test public void offsetIsEstimatedFromArrivalsWhenTheSenderNeverAnswers() throws Exception {
        assertEstimated(new FakeSender.Options().timing(TimingLayout.SILENT)
                .clock(7_000_000_000_000L, 0));
        assertTrue("timing requests were sent to the silent port",
                ReceiverFixture.receiverThreads().contains("airplay-timing"));
    }

    @Test public void offsetIsEstimatedFromArrivalsWithoutATimingPort() throws Exception {
        assertEstimated(new FakeSender.Options().timing(TimingLayout.ABSENT)
                .clock(900_000_000_000L, 0));
        assertFalse(ReceiverFixture.receiverThreads().contains("airplay-timing"));
    }

    private void assertMeasured(FakeSender.Options options) throws Exception {
        FakeSender sender = fixture.streamingSender(options);
        SenderClock clock = fixture.sink.sessions().get(0).clock;
        sender.startScreen(clip, 60, 60);

        assertTrue("clock measured\n" + fixture.log(), Await.until(clock::measured, 5_000));
        assertTrue(sender.screen().awaitFinished(5_000));
        assertTrue(sender.timingAnswers() > 0);
        assertOffset(sender, clock, MEASURED_TOLERANCE_NS);
    }

    private void assertEstimated(FakeSender.Options options) throws Exception {
        FakeSender sender = fixture.streamingSender(options);
        SenderClock clock = fixture.sink.sessions().get(0).clock;
        assertFalse("nothing is known before the first picture", clock.known());
        sender.startScreen(clip, 60, 60);

        assertTrue(sender.screen().awaitFinished(5_000));
        assertTrue(fixture.sink.await(() -> fixture.sink.videoFrameCount() == 60, 5_000));
        assertTrue(clock.known());
        assertFalse(clock.measured());
        assertEquals(0, sender.timingAnswers());
        assertOffset(sender, clock, ESTIMATED_TOLERANCE_NS);
    }

    private static void assertOffset(FakeSender sender, SenderClock clock, long toleranceNs) {
        long error = clock.offsetNs() - sender.clock().offsetFromLocalNs();
        assertTrue("offset off by " + error + " ns", Math.abs(error) < toleranceNs);
        // The mapping the sink uses must agree: now on the sender is now here.
        long mapped = clock.toLocalNanoTime(sender.clock().nowNs()) - System.nanoTime();
        assertTrue("mapped time off by " + mapped + " ns", Math.abs(mapped) < toleranceNs);
    }
}
