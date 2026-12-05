package tv.mooncast.receiver.airplay;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.Closeable;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.Timeout;

public final class AudioStreamReceiverTest {
    private static final int SAMPLES = 352;
    private static final long WRAP_32 = 1L << 32;

    @Rule public final Timeout limit = Timeout.seconds(20);

    private Rig rig;

    @After public void stop() {
        if (rig != null) rig.close();
    }

    @Test public void orderAndPositionsCarryOnAcrossBothWraps() throws Exception {
        rig = new Rig();
        long firstTimestamp = WRAP_32 - 3 * SAMPLES;
        for (int i = 0; i < 8; i++) {
            rig.sendFrame(65_533 + i, firstTimestamp + (long) i * SAMPLES, i);
        }

        List<AudioFrame> frames = rig.awaitFrames(8);
        for (int i = 0; i < 8; i++) {
            assertEquals("frame " + i, i, frames.get(i).payload[0]);
            assertEquals("position of frame " + i, firstTimestamp + (long) i * SAMPLES,
                    frames.get(i).samplePosition);
        }
        assertTrue(frames.get(7).samplePosition > WRAP_32);
    }

    @Test public void aFrameOvertakenAcrossTheWrapIsPutBackInPlace() throws Exception {
        rig = new Rig();
        long firstTimestamp = WRAP_32 - SAMPLES - 100;
        rig.sendFrame(65_534, firstTimestamp, 0);
        rig.awaitFrames(1);
        rig.sendFrame(0, firstTimestamp + 2 * SAMPLES, 2);
        rig.sendFrame(1, firstTimestamp + 3 * SAMPLES, 3);
        assertArrayEquals("the receiver asks for the one frame it missed",
                new byte[] {(byte) 0x80, (byte) 0xd5, 0, 1, (byte) 0xff, (byte) 0xff, 0, 1},
                rig.awaitResendRequest());
        rig.sendFrame(65_535, firstTimestamp + SAMPLES, 1);

        List<AudioFrame> frames = rig.awaitFrames(4);
        for (int i = 0; i < 4; i++) {
            assertFalse(frames.get(i).lost());
            assertEquals("frame " + i, i, frames.get(i).payload[0]);
            assertEquals(firstTimestamp + (long) i * SAMPLES, frames.get(i).samplePosition);
        }
    }

    @Test public void aFrameSentAgainOnTheControlPortFillsTheGap() throws Exception {
        rig = new Rig();
        rig.sendFrame(10, 10 * SAMPLES, 10);
        rig.awaitFrames(1);
        rig.sendFrame(12, 12 * SAMPLES, 12);
        byte[] request = rig.awaitResendRequest();
        assertEquals(11, (request[4] & 0xff) << 8 | (request[5] & 0xff));
        assertEquals(1, (request[6] & 0xff) << 8 | (request[7] & 0xff));
        rig.sendFrameAgain(11, 11 * SAMPLES, 11);

        List<AudioFrame> frames = rig.awaitFrames(3);
        for (int i = 0; i < 3; i++) {
            assertFalse(frames.get(i).lost());
            assertEquals(10 + i, frames.get(i).payload[0]);
            assertEquals((10L + i) * SAMPLES, frames.get(i).samplePosition);
        }
    }

    @Test public void aFrameThatComesTwiceIsHandedOverOnce() throws Exception {
        rig = new Rig();
        rig.sendFrame(10, 10L * SAMPLES, 10);
        rig.awaitFrames(1);
        rig.sendFrame(12, 12L * SAMPLES, 12);
        rig.awaitResendRequest();
        rig.sendFrameAgain(11, 11L * SAMPLES, 11);
        rig.awaitFrames(3);
        // The original of frame 11 was only late, and the network doubles frame 12: both
        // reach the data port after their frames were handed over.
        rig.sendFrame(11, 11L * SAMPLES, 11);
        rig.sendFrame(12, 12L * SAMPLES, 12);
        rig.sendFrame(13, 13L * SAMPLES, 13);
        rig.awaitFrames(4);
        // And frame 15 is doubled while it still waits behind the missing frame 14.
        rig.sendFrame(15, 15L * SAMPLES, 15);
        rig.sendFrame(15, 15L * SAMPLES, 15);
        rig.awaitResendRequest();
        rig.sendFrameAgain(14, 14L * SAMPLES, 14);

        List<AudioFrame> frames = rig.awaitFrames(6);
        assertEquals("the copies are not even taken in, and one request did for each frame",
                "6 frames, 2 recovered, 0 lost; 0 recovered after more than one request, "
                        + "2 requests, 0 sent again to no use", rig.receiver.statistics());
        // A copy taken in would be handed over once its wait for a "missing" frame is over.
        assertTrue("a frame was handed over twice", rig.staysAt(6, 200));
        for (int i = 0; i < 6; i++) {
            assertFalse(frames.get(i).lost());
            assertEquals(10 + i, frames.get(i).payload[0]);
            assertEquals((10L + i) * SAMPLES, frames.get(i).samplePosition);
        }
    }

    @Test public void framesAreTimedOnceASyncPacketTiesSamplesToTheSenderClock() throws Exception {
        rig = new Rig(false);
        // A Mac starts a song up to a second before its first synchronisation packet: these
        // frames wait for it and go out timed, in order, instead of being unplaceable.
        rig.sendFrame(1, 1_000, 1);
        rig.sendFrame(2, 1_000 + SAMPLES, 2);
        Thread.sleep(150);
        assertEquals("nothing goes out before the samples can be placed", 0, rig.frameCount());

        // Sample 1000 is due at 5 s on the sender's clock.
        rig.sendSync(1_000, 5L << 32);
        List<AudioFrame> timed = rig.awaitFrames(2);
        assertEquals(5_000_000_000L, timed.get(0).senderTimeNs);
        assertEquals(1, timed.get(0).payload[0]);
        assertEquals(5_000_000_000L + SAMPLES * 1_000_000_000L / 44_100, timed.get(1).senderTimeNs);
        rig.sendFrame(3, 1_000 + 2L * SAMPLES, 3);
        assertEquals(5_000_000_000L + 2L * SAMPLES * 1_000_000_000L / 44_100,
                rig.awaitFrames(3).get(2).senderTimeNs);

        rig.receiver.flush(FlushPoint.at(99));
        int before = rig.frameCount();
        // The sender pauses, then goes on from elsewhere.
        Thread.sleep(400);
        rig.sendFrame(7, 99, 77);
        Thread.sleep(150);
        assertEquals("after a pause the old synchronisation no longer applies, so the frame waits",
                before, rig.frameCount());
        rig.sendSync(99, 9L << 32);
        AudioFrame afterFlush = rig.awaitFrames(before + 1).get(before);
        assertEquals("a flush starts a new run at whatever comes next", 77, afterFlush.payload[0]);
        assertEquals(99, afterFlush.samplePosition);
        assertEquals(9_000_000_000L, afterFlush.senderTimeNs);
    }

    /**
     * How an iPhone opens a stream of music, as the trial of 18 November shows it: a
     * synchronisation packet, a FLUSH 22 ms later that names a sample 1.8 s ahead of the
     * packet's, the frames from that sample on, and the next packet only two seconds after the
     * first. The sender went on counting its samples through the FLUSH, so the packet before it
     * still times the frames: they must not wait for the next one, which comes after they are due.
     */
    @Test public void framesAfterAFlushThatFollowsASyncAreHandedOverBeforeTheyAreDue()
            throws Exception {
        rig = new Rig();
        // Sample 0 was due 10 ms ago, as "Audio sync: ... due in -10 ms" says.
        rig.senderLeads(-10_000_000L);
        rig.sendSyncSaying(0, 1L << 32, 77_175);
        rig.awaitSyncs(1);
        AtomicLong firstHandedNs = new AtomicLong(Long.MIN_VALUE);
        rig.onFrame(frame -> firstHandedNs.compareAndSet(Long.MIN_VALUE, System.nanoTime()));
        Thread.sleep(22);
        rig.receiver.flush(FlushPoint.at(79_308));
        long flushed = 79_308;
        long dueNs = System.nanoTime() - 32_000_000L + flushed * 1_000_000_000L / 44_100;
        for (int i = 0; i < 40; i++) rig.sendFrame(100 + i, flushed + (long) i * SAMPLES, i);
        // No packet one second later, as at 23:04:17, 23:12:54 and 23:14:03 that evening.
        Thread.sleep(1_978);
        long secondSync = 87_289;
        rig.sendSyncSaying(secondSync, (1L << 32) + secondSync * (1L << 32) / 44_100,
                secondSync + 77_175);
        AudioFrame first = rig.awaitFrames(1).get(0);
        long lateMs = (firstHandedNs.get() - dueNs) / 1_000_000L;
        assertTrue("the first frame after the FLUSH was handed over " + lateMs
                + " ms after it was due", lateMs < 0);
        assertEquals("the first sound after the flush", 0, first.payload[0]);
        assertEquals("timed by the packet before the flush",
                1_000_000_000L + flushed * 1_000_000_000L / 44_100, first.senderTimeNs);
    }

