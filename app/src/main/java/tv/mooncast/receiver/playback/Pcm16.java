package tv.mooncast.receiver.playback;

/** Conversions of 16-bit PCM between the form it travels in and the form it is played in. */
public final class Pcm16 {
    private Pcm16() {}

    /**
     * Interleaved big-endian samples, as a sender puts them on the network, to samples in the
     * order the audio output wants. A trailing odd byte is not a sample and is left out.
     */
    public static short[] fromBigEndian(byte[] bytes) {
        short[] samples = new short[bytes.length / 2];
        for (int i = 0; i < samples.length; i++) {
            samples[i] = (short) ((bytes[2 * i] & 0xff) << 8 | (bytes[2 * i + 1] & 0xff));
        }
        return samples;
    }
}
