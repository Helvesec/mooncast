package tv.mooncast.receiver;

import java.io.File;
import java.io.IOException;
import tv.mooncast.receiver.airplay.ReceiverLog;

/**
 * Keeps a refusal of the foreground as an empty file among the files of the app, for
 * {@link ForegroundPlace}. It is a trace of what happened, which the home screen takes
 * away once it has told it; nothing of how the receiver behaves is read from it.
 */
final class RefusalMark implements ForegroundPlace.Memory {
    static final String FILE = "foreground-refused";

    private final File mark;
    private final ReceiverLog log;

    /** @param directory the directory of the files of the app */
    RefusalMark(File directory, ReceiverLog log) {
        mark = new File(directory, FILE);
        this.log = log;
    }

    @Override public boolean refused() {
        return mark.isFile();
    }

    /** A mark that cannot be written costs the line of the home screen, and nothing else. */
    @Override public void keep(boolean refused) {
        try {
            if (refused) {
                mark.createNewFile();
            } else if (!mark.delete() && mark.exists()) {
                throw new IOException(mark + " could not be removed");
            }
        } catch (IOException | RuntimeException unwritten) {
            log.warn("A refusal of the foreground could not be " + (refused ? "kept" : "forgotten")
                    + " for the home screen", unwritten);
        }
    }
}