    /** The same, when frames reach the receiver between the packet and the FLUSH. */
    @Test public void framesAfterAFlushAreOnTimeEvenWhenFramesCameBeforeIt() throws Exception {
        rig = new Rig();
        rig.senderLeads(-10_000_000L);
        rig.sendSyncSaying(0, 1L << 32, 77_175);
        rig.awaitSyncs(1);
        for (int i = 0; i < 6; i++) rig.sendFrame(94 + i, 77_175 + (long) i * SAMPLES, 90 + i);
        rig.awaitFrames(6);
        Thread.sleep(22);
        rig.receiver.flush(FlushPoint.at(79_308));
        long flushed = 79_308;
        long dueNs = System.nanoTime() - 32_000_000L + flushed * 1_000_000_000L / 44_100;
        AtomicLong firstHandedNs = new AtomicLong(Long.MIN_VALUE);
        rig.onFrame(frame -> firstHandedNs.compareAndSet(Long.MIN_VALUE, System.nanoTime()));
        for (int i = 0; i < 40; i++) rig.sendFrame(100 + i, flushed + (long) i * SAMPLES, i);
        Thread.sleep(1_978);
        long secondSync = 87_289;
        rig.sendSyncSaying(secondSync, (1L << 32) + secondSync * (1L << 32) / 44_100,
                secondSync + 77_175);
        rig.awaitFrames(7);
        long lateMs = (firstHandedNs.get() - dueNs) / 1_000_000L;
        assertTrue("the first frame after the FLUSH was handed over " + lateMs
                + " ms after it was due", lateMs < 0);
    }

    /**
     * A sender that pauses stops counting its samples, and goes on from where it was: by the
     * packet before the pause, its next sample would be due as much too early as the pause lasted.
     */
    @Test public void framesAfterAFlushAndAPauseStillWaitForTheirOwnSync() throws Exception {
        rig = new Rig();
        rig.senderLeads(-10_000_000L);
        rig.sendSyncSaying(0, 1L << 32, 77_175);
        rig.awaitSyncs(1);
        for (int i = 0; i < 6; i++) rig.sendFrame(94 + i, 77_175 + (long) i * SAMPLES, 90 + i);
        rig.awaitFrames(6);
        rig.receiver.flush(FlushPoint.at(77_175 + 6L * SAMPLES));
        Thread.sleep(600);
        rig.sendFrame(100, 77_175 + 6L * SAMPLES, 1);
        assertTrue("a frame sent on after a pause waits for its own synchronisation",
                rig.staysAt(6, 300));
    }

    /**
     * The same with a FLUSH right after the packet and no frame between the two: what tells a
     * pause is where the sender goes on, not whether a frame came since the packet.
     */
    @Test public void aFlushRightAfterASyncThenAPauseStillWaitsForItsOwnSync() throws Exception {
        rig = new Rig();
        rig.senderLeads(-10_000_000L);
        rig.sendSyncSaying(0, 1L << 32, 77_175);
        rig.awaitSyncs(1);
        rig.receiver.flush(FlushPoint.at(77_175));
        Thread.sleep(600);
        rig.sendFrame(100, 77_175, 1);
        assertTrue("a frame sent on after a pause waits for its own synchronisation",
                rig.staysAt(0, 300));
        // Sample 77175 is due at 9 s of the sender's clock, says the packet that follows.
        rig.sendSyncSaying(77_175, 9L << 32, 77_175 + 352);
        AudioFrame resumed = rig.awaitFrames(1).get(0);
        assertEquals(9_000_000_000L, resumed.senderTimeNs);
    }

    /**
     * A frame sent before the FLUSH of a pause, still on its way when the FLUSH came, lies where
     * the sender was before the pause: it must not confirm the packet for the frames after it.
     */
    @Test public void aFrameOfBeforeAPauseThatComesAfterItsFlushDoesNotTimeTheResume()
            throws Exception {
        rig = new Rig();
        rig.senderLeads(-10_000_000L);
        rig.sendSyncSaying(0, 1L << 32, 77_175);
        rig.awaitSyncs(1);
        for (int i = 0; i < 6; i++) rig.sendFrame(94 + i, 77_175 + (long) i * SAMPLES, 90 + i);
        rig.awaitFrames(6);
        // The FLUSH names the frame the sender goes on from.
        rig.receiver.flush(FlushPoint.at(77_175 + 7L * SAMPLES));
        rig.sendFrame(100, 77_175 + 6L * SAMPLES, 96);
        Thread.sleep(600);
        // The sender stopped counting for 600 ms and goes on from where it was.
        rig.sendFrame(101, 77_175 + 7L * SAMPLES, 1);
        assertTrue("a frame sent on after a pause waits for its own synchronisation",
                rig.staysAt(6, 300));
        // Its own packet: the sample it goes on from is due at 9 s of the sender's clock.
        rig.sendSyncSaying(77_175 + 7L * SAMPLES, 9L << 32, 77_175 + 8L * SAMPLES);
        AudioFrame resumed = rig.awaitFrames(7).get(6);
        assertEquals("the frame sent before the FLUSH is discarded", 1, resumed.payload[0]);
        assertEquals("the frame after the pause is timed by the packet after the pause",
                9_000_000_000L, resumed.senderTimeNs);
        assertTrue(rig.staysAt(7, 100));
    }

    /** The same with a frame of before the FLUSH sent again on the control port after it. */
    @Test public void aFrameSentAgainAfterTheFlushOfAPauseDoesNotTimeTheResume()
            throws Exception {
        rig = new Rig();
        rig.senderLeads(-10_000_000L);
        rig.sendSyncSaying(0, 1L << 32, 77_175);
        rig.awaitSyncs(1);
        for (int i = 0; i < 5; i++) rig.sendFrame(94 + i, 77_175 + (long) i * SAMPLES, 90 + i);
        rig.awaitFrames(5);
        rig.receiver.flush(FlushPoint.at(77_175 + 6L * SAMPLES));
        rig.sendFrameAgain(99, 77_175 + 5L * SAMPLES, 95);
        Thread.sleep(600);
        rig.sendFrame(100, 77_175 + 6L * SAMPLES, 1);
        assertTrue("a frame sent on after a pause waits for its own synchronisation",
                rig.staysAt(5, 300));
        rig.sendSyncSaying(77_175 + 6L * SAMPLES, 9L << 32, 77_175 + 7L * SAMPLES);
        AudioFrame resumed = rig.awaitFrames(6).get(5);
        assertEquals("the frame sent again is discarded", 1, resumed.payload[0]);
        assertEquals("the frame after the pause is timed by the packet after the pause",
                9_000_000_000L, resumed.senderTimeNs);
        assertTrue(rig.staysAt(6, 100));
    }

    /**
     * A FLUSH that names no point cannot tell a frame sent before it from the first one sent
     * after it: whatever comes waits for the next packet, even where the packet before the
     * FLUSH says the sender is.
     */
    @Test public void framesAfterAFlushThatNamesNoPointWaitForTheNextSync() throws Exception {
        rig = new Rig();
        rig.senderLeads(-10_000_000L);
        rig.sendSyncSaying(0, 1L << 32, 77_175);
        rig.awaitSyncs(1);
        for (int i = 0; i < 6; i++) rig.sendFrame(94 + i, 77_175 + (long) i * SAMPLES, 90 + i);
        rig.awaitFrames(6);
        rig.receiver.flush(null);
        for (int i = 6; i < 12; i++) rig.sendFrame(94 + i, 77_175 + (long) i * SAMPLES, i);
        assertTrue("the frames after the FLUSH wait for a packet", rig.staysAt(6, 300));
        rig.sendSyncSaying(77_175 + 6L * SAMPLES, 9L << 32, 77_175 + 12L * SAMPLES);
        AudioFrame first = rig.awaitFrames(12).get(6);
        assertEquals(6, first.payload[0]);
        assertEquals(9_000_000_000L, first.senderTimeNs);
    }

    /**
     * A sender that names a point its frames never reach loses its sound only until it next
     * says where it is: the packet that follows ends the wait for the point.
     */
    @Test public void aFlushPointTheFramesNeverReachHoldsOnlyUntilTheNextSync()
            throws Exception {
        rig = new Rig();
        rig.sendFrame(1, 1_000, 1);
        rig.awaitFrames(1);
        rig.receiver.flush(FlushPoint.at(1_000 + 10L * 44_100));
        rig.sendFrame(2, 1_000 + SAMPLES, 2);
        assertTrue("a frame before the point is discarded", rig.staysAt(1, 200));
        rig.sendSync(1_000 + 2L * SAMPLES, 7L << 32);
        rig.awaitSyncs(1);
        rig.sendFrame(3, 1_000 + 2L * SAMPLES, 3);
        AudioFrame after = rig.awaitFrames(2).get(1);
        assertEquals(3, after.payload[0]);
        assertEquals(7_000_000_000L, after.senderTimeNs);
    }

