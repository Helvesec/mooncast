package tv.mooncast.receiver.harness;

import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * The screen stream of a recorded session: {@code video.h264} and {@code video-frames.csv} as
 * {@link RecordingSink} writes them.
 *
 * <p>The index has one line per picture and says nothing of the formats, which the stream
 * holds as parameter sets written in front of the picture that follows each announcement.
 * The stream is therefore walked once, picture by picture, with the sizes of the index; the
 * pictures themselves are read only when they are sent, since a session is larger than what
 * should be held in memory.
 */
public final class RecordedVideo implements Closeable {
    private static final String HEADER = "frame,arrival_ms,sender_ms,transit_ms,bytes,key";
    /** More than the parameter sets a receiver accepts in one announcement. */
    private static final int FORMAT_WINDOW_BYTES = 256 * 1024;

    /** A decoder configuration the sender announced. */
    public static final class Format {
        private final List<byte[]> sps;
        private final List<byte[]> pps;

        Format(List<byte[]> sps, List<byte[]> pps) {
            this.sps = sps;
            this.pps = pps;
        }

        /**
         * The record a sender announces this format with: profile, compatibility and level
         * of the first sequence parameter set, four-byte NAL lengths, then every set.
         */
        public byte[] decoderConfiguration() {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] first = sps.get(0);
            out.write(1);
            out.write(first[1]);
            out.write(first[2]);
            out.write(first[3]);
            out.write(0xfc | 3);
            out.write(0xe0 | sps.size());
            writeSets(out, sps);
            out.write(pps.size());
            writeSets(out, pps);
            return out.toByteArray();
        }

