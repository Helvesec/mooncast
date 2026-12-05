package tv.mooncast.receiver.harness;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Sends the pictures of a recording in their order, each when the timeline says, with the
 * format in force announced before the first one and every announcement of the recording
 * where it was, be it of a format that had not changed. A payload-less packet goes out
 * every second, as a sender writes one whether or not the screen moves.
 *
 * <p>A picture the receiver takes late keeps the stamp of the instant it should have left
 * at: it was captured then, and the delay is the receiver's.
 *
 * <p>The pictures that lead up to the window go first, as fast as the receiver takes them
 * and each stamped as long before the window as it was recorded: a receiver decodes them
 * all, as it must, and finds them long past due, so that what it shows is the window.
 */
final class VideoReplay {
    private static final long HEARTBEAT_PERIOD_NS = 1_000_000_000L;

    private final RecordedVideo video;
    private final List<RecordedVideo.Picture> primer;
    private final List<RecordedVideo.Picture> pictures;
    private final ScreenSender screen;
    private final ReplayTimeline timeline;
    private final ReplayStamps stamps;
    private final AtomicLong formatsSent = new AtomicLong();
    private final AtomicLong maxLateNs = new AtomicLong();
    private final AtomicLong primed = new AtomicLong();
    /** How long after its instant each picture of the window was handed to the connection. */
    private final long[] lateNs;
    /** The format last announced; only the thread that sends reads and writes it. */
    private RecordedVideo.Format announced;

    VideoReplay(RecordedVideo video, List<RecordedVideo.Picture> primer,
            List<RecordedVideo.Picture> pictures, ScreenSender screen, ReplayTimeline timeline,
            ReplayStamps stamps) {
        this.stamps = stamps;
        this.video = video;
        this.primer = primer;
        this.pictures = pictures;
        this.lateNs = new long[pictures.size()];
        this.screen = screen;
        this.timeline = timeline;
    }

    /** Announcements of a format sent so far. */
    long formatsSent() { return formatsSent.get(); }

    /** The longest a picture left after its instant, in nanoseconds. */
    long maxLateNs() { return maxLateNs.get(); }

    /**
     * How long after its instant each picture of the window was handed to the connection,
     * in nanoseconds: the replayer's own share of a picture that arrives late, whatever
     * the receiver then does with it. To be read once the replay has finished.
     */
    long[] lateNs() { return lateNs.clone(); }

    /** Pictures sent ahead of the window so far. */
    long primed() { return primed.get(); }

    /**
     * Sends the pictures that lead up to the window, without a wait between them. The
     * timeline is started for their stamps, and is started again for the window once the
     * receiver has taken them all.
     */
    void prime() throws IOException {
        for (RecordedVideo.Picture picture : primer) {
            if (timeline.stopped()) return;
            byte[] unit = AnnexB.toLengthPrefixed(video.read(picture));
            announce(picture);
            // The wire carries no instant before the clock's zero.
            screen.sendPicture(unit, Math.max(0, stampNs(picture)));
            primed.incrementAndGet();
        }
    }

    /** Sends every picture of the window; returns early, without a word, when the timeline is stopped. */
    void run() throws IOException {
        long lastHeartbeatNs = timeline.nowNs();
        for (int index = 0; index < pictures.size(); index++) {
            RecordedVideo.Picture picture = pictures.get(index);
            byte[] unit = AnnexB.toLengthPrefixed(video.read(picture));
            long dueNs = timeline.localNs(picture.arrivalMs);
            while (dueNs - timeline.nowNs() > 0) {
                long heartbeatNs = lastHeartbeatNs + HEARTBEAT_PERIOD_NS;
                if (!timeline.awaitUntil(Math.min(dueNs, heartbeatNs))) return;
                if (heartbeatNs < dueNs) {
                    screen.sendHeartbeat();
                    lastHeartbeatNs = timeline.nowNs();
                }
            }
            if (timeline.stopped()) return;
            announce(picture);
            lateNs[index] = timeline.nowNs() - dueNs;
            maxLateNs.accumulateAndGet(lateNs[index], Math::max);
            screen.sendPicture(unit, stampNs(picture));
        }
    }

    private long stampNs(RecordedVideo.Picture picture) {
        return timeline.senderNs(picture.arrivalMs,
                stamps.leadMs(picture.arrivalMs, picture.senderMs));
    }

    /**
     * Announces what the sender announced in front of {@code picture}, as many times as it
     * did, and in any case the format in force for the first picture sent.
     */
    private void announce(RecordedVideo.Picture picture) throws IOException {
        List<RecordedVideo.Format> formats = picture.announcements;
        if (formats.isEmpty() && picture.format != announced) formats = List.of(picture.format);
        for (RecordedVideo.Format format : formats) {
            screen.sendConfiguration(format.decoderConfiguration());
            formatsSent.incrementAndGet();
        }
        announced = picture.format;
    }
}
