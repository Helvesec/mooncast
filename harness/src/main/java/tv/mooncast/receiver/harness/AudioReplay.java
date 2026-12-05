package tv.mooncast.receiver.harness;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Sends the audio frames of a recording as they were: same bytes, same sample positions,
 * each when the timeline says. A place the recording receiver filled in for a frame it never
 * got keeps its sequence number and is not sent, so the receiver that listens misses it too.
 *
 * <p>A frame carries the low 32 bits of its position, and a receiver counts on from the
 * first one it gets. The recording receiver did so from the first frame of the session; the
 * one that listens does so from the first frame of the window. Its positions are therefore
 * the recorded ones modulo 2<sup>32</sup>: the same when the sender's counter had not
 * wrapped before the window, 4 294 967 296 less for each time it had.
 *
 * <p>The index lists the frames in the order of their samples, which is not always the order
 * they came in: a frame the recording receiver missed and got again on request is listed in
 * its place, with the later instant it came at. The frames are sent in the order they
 * arrived, each with the sequence number of its place, so that such a frame leaves late, as
 * it did, and does not hold back the ones behind it.
 *
 * <p>The recording keeps no synchronisation packet, only when its sender had each frame
 * due. One is sent with the first frame, then every second as a sender does, and wherever
 * the due times stop following the count of samples: the recorded sender had sent one there.
 */
final class AudioReplay {
    /** Less than the length of a sample: below it two due times are the same line. */
    private static final long SAME_LINE_NS = 20_000L;
    /** How long before its frame a synchronisation packet leaves, when the stream leaves room. */
    private static final long SYNC_AHEAD_NS = 4_000_000L;

    private final RecordedAudio audio;
    private final List<RecordedAudio.Frame> frames;
    private final AudioSender sender;
    private final ReplayTimeline timeline;
    private final ReplayStamps stamps;
    private final AtomicLong framesWithheld = new AtomicLong();
    private final AtomicLong syncsSent = new AtomicLong();
    private final AtomicLong maxLateNs = new AtomicLong();

    AudioReplay(RecordedAudio audio, List<RecordedAudio.Frame> frames, AudioSender sender,
            ReplayTimeline timeline, ReplayStamps stamps) {
        this.stamps = stamps;
        this.audio = audio;
        this.frames = frames;
        this.sender = sender;
        this.timeline = timeline;
    }

    /** Places of lost frames passed over so far. */
    long framesWithheld() { return framesWithheld.get(); }

    long syncsSent() { return syncsSent.get(); }

    /** The longest a frame left after its instant, in nanoseconds. */
    long maxLateNs() { return maxLateNs.get(); }

    /** Sends every frame; returns early, without a word, when the timeline is stopped. */
    void run() throws IOException {
        boolean firstFrame = true;
        boolean synced = false;
        long syncPosition = 0;
        long syncLineNs = 0;
        long previousNs = Long.MIN_VALUE;
        for (int index : inOrderOfArrival(frames)) {
            RecordedAudio.Frame frame = frames.get(index);
            if (frame.lost()) {
                framesWithheld.incrementAndGet();
                continue;
            }
            byte[] payload = audio.read(frame);
            long sendNs = timeline.localNs(frame.arrivalMs);
            if (frame.timed) {
                long dueSenderNs = timeline.senderNs(frame.arrivalMs,
                        stamps.leadMs(frame.arrivalMs, frame.dueMs));
                // Where the line of due times through this frame puts the first frame sent.
                long lineNs = dueSenderNs - samplesToNs(frame.position - frames.get(0).position);
                if (!synced || Math.abs(lineNs - syncLineNs) > SAME_LINE_NS
                        || frame.position - syncPosition >= audio.sampleRate()) {
                    if (!timeline.awaitUntil(syncInstantNs(previousNs, sendNs))) return;
                    sender.sendSync(frame.position, dueSenderNs, !synced);
                    syncsSent.incrementAndGet();
                    synced = true;
                    syncPosition = frame.position;
                    syncLineNs = lineNs;
                }
            }
            if (!timeline.awaitUntil(sendNs)) return;
            maxLateNs.accumulateAndGet(timeline.nowNs() - sendNs, Math::max);
            sender.sendFrame(index, frame.position, payload, firstFrame);
            firstFrame = false;
            previousNs = sendNs;
        }
    }

    /** The places of {@code frames}, from the first that arrived to the last; ties keep their order. */
    private static List<Integer> inOrderOfArrival(List<RecordedAudio.Frame> frames) {
        List<Integer> places = new ArrayList<>();
        for (int index = 0; index < frames.size(); index++) places.add(index);
        places.sort(Comparator.comparingDouble((Integer index) -> frames.get(index).arrivalMs));
        return places;
    }

    /**
     * When the synchronisation packet for the frame sent at {@code sendNs} leaves: between
     * that frame and the one before it, clear of both. The receiver reads the two kinds of
     * packets on two threads, and one that crossed a frame it was not meant for would give
     * that frame the wrong due time.
     */
    private static long syncInstantNs(long previousNs, long sendNs) {
        if (previousNs == Long.MIN_VALUE) return sendNs;
        return sendNs - Math.min(SYNC_AHEAD_NS, Math.max(0, sendNs - previousNs) / 2);
    }

    private long samplesToNs(long samples) {
        return samples * 1_000_000_000L / audio.sampleRate();
    }
}
