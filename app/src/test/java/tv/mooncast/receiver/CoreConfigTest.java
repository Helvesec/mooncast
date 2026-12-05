package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.airplay.ReceiverConfig;
import tv.mooncast.receiver.airplay.DacpDiscovery;
import tv.mooncast.receiver.airplay.ReceiverIdentity;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.protocol.PairedSenders;
import tv.mooncast.receiver.protocol.PairingCodeListener;

/** What the service asks of each receiver core it starts. */
public class CoreConfigTest {
    private static final PairingCodeListener SCREEN = new PairingCodeListener() {
        @Override public void onCodeShown(String code) {}
        @Override public void onCodeHidden() {}
    };
    private static final Runnable SENDER_CAME = () -> { };
    private final ReceiverIdentity identity = ReceiverIdentity.generate();
    private final PairedSenders remembered = PairedSenders.inMemory();

    private ReceiverConfig asked(BenchOptions bench) {
        return CoreConfig.of("MoonCast", identity, 7000, DisplaySize.announcedFor(1920, 1080),
                bench, SCREEN, remembered, SENDER_CAME, DacpDiscovery.NONE, ReceiverLog.NONE);
    }

    @Test public void theSessionDacpDiscoveryReachesTheReceiver() {
        DacpDiscovery discovery = (instance, answer) -> () -> { };
        ReceiverConfig config = CoreConfig.of("MoonCast", identity, 7000,
                DisplaySize.announcedFor(1920, 1080), BenchOptions.NONE, SCREEN,
                remembered, SENDER_CAME, discovery, ReceiverLog.NONE);
        assertSame(discovery, config.dacpDiscovery);
    }

    /**
     * The rule of the app reaches the core: the day {@link AccessRule#CODE_REQUIRED} is
     * turned, every core the app starts requires the code, and announces that it does.
     */
    @Test public void theCoreIsStartedUnderTheRuleOfTheApp() {
        ReceiverConfig ordinary = asked(BenchOptions.NONE);
        assertEquals(AccessRule.CODE_REQUIRED, ordinary.requirePairingCode);
        assertEquals(AccessRule.CODE_REQUIRED ? 0x204L : 0x4L, ordinary.statusFlags());
    }

    @Test public void theCoreIsStartedUnderWhatABenchImposesOfTheCode() {
        ReceiverConfig required = asked(BenchOptions.NONE.withRequiredCode(true));
        assertTrue(required.requirePairingCode);
        assertEquals(0x204L, required.statusFlags());

        ReceiverConfig none = asked(BenchOptions.NONE.withRequiredCode(false));
        assertFalse(none.requirePairingCode);
        assertEquals(0x4L, none.statusFlags());
    }

    /**
     * A bench required the code, the process of the app died, and the system started the
     * receiver again: it ran under the rule of the app, no code, and the journal had the
     * same lines as for any start. A sender let in then had proved nothing of the code.
     */
    @Test public void theJournalSaysAtEveryStartWhatTheCoreRequires() {
        assertEquals(List.of("Access: the code is required of every device not known"
                + " (imposed by a bench)"), journalOf(BenchOptions.NONE.withRequiredCode(true)));
        assertEquals(List.of("Access: no code is required of any device (imposed by a bench)"),
                journalOf(BenchOptions.NONE.withRequiredCode(false)));
        // The receiver the system started again, and the one of every television.
        assertEquals(List.of(AccessRule.CODE_REQUIRED
                ? "Access: the code is required of every device not known (the rule of the app)"
                : "Access: no code is required of any device (the rule of the app)"),
                journalOf(BenchOptions.NONE));
    }

    /**
     * A television, and a receiver the system started again after a bench: no option, the
     * code required, and the journal says that the app decided it. A bench still lets
     * every device in for a trial whose senders do not pair.
     */
    @Test public void aReceiverStartedUnderNoOptionRequiresTheCodeAndSaysWhoDecided() {
        ReceiverConfig ordinary = asked(BenchOptions.NONE);
        assertTrue(ordinary.requirePairingCode);
        assertEquals(0x204L, ordinary.statusFlags());
        assertEquals(List.of("Access: the code is required of every device not known"
                + " (the rule of the app)"), journalOf(BenchOptions.NONE));

        ReceiverConfig open = asked(BenchOptions.NONE.withRequiredCode(false));
        assertFalse(open.requirePairingCode);
        assertEquals(0x4L, open.statusFlags());
    }

    /** What the app announced until 16 November 2026, for a trial that compares. */
    @Test public void aBenchTakesTheTrackOutOfWhatIsAnnounced() {
        assertEquals(0x8004293L, asked(BenchOptions.NONE.withTrackInfo(false))
                .announcedFeatures());
    }

    private List<String> journalOf(BenchOptions bench) {
        List<String> lines = new ArrayList<>();
        CoreConfig.of("MoonCast", identity, 7000, DisplaySize.announcedFor(1920, 1080), bench,
                SCREEN, remembered, SENDER_CAME, DacpDiscovery.NONE, new ReceiverLog() {
                    @Override public void info(String message) { lines.add(message); }
                    @Override public void warn(String message, Throwable cause) {
                        lines.add(message);
                    }
                });
        return lines;
    }

    /** A code required of a sender is shown on the screen, and who entered it is remembered. */
    @Test public void theCoreShowsItsCodesAndRemembersWhoPaired() {
        ReceiverConfig config = asked(BenchOptions.NONE.withRequiredCode(true));
        assertSame(SCREEN, config.pairingCodes);
        assertSame(remembered, config.pairedSenders);
        assertSame(identity, config.identity);
    }

    /** What ends a receiver nobody uses is told of a sender that came and left at once. */
    @Test public void theCoreTellsOfEverySenderThatConnects() {
        assertSame(SENDER_CAME, asked(BenchOptions.NONE).senderConnected);
    }

    @Test public void theCoreOfAnOrdinaryStartIsTheOrdinaryReceiver() {
        ReceiverConfig config = asked(BenchOptions.NONE);
        assertEquals("MoonCast", config.name);
        assertEquals(7000, config.controlPort);
        assertEquals(1920, config.displayWidth);
        assertEquals(1080, config.displayHeight);
        assertEquals(60, config.displayRefreshRate);
        assertEquals(60, config.displayMaxFps);
        assertFalse(config.trustProxyHeader);
        assertTrue(config.mediaPlayback);
        assertTrue(config.trackInfo);
        assertEquals(0x803C293L, config.announcedFeatures());
        assertEquals(0, config.eventPort);
        assertEquals(0, config.videoPort);
    }

    @Test public void theOtherOptionsOfABenchReachTheCore() throws Exception {
        ReceiverConfig config = asked(BenchOptions.parse(7100, "7101,7102,7103,7104,7105",
                true, false, null, false).withTrackInfo(false));
        assertTrue(config.trustProxyHeader);
        assertFalse(config.mediaPlayback);
        assertFalse(config.trackInfo);
        assertEquals(0x8004280L, config.announcedFeatures());
        assertEquals(7101, config.eventPort);
        assertEquals(7102, config.videoPort);
        assertEquals(7103, config.audioDataPort);
        assertEquals(7104, config.audioControlPort);
        assertEquals(7105, config.timingPort);
        // The port is the one the service found free, which a bench only wishes for.
        assertEquals(7000, config.controlPort);
    }
}
