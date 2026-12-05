package tv.mooncast.receiver.harness;

import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.locks.LockSupport;

/**
 * Music sent as an iPhone sends it through a pause: 1.75 s ahead of when it is due, three
 * frames at a time, without a break and without a FLUSH. Its app makes music or silence; a
 * pause is nothing more in the stream. What the phone says of its track, its state and its
 * place, goes on the control connection when the caller says.
 *
 * <p>The music is numbered: each sample tells its place in it, the left channel by 1000 plus
 * the place modulo 20000, the right one by 100 plus the place divided by 20000. A receiver
 * that hears it can tell what it missed, heard twice or heard out of its turn.
 */
public final class PausedMusic implements Closeable {
    public static final int RATE = AudioTone.SAMPLE_RATE;
    public static final int FRAME = AudioTone.SAMPLES_PER_FRAME;
    /** How far ahead an iPhone sends its music. */
    public static final long LEAD_NS = 1_750_000_000L;
    private static final int BURST = 3;
    private static final long TRACK_MS = 400_000;

    private final FakeSender sender;
    private final AudioSender audio;
    private final FakeClock clock;
    /** From each place of the stream on, the place in the music made there, or -1. */
    private final List<long[]> made = new ArrayList<>();
    private long startLocalNs;
    private long frames;
    private boolean making;
    private Thread pace;
    private volatile boolean closed;

    /** @param sender a sender whose audio stream is set up as ALAC at 44.1 kHz, recording */
    public PausedMusic(FakeSender sender) {
        this.sender = sender;
        audio = sender.audio();
        clock = sender.clock();
    }

    /** Starts sending, the app making music from {@code place} on. */
    public synchronized void start(long place) {
        startLocalNs = System.nanoTime();
        made.add(new long[] {audio.positionOfFrame(0), place});
        making = true;
        pace = new Thread(this::send, "paused-music");
        pace.setDaemon(true);
        pace.start();
    }

    public static short left(long place) { return (short) (1000 + place % 20_000); }

    public static short right(long place) { return (short) (100 + place / 20_000); }

    /** The app stops its music: the stream goes on as silence from the next frame. */
    public synchronized void appPauses() {
        long at = audio.positionOfFrame(frames);
        long place = placeAt(at);
        made.add(new long[] {at, -1, place});
        making = false;
    }

    /** The app goes on with its music from where it stopped. */
    public synchronized void appPlays() {
        long[] stopped = made.get(made.size() - 1);
        made.add(new long[] {audio.positionOfFrame(frames), stopped.length > 2 ? stopped[2]
                : placeAt(audio.positionOfFrame(frames))});
        making = true;
    }

    /** What the phone says of the state of its player: 1 playing, 2 paused. */
    public void caps(int value) throws IOException {
        ByteArrayOutputStream items = new ByteArrayOutputStream();
        TrackDescription.item(items, "minm", "Track".getBytes(StandardCharsets.UTF_8));
        TrackDescription.item(items, "caps", new byte[] {(byte) value});
        ByteArrayOutputStream sheet = new ByteArrayOutputStream();
        TrackDescription.item(sheet, "mlit", items.toByteArray());
        sender.setParameter("application/x-dmap-tagged", sheet.toByteArray());
    }

    /**
     * Where the phone says its track is: at the sample due 0.2 s ago, the place the music
     * that plays, or will when it goes on, has there.
     */
    public void tellPlace() throws IOException {
        long current;
        long place;
        synchronized (this) {
            long due = audio.positionOfFrame(0)
                    + (System.nanoTime() - startLocalNs - 200_000_000L) * RATE / 1_000_000_000L;
            current = due;
            place = musicAt(due);
        }
        long start = current - place;
        sender.setProgress(start, current, start + TRACK_MS * RATE / 1000,
                "RTP-Info: rtptime=" + (current & 0xffffffffL));
    }

    /** How many frames went out. */
    public synchronized long framesSent() { return frames; }

    private void send() {
        try {
            for (long frame = 0; !closed; frame += BURST) {
                long leavesNs = startLocalNs + frame * FRAME * 1_000_000_000L / RATE;
                long waitNs;
                while (!closed && (waitNs = leavesNs - System.nanoTime()) > 0) {
                    LockSupport.parkNanos(waitNs);
                }
                if (frame % (RATE / FRAME) < BURST) {
                    long position = audio.positionOfFrame(frame);
                    audio.sendSync(position, clock.at(leavesNs) + LEAD_NS, frame == 0);
                }
                for (int i = 0; i < BURST; i++) {
                    long position = audio.positionOfFrame(frame + i);
                    byte[] payload;
                    synchronized (this) {
                        payload = AlacFrame.uncompressed(pcm(position));
                        frames = frame + i + 1;
                    }
                    audio.sendFrame((int) (frame + i), position, payload, frame + i == 0);
                }
            }
        } catch (IOException ended) {
            // Closing is how the music stops.
        }
    }

    private byte[] pcm(long position) {
        byte[] bytes = new byte[FRAME * 4];
        for (int i = 0; i < FRAME; i++) {
            long place = placeAt(position + i);
            if (place < 0) continue;
            short left = left(place);
            short right = right(place);
            bytes[i * 4] = (byte) (left >> 8);
            bytes[i * 4 + 1] = (byte) left;
            bytes[i * 4 + 2] = (byte) (right >> 8);
            bytes[i * 4 + 3] = (byte) right;
        }
        return bytes;
    }

    /** The place in the music made at a sample of the stream, or -1 for silence. */
    private long placeAt(long position) {
        long[] last = null;
        for (long[] one : made) if (one[0] <= position) last = one;
        return last == null || last[1] < 0 ? -1 : last[1] + position - last[0];
    }

    /** The place of the music at a sample, gone on from the last music made, or before it. */
    private long musicAt(long position) {
        for (int i = made.size() - 1; i >= 0; i--) {
            long[] one = made.get(i);
            if (one[1] >= 0) return one[1] + position - one[0];
        }
        return 0;
    }

    @Override public void close() {
        closed = true;
        Thread running = pace;
        if (running != null) LockSupport.unpark(running);
    }
}
