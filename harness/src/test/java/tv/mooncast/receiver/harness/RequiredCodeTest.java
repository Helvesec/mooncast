package tv.mooncast.receiver.harness;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.IOException;
import java.net.InetAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.rules.Timeout;
import tv.mooncast.receiver.airplay.AirPlayReceiver;
import tv.mooncast.receiver.airplay.PlaybackStatus;
import tv.mooncast.receiver.airplay.ReceiverConfig;
import tv.mooncast.receiver.airplay.ReceiverIdentity;
import tv.mooncast.receiver.airplay.SenderResource;
import tv.mooncast.receiver.airplay.SessionInfo;
import tv.mooncast.receiver.protocol.PairedSenders;

/**
 * A receiver that requires a code of every new sender, the option that is off by default:
 * who has paired comes back without a code, who has not is refused until it pairs, and a
 * memory lost at either end only costs a new code.
 */
public final class RequiredCodeTest {
    @Rule public final Timeout limit = Timeout.seconds(60);
    @Rule public final TemporaryFolder folder = new TemporaryFolder();

    private final CodePairingTest.ShownCode screen = new CodePairingTest.ShownCode();
    private final CodePairingTest.SteppedClock clock = new CodePairingTest.SteppedClock();
    private ReceiverFixture fixture;
    private AirPlayReceiver receiver;
    private FakeSender lastSender;

    @After public void stop() {
        if (lastSender != null) lastSender.close();
        if (fixture != null) fixture.close();
        if (receiver != null) receiver.close();
    }

    private ReceiverFixture receiverThatRequiresACode(PairedSenders memory) throws IOException {
        return new ReceiverFixture(builder -> builder.pairingCodes(screen).pairingClock(clock)
                .pairedSenders(memory).requirePairingCode(true));
    }

    @Test public void aSenderThatNeverPairedIsRefusedWhateverItAsks() throws Exception {
        fixture = receiverThatRequiresACode(PairedSenders.inMemory());
        FakeSender withSetup = fixture.sender(new FakeSender.Options());
        withSetup.connect();
        assertEquals("the receiver says a code is required", 0x204L,
                withSetup.info().get("statusFlags"));
        assertRefused(withSetup::pair);
        FakeSender verifyOnly = fixture.sender(new FakeSender.Options().pairSetup(false));
        verifyOnly.connect();
        assertRefused(verifyOnly::pair);
        FakeSender unpaired = fixture.sender(new FakeSender.Options());
        unpaired.connect();
        assertRefused(unpaired::setupSession);
        assertRefused(unpaired::feedback);
        try (RtspClient raw = new RtspClient(new Socket(fixture.host(), fixture.receiver.port()),
                "test")) {
            assertEquals(470, raw.exchange("POST", "/fp-setup", "application/octet-stream",
                    new byte[16]).status());
            assertEquals(470, raw.exchange("GET", "/server-info", null, null).status());
            assertEquals(200, raw.exchange("OPTIONS", "*", null, null).status());
        }
        assertEquals("no session opened", 0, fixture.sink.events().size());
        assertEquals("and no code was shown to who did not ask", 0, screen.shown);
    }

    @Test public void aSenderPairsOnceByCodeThenComesBackWithoutOne() throws Exception {
        PairedSenders memory = PairedSenders.inMemory();
        fixture = receiverThatRequiresACode(memory);
        byte[] seed = CodePairingTest.seed();
        FakeSender first = fixture.sender(new FakeSender.Options().identity(seed)
                .pairSetup(false));
        first.connect();
        first.info();
        assertRefused(first::pair);
        first.requestCode();
        first.enterCode(screen.code);
        mirror(first);
        assertTrue(first.teardownSession(5_000));

        // Another day: the same sender, a new connection, and no code.
        FakeSender again = fixture.sender(new FakeSender.Options().identity(seed)
                .pairSetup(false));
        again.connect();
        again.info();
        mirror(again);
        assertEquals("one code in all", 1, screen.shown);
        assertNull(screen.code);
        assertEquals(1, memory.size());
    }

