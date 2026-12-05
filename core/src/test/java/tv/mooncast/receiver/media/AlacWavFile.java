package tv.mooncast.receiver.media;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** The 16-bit PCM of a WAV file: the signal an encoder was given, to compare against. */
final class AlacWavFile {
    final int channels;
    final int sampleRate;
    /** Interleaved samples. */
    final short[] samples;

    private AlacWavFile(int channels, int sampleRate, short[] samples) {
        this.channels = channels;
        this.sampleRate = sampleRate;
        this.samples = samples;
    }

    int frames() { return samples.length / channels; }

    static AlacWavFile parse(byte[] file) throws IOException {
        ByteBuffer in = ByteBuffer.wrap(file).order(ByteOrder.LITTLE_ENDIAN);
        if (in.remaining() < 12 || in.getInt() != fourCc("RIFF")) throw new IOException("RIFF");
        in.getInt(); // file size
        if (in.getInt() != fourCc("WAVE")) throw new IOException("not a WAVE file");

        int channels = 0;
        int sampleRate = 0;
        short[] samples = null;
        while (in.remaining() >= 8) {
            int type = in.getInt();
            long size = in.getInt() & 0xffffffffL;
            // A writer that streams leaves the data size open; take what is there.
            if (size > in.remaining()) size = in.remaining();
            ByteBuffer chunk = in.slice().order(ByteOrder.LITTLE_ENDIAN);
            chunk.limit((int) size);
            in.position((int) Math.min(in.limit(), in.position() + size + (size & 1)));

            if (type == fourCc("fmt ")) {
                int format = chunk.getShort() & 0xffff;
                channels = chunk.getShort() & 0xffff;
                sampleRate = chunk.getInt();
                chunk.getInt(); // byte rate
                chunk.getShort(); // block align
                int bits = chunk.getShort() & 0xffff;
                boolean pcm = format == 1 || format == 0xfffe;
                if (!pcm || bits != 16 || channels == 0) {
                    throw new IOException("expected 16-bit integer PCM");
                }
            } else if (type == fourCc("data")) {
                samples = new short[chunk.remaining() / 2];
                chunk.asShortBuffer().get(samples);
            }
        }
        if (channels == 0 || samples == null) throw new IOException("missing fmt or data chunk");
        return new AlacWavFile(channels, sampleRate, samples);
    }

    /** Chunk identifiers are read as little-endian integers, first character lowest. */
    private static int fourCc(String code) {
        return code.charAt(0) | (code.charAt(1) << 8) | (code.charAt(2) << 16)
                | (code.charAt(3) << 24);
    }
}