        private static void writeSets(ByteArrayOutputStream out, List<byte[]> sets) {
            for (byte[] set : sets) {
                out.write(set.length >>> 8);
                out.write(set.length);
                out.write(set, 0, set.length);
            }
        }
    }

    /** One picture of the index. */
    public static final class Picture {
        /** Its line in the index, counted from zero. */
        public final int index;
        /** When it reached the receiver, in milliseconds since the session opened. */
        public final double arrivalMs;
        /** What its sender stamped it with, in milliseconds on the sender's clock. */
        public final double senderMs;
        /**
         * How far ahead of its arrival it was stamped, by the receiver's reading of the
         * sender's clock at that moment; negative for a picture stamped in the past.
         */
        public final double leadMs;
        public final boolean keyFrame;
        /** The format in force for it: the last one announced before it. */
        public final Format format;
        /**
         * What the sender announced between the picture before and this one, in order: empty
         * for nearly all pictures, one format where it changed, and more where the sender
         * announced several times in a row, as a phone does when it wakes up.
         */
        public final List<Format> announcements;
        final long offset;
        final int bytes;

        Picture(int index, double arrivalMs, double senderMs, double leadMs, boolean keyFrame,
                Format format, List<Format> announcements, long offset, int bytes) {
            this.announcements = Collections.unmodifiableList(announcements);
            this.index = index;
            this.arrivalMs = arrivalMs;
            this.senderMs = senderMs;
            this.leadMs = leadMs;
            this.keyFrame = keyFrame;
            this.format = format;
            this.offset = offset;
            this.bytes = bytes;
        }
    }

    private final RandomAccessFile stream;
    private final List<Picture> pictures;
    private final int formats;

    private RecordedVideo(RandomAccessFile stream, List<Picture> pictures, int formats) {
        this.stream = stream;
        this.pictures = Collections.unmodifiableList(pictures);
        this.formats = formats;
    }

    /**
     * Reads the index and finds each picture in the stream. A recording cut short, that of a
     * harness stopped in the middle of a session, is read up to the last picture that is all
     * there, in the stream and on a whole line of the index. An index still empty, that of a
     * session whose first pictures are in the sink's buffer, is a stream with no picture yet.
     */
    public static RecordedVideo open(File streamFile, File indexFile) throws IOException {
        List<String> lines = IndexLines.read(indexFile);
        if (!lines.isEmpty() && !lines.get(0).equals(HEADER)) {
            throw new RecordingFormatException(indexFile + " does not start with " + HEADER);
        }
        RandomAccessFile stream = new RandomAccessFile(streamFile, "r");
        try {
            List<Picture> pictures = new ArrayList<>();
            long length = stream.length();
            long cursor = 0;
            Format format = null;
            int formats = 0;
            for (int line = 1; line < lines.size(); line++) {
                String[] fields = lines.get(line).split(",", -1);
                double arrivalMs;
                double senderMs;
                double transitMs;
                int bytes;
                boolean key;
                try {
                    if (fields.length != 6) throw new NumberFormatException("fields");
                    arrivalMs = Double.parseDouble(fields[1]);
                    senderMs = Double.parseDouble(fields[2]);
                    transitMs = Double.parseDouble(fields[3]);
                    bytes = Integer.parseInt(fields[4]);
                    if (!fields[5].equals("0") && !fields[5].equals("1")) {
                        throw new NumberFormatException("key");
                    }
                    key = fields[5].equals("1");
                } catch (NumberFormatException malformed) {
                    throw new RecordingFormatException(indexFile + " line " + (line + 1)
                            + " is not a picture: " + lines.get(line));
                }
                FormatBlock block = FormatBlock.at(stream, cursor, length, bytes);
                List<Format> announcements = Collections.emptyList();
                if (block != null) {
                    announcements = block.announcements;
                    format = announcements.get(announcements.size() - 1);
                    formats += announcements.size();
                    cursor = block.end;
                }
                if (cursor + bytes > length) break;
                if (format == null || bytes <= AnnexB.START_CODE_BYTES
                        || !startsUnit(stream, cursor, length)) {
                    throw new RecordingFormatException("The index and the stream disagree at picture "
                            + (line - 1) + " (byte " + cursor + " of " + streamFile + ")");
                }
                pictures.add(new Picture(line - 1, arrivalMs, senderMs, -transitMs, key, format,
                        announcements, cursor, bytes));
                cursor += bytes;
            }
            return new RecordedVideo(stream, pictures, formats);
        } catch (IOException | RuntimeException failure) {
            stream.close();
            throw failure;
        }
    }

    public List<Picture> pictures() { return pictures; }

    /** How many times the sender announced a format. */
    public int formatCount() { return formats; }

    /** The picture as the receiver recorded it: its NAL units behind start codes. */
    public synchronized byte[] read(Picture picture) throws IOException {
        byte[] bytes = new byte[picture.bytes];
        stream.seek(picture.offset);
        stream.readFully(bytes);
        return bytes;
    }

    @Override public synchronized void close() throws IOException {
        stream.close();
    }

    static boolean startsUnit(RandomAccessFile stream, long at, long length) throws IOException {
        if (at + AnnexB.START_CODE_BYTES >= length) return false;
        byte[] head = new byte[AnnexB.START_CODE_BYTES + 1];
        stream.seek(at);
        stream.readFully(head);
        return AnnexB.startsUnit(head, 0, head.length);
    }

    /** The parameter sets written in front of a picture each time the sender announced a format. */
    private static final class FormatBlock {
        /** The formats announced, in order; the last one is in force for the picture. */
        final List<Format> announcements;
        final long end;

        private FormatBlock(List<Format> announcements, long end) {
            this.announcements = announcements;
            this.end = end;
        }

        /**
         * Reads the announcement at {@code cursor}, or returns null when the picture of
         * {@code pictureBytes} bytes starts there.
         *
         * <p>Parameter sets at the cursor may be an announcement, the head of a picture whose
         * sender repeats them in its key frames, or one behind the other; a sender may also
         * have announced several times in a row. The index tells them apart: the
         * announcements end where the picture, with the size the index gives it, ends on the
         * next unit or on the end of the stream. Of the places that fit, the furthest is
         * taken, since sets the sender announced are far more common than sets it put in a
         * picture.
         */
        static FormatBlock at(RandomAccessFile stream, long cursor, long length,
                int pictureBytes) throws IOException {
            int window = (int) Math.min(FORMAT_WINDOW_BYTES, length - cursor);
            if (window <= AnnexB.START_CODE_BYTES) return null;
            byte[] head = new byte[AnnexB.START_CODE_BYTES + 1];
            stream.seek(cursor);
            stream.readFully(head);
            if (!AnnexB.startsUnit(head, 0, head.length) || !isParameterSet(head, 0)) return null;
            byte[] bytes = new byte[window];
            stream.seek(cursor);
            stream.readFully(bytes);
            // Each announcement the sets could be, and where it would end.
            List<Format> announcements = new ArrayList<>();
            List<Long> ends = new ArrayList<>();
            List<byte[]> sps = new ArrayList<>();
            List<byte[]> pps = new ArrayList<>();
            int at = 0;
            while (AnnexB.startsUnit(bytes, at, window) && isParameterSet(bytes, at)) {
                int end = AnnexB.endOfUnit(bytes, at, window);
                // A set that runs to the end of the window may go on past it.
                if (end == window && cursor + window < length) {
                    throw new RecordingFormatException("Parameter sets of more than "
                            + FORMAT_WINDOW_BYTES + " bytes at byte " + cursor);
                }
                byte[] unit = Arrays.copyOfRange(bytes, at + AnnexB.START_CODE_BYTES, end);
                if (AnnexB.typeOfUnit(bytes, at) == AnnexB.NAL_SPS) {
                    // Sequence sets after picture sets: one announcement ends here.
                    if (!pps.isEmpty()) {
                        announcements.add(new Format(sps, pps));
                        ends.add(cursor + at);
                        sps = new ArrayList<>();
                        pps = new ArrayList<>();
                    }
                    sps.add(unit);
                } else {
                    pps.add(unit);
                }
                at = end;
            }
            announcements.add(new Format(sps, pps));
            ends.add(cursor + at);
            int chosen = -1;
            for (int i = ends.size() - 1; i >= 0 && chosen < 0; i--) {
                if (pictureFits(stream, ends.get(i), pictureBytes, length)) chosen = i;
            }
            if (chosen < 0) {
                if (pictureFits(stream, cursor, pictureBytes, length)) return null;
                // No place fits: the picture is cut short behind the sets, or the index and
                // the stream disagree, which the picture after this one will show.
                chosen = ends.size() - 1;
            }
            List<Format> announced = new ArrayList<>(announcements.subList(0, chosen + 1));
            for (Format format : announced) {
                if (format.sps.isEmpty() || format.pps.isEmpty() || format.sps.get(0).length < 4) {
                    throw new RecordingFormatException("Incomplete parameter sets at byte "
                            + cursor);
                }
            }
            return new FormatBlock(announced, ends.get(chosen));
        }

        /** True when a picture of {@code pictureBytes} bytes at {@code at} ends on a unit or on the end of the stream. */
        private static boolean pictureFits(RandomAccessFile stream, long at, int pictureBytes,
                long length) throws IOException {
            return at + pictureBytes == length || startsUnit(stream, at + pictureBytes, length);
        }

        private static boolean isParameterSet(byte[] bytes, int at) {
            int type = AnnexB.typeOfUnit(bytes, at);
            return type == AnnexB.NAL_SPS || type == AnnexB.NAL_PPS;
        }
    }
}
