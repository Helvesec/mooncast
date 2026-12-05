package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.Test;
import org.w3c.dom.Element;
import tv.mooncast.receiver.airplay.ReceiverLog;

/** What is left in the log of a thread that let an exception out. */
public class CrashJournalTest {
    private static final String ANDROID = "http://schemas.android.com/apk/res/android";

    /** What happened, in order: the lines of the log and the calls to the platform. */
    private final List<String> seen = new ArrayList<>();
    private final ReceiverLog log = new ReceiverLog() {
        @Override public void info(String message) {
            seen.add("info: " + message);
        }

        @Override public void warn(String message, Throwable cause) {
            seen.add("warn: " + message + " / " + cause);
        }
    };
    private final Thread.UncaughtExceptionHandler platform = (thread, thrown) ->
            seen.add("platform: " + thread.getName() + " / " + thrown);

    @Test public void theLogNamesTheThreadBeforeThePlatformEndsTheProcess() {
        IllegalStateException thrown = new IllegalStateException("unforeseen");

        new CrashJournal(log, platform).uncaughtException(
                new Thread(() -> { }, "receiver-control"), thrown);

        assertEquals(List.of(
                "warn: Uncaught exception in the thread \"receiver-control\": the process ends"
                        + " / " + thrown,
                "platform: receiver-control / " + thrown), seen);
    }

    /** The process must die as it did before: the system starts the service again. */
    @Test public void aLogThatFailsDoesNotKeepTheExceptionFromThePlatform() {
        ReceiverLog failing = new ReceiverLog() {
            @Override public void info(String message) { }

            @Override public void warn(String message, Throwable cause) {
                throw new OutOfMemoryError("no room for a line");
            }
        };
        IllegalStateException thrown = new IllegalStateException("unforeseen");

        new CrashJournal(failing, platform).uncaughtException(
                new Thread(() -> { }, "mirror-video"), thrown);

        assertEquals(List.of("platform: mirror-video / " + thrown), seen);
    }

    @Test public void whereNothingHandledThemBeforeTheLineIsWrittenAllTheSame() {
        new CrashJournal(log, null).uncaughtException(new Thread(() -> { }, "main"),
                new Error("unforeseen"));

        assertEquals(1, seen.size());
        assertTrue(seen.get(0), seen.get(0).startsWith("warn: " + CrashJournal.line("main")));
    }

    /** Installed, it is what a thread of the app that throws ends in, with what was there. */
    @Test public void installedItStandsInFrontOfWhatWasThere() throws Exception {
        Thread.UncaughtExceptionHandler before = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler(platform);
        try {
            CrashJournal.install(log);
            IllegalStateException thrown = new IllegalStateException("unforeseen");
            Thread thread = new Thread(() -> { throw thrown; }, "event-channel");
            thread.start();
            thread.join();

            assertEquals(List.of(
                    "warn: " + CrashJournal.line("event-channel") + " / " + thrown,
                    "platform: event-channel / " + thrown), seen);
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(before);
        }
    }

    /** The journal is put in place by the class of the process, which the manifest names. */
    @Test public void theManifestNamesTheClassThatInstallsIt() throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        // Unit tests run in the directory of the module.
        Element application = (Element) factory.newDocumentBuilder()
                .parse(new File("src/main/AndroidManifest.xml"))
                .getElementsByTagName("application").item(0);

        assertEquals("." + ReceiverApp.class.getSimpleName(),
                application.getAttributeNS(ANDROID, "name"));
        assertSame(android.app.Application.class, ReceiverApp.class.getSuperclass());
    }
}