    /**
     * The receiver ends the session from its side, the sound and the video over it, as when its
     * viewer leaves the app: the sender that paired comes back and is served, without a code.
     */
    @Test public void aSenderWhoseSessionTheReceiverEndedComesBackWithoutACode()
            throws Exception {
        PairedSenders memory = PairedSenders.inMemory();
        fixture = new ReceiverFixture(builder -> builder.mediaPlayback(true)
                .pairingCodes(screen).pairingClock(clock)
                .pairedSenders(memory).requirePairingCode(true), true);
        fixture.sink.keepSessionsUnder(true);
        byte[] seed = CodePairingTest.seed();
        FakeSender phone = phone(seed);
        phone.requestCode();
        phone.enterCode(screen.code);
        PlaybackSender video = playsSoundThenVideo(phone, 1);

        SessionInfo ended = fixture.sink.sessions().get(0);
        fixture.receiver.stopPlayback(ended);
        fixture.receiver.closeSession(ended);

        assertNotNull(fixture.log(), video.awaitEvent(PlaybackTest.state("stopped"), 5_000));
        assertTrue(fixture.log(), fixture.sink.awaitEvent("closed Phone", 5_000));
        assertTrue(fixture.log(), phone.awaitClosedByReceiver(5_000));
        assertTrue(ended.over());

        playsSoundThenVideo(phone(seed), 2);
        assertEquals(2, fixture.sink.sessions().size());
        assertFalse(fixture.log(), fixture.sink.sessions().get(1).over());
        assertEquals("one code in all", 1, screen.shown);
        assertNull(screen.code);
        assertEquals(1, memory.size());
        assertFalse(fixture.log(),
                fixture.log().contains("Refused to a sender that has not paired by code"));
    }

    private FakeSender phone(byte[] seed) throws Exception {
        FakeSender phone = fixture.sender(new FakeSender.Options().name("Phone")
                .device("02:00:00:00:0A:01").identity(seed).pairSetup(false));
        phone.connect();
        phone.info();
        return phone;
    }

    /** Its sound is heard, then the video it hands over plays over it, the {@code th} in all. */
    private PlaybackSender playsSoundThenVideo(FakeSender phone, int th) throws Exception {
        phone.pair();
        phone.setupSession();
        phone.setupAudio();
        phone.record();
        assertTrue(fixture.log(), fixture.sink.await(
                () -> fixture.sink.sessions().size() == th, 5_000));
        PlaybackSender video = phone.playback();
        video.openEvents();
        video.handOverAsIphone("http://media.example/clip/master.m3u8", 0, 55.0, "streaming",
                false);
        assertTrue(fixture.log(), fixture.sink.await(
                () -> fixture.playback.requests().size() == th, 5_000));
        fixture.playback.report(PlaybackStatus.PLAYING);
        assertNotNull(fixture.log(), video.awaitEvent(PlaybackTest.state("playing"), 5_000));
        return video;
    }

    @Test public void aSenderThatLostItsKeyPairsAgainByCode() throws Exception {
        PairedSenders memory = PairedSenders.inMemory();
        fixture = receiverThatRequiresACode(memory);
        FakeSender before = fixture.sender(new FakeSender.Options().pairSetup(false));
        before.connect();
        before.requestCode();
        before.enterCode(screen.code);
        before.close();
        // The same device after it was reset: it knows nothing, and has a new key.
        FakeSender after = fixture.sender(new FakeSender.Options().pairSetup(false));
        after.connect();
        after.info();
        assertRefused(after::pair);
        after.requestCode();
        after.enterCode(screen.code);
        mirror(after);
        assertEquals(2, screen.shown);
        assertEquals("the old key stays until it is the oldest", 2, memory.size());
    }

    @Test public void aReceiverThatLostItsMemoryAsksAKnownSenderForACodeAgain()
            throws Exception {
        File state = folder.newFolder();
        byte[] seed = CodePairingTest.seed();
        receiver = start(state);
        lastSender = sender(seed);
        lastSender.requestCode();
        lastSender.enterCode(screen.code);
        lastSender.pair();
        lastSender.close();
        receiver.close();

        // The memory is on disk: the receiver that starts again knows the sender.
        receiver = start(state);
        lastSender = sender(seed);
        lastSender.pair();
        lastSender.close();
        receiver.close();
        assertEquals(1, screen.shown);

        // The file is lost; the identity of the receiver is not.
        Files.delete(new File(state, "paired-senders.txt").toPath());
        receiver = start(state);
        lastSender = sender(seed);
        assertRefused(lastSender::pair);
        lastSender.requestCode();
        lastSender.enterCode(screen.code);
        lastSender.pair();
        assertEquals(2, screen.shown);
        assertEquals(1, PairedSenders.inDirectory(state).size());
    }

