package tv.mooncast.receiver.playback;

import android.graphics.SurfaceTexture;
import android.view.Surface;

/**
 * A surface no screen shows, for the decoder of a session that is covered (see
 * {@link PictureScreen}), and for one that leaves the screen to the decoder of the next format
 * (see {@link RetiringDecoders}). It is a texture bound to no drawing context, which nothing
 * reads: the decoder takes its buffers there and no picture is ever sent to it.
 */
final class ParkingSurface implements PictureScreen.Parking<Surface> {
    private SurfaceTexture texture;
    private Surface surface;

    @Override public Surface surface() {
        if (surface == null) {
            texture = new SurfaceTexture(false);
            surface = new Surface(texture);
        }
        return surface;
    }

    @Override public void release() {
        if (surface == null) return;
        surface.release();
        texture.release();
        surface = null;
        texture = null;
    }
}
