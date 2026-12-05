package tv.mooncast.receiver.harness;

import java.io.IOException;
import java.io.InputStream;

/**
 * The two clips a replay test makes a session of: 30 pictures of the test card upright, then
 * 30 lying down, each with one key frame, its first picture. A phone that is turned sends
 * such a session. {@code make-clips.sh}, next to the clips, rebuilds them.
 */
final class ReplayClips {
    static final int FRAMES = 30;
    static final int SHORT_SIDE = 166;
    static final int LONG_SIDE = 360;

    private ReplayClips() {}

    static H264Clip portrait() throws IOException {
        return load("replay-portrait-166x360-30fps-1s.h264");
    }

    static H264Clip landscape() throws IOException {
        return load("replay-landscape-360x166-30fps-1s.h264");
    }

    private static H264Clip load(String name) throws IOException {
        try (InputStream in = ReplayClips.class.getResourceAsStream(name)) {
            if (in == null) throw new IOException("Clip " + name + " missing from the test resources");
            return H264Clip.parse(in.readAllBytes());
        }
    }
}