    @Test public void theRightCodeFromAnotherSenderDoesNotPairTheOneRefused() throws Exception {
        PairedSenders memory = PairedSenders.inMemory();
        fixture = receiverThatRequiresACode(memory);
        FakeSender paired = fixture.sender(new FakeSender.Options().pairSetup(false));
        paired.connect();
        paired.requestCode();
        paired.enterCode(screen.code);
        FakeSender other = fixture.sender(new FakeSender.Options().pairSetup(false));
        other.connect();
        other.info();
        assertRefused(other::pair);
        assertRefused(other::setupSession);
        assertFalse(fixture.log(), fixture.sink.events().contains("opened Fake Sender"));
    }

    /**
     * The key a sender is known by travels in clear in every pair-verify: whoever listened
     * once has it. Claiming it opens nothing without the private key that signs for it.
     */
    @Test public void aSenderThatClaimsAPairedKeyWithoutHoldingItIsRefused() throws Exception {
        PairedSenders memory = PairedSenders.inMemory();
        fixture = receiverThatRequiresACode(memory);
        byte[] seed = CodePairingTest.seed();
        FakeSender owner = fixture.sender(new FakeSender.Options().identity(seed)
                .pairSetup(false));
        owner.connect();
        byte[] receiverKey = (byte[]) owner.info().get("pk");
        owner.requestCode();
        owner.enterCode(screen.code);
        owner.close();

        // The first message names the paired key; the second is signed by another.
        SenderPairing thief = new SenderPairing(new java.security.SecureRandom());
        byte[] claim = thief.beginVerify();
        System.arraycopy(CodePairingTest.publicKey(seed), 0, claim, 36, 32);
        try (RtspClient raw = new RtspClient(new Socket(fixture.host(), fixture.receiver.port()),
                "test")) {
            RtspReply challenge = raw.exchange("POST", "/pair-verify",
                    "application/octet-stream", claim);
            assertEquals("the key is one that paired: its challenge is answered", 200,
                    challenge.status());
            assertEquals("the signature is not that key's", 400, raw.exchange("POST",
                    "/pair-verify", "application/octet-stream",
                    thief.completeVerify(challenge.body(), receiverKey)).status());
            assertEquals(470, raw.exchange("POST", "/fp-setup", "application/octet-stream",
                    new byte[16]).status());
            assertEquals(470, raw.exchange("SETUP", "rtsp://192.0.2.1/1",
                    "application/x-apple-binary-plist", tv.mooncast.receiver.protocol.BplistCodec
                            .write(new java.util.LinkedHashMap<String, Object>())).status());
            // Nor does the claim alone, without its second message.
            assertEquals(200, raw.exchange("POST", "/pair-verify", "application/octet-stream",
                    claim).status());
            assertEquals(470, raw.exchange("SETUP", "rtsp://192.0.2.1/1",
                    "application/x-apple-binary-plist", tv.mooncast.receiver.protocol.BplistCodec
                            .write(new java.util.LinkedHashMap<String, Object>())).status());
        }
        assertEquals("no session opened", 0, fixture.sink.events().size());
        assertEquals(1, memory.size());

        // The sender that holds the key comes back as before.
        FakeSender again = fixture.sender(new FakeSender.Options().identity(seed)
                .pairSetup(false));
        again.connect();
        again.info();
        mirror(again);
        assertEquals("one code in all", 1, screen.shown);
    }

    private AirPlayReceiver start(File state) throws IOException {
        AirPlayReceiver started = new AirPlayReceiver(ReceiverConfig
                .builder("Fixture", ReceiverIdentity.loadOrCreate(state))
                .bindAddress(InetAddress.getLoopbackAddress()).controlPort(0)
                .pairingCodes(screen).pairingClock(clock)
                .pairedSenders(PairedSenders.inDirectory(state))
                .requirePairingCode(true).build(), new CollectingSink());
        started.start();
        return started;
    }