    @Test public void aSenderThatNeverSynchronisesStillGetsItsFramesOut() throws Exception {
        rig = new Rig(false);
        rig.sendCountedRun(300);
        // Past the frames kept for a synchronisation packet, the oldest go out untimed, in order,
        // one for each frame too many.
        List<AudioFrame> frames = rig.awaitFrames(44);
        assertTrue("only the frames too many go out", rig.staysAt(44, 100));
        for (int i = 0; i < 44; i++) {
            assertEquals(Long.MIN_VALUE, frames.get(i).senderTimeNs);
            assertEquals(1_000 + (long) i * SAMPLES, frames.get(i).samplePosition);
        }
    }

    /**
     * A packet that comes after more frames than are kept for it, as the one of 23:12:55 nearly
     * did: the frames that went out to make room are the oldest, and the newest are still timed.
     */
    @Test public void whenTheSyncComesAfterMoreFramesThanAreKeptTheNewestAreStillTimed()
            throws Exception {
        rig = new Rig(false);
        rig.sendCountedRun(300);
        rig.sendSync(1_000, 5L << 32);
        List<AudioFrame> frames = rig.awaitFrames(300);
        int untimed = 0;
        for (AudioFrame frame : frames) if (frame.senderTimeNs == Long.MIN_VALUE) untimed++;
        assertEquals("frames handed over without a time", 44, untimed);
        assertEquals(5_000_000_000L + 44L * SAMPLES * 1_000_000_000L / 44_100,
                frames.get(44).senderTimeNs);
    }

    @Test public void theInstantOfASyncPacketCountsFrom1900LikeATimingReply() throws Exception {
        rig = new Rig(false);
        // What a Mac sends: sample 1000 is due at 5 s of the clock that stamps its frames,
        // written in NTP form, seventy years later.
        rig.sendSync(1_000, (5L + 2_208_988_800L) << 32);
        rig.awaitSyncs(1);
        rig.sendFrame(1, 1_000 + SAMPLES, 1);
        AudioFrame timed = rig.awaitFrames(1).get(0);
        assertEquals(5_000_000_000L + SAMPLES * 1_000_000_000L / 44_100, timed.senderTimeNs);
    }

    @Test public void aSyncPacketBeforeTheFirstFrameTimesItAcrossTheTimestampWrap()
            throws Exception {
        rig = new Rig(false);
        // Sample 0xffffff00 is due at 5 s; the stream starts 512 samples later, past the wrap.
        rig.sendSync(0xffff_ff00L, 5L << 32);
        rig.awaitSyncs(1);
        rig.sendFrame(1, 0x100, 1);

        AudioFrame first = rig.awaitFrames(1).get(0);
        assertEquals(5_000_000_000L + 512 * 1_000_000_000L / 44_100, first.senderTimeNs);

        // And the other way round: a sync packet just past the wrap, a first frame before it.
        rig.receiver.flush(null);
        rig.sendSync(0x100, 7L << 32);
        rig.awaitSyncs(2);
        rig.sendFrame(2, 0xffff_ff00L, 2);

        AudioFrame early = rig.awaitFrames(2).get(1);
        assertEquals(7_000_000_000L - 512 * 1_000_000_000L / 44_100, early.senderTimeNs);
    }

    @Test public void closeInterruptsAListenerThatWaitsWithAFrame() throws Exception {
        rig = new Rig();
        CountDownLatch inside = new CountDownLatch(1);
        AtomicBoolean interrupted = new AtomicBoolean();
        rig.onFrame(frame -> {
            inside.countDown();
            try {
                new CountDownLatch(1).await();
            } catch (InterruptedException released) {
                interrupted.set(true);
            }
        });
        rig.sendFrame(0, 0, 0);
        assertTrue(inside.await(5, TimeUnit.SECONDS));

        long start = System.nanoTime();
        rig.receiver.close();
        long waitedMs = (System.nanoTime() - start) / 1_000_000L;

        assertTrue("the listener was left waiting", interrupted.get());
        assertTrue("close took " + waitedMs + " ms: it sat out its whole wait", waitedMs < 1_500);
    }

    @Test public void aFlushDuringAFrameTheListenerKeepsDropsTheFramesBehindIt() throws Exception {
        rig = new Rig();
        CountDownLatch inside = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        rig.onFrame(frame -> {
            if (frame.payload[0] != 1) return;
            inside.countDown();
            try {
                release.await();
            } catch (InterruptedException ignored) {
                // The test releases the latch itself.
            }
        });
        rig.sendFrame(0, 0, 0);
        rig.awaitFrames(1);
        rig.sendFrame(2, 2L * SAMPLES, 2);
        rig.sendFrame(3, 3L * SAMPLES, 3);
        rig.awaitResendRequest();
        // Frames 2 and 3 are taken before frame 1 comes back on the other port, to a thread of
        // its own: a frame not yet taken when the run is forgotten is taken into the next one.
        rig.awaitCounted(3);
        // Frame 1 comes back and is kept by the listener; frames 2 and 3 are next in line.
        rig.sendFrameAgain(1, SAMPLES, 1);
        assertTrue(inside.await(5, TimeUnit.SECONDS));

        long start = System.nanoTime();
        rig.receiver.flush(null);
        long waitedMs = (System.nanoTime() - start) / 1_000_000L;
        release.countDown();
        rig.sendFrame(50, 99, 50);
        // The run after a flush is placed by its own synchronisation packet.
        rig.sendSync(99, 2L << 32);

        List<AudioFrame> frames = rig.awaitFrames(3);
        assertTrue("flush waited " + waitedMs + " ms for the listener", waitedMs < 1_500);
        assertEquals(1, frames.get(1).payload[0]);
        assertEquals("frames 2 and 3 were flushed, not handed over", 50, frames.get(2).payload[0]);
        assertEquals("a new run starts after the flush", 99, frames.get(2).samplePosition);
    }

    /**
     * How the bench plays a Mac that starts its music (sound-only): no synchronisation packet
     * yet, a first burst of 16 frames, and a FLUSH that names the first of them, which the
     * receiver handles after the burst came. The FLUSH asks to discard what comes before its
     * point: nothing here.
     */
    @Test public void soundAtTheFlushPointThatCameBeforeTheFlushIsNotForgotten() throws Exception {
        rig = new Rig(false);
        long first = 240_000_390L;
        for (int i = 0; i < 16; i++) rig.sendFrame(6_037 + i, first + (long) i * SAMPLES, i);
        rig.awaitCounted(16);
        rig.receiver.flush(FlushPoint.at(first, 6_037));
        for (int i = 16; i < 32; i++) rig.sendFrame(6_037 + i, first + (long) i * SAMPLES, i);
        rig.awaitCounted(32);
        rig.sendSync(first + 32L * SAMPLES, 5L << 32);
        List<AudioFrame> frames = rig.awaitFrames(32);
        assertEquals("the listener was not told to discard", 0, rig.flushes.get());
        for (int i = 0; i < 32; i++) {
            assertEquals("frame " + i, i, frames.get(i).payload[0]);
            assertEquals(first + (long) i * SAMPLES, frames.get(i).samplePosition);
        }
    }

    /**
     * The limit of it: when sound of before the point came too, the whole of what is in
     * flight goes, as it always did. The sound at the point or past it that came before the
     * FLUSH goes with it.
     */
    @Test public void aFlushPastTheStartOfTheSoundStillForgetsAllThatCameBeforeIt()
            throws Exception {
        rig = new Rig(false);
        long first = 240_000_390L;
        for (int i = 0; i < 16; i++) rig.sendFrame(6_037 + i, first + (long) i * SAMPLES, i);
        rig.awaitCounted(16);
        rig.receiver.flush(FlushPoint.at(first + 8L * SAMPLES, 6_045));
        for (int i = 16; i < 32; i++) rig.sendFrame(6_037 + i, first + (long) i * SAMPLES, i);
        rig.sendSync(first + 32L * SAMPLES, 5L << 32);
        List<AudioFrame> frames = rig.awaitFrames(16);
        assertTrue("no frame of before the FLUSH", rig.staysAt(16, 200));
        assertEquals(1, rig.flushes.get());
        for (int i = 0; i < 16; i++) assertEquals(16 + i, frames.get(i).payload[0]);
    }

    /**
     * An iPhone on 19 November, 09:27:19: its FLUSH was handled 2.4 s after the stream opened,
     * behind the cover it sent on the same connection, and named a sample behind the first one
     * it had sent. The sound was timed and playing: the listener is told nothing.
     */
    @Test public void aLateFlushOfSoundAlreadyHandedOverDiscardsNothing() throws Exception {
        rig = new Rig();
        long first = 818_172;
        for (int i = 0; i < 20; i++) rig.sendFrame(46_265 + i, first + (long) i * SAMPLES, i);
        rig.awaitFrames(20);
        rig.receiver.flush(FlushPoint.at(first - 29_255, 46_182));
        for (int i = 20; i < 40; i++) rig.sendFrame(46_265 + i, first + (long) i * SAMPLES, i);
        List<AudioFrame> frames = rig.awaitFrames(40);
        assertEquals("the listener was not told to discard", 0, rig.flushes.get());
        for (int i = 0; i < 40; i++) {
            assertEquals("frame " + i, i, frames.get(i).payload[0]);
            assertTrue("frame " + i + " is timed", frames.get(i).senderTimeNs != Long.MIN_VALUE);
        }
    }

