package tv.mooncast.receiver.harness;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.List;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.Timeout;
import tv.mooncast.receiver.airplay.AudioFrame;
import tv.mooncast.receiver.airplay.TrackProgress;
import tv.mooncast.receiver.media.AlacDecoder;

public final class PausedMusicTest {
    private static final int FRAME = PausedMusic.FRAME;

    @Rule public final Timeout limit = Timeout.seconds(30);

    @Test public void aPauseIsSilenceInAStreamThatGoesOnAndThePlaceIsThatOfTheMusic()
            throws Exception {
        try (ReceiverFixture fixture = new ReceiverFixture()) {
            FakeSender sender = fixture.sender(new FakeSender.Options().audioAlac(true)
                    .audioStart(100, 3_000_000_000L));
            sender.connect();
            sender.info();
            sender.pair();
            sender.setupSession();
            sender.setupAudio();
            sender.record();
            try (PausedMusic music = new PausedMusic(sender)) {
                music.start(500_000);
                music.caps(1);
                Thread.sleep(500);
                music.appPauses();
                music.caps(2);
                Thread.sleep(500);
                music.appPlays();
                music.caps(1);
                music.tellPlace();
                Thread.sleep(300);
            }
            List<AudioFrame> frames = fixture.sink.audioFrames();
            AlacDecoder decoder = new AlacDecoder(AlacDecoder.standard(FRAME, 2,
                    PausedMusic.RATE));
            short[] pcm = new short[FRAME * 2];
            long expected = 500_000;
            long silence = 0;
            long resumedAt = -1;
            long resumedPlace = -1;
            for (int i = 0; i < frames.size(); i++) {
                AudioFrame frame = frames.get(i);
                assertEquals(sender.audio().positionOfFrame(i), frame.samplePosition);
                assertTrue("frame " + i + " is timed", i < 3
                        || frame.senderTimeNs != Long.MIN_VALUE);
                decoder.decode(frame.payload, 0, frame.payload.length, pcm);
                for (int j = 0; j < FRAME; j++) {
                    if (pcm[2 * j] == 0 && pcm[2 * j + 1] == 0) {
                        silence++;
                        continue;
                    }
                    if (silence > 0 && resumedAt < 0 && expected > 500_000) {
                        resumedAt = frame.samplePosition + j;
                        resumedPlace = expected;
                    }
                    assertEquals("sample " + j + " of frame " + i, PausedMusic.left(expected),
                            pcm[2 * j]);
                    assertEquals(PausedMusic.right(expected), pcm[2 * j + 1]);
                    expected++;
                }
            }
            assertTrue("half a second of silence: " + silence,
                    Math.abs(silence - PausedMusic.RATE / 2) < PausedMusic.RATE / 20);
            assertTrue(fixture.sink.events().toString(), fixture.sink.events().toString()
                    .matches(".*state PLAYING.*state STOPPED.*state PLAYING.*"));
            List<TrackProgress> told = fixture.sink.progresses();
            TrackProgress last = told.get(told.size() - 1);
            long named = resumedPlace - (resumedAt - last.streamTimestamp);
            assertEquals(named * 1000 / PausedMusic.RATE, last.positionMs, 1);
        }
    }
}