    /**
     * An iPhone that paired by the code hands a video over on connections of its own, each
     * of which makes itself known first: served, where one that never paired is refused.
     */
    @Test public void aSenderThatPairedHandsAVideoOverOnConnectionsOfItsOwn() throws Exception {
        fixture = new ReceiverFixture(builder -> builder.mediaPlayback(true)
                .pairingCodes(screen).pairingClock(clock)
                .pairedSenders(PairedSenders.inMemory()).requirePairingCode(true), true);
        FakeSender phone = fixture.sender(new FakeSender.Options()
                .identity(CodePairingTest.seed()).pairSetup(false));
        phone.connect();
        phone.requestCode();
        phone.enterCode(screen.code);

        PlaybackSender video = phone.playback();
        video.openEvents();
        video.play("http://192.0.2.10:8642/clip.mp4", 0, 0);
        assertTrue(fixture.log(), fixture.sink.await(
                () -> fixture.playback.requests().size() == 1, 5_000));
        assertFalse(fixture.log(),
                fixture.log().contains("Refused to a sender that has not paired by code"));

        FakeSender stranger = fixture.sender(new FakeSender.Options());
        assertRefused(() -> stranger.playback().openEvents());
        assertRefused(() -> stranger.playback().play("http://192.0.2.10:8642/other.mp4", 0, 0));
        assertEquals(1, fixture.playback.requests().size());
    }

    /**
     * The receiver reads the playlists of that video through its sender, which gives each
     * on a connection of its own, as it may: each makes itself known before it gives.
     */
    @Test public void aSenderThatPairedGivesAResourceOnAConnectionOfItsOwn() throws Exception {
        fixture = new ReceiverFixture(builder -> builder.mediaPlayback(true)
                .pairingCodes(screen).pairingClock(clock)
                .pairedSenders(PairedSenders.inMemory()).requirePairingCode(true), true);
        fixture.playback.playThroughSender();
        FakeSender phone = fixture.sender(new FakeSender.Options()
                .identity(CodePairingTest.seed()).pairSetup(false));
        phone.connect();
        phone.requestCode();
        phone.enterCode(screen.code);
        PlaybackSender video = phone.playback();
        video.openEvents();
        video.giveResourcesOnNewConnections(true);
        byte[] playlist = "#EXTM3U\n".getBytes(StandardCharsets.UTF_8);
        video.answerResources(address -> PlaybackSender.Resource.given(playlist));
        String master = "mlhls://localhost/a1/master.m3u8";
        video.play(master, 0, 0);

        SenderResource given = fixture.playback.sender(0).fetch(master, 10_000);

        assertEquals(fixture.log(), 200, given.status);
        assertArrayEquals(playlist, given.data);
        assertFalse(fixture.log(),
                fixture.log().contains("Refused to a sender that has not paired by code"));
    }

    private FakeSender sender(byte[] seed) throws IOException {
        FakeSender sender = new FakeSender(InetAddress.getLoopbackAddress().getHostAddress(),
                receiver.port(), new FakeSender.Options().identity(seed).pairSetup(false));
        sender.connect();
        sender.info();
        return sender;
    }

    private void mirror(FakeSender sender) throws Exception {
        int before = fixture.sink.videoFrameCount();
        sender.pair();
        sender.setupSession();
        sender.setupScreen();
        sender.record();
        sender.startScreen(TestClip.load(), 120, 20);
        assertTrue(sender.screen().awaitFinished(5_000));
        assertTrue(fixture.log(), fixture.sink.await(
                () -> fixture.sink.videoFrameCount() == before + 20, 5_000));
    }

    private interface Step {
        void run() throws IOException;
    }

    private static void assertRefused(Step step) {
        SenderException refused = assertThrows(SenderException.class, step::run);
        assertEquals(SenderException.Reason.REFUSED, refused.reason());
        assertTrue(refused.getMessage(), refused.getMessage().contains("answered 470"));
    }
}