    /**
     * Runs that the sender's synchronisation ended, otherwise than by a FLUSH: the first frame
     * no longer tells for the sound since. Here the sender went 30 s back, then came again 2 s
     * past its first sample, each time under the next numbers: the first frame and the last
     * lie at the point, but the frames between lie before it, and the FLUSH discards.
     */
    @Test public void aFlushAfterRunsTheSenderEndedDiscardsEvenAtTheFirstFrame()
            throws Exception {
        rig = new Rig(false);
        long first = 240_000_390L;
        for (int i = 0; i < 16; i++) rig.sendFrame(6_037 + i, first + (long) i * SAMPLES, i);
        rig.awaitCounted(16);
        long back = first - 30L * 44_100;
        rig.sendSync(back, 5L << 32);
        for (int i = 0; i < 16; i++) rig.sendFrame(6_053 + i, back + (long) i * SAMPLES, 16 + i);
        rig.awaitFrames(16);
        long again = first + 2L * 44_100;
        rig.sendSync(again, 6L << 32);
        for (int i = 0; i < 16; i++) rig.sendFrame(6_069 + i, again + (long) i * SAMPLES, 32 + i);
        List<AudioFrame> frames = rig.awaitFrames(32);
        for (int i = 0; i < 32; i++) assertEquals("frame " + i, 16 + i, frames.get(i).payload[0]);
        rig.receiver.flush(FlushPoint.at(first, 6_037));
        assertEquals("the listener is told to discard", 1, rig.flushes.get());
    }

    /** A frame numbered before the one the FLUSH names is of before it, whatever its timestamp. */
    @Test public void soundNumberedBeforeTheFlushPointIsForgottenEvenAtALaterTimestamp()
            throws Exception {
        rig = new Rig(false);
        long first = 240_000_390L;
        for (int i = 0; i < 16; i++) rig.sendFrame(6_037 + i, first + (long) i * SAMPLES, i);
        rig.awaitCounted(16);
        // The sender goes back to the first sample under new numbers.
        rig.receiver.flush(FlushPoint.at(first, 6_053));
        for (int i = 0; i < 16; i++) rig.sendFrame(6_053 + i, first + (long) i * SAMPLES, 50 + i);
        rig.sendSync(first + 16L * SAMPLES, 5L << 32);
        List<AudioFrame> frames = rig.awaitFrames(16);
        assertTrue(rig.staysAt(16, 200));
        for (int i = 0; i < 16; i++) assertEquals(50 + i, frames.get(i).payload[0]);
    }

    /**
     * A FLUSH the listener was told of at once, because it kept a frame longer than the FLUSH
     * waits, discards what is in flight even where it names the first frame: the listener
     * already let go of what it had.
     */
    @Test public void aFlushTheListenerWasToldOfAtOnceStillDiscards() throws Exception {
        rig = new Rig();
        CountDownLatch inside = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        rig.onFrame(frame -> {
            if (frame.payload[0] != 1) return;
            inside.countDown();
            try {
                release.await();
            } catch (InterruptedException ignored) {
                // The test releases the latch itself.
            }
        });
        rig.sendFrame(0, 0, 0);
        rig.awaitFrames(1);
        rig.sendFrame(2, 2L * SAMPLES, 2);
        rig.sendFrame(3, 3L * SAMPLES, 3);
        rig.awaitResendRequest();
        rig.awaitCounted(3);
        rig.sendFrameAgain(1, SAMPLES, 1);
        assertTrue(inside.await(5, TimeUnit.SECONDS));
        rig.receiver.flush(FlushPoint.at(0, 0));
        assertEquals("told at once", 1, rig.flushes.get());
        release.countDown();
        rig.sendFrame(50, 99, 50);
        rig.sendSync(99, 2L << 32);
        List<AudioFrame> frames = rig.awaitFrames(3);
        assertEquals("frames 2 and 3 were flushed, not handed over", 50, frames.get(2).payload[0]);
        assertEquals("and told again when the run was forgotten", 2, rig.flushes.get());
    }

    /** Receiver sockets on loopback, a sender's two sockets, and the frames handed over. */
    private static final class Rig implements Closeable, AudioStreamReceiver.Listener {
        private final InetAddress loopback = InetAddress.getLoopbackAddress();
        private final DatagramSocket senderData;
        private final DatagramSocket senderControl;
        /** The sockets of another sender, seen at the same address, that still sends. */
        private final DatagramSocket otherData;
        private final DatagramSocket otherControl;
        private final InetSocketAddress receiverData;
        private final InetSocketAddress receiverControl;
        private final List<AudioFrame> frames = new ArrayList<>();
        private volatile Consumer<AudioFrame> onFrame = frame -> { };
        private int syncsTaken;
        private final SenderClock clock = new SenderClock();
        final AudioStreamReceiver receiver;

        /** A stream whose sender has already said when its samples are due, as one does at once. */
        Rig() throws IOException, InterruptedException {
            this(true);
        }

        Rig(boolean synchronised) throws IOException, InterruptedException {
            this(synchronised, true);
        }

        /**
         * @param announced false for a sender whose control packets do not come from the
         *        address it announced, as through a relay
         */
        Rig(boolean synchronised, boolean announced) throws IOException, InterruptedException {
            DatagramSocket data = new DatagramSocket(new InetSocketAddress(loopback, 0));
            DatagramSocket control = new DatagramSocket(new InetSocketAddress(loopback, 0));
            senderData = new DatagramSocket(new InetSocketAddress(loopback, 0));
            senderControl = new DatagramSocket(new InetSocketAddress(loopback, 0));
            otherData = new DatagramSocket(new InetSocketAddress(loopback, 0));
            otherControl = new DatagramSocket(new InetSocketAddress(loopback, 0));
            receiverData = new InetSocketAddress(loopback, data.getLocalPort());
            receiverControl = new InetSocketAddress(loopback, control.getLocalPort());
            AudioFormat format = new AudioFormat(AudioFormat.Codec.PCM, 44_100, 2, SAMPLES);
            receiver = new AudioStreamReceiver(data, control, format, null, loopback,
                    announced ? senderControl.getLocalSocketAddress() : null, clock,
                    new ArrivalTiming(format, clock, new SoundLead(), SoundLead.ASSUMED_NS,
                            () -> false, ReceiverLog.NONE), this, () -> { },
                    new ReceiverLog() {
                        @Override public void info(String message) {
                            if (message.startsWith("Audio sync")) syncTaken();
                        }
                        @Override public void warn(String message, Throwable cause) { }
                    }, TestThreads.printing(), System::nanoTime);
            receiver.start();
            if (synchronised) {
                sendSync(0, 1L << 32);
                awaitSyncs(1);
                synchronized (this) {
                    syncsTaken = 0;
                }
            }
        }

        /**
         * Relates the sender's clock to this one by a timing exchange of 2 ms there and
         * back, so that sample 0, which the first synchronisation packet said to be due at
         * 1 s of the sender's clock, is due {@code leadNs} from now. Returns that instant.
         */
        long senderLeads(long leadNs) {
            long now = System.nanoTime();
            long offset = 1_000_000_000L - now - leadNs;
            clock.onExchange(now - 2_000_000L, now - 1_000_000L + offset,
                    now - 1_000_000L + offset, now);
            return now + leadNs;
        }

        private synchronized void syncTaken() {
            syncsTaken++;
            notifyAll();
        }

        /** Waits until the receiver has taken {@code count} sync packets; it logs the first four. */
        synchronized void awaitSyncs(int count) throws InterruptedException {
            long deadline = System.nanoTime() + 5_000_000_000L;
            while (syncsTaken < count) {
                long leftMs = (deadline - System.nanoTime()) / 1_000_000L;
                if (leftMs <= 0) throw new AssertionError("Only " + syncsTaken + " sync packets");
                wait(leftMs);
            }
        }

        /** Runs inside the receiver's callback, before the frame is recorded. */
        void onFrame(Consumer<AudioFrame> hook) { onFrame = hook; }

        @Override public void onAudioFrame(AudioFrame frame) {
            onFrame.accept(frame);
            synchronized (this) {
                frames.add(frame);
                notifyAll();
            }
        }

        /** How often the listener was told to discard what it was handed. */
        final AtomicInteger flushes = new AtomicInteger();

        @Override public void onAudioFlush() { flushes.incrementAndGet(); }

        synchronized int frameCount() { return frames.size(); }

