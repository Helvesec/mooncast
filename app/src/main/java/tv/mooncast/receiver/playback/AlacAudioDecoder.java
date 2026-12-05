package tv.mooncast.receiver.playback;

import java.util.Arrays;
import tv.mooncast.receiver.airplay.AudioFormat;
import tv.mooncast.receiver.media.AlacDecoder;
import tv.mooncast.receiver.media.AlacException;

/**
 * Decodes the Apple Lossless frames of a sound-only stream with the decoder of the receiver
 * core. A sender announces only the frame length and the sample rate of such a stream; the
 * other parameters are the ones every sender's encoder writes.
 *
 * <p>A frame answers at once, with the tag it was given. One that cannot be decoded is
 * reported, and the caller plays silence in its place: the frames after it do not depend on
 * it, so the stream goes on.
 */
final class AlacAudioDecoder implements AudioDecoder {
    private final AlacDecoder decoder;
    private final int channels;
    /** Room for one full frame; the decoder writes here, and each answer is a copy. */
    private final short[] work;

    AlacAudioDecoder(AudioFormat format) throws UnsupportedAudioException {
        try {
            decoder = new AlacDecoder(AlacDecoder.standard(format.samplesPerFrame,
                    format.channels, format.sampleRate));
        } catch (AlacException refused) {
            throw new UnsupportedAudioException("Apple Lossless as " + format);
        }
        channels = format.channels;
        work = new short[format.samplesPerFrame * channels];
    }

    @Override public void decode(byte[] frame, long tag, Output output)
            throws AudioDecoderException {
        int frames;
        try {
            frames = decoder.decode(frame, 0, frame.length, work);
        } catch (AlacException broken) {
            throw new AudioDecoderException("An Apple Lossless frame of " + frame.length
                    + " bytes is not decodable", broken);
        }
        // A frame may state a length shorter than the configured one; only that much is sound.
        output.onPcm(tag, Arrays.copyOf(work, frames * channels));
    }

    /** Every frame stands alone: there is nothing in flight to forget. */
    @Override public void reset() {}

    @Override public void release() {}
}
