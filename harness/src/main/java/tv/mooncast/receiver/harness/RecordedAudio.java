package tv.mooncast.receiver.harness;

import java.io.Closeable;
import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The audio stream of a recorded session: {@code audio.frames} and {@code audio-frames.csv}
 * as {@link RecordingSink} writes them. The index is read at once; a frame is read from the
 * other file only when it is sent.
 */
public final class RecordedAudio implements Closeable {
    private static final Pattern FORMAT = Pattern.compile(
            "# (\\w+) (\\d+) Hz, (\\d+) ch, (\\d+) samples per frame");
    private static final String HEADER = "position,arrival_ms,due_ms,lead_ms,bytes";
    private static final int LENGTH_BYTES = 4;

    /** One frame of the index, or the place of one the receiver never got. */
    public static final class Frame {
        /** Position of its first sample, as the receiver counted it. */
        public final long position;
        /** When it reached the receiver, in milliseconds since the session opened. */
        public final double arrivalMs;
        /** False for a frame the sender had not yet said when it was due. */
        public final boolean timed;
        /** When its sender had it due, in milliseconds on the sender's clock; zero when not timed. */
        public final double dueMs;
        /** How long after its arrival it was due, by the receiver's reading of the sender's clock. */
        public final double leadMs;
        final long offset;
        final int bytes;

        Frame(long position, double arrivalMs, boolean timed, double dueMs, double leadMs,
                long offset, int bytes) {
            this.position = position;
            this.arrivalMs = arrivalMs;
            this.timed = timed;
            this.dueMs = dueMs;
            this.leadMs = leadMs;
            this.offset = offset;
            this.bytes = bytes;
        }

        /** True for a place the receiver filled in for a frame that never came. */
        public boolean lost() { return bytes < 0; }
    }

    private final RandomAccessFile stream;
    private final String codec;
    private final int sampleRate;
    private final int samplesPerFrame;
    private final List<Frame> frames;

    private RecordedAudio(RandomAccessFile stream, String codec, int sampleRate,
            int samplesPerFrame, List<Frame> frames) {
        this.stream = stream;
        this.codec = codec;
        this.sampleRate = sampleRate;
        this.samplesPerFrame = samplesPerFrame;
        this.frames = Collections.unmodifiableList(frames);
    }

    /**
     * Reads the index. A recording cut short, that of a harness stopped in the middle of a
     * session, is read up to the last frame that is all there, in the stream and on a whole
     * line of the index. An index still empty, that of a session whose first two seconds of
     * sound are in the sink's buffer, is a stream with no frame yet.
     */
    public static RecordedAudio open(File streamFile, File indexFile) throws IOException {
        List<String> lines = IndexLines.read(indexFile);
        Matcher format = FORMAT.matcher(lines.isEmpty() ? "" : lines.get(0));
        boolean named = format.matches();
        if (!lines.isEmpty() && (!named || lines.size() > 1 && !lines.get(1).equals(HEADER))) {
            throw new RecordingFormatException(indexFile
                    + " does not start with an audio format and " + HEADER);
        }
        RandomAccessFile stream = new RandomAccessFile(streamFile, "r");
        try {
            List<Frame> frames = new ArrayList<>();
            long length = stream.length();
            long cursor = 0;
            for (int line = 2; line < lines.size(); line++) {
                String[] fields = lines.get(line).split(",", -1);
                Frame frame;
                try {
                    if (fields.length != 5) throw new NumberFormatException("fields");
                    boolean timed = !fields[3].isEmpty();
                    frame = new Frame(Long.parseLong(fields[0]), Double.parseDouble(fields[1]),
                            timed, timed ? Double.parseDouble(fields[2]) : 0,
                            timed ? Double.parseDouble(fields[3]) : 0, cursor,
                            Integer.parseInt(fields[4]));
                } catch (NumberFormatException malformed) {
                    throw new RecordingFormatException(indexFile + " line " + (line + 1)
                            + " is not a frame: " + lines.get(line));
                }
                cursor += LENGTH_BYTES + Math.max(0, frame.bytes);
                if (cursor > length) break;
                frames.add(frame);
            }
            return new RecordedAudio(stream, named ? format.group(1) : null,
                    named ? Integer.parseInt(format.group(2)) : 0,
                    named ? Integer.parseInt(format.group(4)) : 0, frames);
        } catch (IOException | RuntimeException failure) {
            stream.close();
            throw failure;
        }
    }

    /**
     * The encoding as the receiver names it: {@code AAC_ELD}, {@code ALAC}, {@code PCM}; null
     * for an index that does not say yet, which then has no frame either.
     */
    public String codec() { return codec; }

    public int sampleRate() { return sampleRate; }

    public int samplesPerFrame() { return samplesPerFrame; }

    public List<Frame> frames() { return frames; }

    /** The bytes of a frame that was not lost, as the receiver got them. */
    public synchronized byte[] read(Frame frame) throws IOException {
        stream.seek(frame.offset);
        int length = stream.readInt();
        if (frame.lost() || length != frame.bytes) {
            throw new RecordingFormatException("The index and the frames disagree at sample "
                    + frame.position + ": " + frame.bytes + " bytes in the index, " + length
                    + " in the stream");
        }
        byte[] bytes = new byte[length];
        stream.readFully(bytes);
        return bytes;
    }

    @Override public synchronized void close() throws IOException {
        stream.close();
    }
}
