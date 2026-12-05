package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import tv.mooncast.receiver.Announcement.Record;
import tv.mooncast.receiver.Readiness.Phase;
import tv.mooncast.receiver.airplay.ReceiverConfig;
import tv.mooncast.receiver.airplay.DacpDiscovery;
import tv.mooncast.receiver.airplay.ReceiverIdentity;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.protocol.PairedSenders;
import tv.mooncast.receiver.protocol.PairingCodeListener;

public class ReadinessTest {
    private final Announcement announcement = new Announcement();

    @Test public void aCoreThatDoesNotListenYetIsStarting() {
        Readiness status = Readiness.of("MoonCast", 0, 7000, null, announcement, true, false, null);
        assertEquals(Phase.STARTING, status.phase);
        assertEquals("MoonCast", status.name);
        assertEquals(0, status.port);
    }

    /**
     * The home screen says that a code will come when the core that listens requires one
     * of every device it does not know, and says nothing of a code otherwise.
     */
    @Test public void theCodeIsToldOnlyWhenTheCoreThatListensRequiresIt() {
        announced("MoonCast", "A1B2C3D4E5F6@MoonCast");
        Readiness ready = Readiness.of("MoonCast", 7000, 7000, null, announcement,
                true, false, null);
        assertFalse(ready.codeRequired);
        assertFalse(ready.requiringCode(false).codeRequired);

        Readiness required = ready.requiringCode(true);
        assertTrue(required.codeRequired);
        assertEquals(Phase.READY, required.phase);
        assertTrue(required.announced);
        assertEquals("MoonCast", required.name);
        assertEquals(7000, required.port);
        assertFalse(required.requiringCode(false).codeRequired);

        // In a session too: the next device that comes is asked for it all the same.
        assertTrue(Readiness.of("MoonCast", 7000, 7000, null, announcement, true, true, "Mac")
                .requiringCode(true).codeRequired);
        // Nothing is required of anybody by a core that does not listen.
        assertFalse(Readiness.of("MoonCast", 0, 7000, null, announcement, true, false, null)
                .requiringCode(true).codeRequired);
        assertFalse(Readiness.of("MoonCast", 0, 7000, "No port is left", announcement,
                true, false, null).requiringCode(true).codeRequired);
    }

    /**
     * The service hands over the options it runs under, whole: what the home screen says of
     * the code is what the core was started to require, the rule of the app unless a bench
     * imposes the code or none.
     */
    @Test public void theHomeScreenTellsTheCodeOfTheOptionsTheReceiverRunsUnder()
            throws Exception {
        announced("MoonCast", "A1B2C3D4E5F6@MoonCast");
        assertEquals(AccessRule.CODE_REQUIRED, listening(BenchOptions.NONE).codeRequired);
        assertTrue(listening(BenchOptions.NONE.withRequiredCode(true)).codeRequired);
        assertFalse(listening(BenchOptions.NONE.withRequiredCode(false)).codeRequired);

        // The screen says what the core was asked for, whatever that is.
        for (Boolean imposed : new Boolean[] {null, true, false}) {
            BenchOptions bench = BenchOptions.NONE.withRequiredCode(imposed);
            ReceiverConfig core = CoreConfig.of("MoonCast", ReceiverIdentity.generate(), 7000,
                    DisplaySize.announcedFor(1920, 1080), bench, new PairingCodeListener() {
                        @Override public void onCodeShown(String code) {}
                        @Override public void onCodeHidden() {}
                    }, PairedSenders.inMemory(), () -> { }, DacpDiscovery.NONE, ReceiverLog.NONE);
            assertEquals(String.valueOf(imposed), core.requirePairingCode,
                    listening(bench).codeRequired);
        }

        // The rest is told as without options: the port a bench wants is the one wanted.
        BenchOptions bench = BenchOptions.parse(7100, null, false, true, null, false)
                .withRequiredCode(true);
        Readiness elsewhere = Readiness.under(bench, "MoonCast", 7000, null, announcement,
                true, true, "Mac");
        assertEquals(Phase.SESSION, elsewhere.phase);
        assertEquals("Mac", elsewhere.sender);
        assertEquals(7100, elsewhere.wantedPort);
        assertTrue(elsewhere.onAnotherPort());
        assertTrue(elsewhere.codeRequired);
        // A core that does not listen requires nothing of anybody, whatever it will be asked.
        assertFalse(Readiness.under(bench, "MoonCast", 0, null, announcement, true, false,
                null).codeRequired);
    }

