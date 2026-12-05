package tv.mooncast.receiver.harness;

import java.io.IOException;

/** A file given to the test sender is not an H.264 stream it can send. */
public final class ClipFormatException extends IOException {
    private static final long serialVersionUID = 1L;

    public ClipFormatException(String message) {
        super(message);
    }
}
