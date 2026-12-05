package tv.mooncast.receiver.harness;

import java.io.IOException;
import java.io.InputStream;

/**
 * The clip the end-to-end tests send: 90 pictures of 640x360, one key frame per second.
 * {@code make-clips.sh}, next to it, rebuilds it.
 */
final class TestClip {
    static final String NAME = "testsrc2-640x360-30fps-3s.h264";
    static final int WIDTH = 640;
    static final int HEIGHT = 360;
    static final int FRAMES = 90;

    private TestClip() {}

    static H264Clip load() throws IOException {
        try (InputStream in = TestClip.class.getResourceAsStream(NAME)) {
            if (in == null) throw new IOException("Test clip missing from the test resources");
            return H264Clip.parse(in.readAllBytes());
        }
    }
}