    private Readiness listening(BenchOptions bench) {
        return Readiness.under(bench, "MoonCast", 7000, null, announcement, true, false, null);
    }

    @Test public void aStartThatFailedSaysWhy() {
        Readiness status = Readiness.of("MoonCast", 0, 7000, "No port is left", announcement,
                true, false, null);
        assertEquals(Phase.START_FAILED, status.phase);
        assertEquals("No port is left", status.startFailure);
    }

    @Test public void aCoreThatListensIsNotReadyBeforeTheSystemAnswered() {
        announcement.begin(7000);
        Readiness status = Readiness.of("MoonCast", 7000, 7000, null, announcement,
                true, false, null);
        assertEquals(Phase.ANNOUNCING, status.phase);

        // One record is not an answer for both.
        Announcement half = new Announcement();
        half.onRegistered(half.begin(7000), Record.SCREEN, "MoonCast");
        assertEquals(Phase.ANNOUNCING,
                Readiness.of("MoonCast", 7000, 7000, null, half, true, false, null).phase);
    }

    @Test public void aCoreThatListensWithoutAnyAnnouncementIsNotReadyEither() {
        Readiness status = Readiness.of("MoonCast", 7000, 7000, null, announcement,
                true, false, null);
        assertEquals(Phase.ANNOUNCING, status.phase);
    }

    @Test public void readyIsBothRecordsAnnounced() {
        announced("MoonCast", "A1B2C3D4E5F6@MoonCast");
        Readiness status = Readiness.of("MoonCast", 7000, 7000, null, announcement,
                true, false, null);
        assertEquals(Phase.READY, status.phase);
        assertEquals("MoonCast", status.name);
        assertNull(status.soundName);
        assertEquals(7000, status.port);
        assertFalse(status.onAnotherPort());
    }

    @Test public void theNameIsTheOneTheSystemGaveNotTheOneAskedFor() {
        announced("MoonCast (2)", "A1B2C3D4E5F6@MoonCast (2)");
        Readiness status = Readiness.of("MoonCast", 7000, 7000, null, announcement,
                true, false, null);
        assertEquals("MoonCast (2)", status.name);
        assertNull(status.soundName);
    }

    @Test public void aSoundNameThatDiffersIsToldBesideTheOther() {
        announced("MoonCast", "A1B2C3D4E5F6@MoonCast (2)");
        Readiness status = Readiness.of("MoonCast", 7000, 7000, null, announcement,
                true, false, null);
        assertEquals("MoonCast", status.name);
        assertEquals("MoonCast (2)", status.soundName);
    }

    @Test public void aRefusedAnnouncementIsNotReadyAndSaysWhichRecordAndWhy() {
        int attempt = announcement.begin(7000);
        announcement.onRegistered(attempt, Record.SCREEN, "MoonCast");
        announcement.onRefused(attempt, Record.SOUND, 3);
        Readiness status = Readiness.of("MoonCast", 7000, 7000, null, announcement,
                true, false, null);
        assertEquals(Phase.NOT_ANNOUNCED, status.phase);
        assertEquals(Record.SOUND, status.refusedRecord);
        assertEquals(3, status.refusalCode);
    }

    @Test public void aRefusalTriedAgainWithSuccessIsReady() {
        announcement.onRefused(announcement.begin(7000), Record.SCREEN, 0);
        announced("MoonCast", "A1B2C3D4E5F6@MoonCast");
        Readiness status = Readiness.of("MoonCast", 7000, 7000, null, announcement,
                true, false, null);
        assertEquals(Phase.READY, status.phase);
        assertNull(status.refusedRecord);
    }

    @Test public void thePortListenedOnIsToldAndThatItIsNotTheOneWanted() {
        announced("MoonCast", "A1B2C3D4E5F6@MoonCast");
        Readiness status = Readiness.of("MoonCast", 41234, 7000, null, announcement,
                true, false, null);
        assertEquals(41234, status.port);
        assertEquals(7000, status.wantedPort);
        assertTrue(status.onAnotherPort());
    }

