package tv.mooncast.receiver.playback;

import static org.junit.Assert.assertEquals;

import java.util.List;
import org.junit.Test;

/** What the output has not taken yet, told from what was given to it. */
public class SoundTrailTest {
    private static final int RATE = 44_100;
    private static final int FRAME = 352;

    private final SoundTrail trail = new SoundTrail(2, RATE);
    private long written;

    private void write(int frames) {
        for (int i = 0; i < frames; i++) {
            trail.add(new short[FRAME * 2], 0, FRAME * 2, written, written);
            written += FRAME;
        }
    }

    @Test public void whatTheOutputTookIsLetGoAndTheRestIsKept() {
        write(100);
        trail.taken(30L * FRAME + 10);
        write(100);
        List<SoundPiece> left = trail.beyond(40L * FRAME);
        assertEquals(40L * FRAME, left.get(0).position);
        assertEquals(160, left.size());
        assertEquals(0, trail.notKept(40L * FRAME));
    }

    @Test public void whatIsNotKeptForBeingTooMuchIsTold() {
        int most = (int) (SoundTrail.MOST_MS * RATE / 1000 / FRAME);
        write(most + 50);
        long consumed = 10L * FRAME;
        List<SoundPiece> left = trail.beyond(consumed);
        long lost = left.get(0).position - consumed;
        assertEquals(lost, trail.notKept(consumed));
        assertEquals("all it keeps", written - lost - consumed,
                SoundTrail.MOST_MS * RATE / 1000 / FRAME * FRAME + FRAME);
        trail.clear();
        assertEquals(0, trail.notKept(0));
    }
}
