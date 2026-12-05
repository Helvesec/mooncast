package tv.mooncast.receiver.playback;

import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;
import java.io.IOException;
import java.nio.Buffer;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import tv.mooncast.receiver.airplay.AudioFormat;

/**
 * Decodes raw AAC-LC and AAC-ELD frames with the decoder of the platform, used synchronously
 * on the audio thread: a frame goes in, and its samples are waited for briefly, which is
 * nearly always enough for them to come out with the same call.
 */
final class MediaCodecAacDecoder implements AudioDecoder {
    private static final long INPUT_WAIT_US = 10_000;
    private static final long OUTPUT_WAIT_US = 20_000;
    private static final int INPUT_ATTEMPTS = 3;
    /** How many times the last samples are waited for once the decoder is told the end. */
    private static final int END_ATTEMPTS = 5;

    private final MediaCodec codec;
    private final MediaFormat input;
    private final MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
    private final int sampleRate;
    private final int channels;
    private final int samplesPerFrame;
    /** Whether the decoder has given anything since it was started. */
    private boolean answered;
    /** Whether the decoder has given the last of what it was told the end of. */
    private boolean ended;

    MediaCodecAacDecoder(AudioFormat format)
            throws UnsupportedAudioException, AudioDecoderException {
        sampleRate = format.sampleRate;
        channels = format.channels;
        samplesPerFrame = format.samplesPerFrame;
        boolean eld = format.codec == AudioFormat.Codec.AAC_ELD;
        byte[] description = eld
                ? AudioSpecificConfig.aacEld(sampleRate, channels, samplesPerFrame)
                : AudioSpecificConfig.aacLc(sampleRate, channels, samplesPerFrame);
        input = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC,
                sampleRate, channels);
        input.setByteBuffer("csd-0", ByteBuffer.wrap(description));
        input.setInteger(MediaFormat.KEY_AAC_PROFILE, eld
                ? MediaCodecInfo.CodecProfileLevel.AACObjectELD
                : MediaCodecInfo.CodecProfileLevel.AACObjectLC);
        MediaCodec created = null;
        try {
            created = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_AUDIO_AAC);
            created.configure(input, null, null, 0);
            created.start();
        } catch (IOException | RuntimeException refused) {
            if (created != null) created.release();
            throw new AudioDecoderException("No decoder for " + format, refused);
        }
        codec = created;
    }

    @Override public void decode(byte[] frame, long tag, Output output)
            throws AudioDecoderException {
        try {
            int index = -1;
            for (int attempt = 0; attempt < INPUT_ATTEMPTS && index < 0; attempt++) {
                drain(output, 0);
                index = codec.dequeueInputBuffer(INPUT_WAIT_US);
            }
            if (index < 0) throw new AudioDecoderException("The AAC decoder takes no input", null);
            ByteBuffer buffer = codec.getInputBuffer(index);
            if (buffer == null || buffer.capacity() < frame.length) {
                codec.queueInputBuffer(index, 0, 0, timeUs(tag), 0);
                throw new AudioDecoderException("An AAC frame of " + frame.length
                        + " bytes does not fit the decoder input", null);
            }
            // Through Buffer: the ByteBuffer overrides of these methods do not exist on the
            // Android versions this runs on.
            ((Buffer) buffer).clear();
            buffer.put(frame);
            codec.queueInputBuffer(index, 0, frame.length, timeUs(tag), 0);
            drain(output, OUTPUT_WAIT_US);
        } catch (IllegalStateException broken) {
            throw new AudioDecoderException("The AAC decoder failed", broken);
        }
    }

    /**
     * The decoder of the platform, as measured on the Android 16 emulator, gives the samples
     * of an AAC-LC frame only once the second frame behind it has gone in: the last two
     * frames of a stream stay inside, and asking again does not bring them out. Telling it
     * that the stream ends does, at once. It is then started afresh, as for a stream the
     * sender discarded, to take what comes next. AAC-ELD frames come out one by one, and
     * this is not called for them.
     */
    @Override public void finish(Output output) throws AudioDecoderException {
        try {
            drain(output, 0);
            int index = codec.dequeueInputBuffer(INPUT_WAIT_US);
            if (index < 0) return;
            ended = false;
            codec.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
            for (int attempt = 0; attempt < END_ATTEMPTS && !ended; attempt++) {
                drain(output, OUTPUT_WAIT_US);
            }
        } catch (IllegalStateException broken) {
            throw new AudioDecoderException("The AAC decoder failed", broken);
        }
        reset();
    }

    private void drain(Output output, long firstWaitUs) {
        long waitUs = firstWaitUs;
        while (true) {
            int index = codec.dequeueOutputBuffer(info, waitUs);
            if (index == MediaCodec.INFO_TRY_AGAIN_LATER) return;
            answered = true;
            if (index < 0) continue;
            short[] samples = new short[info.size / 2];
            ByteBuffer buffer = codec.getOutputBuffer(index);
            if (buffer != null && samples.length > 0) {
                ((Buffer) buffer).limit(info.offset + info.size);
                ((Buffer) buffer).position(info.offset);
                buffer.order(ByteOrder.nativeOrder()).asShortBuffer().get(samples);
            }
            long tag = tagAt(info.presentationTimeUs);
            boolean last = (info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
            codec.releaseOutputBuffer(index, false);
            if (samples.length > 0) output.onPcm(tag, samples);
            if (last) {
                ended = true;
                return;
            }
            waitUs = 0;
        }
    }

    /**
     * Frames are given to the decoder with the time they would have in a continuous stream,
     * which is what a decoder expects, and the tag is read back from the time of its output.
     */
    private long timeUs(long tag) {
        return tag * samplesPerFrame * 1_000_000L / sampleRate;
    }

    private long tagAt(long timeUs) {
        return Math.round(timeUs * (double) sampleRate / (samplesPerFrame * 1_000_000.0));
    }

    /**
     * A decoder flushed before it has given a first output buffer or output format may lose
     * the description of the stream it was configured with, and then decodes nothing. Such a
     * decoder is configured and started again instead, which is the documented way to give
     * it the description once more.
     */
    @Override public void reset() {
        try {
            if (answered) {
                codec.flush();
            } else {
                codec.stop();
                codec.configure(input, null, null, 0);
                codec.start();
            }
        } catch (IllegalStateException | IllegalArgumentException broken) {
            // The next decode reports it.
        }
    }

    @Override public void release() {
        try {
            codec.stop();
        } catch (IllegalStateException alreadyBroken) {
            // Released all the same.
        }
        codec.release();
    }
}
