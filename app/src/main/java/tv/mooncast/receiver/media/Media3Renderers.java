package tv.mooncast.receiver.media;

import android.content.Context;
import android.media.MediaFormat;
import android.os.Handler;
import androidx.annotation.OptIn;
import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.DecoderReuseEvaluation;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.Renderer;
import androidx.media3.exoplayer.RendererCapabilities;
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo;
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector;
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil;
import androidx.media3.exoplayer.video.MediaCodecVideoRenderer;
import androidx.media3.exoplayer.video.VideoRendererEventListener;
import java.util.ArrayList;

/**
 * The renderers of media3 for one {@link Media3Player}, with pictures decoded by
 * {@link EvenSized}.
 */
@OptIn(markerClass = UnstableApi.class)
final class Media3Renderers extends DefaultRenderersFactory {
    /** As media3 sets it for its own renderer of pictures. */
    private static final int DROPPED_PICTURES_TO_TELL = 50;

    /** What the video of the player was refused in, and this device does not decode. */
    private final PictureSizes.Tries sizes;

    Media3Renderers(Context context, PictureSizes.Tries sizes) {
        super(context);
        this.sizes = sizes;
    }

    @Override protected void buildVideoRenderers(Context context, int extensionRendererMode,
            MediaCodecSelector decoders, boolean enableDecoderFallback, Handler eventHandler,
            VideoRendererEventListener eventListener, long allowedVideoJoiningTimeMs,
            ArrayList<Renderer> out) {
        out.add(new EvenSized(sizes, new MediaCodecVideoRenderer.Builder(context)
                .setCodecAdapterFactory(getCodecAdapterFactory())
                .setMediaCodecSelector(decoders)
                .setAllowedJoiningTimeMs(allowedVideoJoiningTimeMs)
                .setEnableDecoderFallback(enableDecoderFallback)
                .setEventHandler(eventHandler)
                .setEventListener(eventListener)
                .setMaxDroppedFramesToNotify(DROPPED_PICTURES_TO_TELL)));
    }

    /**
     * The renderer of pictures of media3, with three things it does otherwise. It sets a
     * decoder up for the size the file gives; this one never for an odd size
     * ({@link PlayerCourse#forDecoder}). It keeps its decoder when the size of the
     * pictures changes whenever that decoder says it adapts; this one not the decoder
     * of the emulator, which says so and does not ({@link PlayerCourse#decoderGoesOn}).
     * And it says it decodes what its decoders say they do; this one not a size the
     * video was refused in, nor one this device was seen not to decode
     * ({@link PictureSizes.Tries#decodes}), which media3 then takes only when there is
     * nothing else.
     */
    private static final class EvenSized extends MediaCodecVideoRenderer {
        private final PictureSizes.Tries sizes;

        EvenSized(PictureSizes.Tries sizes, Builder builder) {
            super(builder);
            this.sizes = sizes;
        }

        @Override protected int supportsFormat(MediaCodecSelector decoders, Format format)
                throws MediaCodecUtil.DecoderQueryException {
            int said = super.supportsFormat(decoders, format);
            if (RendererCapabilities.getFormatSupport(said) != C.FORMAT_HANDLED
                    || sizes.decodes(format.sampleMimeType, format.width, format.height)) {
                return said;
            }
            return said & ~RendererCapabilities.FORMAT_SUPPORT_MASK
                    | C.FORMAT_EXCEEDS_CAPABILITIES;
        }

        @Override protected DecoderReuseEvaluation canReuseCodec(MediaCodecInfo decoder,
                Format now, Format next) {
            DecoderReuseEvaluation said = super.canReuseCodec(decoder, now, next);
            if (said.result == DecoderReuseEvaluation.REUSE_RESULT_NO
                    || PlayerCourse.decoderGoesOn(decoder.name, now.width, now.height,
                            next.width, next.height)) {
                return said;
            }
            return new DecoderReuseEvaluation(decoder.name, now, next,
                    DecoderReuseEvaluation.REUSE_RESULT_NO, said.discardReasons
                            | DecoderReuseEvaluation.DISCARD_REASON_VIDEO_RESOLUTION_CHANGED);
        }

        @Override protected MediaFormat getMediaFormat(Format format, String codecMimeType,
                CodecMaxValues codecMaxValues, float codecOperatingRate,
                boolean deviceNeedsNoPostProcessWorkaround, int tunnelingAudioSessionId) {
            MediaFormat told = super.getMediaFormat(format, codecMimeType, codecMaxValues,
                    codecOperatingRate, deviceNeedsNoPostProcessWorkaround,
                    tunnelingAudioSessionId);
            for (String size : new String[] {MediaFormat.KEY_WIDTH, MediaFormat.KEY_HEIGHT,
                    MediaFormat.KEY_MAX_WIDTH, MediaFormat.KEY_MAX_HEIGHT}) {
                if (told.containsKey(size)) {
                    told.setInteger(size, PlayerCourse.forDecoder(told.getInteger(size)));
                }
            }
            return told;
        }
    }
}
