package tv.mooncast.receiver.airplay;

import java.util.Map;

/** Reads the audio format a sender proposes in the stream entry of its SETUP. */
final class AudioFormats {
    private static final long COMPRESSION_PCM = 1;
    private static final long COMPRESSION_ALAC = 2;
    private static final long COMPRESSION_AAC_LC = 4;
    private static final long COMPRESSION_AAC_ELD = 8;

    /** Formats the receiver decodes, as bits of the {@code audioFormat} field. */
    static final long PCM_44100_16_2 = 1L << 11;
    static final long PCM_48000_16_2 = 1L << 15;
    static final long ALAC_44100_16_2 = 1L << 18;
    static final long ALAC_48000_16_2 = 1L << 20;
    static final long AAC_LC_44100_2 = 1L << 22;
    static final long AAC_LC_48000_2 = 1L << 23;
    static final long AAC_ELD_44100_2 = 1L << 24;
    static final long AAC_ELD_48000_2 = 1L << 25;
    static final long DECODED = PCM_44100_16_2 | PCM_48000_16_2 | ALAC_44100_16_2
            | ALAC_48000_16_2 | AAC_LC_44100_2 | AAC_LC_48000_2 | AAC_ELD_44100_2
            | AAC_ELD_48000_2;

    /**
     * Formats a sender may choose for the audio of a session. All run at 44.1 kHz, the rate
     * senders use for both the sound of a mirrored screen and plain audio.
     */
    static final long STREAMED = PCM_44100_16_2 | ALAC_44100_16_2 | AAC_LC_44100_2
            | AAC_ELD_44100_2;

    /**
     * The rates a stream may run at, from that of a telephone to the highest a recording
     * has. A sender uses 44100 or 48000.
     */
    static final int MIN_SAMPLE_RATE = 8_000;
    static final int MAX_SAMPLE_RATE = 192_000;
    /**
     * The longest frame a stream may have, in samples: the longest any of the codecs has
     * (Apple Lossless in a file; a sender uses 352, 480 or 1024), and four times what one
     * datagram holds uncompressed.
     */
    static final int MAX_SAMPLES_PER_FRAME = 4_096;

    private AudioFormats() {}

    /**
     * Returns null when the proposed format is not one the receiver decodes.
     *
     * <p>The rate and the length of a frame are numbers of the sender's, and whoever plays
     * the stream sizes its buffers by them: a frame of a thousand million samples is four
     * gigabytes asked of the output for one line of a SETUP. A stream outside
     * {@link #MIN_SAMPLE_RATE} to {@link #MAX_SAMPLE_RATE}, or with frames longer than
     * {@link #MAX_SAMPLES_PER_FRAME}, is no stream of any sender and is refused like a
     * codec that is not decoded.
     */
    static AudioFormat fromOffer(Map<?, ?> offer) {
        long bit = MirrorSession.number(offer, "audioFormat", 0);
        long compression = MirrorSession.number(offer, "ct", 0);
        long statedRate = MirrorSession.number(offer, "sr", 0);
        long statedFrame = MirrorSession.number(offer, "spf", 0);
        // Zero is a sender that states none: the format has its own, below.
        if (statedRate != 0 && (statedRate < MIN_SAMPLE_RATE || statedRate > MAX_SAMPLE_RATE)) {
            return null;
        }
        if (statedFrame < 0 || statedFrame > MAX_SAMPLES_PER_FRAME) return null;
        int sampleRate = (int) statedRate;
        int samplesPerFrame = (int) statedFrame;
        AudioFormat.Codec codec;
        if (bit == PCM_44100_16_2 || bit == PCM_48000_16_2) {
            codec = AudioFormat.Codec.PCM;
        } else if (bit == ALAC_44100_16_2 || bit == ALAC_48000_16_2) {
            codec = AudioFormat.Codec.ALAC;
        } else if (bit == AAC_LC_44100_2 || bit == AAC_LC_48000_2) {
            codec = AudioFormat.Codec.AAC_LC;
        } else if (bit == AAC_ELD_44100_2 || bit == AAC_ELD_48000_2) {
            codec = AudioFormat.Codec.AAC_ELD;
        } else if (bit != 0) {
            return null;
        } else if (compression == COMPRESSION_PCM) {
            codec = AudioFormat.Codec.PCM;
        } else if (compression == COMPRESSION_ALAC) {
            codec = AudioFormat.Codec.ALAC;
        } else if (compression == COMPRESSION_AAC_LC) {
            codec = AudioFormat.Codec.AAC_LC;
        } else if (compression == COMPRESSION_AAC_ELD) {
            codec = AudioFormat.Codec.AAC_ELD;
        } else {
            return null;
        }
        if (sampleRate == 0) {
            boolean rate48 = bit == PCM_48000_16_2 || bit == ALAC_48000_16_2
                    || bit == AAC_LC_48000_2 || bit == AAC_ELD_48000_2;
            sampleRate = rate48 ? 48000 : 44100;
        }
        if (samplesPerFrame == 0) {
            switch (codec) {
                case AAC_ELD: samplesPerFrame = 480; break;
                case AAC_LC: samplesPerFrame = 1024; break;
                default: samplesPerFrame = 352; break;
            }
        }
        return new AudioFormat(codec, sampleRate, 2, samplesPerFrame);
    }
}
