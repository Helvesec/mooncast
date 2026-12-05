package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import org.junit.Test;
import tv.mooncast.receiver.airplay.ReceiverLog;

/** The Android registration adapter journals only public DNS-SD status fields. */
public final class ServiceDiscoveryJournalTest {
    @Test public void airPlayRegistrationDoesNotJournalTheInstanceName() {
        registrationKeepsItsNamesPrivate(Announcement.Record.SCREEN, "", false);
    }

    @Test public void raopRegistrationDoesNotJournalItsInstanceNameOrIdentifier() {
        registrationKeepsItsNamesPrivate(Announcement.Record.SOUND, "0200000000AB", false);
    }

    @Test public void renamedRaopRegistrationDoesNotJournalEitherInstanceNameOrIdentifier() {
        registrationKeepsItsNamesPrivate(Announcement.Record.SOUND, "0200000000AB", true);
    }

    private static void registrationKeepsItsNamesPrivate(Announcement.Record record, String id,
            boolean renamed) {
        List<String> lines = new ArrayList<>();
        ReceiverLog log = new ReceiverLog() {
            @Override public void info(String message) { lines.add(message); }
            @Override public void warn(String message, Throwable cause) { lines.add(message); }
        };
        ServiceDiscovery discovery = new ServiceDiscovery(null, null, log, () -> {});
        int port = 7000;
        int attempt = discovery.announcement().begin(port);
        String requested = "synthetic-requested-marker";
        String registered = renamed ? "synthetic-registered-marker" : requested;
        String prefix = id.isEmpty() ? "" : id + "@";
        discovery.onRegistered(attempt, record, port, prefix + requested, prefix + registered);
        String displayedName = record == Announcement.Record.SCREEN
                ? discovery.announcement().screenName() : discovery.announcement().soundName();
        assertTrue("The registered name is still available for display",
                registered.equals(displayedName));
        assertEquals(1, lines.size());
        String line = lines.get(0);
        assertEquals("Private fields in journal: requested name, registered name, identifier",
                List.of(false, false, false), List.of(line.contains(requested),
                        line.contains(registered), !id.isEmpty() && line.contains(id)));
        assertEquals("Announced " + record.serviceType + " on port " + port
                + (renamed ? " (renamed by the system)" : ""), line);
    }

    @Test public void registrationFailureDoesNotJournalPlatformExceptionDetails() throws Exception {
        assertJournalCall("catch (RuntimeException notTaken)",
                "log.warn(\"Could not announce \" + type, null)");
    }

    private static void assertJournalCall(String entryPoint, String allowedCall) throws Exception {
        String source = new String(Files.readAllBytes(Paths.get(
                "src/main/java/tv/mooncast/receiver/ServiceDiscovery.java")),
                StandardCharsets.UTF_8).replaceAll("\\s+", " ");
        Pattern call = Pattern.compile(Pattern.quote(entryPoint) + "[^}]*?"
                + Pattern.quote(allowedCall) + "\\s*;");
        assertTrue("Unexpected registration journal contents", call.matcher(source).find());
    }
}
