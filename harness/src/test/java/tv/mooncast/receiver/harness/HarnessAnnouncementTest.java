package tv.mooncast.receiver.harness;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.airplay.ReceiverConfig;
import tv.mooncast.receiver.airplay.ReceiverIdentity;
import tv.mooncast.receiver.airplay.ReceiverInfo;
import tv.mooncast.receiver.airplay.ReceiverLog;

public final class HarnessAnnouncementTest {
    private final ReceiverInfo info = new ReceiverInfo(ReceiverConfig
            .builder("fixture-receiver-name", ReceiverIdentity.generate()).build());

    @Test public void airPlayJournalOmitsTheReceiverName() throws Exception {
        assertPrivate(ReceiverInfo.AIRPLAY_SERVICE_TYPE, info.airPlayInstanceName());
    }

    @Test public void raopJournalOmitsTheInstanceName() throws Exception {
        assertPrivate(ReceiverInfo.RAOP_SERVICE_TYPE, info.raopInstanceName());
    }

    private void assertPrivate(String serviceType, String instanceName) throws Exception {
        List<String> lines = new ArrayList<>();
        ReceiverLog log = new ReceiverLog() {
            @Override public void info(String message) { lines.add(message); }
            @Override public void warn(String message, Throwable cause) { lines.add(message); }
        };
        List<List<String>> advertised = new ArrayList<>();
        HarnessMain.announce("dns-sd", info, 7000, log, command -> {
            advertised.add(command);
            return null;
        });
        assertTrue("Discovery still advertises the instance",
                advertised.stream().anyMatch(command -> command.contains(serviceType)
                        && command.contains(instanceName)));
        List<String> entries = lines.stream().filter(line -> line.contains(serviceType)).toList();
        assertFalse("Missing discovery event", entries.isEmpty());
        assertFalse("Discovery journal disclosed the instance",
                entries.stream().anyMatch(line -> line.contains(instanceName)));
    }
}
