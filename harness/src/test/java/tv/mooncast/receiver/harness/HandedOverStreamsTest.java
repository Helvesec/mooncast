package tv.mooncast.receiver.harness;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.util.List;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.Timeout;
import tv.mooncast.receiver.airplay.AudioFrame;
import tv.mooncast.receiver.airplay.VideoFormat;
import tv.mooncast.receiver.airplay.VideoFrame;

/** Streams whose pictures and frames the caller hands to the sender one by one. */
public final class HandedOverStreamsTest {
    @Rule public final Timeout limit = Timeout.seconds(20);

    private ReceiverFixture fixture;

    @Before public void start() throws Exception {
        fixture = new ReceiverFixture();
    }

    @After public void stop() {
        fixture.close();
    }

    @Test public void formatChangesInTheMiddleOfTheStream() throws Exception {
        H264Clip portrait = ReplayClips.portrait();
        H264Clip landscape = ReplayClips.landscape();
        FakeSender sender = fixture.streamingSender(new FakeSender.Options());
        long stamp = sender.clock().nowNs();

        sender.screen().sendConfiguration(portrait.decoderConfiguration());
        for (int i = 0; i < 3; i++) {
            sender.screen().sendPicture(portrait.accessUnits().get(i).lengthPrefixed(), stamp + i);
        }
        sender.screen().sendConfiguration(landscape.decoderConfiguration());
        for (int i = 0; i < 3; i++) {
            sender.screen().sendPicture(landscape.accessUnits().get(i).lengthPrefixed(),
                    stamp + 3 + i);
        }
        assertTrue("all pictures received\n" + fixture.log(),
                fixture.sink.await(() -> fixture.sink.videoFrameCount() == 6, 10_000));

        List<VideoFormat> formats = fixture.sink.videoFormats();
        assertEquals(2, formats.size());
        assertEquals(ReplayClips.SHORT_SIDE, formats.get(0).width);
        assertEquals(ReplayClips.LONG_SIDE, formats.get(0).height);
        assertArrayEquals(portrait.spsAnnexB(), formats.get(0).sps);
        assertEquals(ReplayClips.LONG_SIDE, formats.get(1).width);
        assertEquals(ReplayClips.SHORT_SIDE, formats.get(1).height);
        assertArrayEquals(landscape.spsAnnexB(), formats.get(1).sps);

        List<VideoFrame> frames = fixture.sink.videoFrames();
        for (int i = 0; i < 6; i++) {
            H264Clip clip = i < 3 ? portrait : landscape;
            assertArrayEquals("picture " + i, clip.accessUnits().get(i % 3).annexB(),
                    frames.get(i).annexB);
            assertEquals("key frame flag of picture " + i, i % 3 == 0, frames.get(i).keyFrame);
            // The stamp travels as a binary fraction of a second: a nanosecond may be lost.
            assertTrue("stamp of picture " + i,
                    Math.abs(frames.get(i).senderTimeNs - (stamp + i)) <= 1);
        }
        assertEquals(6, sender.screen().framesSent());
    }

    @Test public void soundOfAMirroredScreenIsAnnouncedAndPassedOnAsItIs() throws Exception {
        FakeSender sender = fixture.streamingSender(
                new FakeSender.Options().audioFormat(SenderAudioFormat.AAC_ELD));
        assertTrue(fixture.sink.saw("audioFormat AAC_ELD 44100 480"));

        // Frame 2 is never sent: the receiver finds its place empty. The synchronisation
        // packet names frame 1 and says it is due in 200 ms.
        long first = 0xffff_ff00L;
        long dueNs = sender.clock().nowNs() + 200_000_000L;
        sender.audio().sendSync(first + 480, dueNs, true);
        for (int i = 0; i < 5; i++) {
            if (i == 2) continue;
            sender.audio().sendFrame(65_534 + i, first + i * 480L, frame(i), i == 0);
        }
        assertTrue("all frames received\n" + fixture.log(),
                fixture.sink.await(() -> fixture.sink.audioFrameCount() == 5, 10_000));

        List<AudioFrame> frames = fixture.sink.audioFrames();
        for (int i = 0; i < 5; i++) {
            AudioFrame frame = frames.get(i);
            // Positions go on past the 32 bits a timestamp holds.
            assertEquals("position of frame " + i, first + i * 480L, frame.samplePosition);
            if (i == 2) {
                assertTrue("frame 2 has no sound", frame.lost());
            } else {
                assertFalse("frame " + i + " arrived", frame.lost());
                assertArrayEquals("frame " + i, frame(i), frame.payload);
            }
            long expected = dueNs + (i - 1) * 480L * 1_000_000_000L / 44_100;
            assertTrue("due time of frame " + i, Math.abs(frame.senderTimeNs - expected) <= 2);
        }
        assertEquals(4, sender.audio().framesSent());
    }

    @Test public void toneIsNotSentInAnEncodingTheSenderCannotMake() throws Exception {
        FakeSender sender = fixture.streamingSender(
                new FakeSender.Options().audioFormat(SenderAudioFormat.AAC_ELD));
        try {
            sender.startAudio(10);
            fail("started a tone announced as AAC-ELD");
        } catch (SenderException refused) {
            assertEquals(SenderException.Reason.WRONG_STATE, refused.reason());
        }
    }

    @Test public void losslessSoundIsAnnouncedWithItsOwnFrameLength() throws Exception {
        fixture.streamingSender(new FakeSender.Options().audioFormat(SenderAudioFormat.ALAC));
        assertTrue(fixture.sink.saw("audioFormat ALAC 44100 352"));
    }

    /** Bytes that are no sound at all: the receiver passes a frame on without reading it. */
    private static byte[] frame(int index) {
        byte[] frame = new byte[40 + index];
        for (int i = 0; i < frame.length; i++) frame[i] = (byte) (index * 31 + i);
        return frame;
    }
}
