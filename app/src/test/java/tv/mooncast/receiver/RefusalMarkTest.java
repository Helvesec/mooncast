package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import tv.mooncast.receiver.airplay.ReceiverLog;

/** The trace of a refusal of the foreground, among the files of the app. */
public class RefusalMarkTest {
    @Rule public final TemporaryFolder files = new TemporaryFolder();

    private final List<String> warned = new ArrayList<>();
    private final ReceiverLog log = new ReceiverLog() {
        @Override public void info(String message) { }

        @Override public void warn(String message, Throwable cause) {
            warned.add(message);
        }
    };

    @Test public void anAppThatWasNeverRefusedKeepsNothing() {
        assertFalse(new RefusalMark(files.getRoot(), log).refused());
        assertEquals(0, files.getRoot().list().length);
    }

    /** The process that was refused is gone when the home screen is opened. */
    @Test public void aRefusalKeptIsReadByTheNextProcess() {
        new RefusalMark(files.getRoot(), log).keep(true);

        assertTrue(new RefusalMark(files.getRoot(), log).refused());
        assertTrue(new File(files.getRoot(), "foreground-refused").isFile());
        assertEquals("an empty file", 0, new File(files.getRoot(), RefusalMark.FILE).length());
    }

    @Test public void aRefusalForgottenLeavesNothingBehind() {
        RefusalMark mark = new RefusalMark(files.getRoot(), log);
        mark.keep(true);
        mark.keep(false);

        assertFalse(mark.refused());
        assertFalse(new RefusalMark(files.getRoot(), log).refused());
        assertEquals(0, files.getRoot().list().length);
    }

    @Test public void keptTwiceOrForgottenTwiceItSaysNothing() {
        RefusalMark mark = new RefusalMark(files.getRoot(), log);
        mark.keep(false);
        mark.keep(true);
        mark.keep(true);
        assertTrue(mark.refused());
        mark.keep(false);
        mark.keep(false);

        assertFalse(mark.refused());
        assertTrue(warned.toString(), warned.isEmpty());
    }

    /** The service goes on: it only loses the line of the home screen. */
    @Test public void aMarkThatCannotBeWrittenIsALineOfTheLogAndNothingElse() {
        RefusalMark nowhere = new RefusalMark(new File(files.getRoot(), "gone/away"), log);

        nowhere.keep(true);

        assertFalse(nowhere.refused());
        assertEquals(List.of("A refusal of the foreground could not be kept for the home"
                + " screen"), warned);
    }
}
