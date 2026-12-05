package tv.mooncast.receiver.playback;

import android.media.MediaCodec;
import android.media.MediaFormat;
import android.os.Handler;
import android.view.Surface;
import java.io.IOException;
import java.nio.ByteBuffer;
import tv.mooncast.receiver.airplay.VideoFormat;

/** Opens the decoder of a screen stream for {@link VideoRenderer}, and closes it. */
final class ScreenCodec {
    private static final String MIME = MediaFormat.MIMETYPE_VIDEO_AVC;

    private ScreenCodec() {}

    /**
     * A started decoder for the format, drawing on the target; none is left behind. Its
     * callbacks and its reports of pictures rendered run on {@code handler}.
     */
    static MediaCodec open(VideoFormat format, Surface target, LowLatencyRequest.Attempt attempt,
            MediaCodec.Callback callback, MediaCodec.OnFrameRenderedListener rendered,
            Handler handler) throws IOException {
        MediaCodec created = MediaCodec.createDecoderByType(MIME);
        try {
            boolean asked = attempt.asks(created.getName());
            MediaFormat description =
                    MediaFormat.createVideoFormat(MIME, format.width, format.height);
            description.setByteBuffer("csd-0", ByteBuffer.wrap(format.sps));
            description.setByteBuffer("csd-1", ByteBuffer.wrap(format.pps));
            if (asked) description.setInteger(MediaFormat.KEY_LOW_LATENCY, 1);
            description.setInteger(MediaFormat.KEY_PRIORITY, 0);
            description.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, maxInputBytes(format));
            created.setCallback(callback, handler);
            created.setOnFrameRenderedListener(rendered, handler);
            try {
                created.configure(description, target, null, 0);
            } catch (MediaCodec.CodecException said) {
                throw attempt.decoderFailed(said,
                        said.isTransient() || said.isRecoverable(), said.getErrorCode());
            } catch (RuntimeException said) {
                throw attempt.failed(said);
            }
            created.start();
            return created;
        } catch (RuntimeException refused) {
            created.release();
            throw refused;
        }
    }

    /** Stops and releases a decoder, whatever state it is in. */
    static void close(MediaCodec codec) {
        try {
            codec.stop();
        } catch (RuntimeException alreadyBroken) {
            // Released all the same.
        }
        try {
            codec.release();
        } catch (RuntimeException alreadyBroken) {
            // Nothing more can be done with it.
        }
    }

    /**
     * Room for the largest picture the decoder is given. A compressed picture stays far below
     * half the size of the raw one; a larger one would end the session rather than be cut.
     */
    private static int maxInputBytes(VideoFormat format) {
        return Math.max(512 * 1024, format.width * format.height * 3 / 4);
    }
}
