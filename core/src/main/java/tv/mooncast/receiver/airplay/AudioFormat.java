package tv.mooncast.receiver.airplay;

/** How the frames of an audio stream are encoded. */
public final class AudioFormat {
    public enum Codec {
        /**
         * Uncompressed samples as the sender puts them on the wire: 16 bits, big-endian,
         * channels interleaved. An output that wants native-endian samples swaps the bytes.
         */
        PCM,
        ALAC,
        AAC_LC,
        AAC_ELD,
    }

    public final Codec codec;
    public final int sampleRate;
    public final int channels;
    public final int samplesPerFrame;

    public AudioFormat(Codec codec, int sampleRate, int channels, int samplesPerFrame) {
        this.codec = codec;
        this.sampleRate = sampleRate;
        this.channels = channels;
        this.samplesPerFrame = samplesPerFrame;
    }

    @Override public String toString() {
        return codec + " " + sampleRate + " Hz, " + channels + " ch, " + samplesPerFrame
                + " samples per frame";
    }
}
