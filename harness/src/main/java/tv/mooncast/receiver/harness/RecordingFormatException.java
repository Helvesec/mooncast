package tv.mooncast.receiver.harness;

import java.io.IOException;

/** A directory given to the replayer is not a session the harness recorded, or not a whole one. */
public final class RecordingFormatException extends IOException {
    private static final long serialVersionUID = 1L;

    public RecordingFormatException(String message) {
        super(message);
    }
}
