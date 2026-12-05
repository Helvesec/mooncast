package tv.mooncast.receiver.playback;

import tv.mooncast.receiver.airplay.AudioFormat;

/** Chooses the decoder for an audio stream. */
final class AudioDecoders {
    private AudioDecoders() {}

    static AudioDecoder create(AudioFormat format)
            throws UnsupportedAudioException, AudioDecoderException {
        switch (format.codec) {
            case PCM:
                return new PcmDecoder();
            case AAC_LC:
            case AAC_ELD:
                return new MediaCodecAacDecoder(format);
            case ALAC:
                return new AlacAudioDecoder(format);
            default:
                throw new UnsupportedAudioException("The codec " + format.codec);
        }
    }
}