        synchronized List<AudioFrame> awaitFrames(int count) throws InterruptedException {
            long deadline = System.nanoTime() + 5_000_000_000L;
            while (frames.size() < count) {
                long leftMs = (deadline - System.nanoTime()) / 1_000_000L;
                if (leftMs <= 0) {
                    throw new AssertionError("Only " + frames.size() + " of " + count + " frames");
                }
                wait(leftMs);
            }
            return new ArrayList<>(frames);
        }

        /** True if no frame beyond {@code count} is handed over within {@code waitMs}. */
        synchronized boolean staysAt(int count, long waitMs) throws InterruptedException {
            long deadline = System.nanoTime() + waitMs * 1_000_000L;
            long leftMs;
            while (frames.size() <= count
                    && (leftMs = (deadline - System.nanoTime()) / 1_000_000L) > 0) {
                wait(leftMs);
            }
            return frames.size() == count;
        }

        void sendFrame(int sequence, long timestamp, int marker) throws IOException {
            byte[] packet = framePacket(sequence, timestamp, marker);
            senderData.send(new DatagramPacket(packet, packet.length, receiverData));
        }

        void sendOtherFrame(int sequence, long timestamp, int marker) throws IOException {
            byte[] packet = framePacket(sequence, timestamp, marker);
            otherData.send(new DatagramPacket(packet, packet.length, receiverData));
        }

        void sendOtherSync(long timestamp, long ntpInstant) throws IOException {
            byte[] packet = syncPacket(timestamp, ntpInstant);
            otherControl.send(new DatagramPacket(packet, packet.length, receiverControl));
        }

        /**
         * Sends frames 1 to {@code count} of a stream whose first sample is 1000, a hundred at a
         * time, and waits until the receiver has counted each hundred before the next leaves.
         * Linux keeps some two hundred of these datagrams for a socket by default and drops the
         * rest of a burst that comes while the receiving thread waits for a processor. A
         * sender's frames come at the pace of the sound; what a test sends at once must fit.
         */
        void sendCountedRun(int count) throws IOException, InterruptedException {
            for (int i = 1; i <= count; i++) {
                sendFrame(i, 1_000 + (long) (i - 1) * SAMPLES, i);
                if (i % 100 == 0 || i == count) awaitCounted(i);
            }
        }

        /** Waits until the receiver has counted {@code count} frames as its stream's. */
        void awaitCounted(int count) throws InterruptedException {
            long deadline = System.nanoTime() + 5_000_000_000L;
            while (!receiver.statistics().startsWith(count + " frames")) {
                if (System.nanoTime() > deadline) {
                    throw new AssertionError(receiver.statistics() + ", not " + count);
                }
                Thread.sleep(2);
            }
        }

        void sendFrameAgain(int sequence, long timestamp, int marker) throws IOException {
            byte[] original = framePacket(sequence, timestamp, marker);
            byte[] packet = new byte[4 + original.length];
            packet[0] = (byte) 0x80;
            packet[1] = (byte) 0xd6;
            System.arraycopy(original, 0, packet, 4, original.length);
            senderControl.send(new DatagramPacket(packet, packet.length, receiverControl));
        }

        void sendSync(long timestamp, long ntpInstant) throws IOException {
            byte[] packet = syncPacket(timestamp, ntpInstant);
            senderControl.send(new DatagramPacket(packet, packet.length, receiverControl));
        }

        /** A packet that also says which sample the sender sends next, as an iPhone does. */
        void sendSyncSaying(long timestamp, long ntpInstant, long nextSent) throws IOException {
            byte[] packet = syncPacket(timestamp, ntpInstant);
            put32(packet, 16, nextSent);
            senderControl.send(new DatagramPacket(packet, packet.length, receiverControl));
        }

        private static byte[] syncPacket(long timestamp, long ntpInstant) {
            byte[] packet = new byte[20];
            packet[0] = (byte) 0x80;
            packet[1] = (byte) 0xd4;
            put32(packet, 4, timestamp);
            NtpTime.put(packet, 8, ntpInstant);
            put32(packet, 16, timestamp);
            return packet;
        }

        byte[] awaitResendRequest() throws IOException {
            byte[] buffer = new byte[64];
            DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
            senderControl.setSoTimeout(5_000);
            senderControl.receive(packet);
            return java.util.Arrays.copyOf(buffer, packet.getLength());
        }

        /** The resend requests that reach the sender within {@code waitMs} from now. */
        List<byte[]> resendRequestsWithin(int waitMs) throws IOException {
            List<byte[]> requests = new ArrayList<>();
            byte[] buffer = new byte[64];
            long deadline = System.nanoTime() + waitMs * 1_000_000L;
            long leftNs;
            while ((leftNs = deadline - System.nanoTime()) > 0) {
                DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
                senderControl.setSoTimeout((int) Math.max(1, leftNs / 1_000_000L));
                try {
                    senderControl.receive(packet);
                } catch (java.net.SocketTimeoutException over) {
                    break;
                }
                requests.add(java.util.Arrays.copyOf(buffer, packet.getLength()));
            }
            return requests;
        }

        private static byte[] framePacket(int sequence, long timestamp, int marker) {
            byte[] packet = new byte[12 + 8];
            packet[0] = (byte) 0x80;
            packet[1] = 0x60;
            packet[2] = (byte) (sequence >> 8);
            packet[3] = (byte) sequence;
            put32(packet, 4, timestamp);
            packet[12] = (byte) marker;
            return packet;
        }

        private static void put32(byte[] bytes, int offset, long value) {
            bytes[offset] = (byte) (value >>> 24);
            bytes[offset + 1] = (byte) (value >>> 16);
            bytes[offset + 2] = (byte) (value >>> 8);
            bytes[offset + 3] = (byte) value;
        }

        @Override public void close() {
            receiver.close();
            senderData.close();
            senderControl.close();
            otherData.close();
            otherControl.close();
        }
    }
    @Test public void aFrameThatNeverComesIsGivenUpAfterTheWaitWhileTheStreamFlows()
            throws Exception {
        rig = new Rig();
        AtomicInteger sentAfterTheGap = new AtomicInteger();
        AtomicInteger sentWhenGivenUp = new AtomicInteger(-1);
        rig.onFrame(frame -> {
            if (frame.lost()) sentWhenGivenUp.compareAndSet(-1, sentAfterTheGap.get());
        });
        rig.sendFrame(0, 0, 0);
        // Frame 1 never comes, and the frames after it keep coming every 10 ms: the data
        // port is never idle, yet the wait for frame 1 must still end.
        for (int i = 2; i < 60 && sentWhenGivenUp.get() < 0; i++) {
            rig.sendFrame(i, (long) i * SAMPLES, i);
            sentAfterTheGap.incrementAndGet();
            Thread.sleep(10);
        }

        List<AudioFrame> frames = rig.awaitFrames(3);
        assertEquals(0, frames.get(0).payload[0]);
        assertTrue("the place of frame 1 is handed over empty", frames.get(1).lost());
        assertEquals(SAMPLES, frames.get(1).samplePosition);
        assertEquals(2, frames.get(2).payload[0]);
        assertEquals(2L * SAMPLES, frames.get(2).samplePosition);
        long waitedNs = frames.get(1).arrivalNanoTime - frames.get(2).arrivalNanoTime;
        assertTrue("given up after " + waitedNs + " ns, before the wait was over",
                waitedNs >= 60_000_000L);
        // 60 ms is six or seven frames at this pace; twenty-four held frames are far away.
        assertTrue("given up only after " + sentWhenGivenUp.get() + " later frames",
                sentWhenGivenUp.get() <= 15);
    }

    @Test public void aFrameIsAskedForAgainAndAwaitedWhileItCanStillBePlayed() throws Exception {
        rig = new Rig();
        // A telephone that plays music: its sound is due 1.7 s after it is sent.
        rig.senderLeads(1_700_000_000L);
        rig.sendFrame(0, 0, 0);
        rig.awaitFrames(1);
        rig.sendFrame(2, 2L * SAMPLES, 2);
        // The network loses the first request, or its answer, and the second as well.
        byte[] first = rig.awaitResendRequest();
        assertArrayEquals(new byte[] {(byte) 0x80, (byte) 0xd5, 0, 1, 0, 1, 0, 1}, first);
        assertArrayEquals("asked again", first, rig.awaitResendRequest());
        assertArrayEquals("and again", first, rig.awaitResendRequest());
        // Long after the 60 ms a frame gets without a known due instant, frame 2 still
        // waits behind it.
        assertTrue("frame 1 was given up with more than a second left to play it",
                rig.staysAt(1, 150));
        rig.sendFrameAgain(1, SAMPLES, 1);

        List<AudioFrame> frames = rig.awaitFrames(3);
        for (int i = 0; i < 3; i++) {
            assertFalse("frame " + i, frames.get(i).lost());
            assertEquals(i, frames.get(i).payload[0]);
        }
        assertTrue(rig.receiver.statistics(), rig.receiver.statistics().startsWith(
                "3 frames, 1 recovered, 0 lost; 1 recovered after more than one request, "));
        assertTrue("it came once: no earlier request was answered", rig.receiver.statistics()
                .endsWith(" requests, 0 sent again to no use"));
        // The fourth request left while frame 2 was watched, before the frame came.
        rig.resendRequestsWithin(1);
        assertEquals("a frame that came is asked for no more", 0,
                rig.resendRequestsWithin(400).size());
    }

