package tv.mooncast.receiver.harness;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * A session directory made by hand, in the layout {@link RecordingSink} writes, with the
 * arrivals and the advances a test chooses. What it holds is kept, so that a test can
 * compare what a receiver gets from the replay with it.
 */
final class SyntheticRecording {
    /** What the recorded sender's clock read when the recorded session opened: any large number. */
    private static final double SENDER_CLOCK_MS = 83_005_180.0;
    /** The receiver's reading of the sender's clock while it settles, by time since {@link #settlingFromMs}. */
    private static final double[][] SETTLING = {{40, 34}, {80, 25.5}, {120, 14}, {160, 6.5}};

    /** One picture as the recording holds it. */
    static final class Picture {
        final byte[] annexB;
        final boolean keyFrame;
        final double arrivalMs;
        /** How far ahead of its arrival its sender stamped it, whatever the receiver read. */
        final double leadMs;
        /** How many formats the recording had announced when this picture was written. */
        final int formatsBefore;

        Picture(byte[] annexB, boolean keyFrame, double arrivalMs, double leadMs,
                int formatsBefore) {
            this.annexB = annexB;
            this.keyFrame = keyFrame;
            this.arrivalMs = arrivalMs;
            this.leadMs = leadMs;
            this.formatsBefore = formatsBefore;
        }
    }

    /** One audio frame as the recording holds it; {@code payload} is null for a lost one. */
    static final class Frame {
        final long position;
        final double arrivalMs;
        final double leadMs;
        final byte[] payload;

        Frame(long position, double arrivalMs, double leadMs, byte[] payload) {
            this.position = position;
            this.arrivalMs = arrivalMs;
            this.leadMs = leadMs;
            this.payload = payload;
        }
    }

    final List<Picture> pictures = new ArrayList<>();
    final List<Frame> frames = new ArrayList<>();
    private final ByteArrayOutputStream video = new ByteArrayOutputStream();
    private final StringBuilder videoIndex = new StringBuilder(
            "frame,arrival_ms,sender_ms,transit_ms,bytes,key\n");
    private final ByteArrayOutputStream audio = new ByteArrayOutputStream();
    private final StringBuilder audioIndex = new StringBuilder();
    private int formats;
    private double senderClockMs = SENDER_CLOCK_MS;
    private double settlingFromMs = Double.NaN;

    /**
     * From {@code arrivalMs} on the recording receiver's reading of the sender's clock
     * settles, as it does when a session opens: off by 34 ms at first, right 160 ms later.
     * What it writes of each advance is off by as much; the sender's stamps are not.
     */
    SyntheticRecording receiverSettlesFrom(double arrivalMs) {
        settlingFromMs = arrivalMs;
        return this;
    }

    /** The sender's clock is set again, {@code stepMs} further on: what it stamps from here on shows it. */
    SyntheticRecording senderClockSteps(double stepMs) {
        senderClockMs += stepMs;
        return this;
    }

    /** By how much the receiver misread the sender's clock at {@code arrivalMs}. */
    private double misreadMs(double arrivalMs) {
        if (Double.isNaN(settlingFromMs) || arrivalMs < settlingFromMs) return 0;
        for (double[] step : SETTLING) {
            if (arrivalMs - settlingFromMs < step[0]) return step[1];
        }
        return 0;
    }

    /** The sender announces the format of {@code clip}. */
    SyntheticRecording format(H264Clip clip) {
        video.writeBytes(clip.spsAnnexB());
        video.writeBytes(clip.ppsAnnexB());
        formats++;
        return this;
    }

    /** Picture {@code unit} of {@code clip} arrives, stamped {@code leadMs} ahead of its arrival. */
    SyntheticRecording picture(H264Clip clip, int unit, double arrivalMs, double leadMs) {
        return picture(clip, unit, arrivalMs, leadMs, false);
    }

    /**
     * The same from a sender that repeats its parameter sets in the picture itself: they
     * are part of the picture, and counted in its size.
     */
    SyntheticRecording pictureWithItsSets(H264Clip clip, int unit, double arrivalMs,
            double leadMs) {
        return picture(clip, unit, arrivalMs, leadMs, true);
    }

    private SyntheticRecording picture(H264Clip clip, int unit, double arrivalMs, double leadMs,
            boolean withSets) {
        H264Clip.AccessUnit sent = clip.accessUnits().get(unit);
        byte[] annexB = sent.annexB();
        if (withSets) {
            ByteArrayOutputStream whole = new ByteArrayOutputStream();
            whole.writeBytes(clip.spsAnnexB());
            whole.writeBytes(clip.ppsAnnexB());
            whole.writeBytes(annexB);
            annexB = whole.toByteArray();
        }
        videoIndex.append(String.format(Locale.ROOT, "%d,%.3f,%.3f,%.3f,%d,%d%n", pictures.size(),
                arrivalMs, senderClockMs + arrivalMs + leadMs, -leadMs - misreadMs(arrivalMs),
                annexB.length,
                sent.keyFrame ? 1 : 0));
        video.writeBytes(annexB);
        pictures.add(new Picture(annexB, sent.keyFrame, arrivalMs, leadMs, formats));
        return this;
    }

    /** The first line of the audio index: the stream's format as the receiver names it. */
    SyntheticRecording audioFormat(String format) {
        audioIndex.append("# ").append(format).append('\n')
                .append("position,arrival_ms,due_ms,lead_ms,bytes\n");
        return this;
    }

    /** An audio frame arrives, due {@code leadMs} later; a null {@code payload} is a lost one. */
    SyntheticRecording frame(long position, double arrivalMs, double leadMs, byte[] payload) {
        try {
            DataOutputStream out = new DataOutputStream(audio);
            out.writeInt(payload == null ? -1 : payload.length);
            if (payload != null) out.write(payload);
        } catch (IOException impossible) {
            throw new IllegalStateException(impossible);
        }
        audioIndex.append(String.format(Locale.ROOT, "%d,%.3f,%.3f,%.3f,%d%n", position, arrivalMs,
                senderClockMs + arrivalMs + leadMs, leadMs + misreadMs(arrivalMs),
                payload == null ? -1 : payload.length));
        frames.add(new Frame(position, arrivalMs, leadMs, payload));
        return this;
    }

    /** Writes the session into {@code directory}; a stream that got nothing has no file. */
    void write(File directory) throws IOException {
        if (!pictures.isEmpty()) {
            write(new File(directory, "video.h264"), video.toByteArray());
            write(new File(directory, "video-frames.csv"),
                    videoIndex.toString().getBytes(StandardCharsets.US_ASCII));
        }
        if (audioIndex.length() > 0) {
            write(new File(directory, "audio.frames"), audio.toByteArray());
            write(new File(directory, "audio-frames.csv"),
                    audioIndex.toString().getBytes(StandardCharsets.US_ASCII));
        }
    }

    private static void write(File file, byte[] bytes) throws IOException {
        try (FileOutputStream out = new FileOutputStream(file)) {
            out.write(bytes);
        }
        if (Files.size(file.toPath()) != bytes.length) throw new IOException("Short write");
    }
}
