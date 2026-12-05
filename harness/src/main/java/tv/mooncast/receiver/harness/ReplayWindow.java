package tv.mooncast.receiver.harness;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The part of a recorded session that is replayed: what reached the receiver from
 * {@code startSeconds} after the session opened, for {@code durationSeconds}.
 *
 * <p>A decoder can only start on a key frame, and a sender sends one when it starts and when
 * its format changes, otherwise only rarely: a phone sent none in the last eleven minutes of
 * a session of nineteen. A window that opened on its own first key frame could not reach any
 * of that. The window therefore comes with a {@link #primer}: the pictures from the last key
 * frame before it up to its first picture, which the replay sends at once, none left out, so
 * that the decoder is where the recorded one was when the window opens. The sound has no
 * such constraint and begins with the window.
 */
public final class ReplayWindow {
    /**
     * The pictures that lead up to the window, the first one a key frame: sent at once, before
     * anything of the window. Empty when the window opens on a key frame.
     */
    public final List<RecordedVideo.Picture> primer;
    /** The pictures of the window, sent at the recorded pace; empty when the window holds none. */
    public final List<RecordedVideo.Picture> pictures;
    /** The audio frames to send, with the places of those the receiver never got. */
    public final List<RecordedAudio.Frame> audioFrames;
    /**
     * The instant of the recording the replay starts at, in milliseconds since the recorded
     * session opened: the arrival of the first thing sent, so that a replay never starts
     * with a silence.
     */
    public final double originMs;

    private ReplayWindow(List<RecordedVideo.Picture> primer, List<RecordedVideo.Picture> pictures,
            List<RecordedAudio.Frame> audioFrames, double originMs) {
        this.primer = Collections.unmodifiableList(primer);
        this.pictures = Collections.unmodifiableList(pictures);
        this.audioFrames = Collections.unmodifiableList(audioFrames);
        this.originMs = originMs;
    }

    /**
     * @param durationSeconds how much of the recording to replay; infinite replays to its end
     * @param withAudio false leaves the sound out
     */
    public static ReplayWindow of(RecordedSession session, double startSeconds,
            double durationSeconds, boolean withAudio) {
        double startMs = startSeconds * 1000;
        double endMs = startMs + durationSeconds * 1000;
        List<RecordedVideo.Picture> primer = new ArrayList<>();
        List<RecordedVideo.Picture> pictures = new ArrayList<>();
        if (session.video() != null) {
            List<RecordedVideo.Picture> recorded = session.video().pictures();
            int first = 0;
            while (first < recorded.size() && recorded.get(first).arrivalMs < startMs) first++;
            int key = first < recorded.size() ? lastKeyFrameUpTo(recorded, first) : -1;
            if (key < 0) {
                // A recording that does not start on a key frame: nothing can be decoded
                // before its first one, and the pictures begin there.
                while (first < recorded.size() && !recorded.get(first).keyFrame) first++;
                key = first;
            }
            for (int i = key; i < recorded.size(); i++) {
                RecordedVideo.Picture picture = recorded.get(i);
                if (picture.arrivalMs >= endMs) break;
                (i < first ? primer : pictures).add(picture);
            }
            // Nothing leads up to a window that holds no picture.
            if (pictures.isEmpty()) primer.clear();
        }
        List<RecordedAudio.Frame> audioFrames = new ArrayList<>();
        if (withAudio && session.audio() != null) {
            // Not cut at the first frame past the end: frames the receiver put back in
            // order are listed in that order, not in the order they arrived in.
            for (RecordedAudio.Frame frame : session.audio().frames()) {
                if (frame.arrivalMs >= startMs && frame.arrivalMs < endMs) audioFrames.add(frame);
            }
        }
        double origin = Double.POSITIVE_INFINITY;
        if (!pictures.isEmpty()) origin = pictures.get(0).arrivalMs;
        for (RecordedAudio.Frame frame : audioFrames) origin = Math.min(origin, frame.arrivalMs);
        return new ReplayWindow(primer, pictures, audioFrames, origin);
    }

    /** The last key frame at or before picture {@code index}, or -1. */
    private static int lastKeyFrameUpTo(List<RecordedVideo.Picture> recorded, int index) {
        int key = index;
        while (key >= 0 && !recorded.get(key).keyFrame) key--;
        return key;
    }

    public boolean isEmpty() { return pictures.isEmpty() && audioFrames.isEmpty(); }

    /** How long the window lasts at the recorded pace, in milliseconds; the primer takes no time of it. */
    public double lengthMs() {
        double last = originMs;
        if (!pictures.isEmpty()) last = pictures.get(pictures.size() - 1).arrivalMs;
        for (RecordedAudio.Frame frame : audioFrames) last = Math.max(last, frame.arrivalMs);
        return isEmpty() ? 0 : last - originMs;
    }
}