    @Test public void aFrameThatCameBehindAnotherHoleIsAskedForNoMore() throws Exception {
        rig = new Rig();
        rig.senderLeads(1_700_000_000L);
        rig.sendFrame(0, 0, 0);
        rig.awaitFrames(1);
        rig.sendFrame(2, 2L * SAMPLES, 2);
        assertEquals(1, rig.awaitResendRequest()[5]);
        rig.sendFrame(4, 4L * SAMPLES, 4);
        byte[] request;
        do {
            request = rig.awaitResendRequest();
        } while (request[5] != 3);
        // Frame 3 is sent again and frame 1 is not: frame 3 waits behind it, held.
        rig.sendFrameAgain(3, 3L * SAMPLES, 3);
        rig.awaitCounted(4);
        assertEquals(1, rig.frameCount());

        // What left before frame 3 came may still name it; nothing does after.
        rig.resendRequestsWithin(1);
        List<byte[]> later = rig.resendRequestsWithin(300);
        assertFalse("frame 1 is still asked for", later.isEmpty());
        for (byte[] one : later) {
            assertEquals("a request for a frame that came", 1, one[5]);
            assertEquals(1, one[7]);
        }
    }

    @Test public void aFrameThatNeverComesIsGivenUpInTimeForWhatFollowsToBePlayed()
            throws Exception {
        rig = new Rig();
        AtomicLong givenUpNs = new AtomicLong();
        rig.onFrame(frame -> {
            if (frame.lost()) givenUpNs.set(System.nanoTime());
        });
        long frameNs = SAMPLES * 1_000_000_000L / 44_100;
        long dueNs = rig.senderLeads(600_000_000L) + frameNs;
        rig.sendFrame(0, 0, 0);
        rig.awaitFrames(1);
        rig.sendFrame(2, 2L * SAMPLES, 2);

        List<AudioFrame> frames = rig.awaitFrames(3);
        assertTrue("the place of frame 1 is handed over empty", frames.get(1).lost());
        assertEquals(SAMPLES, frames.get(1).samplePosition);
        assertEquals(2, frames.get(2).payload[0]);
        long leftMs = (dueNs - givenUpNs.get()) / 1_000_000L;
        assertTrue("given up " + leftMs + " ms before it was due: it could still have come",
                leftMs <= 250);
        assertTrue("given up " + leftMs + " ms before it was due: too late for the frames "
                + "behind it to be decoded and played", leftMs >= 150);
        // At 0, 20, 60, 140 and 300 ms; none later, its answer would have come too late.
        int requests = rig.resendRequestsWithin(400).size();
        assertTrue(requests + " requests", requests >= 3 && requests <= 5);
    }

    @Test public void withTheLeadOfMirroringAFrameIsAskedForTwiceAtMostAndGivenUpAsBefore()
            throws Exception {
        rig = new Rig();
        AtomicLong givenUpNs = new AtomicLong();
        rig.onFrame(frame -> {
            if (frame.lost()) givenUpNs.set(System.nanoTime());
        });
        rig.senderLeads(150_000_000L);
        rig.sendFrame(0, 0, 0);
        rig.awaitFrames(1);
        rig.sendFrame(2, 2L * SAMPLES, 2);

        List<AudioFrame> frames = rig.awaitFrames(3);
        assertTrue(frames.get(1).lost());
        long waitedMs = (givenUpNs.get() - frames.get(2).arrivalNanoTime) / 1_000_000L;
        assertTrue("given up after " + waitedMs + " ms", waitedMs >= 60 && waitedMs < 160);
        // At once, and 20 ms later; a third, at 60 ms, could not be answered in time.
        int requests = rig.resendRequestsWithin(400).size();
        assertTrue(requests + " requests", requests == 1 || requests == 2);
    }

    @Test public void aSecondGapBehindTheFirstIsAskedForAtOnceAndGetsItsOwnWait()
            throws Exception {
        rig = new Rig();
        rig.sendFrame(0, 0, 0);
        rig.awaitFrames(1);
        rig.sendFrame(2, 2L * SAMPLES, 2);
        byte[] first = rig.awaitResendRequest();
        assertEquals(1, first[5]);
        // Half of the wait for frame 1 is over when frame 3 is missed.
        Thread.sleep(30);
        rig.sendFrame(4, 4L * SAMPLES, 4);
        byte[] second = rig.awaitResendRequest();
        assertEquals("frame 3 is asked for while frame 1 is still awaited", 3, second[5]);
        assertEquals(1, second[7]);

        // Nothing is sent again: both places end up empty, each after its own wait.
        List<AudioFrame> frames = rig.awaitFrames(5);
        assertTrue(frames.get(1).lost());
        assertEquals(2, frames.get(2).payload[0]);
        assertTrue(frames.get(3).lost());
        assertEquals(3L * SAMPLES, frames.get(3).samplePosition);
        assertEquals(4, frames.get(4).payload[0]);
        // Its wait started when it was missed and asked for, as frame 4 came.
        long waitedNs = frames.get(3).arrivalNanoTime - frames.get(4).arrivalNanoTime;
        assertTrue("frame 3 given up " + waitedNs + " ns after it was missed, with frame 1",
                waitedNs >= 60_000_000L);
    }

    @Test public void holesThatComeFasterThanTheirWaitDoNotHoldTheStreamBackEverLonger()
            throws Exception {
        rig = new Rig();
        // A sender that mirrors, on a network that loses one frame in four and brings no
        // answer: a hole every 32 ms, and each is waited for 60 ms.
        rig.senderLeads(150_000_000L);
        int frames = 150;
        long[] sentNs = new long[frames];
        long[] handedNs = flowThatLosesOneFrameIn(4, frames, sentNs);

        rig.awaitFrames(frames);
        long worstMs = 0;
        for (int i = 0; i < frames; i++) {
            if (handedNs[i] != 0) worstMs = Math.max(worstMs, (handedNs[i] - sentNs[i]) / 1_000_000L);
        }
        // Each hole is given up 60 ms after it was seen, whatever waited before it.
        assertTrue("a frame was held back for " + worstMs + " ms behind holes that each get "
                + "60 ms", worstMs < 200);
    }

    @Test public void aSenderThatAnswersNothingDoesNotMakeMusicComeAfterItIsDue()
            throws Exception {
        rig = new Rig();
        long dueOfZeroNs = rig.senderLeads(1_700_000_000L);
        int frames = 170;
        long frameNs = SAMPLES * 1_000_000_000L / 44_100;
        long[] handedNs = flowThatLosesOneFrameIn(4, frames, new long[frames]);

        rig.awaitFrames(frames);
        long leastMs = Long.MAX_VALUE;
        for (int i = 0; i < frames; i++) {
            if (handedNs[i] == 0) continue;
            leastMs = Math.min(leastMs, (dueOfZeroNs + i * frameNs - handedNs[i]) / 1_000_000L);
        }
        // While the sender may still answer, a hole is waited for until 250 ms before it is
        // due. Once it is known to answer nothing, a second later, the holes that waited
        // are given up together: not one after the other, each for 60 ms more.
        assertTrue("a frame was handed over " + leastMs + " ms before it was due", leastMs >= 150);
    }

    @Test public void holesThatCannotBeAskedForDoNotHoldTheStreamBackEverLonger()
            throws Exception {
        // Nothing says where this sender's control packets come from: nothing is asked.
        rig = new Rig(false, false);
        int frames = 110;
        flowThatLosesOneFrameIn(4, frames, new long[frames]);
        // The frames wait for a synchronisation packet; it brings out all that the holes
        // do not hold back.
        rig.sendSync(0, 1L << 32);
        rig.awaitSyncs(1);

        int places = rig.frameCount();
        // The last 60 ms of them, eight frames, are still behind a hole.
        assertTrue("only " + places + " places of " + frames + " are out", places >= 90);
    }

    /**
     * Sends frames 0 to {@code frames - 1} at the pace of a stream, but for one in
     * {@code loseEvery}; nothing is sent again. Tells in {@code sentNs} when each was sent
     * and returns, filled as they go out, when each was handed over.
     */
    private long[] flowThatLosesOneFrameIn(int loseEvery, int frames, long[] sentNs)
            throws Exception {
        long[] handedNs = new long[frames];
        rig.onFrame(frame -> {
            if (!frame.lost()) handedNs[(int) (frame.samplePosition / SAMPLES)] = System.nanoTime();
        });
        long frameNs = SAMPLES * 1_000_000_000L / 44_100;
        long start = System.nanoTime();
        for (int i = 0; i < frames; i++) {
            long leftNs = start + i * frameNs - System.nanoTime();
            if (leftNs > 0) TimeUnit.NANOSECONDS.sleep(leftNs);
            sentNs[i] = System.nanoTime();
            if (i == 0 || i % loseEvery != 0) rig.sendFrame(i, (long) i * SAMPLES, i);
        }
        return handedNs;
    }

