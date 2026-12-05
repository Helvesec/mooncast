package tv.mooncast.receiver.playback;

/** "Decodes" uncompressed sound, which only needs its bytes put in the order of this device. */
final class PcmDecoder implements AudioDecoder {
    @Override public void decode(byte[] frame, long tag, Output output) {
        output.onPcm(tag, Pcm16.fromBigEndian(frame));
    }

    @Override public void reset() {}

    @Override public void release() {}
}
