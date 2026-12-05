package tv.mooncast.receiver.harness;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/**
 * How far ahead of its arrival each picture and each frame of a replay is stamped.
 *
 * <p>The recording dates each one twice: with the stamp its sender put on it, and with how
 * far from its arrival the recording receiver found it due, which is that stamp read through
 * what the receiver knew of the sender's clock at that moment. That knowledge moves. It
 * settles over the first seconds of a session, by 34 ms in eight corrections on a phone's,
 * and stamps made from it would not be as far apart as the pictures were captured. So the
 * sender's own stamps are carried over, all with one offset: the gaps between them are the
 * capture's, and the typical advance is the one the recording receiver found.
 *
 * <p>One offset holds only as long as the sender's clock runs on. It may step, by 667 ms at
 * once on that phone, which the recording receiver followed in its reading of the clock; a
 * single offset would put everything behind the step off by it. The recording is therefore
 * cut into stretches wherever that reading moves by more than {@link #STEP_MS} from one
 * arrival to the next, and each stretch has its own offset, the median reading over it.
 *
 * <p>Pictures and sound share the offsets, which keeps them as far apart as their sender
 * stamped them.
 */
final class ReplayStamps {
    /** Well over what a reading that settles moves by, well under a clock that is set again. */
    static final double STEP_MS = 50;

    /** The arrival each stretch starts with, in increasing order. */
    private final double[] fromMs;
    /** In each stretch, the recording receiver's timeline minus the sender's clock. */
    private final double[] offsetMs;

    private ReplayStamps(double[] fromMs, double[] offsetMs) {
        this.fromMs = fromMs;
        this.offsetMs = offsetMs;
    }

    static ReplayStamps of(ReplayWindow window) {
        // Each line: an arrival, and the reading of the sender's clock it was dated with.
        List<double[]> readings = new ArrayList<>();
        for (RecordedVideo.Picture picture : window.primer) readings.add(reading(picture));
        for (RecordedVideo.Picture picture : window.pictures) readings.add(reading(picture));
        for (RecordedAudio.Frame frame : window.audioFrames) {
            if (frame.timed) {
                readings.add(new double[] {frame.arrivalMs,
                        frame.arrivalMs + frame.leadMs - frame.dueMs});
            }
        }
        readings.sort(Comparator.comparingDouble((double[] reading) -> reading[0]));
        List<Double> from = new ArrayList<>();
        List<Double> offsets = new ArrayList<>();
        int start = 0;
        for (int i = 1; i <= readings.size(); i++) {
            if (i < readings.size()
                    && Math.abs(readings.get(i)[1] - readings.get(i - 1)[1]) <= STEP_MS) {
                continue;
            }
            double[] stretch = new double[i - start];
            for (int j = start; j < i; j++) stretch[j - start] = readings.get(j)[1];
            Arrays.sort(stretch);
            from.add(readings.get(start)[0]);
            offsets.add(stretch[stretch.length / 2]);
            start = i;
        }
        double[] fromMs = new double[from.size()];
        double[] offsetMs = new double[from.size()];
        for (int i = 0; i < fromMs.length; i++) {
            fromMs[i] = from.get(i);
            offsetMs[i] = offsets.get(i);
        }
        return new ReplayStamps(fromMs, offsetMs);
    }

    /**
     * How long after its arrival at {@code arrivalMs} the replay has what its sender
     * stamped {@code senderMs} due: negative for a picture stamped in the past.
     */
    double leadMs(double arrivalMs, double senderMs) {
        int stretch = 0;
        while (stretch + 1 < fromMs.length && fromMs[stretch + 1] <= arrivalMs) stretch++;
        return senderMs + offsetMs[stretch] - arrivalMs;
    }

    /** How many times the sender's clock was found to have stepped, plus one. */
    int stretches() { return fromMs.length; }

    private static double[] reading(RecordedVideo.Picture picture) {
        return new double[] {picture.arrivalMs,
                picture.arrivalMs + picture.leadMs - picture.senderMs};
    }
}