    @Test public void aJumpTooLongToBeALossStartsANewRunWithoutEmptyPlaces() throws Exception {
        rig = new Rig();
        rig.sendFrame(100, 100L * SAMPLES, 1);
        rig.awaitFrames(1);
        // The sender starts again 1000 frames further, as after a pause it did not announce.
        rig.sendFrame(1_100, 1_100L * SAMPLES, 2);
        rig.sendFrame(1_101, 1_101L * SAMPLES, 3);

        List<AudioFrame> frames = rig.awaitFrames(3);
        // Eight seconds of empty places would hold the output back by as much.
        assertFalse("no empty place for a hole no resend could fill", frames.get(1).lost());
        assertEquals(2, frames.get(1).payload[0]);
        assertEquals(1_100L * SAMPLES, frames.get(1).samplePosition);
        assertEquals(3, frames.get(2).payload[0]);
        assertEquals(3, rig.frameCount());
    }

    @Test public void holesTooLongForOneRequestAreAskedForAtTheBoundedRateOfTheOthers()
            throws Exception {
        rig = new Rig();
        rig.sendFrame(0, 0, 0);
        rig.awaitFrames(1);
        // Each frame is a hundred further than the one before, for 0.2 s and more: a hole
        // too long for one request every millisecond, and nothing comes back.
        for (int i = 1; i <= 200; i++) {
            rig.sendFrame(i * 100, i * 100L * SAMPLES, i);
            Thread.sleep(1);
        }

        // Twenty-four in a row, then one every 10 ms while there is a hole to ask for.
        int requests = rig.resendRequestsWithin(300).size();
        assertTrue("no request for all these holes", requests > 0);
        assertTrue(requests + " requests in half a second to a sender that answers none",
                requests <= 80);
    }

    @Test public void aBurstLongerThanOneRequestNamesIsAskedForWholeAndAgain() throws Exception {
        rig = new Rig();
        rig.senderLeads(1_700_000_000L);
        rig.sendFrame(0, 0, 0);
        rig.awaitFrames(1);
        // The network fails for more than half a second: frames 1 to 70 are lost, and so
        // are the requests the receiver makes for them at once.
        rig.sendFrame(71, 71L * SAMPLES, 71);
        byte[] start = {(byte) 0x80, (byte) 0xd5, 0, 1, 0, 1, 0, 64};
        byte[] end = {(byte) 0x80, (byte) 0xd5, 0, 1, 0, 65, 0, 6};
        assertArrayEquals(start, rig.awaitResendRequest());
        assertArrayEquals("the frames past the first request", end, rig.awaitResendRequest());
        assertArrayEquals("asked again", start, rig.awaitResendRequest());
        assertArrayEquals("asked again", end, rig.awaitResendRequest());
        for (int i = 1; i <= 70; i++) rig.sendFrameAgain(i, (long) i * SAMPLES, i);

        List<AudioFrame> frames = rig.awaitFrames(72);
        for (int i = 0; i < 72; i++) {
            assertFalse("frame " + i, frames.get(i).lost());
            assertEquals(i, frames.get(i).payload[0]);
            assertEquals((long) i * SAMPLES, frames.get(i).samplePosition);
        }
        assertTrue(rig.receiver.statistics(),
                rig.receiver.statistics().startsWith("72 frames, 70 recovered, 0 lost; "));
    }

    /**
     * The network fails for a second and a half of music that is due 1.7 s after it is
     * sent. The first frames of the burst are due too soon to be awaited for longer than
     * the short wait; the last ones have more than a second left. The hole was given up
     * whole with its first frame, 60 ms after it was seen: the frames at its end, asked
     * for again and again meanwhile, came back for nothing.
     */
    @Test public void theEndOfALongBurstIsAwaitedWhenItsStartIsGivenUp() throws Exception {
        rig = new Rig();
        // Frame 191 comes 1.7 s before it is due: frame 0, sent 1.52 s earlier, is due soon.
        rig.senderLeads(1_700_000_000L - 191L * SAMPLES * 1_000_000_000L / 44_100);
        rig.sendFrame(0, 0, 0);
        rig.awaitFrames(1);
        rig.sendFrame(191, 191L * SAMPLES, 191);
        // Long after the short wait of the first frames: the sender answers late, and
        // sends again the 64 frames of the end, which are due in more than a second.
        Thread.sleep(200);
        assertTrue("frame 191 was handed over with frames before it still awaited",
                rig.frameCount() < 127);
        for (int i = 127; i <= 190; i++) rig.sendFrameAgain(i, (long) i * SAMPLES, i);

        List<AudioFrame> frames = rig.awaitFrames(192);
        for (int i = 1; i <= 126; i++) {
            assertTrue("the place of frame " + i + " is handed over empty", frames.get(i).lost());
            assertEquals((long) i * SAMPLES, frames.get(i).samplePosition);
        }
        for (int i = 127; i <= 191; i++) {
            assertFalse("frame " + i, frames.get(i).lost());
            assertEquals((byte) i, frames.get(i).payload[0]);
            assertEquals((long) i * SAMPLES, frames.get(i).samplePosition);
        }
        assertTrue(rig.receiver.statistics(),
                rig.receiver.statistics().startsWith("66 frames, 64 recovered, 126 lost; "));
        assertTrue(rig.receiver.statistics(),
                rig.receiver.statistics().endsWith(" requests, 0 sent again to no use"));
    }

    /**
     * The same burst, and a sender that sends nothing again. Its frames are given up a few
     * at a time, each when its wait is over, so their places are handed over empty as
     * those of a short hole are; the frame behind them is out long before it is due.
     */
    @Test public void aLongBurstThatNothingFillsLeavesItsPlacesAndWhatFollowsInTime()
            throws Exception {
        rig = new Rig();
        AtomicLong handedNs = new AtomicLong();
        rig.onFrame(frame -> {
            if (!frame.lost() && frame.samplePosition > 0) handedNs.set(System.nanoTime());
        });
        long dueNs = rig.senderLeads(1_700_000_000L - 191L * SAMPLES * 1_000_000_000L / 44_100)
                + 191L * SAMPLES * 1_000_000_000L / 44_100;
        rig.sendFrame(0, 0, 0);
        rig.awaitFrames(1);
        rig.sendFrame(191, 191L * SAMPLES, 191);

        List<AudioFrame> frames = rig.awaitFrames(192);
        for (int i = 1; i <= 190; i++) {
            assertTrue("the place of frame " + i + " is handed over empty", frames.get(i).lost());
            assertEquals((long) i * SAMPLES, frames.get(i).samplePosition);
        }
        assertEquals((byte) 191, frames.get(191).payload[0]);
        long leftMs = (dueNs - handedNs.get()) / 1_000_000L;
        assertTrue("frame 191 was handed over " + leftMs + " ms before it is due",
                leftMs >= 200);
        assertTrue(rig.receiver.statistics(),
                rig.receiver.statistics().startsWith("2 frames, 0 recovered, 190 lost; "));
    }

    @Test public void aFrameSentAgainForEachOfItsRequestsIsToldFromOneTheSecondSaved()
            throws Exception {
        rig = new Rig();
        rig.senderLeads(1_700_000_000L);
        rig.sendFrame(0, 0, 0);
        rig.awaitFrames(1);
        rig.sendFrame(2, 2L * SAMPLES, 2);
        // A sender that takes its time: the second request leaves before the answer to
        // the first is here. It lost neither, and answers both.
        rig.awaitResendRequest();
        rig.awaitResendRequest();
        rig.sendFrameAgain(1, SAMPLES, 1);
        rig.sendFrameAgain(1, SAMPLES, 1);
        rig.awaitFrames(3);

        // Nothing in a frame sent again names the request it answers. What can be told is
        // told: the frame came after two requests, and it came twice.
        String wanted = " requests, 1 sent again to no use";
        long deadline = System.nanoTime() + 5_000_000_000L;
        while (!rig.receiver.statistics().endsWith(wanted) && System.nanoTime() < deadline) {
            Thread.sleep(2);
        }
        String told = rig.receiver.statistics();
        assertTrue(told, told.startsWith(
                "3 frames, 1 recovered, 0 lost; 1 recovered after more than one request, "));
        assertTrue(told, told.endsWith(wanted));
    }

    @Test public void aFrameAwaitedWhenTheSoundIsFlushedIsAskedForNoMore() throws Exception {
        rig = new Rig();
        rig.senderLeads(1_700_000_000L);
        rig.sendFrame(0, 0, 0);
        rig.awaitFrames(1);
        rig.sendFrame(2, 2L * SAMPLES, 2);
        // Asked for at once, 20 ms and 60 ms later; the fourth request is due at 140 ms.
        for (int i = 0; i < 3; i++) assertEquals(1, rig.awaitResendRequest()[5]);
        // The sender discards the sound it sent: frame 1 is of no use to anybody now.
        rig.receiver.flush(null);

        // What left before the flush may still be on its way; nothing leaves after it.
        rig.resendRequestsWithin(1);
        assertEquals("a frame of the run that was flushed is still asked for", 0,
                rig.resendRequestsWithin(500).size());
    }