    @Test public void aSessionIsToldWhateverTheAnnouncementIsAt() {
        announcement.onRefused(announcement.begin(7000), Record.SCREEN, 0);
        Readiness status = Readiness.of("MoonCast", 7000, 7000, null, announcement,
                true, true, "iPhone");
        assertEquals(Phase.SESSION, status.phase);
        assertEquals("iPhone", status.sender);
        assertNull(status.refusedRecord);
    }

    @Test public void aSessionUnderARefusedAnnouncementIsNotToldAsAnnounced() {
        announcement.onRefused(announcement.begin(7000), Record.SCREEN, 0);
        Readiness status = Readiness.of("MoonCast", 7000, 7000, null, announcement,
                true, true, "iPhone");
        assertEquals(Phase.SESSION, status.phase);
        assertFalse(status.announced);
    }

    @Test public void aSessionUnderAnAnnouncementAskedForAgainIsNotToldAsAnnounced() {
        // As after a change of network during a session: asked for, not answered yet.
        announced("MoonCast", "A1B2C3D4E5F6@MoonCast");
        announcement.begin(7000);
        Readiness status = Readiness.of("MoonCast", 7000, 7000, null, announcement,
                true, true, "iPhone");
        assertEquals(Phase.SESSION, status.phase);
        assertFalse(status.announced);
    }

    @Test public void aSessionWithoutANetworkIsNotToldAsAnnounced() {
        announced("MoonCast", "A1B2C3D4E5F6@MoonCast");
        Readiness status = Readiness.of("MoonCast", 7000, 7000, null, announcement,
                false, true, "iPhone");
        assertEquals(Phase.SESSION, status.phase);
        assertFalse(status.announced);
    }

    @Test public void aSessionUnderBothRecordsAnnouncedIsToldAsAnnouncedUnderTheirName() {
        announced("MoonCast (2)", "A1B2C3D4E5F6@MoonCast (2)");
        Readiness status = Readiness.of("MoonCast", 7000, 7000, null, announcement,
                true, true, "iPhone");
        assertEquals(Phase.SESSION, status.phase);
        assertTrue(status.announced);
        assertEquals("MoonCast (2)", status.name);
    }

    @Test public void onlyAReadyReceiverIsAnnouncedOutsideASession() {
        assertFalse(Readiness.of("MoonCast", 0, 7000, null, announcement,
                true, false, null).announced);
        announcement.begin(7000);
        assertFalse(Readiness.of("MoonCast", 7000, 7000, null, announcement,
                true, false, null).announced);
        announced("MoonCast", "A1B2C3D4E5F6@MoonCast");
        Readiness ready = Readiness.of("MoonCast", 7000, 7000, null, announcement,
                true, false, null);
        assertEquals(Phase.READY, ready.phase);
        assertTrue(ready.announced);
        assertFalse(Readiness.of("MoonCast", 7000, 7000, null, announcement,
                false, false, null).announced);
    }

    @Test public void aSessionOfACoreThatNoLongerListensIsOver() {
        Readiness status = Readiness.of("MoonCast", 0, 7000, null, announcement,
                true, true, "iPhone");
        assertEquals(Phase.STARTING, status.phase);
        assertNull(status.sender);
    }

    @Test public void aReceiverAnnouncedOnANetworkThatIsGoneIsNotReady() {
        announced("MoonCast", "A1B2C3D4E5F6@MoonCast");
        Readiness status = Readiness.of("MoonCast", 7000, 7000, null, announcement, false,
                false, null);
        assertEquals(Phase.NO_NETWORK, status.phase);
        assertEquals(7000, status.port);
        assertNull(status.refusedRecord);
    }

    @Test public void withoutANetworkARefusalIsNotWhatIsWrong() {
        announcement.onRefused(announcement.begin(7000), Record.SCREEN, 3);
        Readiness status = Readiness.of("MoonCast", 7000, 7000, null, announcement, false,
                false, null);
        assertEquals(Phase.NO_NETWORK, status.phase);
        assertNull(status.refusedRecord);
    }

    @Test public void aStartThatFailedIsToldEvenWithoutANetwork() {
        Readiness status = Readiness.of("MoonCast", 0, 7000, "No port is left", announcement,
                false, false, null);
        assertEquals(Phase.START_FAILED, status.phase);
    }

    private void announced(String screen, String sound) {
        int attempt = announcement.begin(7000);
        announcement.onRegistered(attempt, Record.SCREEN, screen);
        announcement.onRegistered(attempt, Record.SOUND, sound);
    }
}