    @Test public void aJumpFurtherThanAStreamEverGoesWaitsForTheSenderToSayWhereItIs()
            throws Exception {
        rig = new Rig();
        rig.sendFrame(100, 100L * SAMPLES, 1);
        rig.awaitFrames(1);
        // Ten minutes further in an instant: these frames are not where the stream is by
        // anything the sender said. Timed on its last word they would be due in ten minutes.
        long there = 600L * 44_100;
        rig.sendFrame(101, there, 2);
        rig.sendFrame(102, there + SAMPLES, 3);
        assertTrue(rig.staysAt(1, 300));
        // The sender says that this is where it is now: they are the stream, timed by that.
        rig.sendSync(there, 9L << 32);

        List<AudioFrame> frames = rig.awaitFrames(3);
        assertEquals(2, frames.get(1).payload[0]);
        assertEquals(9_000_000_000L, frames.get(1).senderTimeNs);
        assertEquals(3, frames.get(2).payload[0]);
        assertEquals(9_000_000_000L + SAMPLES * 1_000_000_000L / 44_100,
                frames.get(2).senderTimeNs);
    }

    /** Where another sender's stream is: an hour of samples from the stream of the tests. */
    private static final long OTHER = 3_600L * 44_100;
    /** The first payload byte of the other sender's frames; the stream's count from zero. */
    private static final int OTHER_MARK = 120;

    @Test public void aFrameOfAnotherStreamThatComesFirstDoesNotHideTheStream() throws Exception {
        rig = new Rig(false);
        // The ports were another sender's a moment ago, and its sound still arrives.
        rig.sendOtherFrame(1_000, OTHER, OTHER_MARK);
        rig.awaitCounted(1);
        for (int i = 0; i < 100; i++) rig.sendFrame(i, (long) i * SAMPLES, i);
        // Nothing says yet which of the two is the stream: the sender does.
        assertTrue(rig.staysAt(0, 100));
        rig.sendSync(0, 5L << 32);

        List<AudioFrame> frames = rig.awaitFrames(100);
        for (int i = 0; i < 100; i++) {
            assertEquals("frame " + i, i, frames.get(i).payload[0]);
            assertEquals((long) i * SAMPLES, frames.get(i).samplePosition);
            assertEquals(5_000_000_000L + (long) i * SAMPLES * 1_000_000_000L / 44_100,
                    frames.get(i).senderTimeNs);
        }
    }

    @Test public void anotherSenderThatGoesOnSendingIsNotHeard() throws Exception {
        rig = new Rig(false);
        // Both send at once to the same ports; the other one synchronises first.
        rig.sendOtherSync(OTHER, 77L << 32);
        rig.awaitSyncs(1);
        for (int i = 0; i < 50; i++) {
            rig.sendOtherFrame(1_000 + i, OTHER + (long) i * SAMPLES, OTHER_MARK);
            rig.sendFrame(i, (long) i * SAMPLES, i);
        }
        rig.sendSync(0, 5L << 32);
        rig.awaitSyncs(2);
        for (int i = 50; i < 100; i++) {
            rig.sendOtherFrame(1_000 + i, OTHER + (long) i * SAMPLES, OTHER_MARK);
            rig.sendOtherSync(OTHER + (long) i * SAMPLES, 78L << 32);
            rig.sendFrame(i, (long) i * SAMPLES, i);
        }

        // What the other one sent before the sender spoke may have been handed over; what
        // the sender sent is all there, in order and timed by the sender's word.
        List<AudioFrame> all = rig.awaitFrames(100);
        while (true) {
            List<AudioFrame> own = new ArrayList<>();
            for (AudioFrame frame : all) {
                if (frame.payload[0] != OTHER_MARK) own.add(frame);
            }
            if (own.size() == 100) {
                for (int i = 0; i < 100; i++) {
                    assertEquals("frame " + i, i, own.get(i).payload[0]);
                    assertEquals(5_000_000_000L + (long) i * SAMPLES * 1_000_000_000L / 44_100,
                            own.get(i).senderTimeNs);
                }
                break;
            }
            all = rig.awaitFrames(all.size() + 1);
        }
        // Once it has spoken, nothing of the other stream comes through.
        int after = rig.frameCount();
        for (int i = 100; i < 120; i++) rig.sendOtherFrame(1_000 + i, OTHER + (long) i * SAMPLES, OTHER_MARK);
        rig.sendFrame(100, 100L * SAMPLES, 100);
        List<AudioFrame> last = rig.awaitFrames(after + 1);
        assertEquals(100, last.get(after).payload[0]);
        assertTrue(rig.staysAt(after + 1, 100));
    }

    @Test public void aStreamThatEndedGivesWayWithoutAWordFromTheSender() throws Exception {
        // Through a relay nothing comes from the address the sender announced.
        rig = new Rig(false, false);
        rig.sendOtherFrame(1_000, OTHER, OTHER_MARK);
        rig.sendOtherFrame(1_001, OTHER + SAMPLES, OTHER_MARK);
        rig.awaitCounted(2);
        // The other sender has stopped. A quarter of a second on, the frames that keep
        // coming are the stream.
        rig.sendFrame(0, 0, 0);
        Thread.sleep(250);
        for (int i = 1; i < 20; i++) rig.sendFrame(i, (long) i * SAMPLES, i);
        // They are the stream before the sender's packet times them: the two frames of the
        // other stream and these twenty are counted. The packet comes on the other port, to a
        // thread of its own; taken before frame 1, it would side with frame 0, set aside,
        // against a run that nothing has shown to be over yet, and be let go as the other
        // stream's.
        rig.awaitCounted(2 + 20);
        rig.sendSync(0, 5L << 32);

        List<AudioFrame> frames = rig.awaitFrames(20);
        for (int i = 0; i < 20; i++) {
            assertEquals("frame " + i, i, frames.get(i).payload[0]);
            assertEquals(5_000_000_000L + (long) i * SAMPLES * 1_000_000_000L / 44_100,
                    frames.get(i).senderTimeNs);
        }
    }

    @Test public void theOtherStreamsSynchronisationIsNotBelievedAgainstTheRun() throws Exception {
        rig = new Rig(false, false);
        for (int i = 0; i < 10; i++) {
            rig.sendFrame(i, (long) i * SAMPLES, i);
            rig.sendOtherFrame(1_000 + i, OTHER + (long) i * SAMPLES, OTHER_MARK);
        }
        rig.awaitCounted(10);
        // It names the frames set aside, not the run: it is theirs.
        rig.sendOtherSync(OTHER, 77L << 32);
        rig.sendOtherFrame(1_010, OTHER + 10L * SAMPLES, OTHER_MARK);
        assertTrue(rig.staysAt(0, 100));
        rig.sendSync(0, 5L << 32);

        List<AudioFrame> frames = rig.awaitFrames(10);
        for (int i = 0; i < 10; i++) {
            assertEquals("frame " + i, i, frames.get(i).payload[0]);
            assertEquals(5_000_000_000L + (long) i * SAMPLES * 1_000_000_000L / 44_100,
                    frames.get(i).senderTimeNs);
        }
        assertTrue(rig.staysAt(10, 100));
    }

    @Test public void theLongestLossStillLeavesItsEmptyPlaces() throws Exception {
        rig = new Rig();
        rig.sendFrame(100, 100L * SAMPLES, 1);
        rig.awaitFrames(1);
        rig.sendFrame(165, 165L * SAMPLES, 2);

        List<AudioFrame> frames = rig.awaitFrames(66);
        for (int i = 1; i <= 64; i++) {
            assertTrue("place " + i, frames.get(i).lost());
            assertEquals((100L + i) * SAMPLES, frames.get(i).samplePosition);
        }
        assertEquals(2, frames.get(65).payload[0]);
    }

    @Test public void closeWaitsForTheFrameBeingHandedOver() throws Exception {
        rig = new Rig();
        CountDownLatch inside = new CountDownLatch(1);
        AtomicBoolean handedOver = new AtomicBoolean();
        rig.onFrame(frame -> {
            inside.countDown();
            // An output that takes its time with a frame, whatever happens around it.
            long until = System.nanoTime() + 200_000_000L;
            while (System.nanoTime() < until) Thread.onSpinWait();
            handedOver.set(true);
        });
        rig.sendFrame(0, 0, 0);
        assertTrue(inside.await(5, TimeUnit.SECONDS));

        rig.receiver.close();

        assertTrue("close returned while a frame was still being handed over: the owner would "
                + "tell the output the stream is closed and a frame would follow", handedOver.get());
    }

}
