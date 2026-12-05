package tv.mooncast.receiver.harness;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.net.Socket;
import java.security.SecureRandom;
import java.util.List;
import java.util.TreeSet;
import org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters;
import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.Timeout;
import tv.mooncast.receiver.protocol.PairedSenders;
import tv.mooncast.receiver.protocol.PairingClock;
import tv.mooncast.receiver.protocol.PairingCodeListener;
import tv.mooncast.receiver.protocol.PinPairingDesk;

/** A sender that pairs by the code on the receiver's screen, from the first request on. */
public final class CodePairingTest {
    @Rule public final Timeout limit = Timeout.seconds(60);

    private final ShownCode screen = new ShownCode();
    private final SteppedClock clock = new SteppedClock();
    private final PairedSenders memory = PairedSenders.inMemory();
    private ReceiverFixture fixture;

    @After public void stop() {
        if (fixture != null) fixture.close();
    }

    private ReceiverFixture receiverThatShowsCodes() throws IOException {
        return new ReceiverFixture(builder -> builder.pairingCodes(screen).pairingClock(clock)
                .pairedSenders(memory));
    }

    @Test public void theCodeOnScreenPairsASenderThatThenMirrors() throws Exception {
        fixture = receiverThatShowsCodes();
        byte[] seed = seed();
        FakeSender sender = fixture.sender(new FakeSender.Options().identity(seed)
                .pairSetup(false));
        sender.connect();
        sender.info();
        assertNull("nothing is shown before a sender asks", screen.code);
        sender.requestCode();
        String code = screen.code;
        assertTrue("four digits: " + code, code != null && code.matches("[0-9]{4}"));
        sender.enterCode(code);
        assertNull("the code left the screen", screen.code);
        assertTrue("the sender is remembered by its key", memory.contains(publicKey(seed)));

        sender.pair();
        sender.setupSession();
        sender.setupScreen();
        sender.setupAudio();
        sender.record();
        sender.startScreen(TestClip.load(), 120, 30);
        assertTrue(sender.screen().awaitFinished(5_000));
        assertTrue(fixture.log(), fixture.sink.await(
                () -> fixture.sink.videoFrameCount() == 30, 5_000));
        assertEquals(1, screen.shown);
        assertEquals(List.of(), clock.sleeps);
    }

    @Test public void aWrongCodeIsRefusedAndTheRightOneStillPairs() throws Exception {
        fixture = receiverThatShowsCodes();
        FakeSender sender = fixture.sender(new FakeSender.Options());
        sender.connect();
        sender.info();
        sender.requestCode();
        String code = screen.code;
        SenderException refused = assertThrows(SenderException.class,
                () -> sender.enterCode(code.equals("0000") ? "0001" : "0000"));
        assertEquals(SenderException.Reason.REFUSED, refused.reason());
        assertTrue(refused.getMessage(), refused.getMessage().contains("answered 470"));
        assertEquals("the answer waited", List.of(1_000L), clock.sleeps);
        assertEquals("the code stays for another try", code, screen.code);
        assertEquals(0, memory.size());
        sender.enterCode(code);
        assertNull(screen.code);
        assertEquals(1, memory.size());
        assertFalse("the log never carries the code: " + fixture.log(),
                fixture.log().contains(code));
    }

    @Test public void theThirdWrongCodeTakesTheCodeAwayAndEachAnswerWaitsLonger()
            throws Exception {
        fixture = receiverThatShowsCodes();
        FakeSender sender = fixture.sender(new FakeSender.Options());
        sender.connect();
        sender.requestCode();
        String code = screen.code;
        String wrong = code.equals("0000") ? "0001" : "0000";
        for (int attempt = 0; attempt < 3; attempt++) {
            assertThrows(SenderException.class, () -> sender.enterCode(wrong));
        }
        assertNull("three tries, and the code is gone", screen.code);
        assertEquals(List.of(1_000L, 2_000L, 4_000L), clock.sleeps);
        assertEquals(0, memory.size());
    }

    @Test public void sixWrongCodesInARowSuspendThePairingByCode() throws Exception {
        fixture = receiverThatShowsCodes();
        FakeSender sender = fixture.sender(new FakeSender.Options());
        sender.connect();
        for (int attempt = 0; attempt < 6; attempt++) {
            if (screen.code == null) sender.requestCode();
            String wrong = screen.code.equals("0000") ? "0001" : "0000";
            assertThrows(SenderException.class, () -> sender.enterCode(wrong));
        }
        assertEquals("two codes were tried three times each", 2, screen.shown);
        assertNull(screen.code);
        SenderException refused = assertThrows(SenderException.class, sender::requestCode);
        assertTrue(refused.getMessage(), refused.getMessage().contains("answered 470"));
        assertEquals("no code is shown while the pairing is suspended", 2, screen.shown);
        assertTrue(fixture.log(), fixture.log().contains("suspended for 15 minutes"));
        // A sender that pairs without a code is served meanwhile as it always was.
        FakeSender plain = fixture.streamingSender(new FakeSender.Options());
        plain.startScreen(TestClip.load(), 120, 10);
        assertTrue(fixture.sink.await(() -> fixture.sink.videoFrameCount() == 10, 5_000));
        // A quarter of an hour later a code is shown again.
        clock.now += PinPairingDesk.FIRST_SUSPENSION_MS;
        sender.requestCode();
        sender.enterCode(screen.code);
        assertEquals(1, memory.size());
    }

    @Test public void aSenderThatPairsWithoutACodeIsServedAsBefore() throws Exception {
        fixture = receiverThatShowsCodes();
        FakeSender sender = fixture.streamingSender(new FakeSender.Options());
        sender.startScreen(TestClip.load(), 120, 30);
        assertTrue(fixture.sink.await(() -> fixture.sink.videoFrameCount() == 30, 5_000));
        assertEquals("no code was shown", 0, screen.shown);
        assertEquals(0, memory.size());
        assertEquals("the receiver announces what it always did", 4L,
                sender.info().get("statusFlags"));
    }

    @Test public void aReceiverWhoseHostShowsNoCodeDoesNotServeTheRequest() throws Exception {
        fixture = new ReceiverFixture();
        FakeSender sender = fixture.sender(new FakeSender.Options());
        sender.connect();
        SenderException refused = assertThrows(SenderException.class, sender::requestCode);
        assertTrue(refused.getMessage(), refused.getMessage().contains("answered 501"));
    }

    @Test public void aRequestThatCannotBeReadIsRefusedWithoutCountingAsAGuess()
            throws Exception {
        fixture = receiverThatShowsCodes();
        FakeSender sender = fixture.sender(new FakeSender.Options());
        sender.connect();
        sender.requestCode();
        String code = screen.code;
        try (RtspClient raw = new RtspClient(new Socket(fixture.host(), fixture.receiver.port()),
                "test")) {
            assertEquals(400, raw.exchange("POST", "/pair-setup-pin",
                    "application/x-apple-binary-plist", new byte[] {1, 2, 3}).status());
        }
        assertEquals(List.of(), clock.sleeps);
        sender.enterCode(code);
        assertEquals(1, memory.size());
    }

    @Test public void requestsThatTryNoCodeDoNotKeepAnHonestSenderWaiting() throws Exception {
        fixture = receiverThatShowsCodes();
        java.util.Map<String, Object> stray = new java.util.LinkedHashMap<>();
        stray.put("pk", new byte[] {10});
        stray.put("proof", new byte[20]);
        try (RtspClient raw = new RtspClient(new Socket(fixture.host(), fixture.receiver.port()),
                "test")) {
            for (int i = 0; i < 8; i++) {
                assertEquals(470, raw.exchange("POST", "/pair-setup-pin",
                        "application/x-apple-binary-plist",
                        tv.mooncast.receiver.protocol.BplistCodec.write(stray)).status());
            }
        }
        assertEquals("a second each, and no more as they go on",
                java.util.Collections.nCopies(8, 1_000L), clock.sleeps);
        assertEquals("nothing was shown", 0, screen.shown);
        FakeSender sender = fixture.sender(new FakeSender.Options());
        sender.connect();
        sender.requestCode();
        sender.enterCode(screen.code);
        assertEquals(1, memory.size());
        assertEquals("the honest sender waited for nothing", 8, clock.sleeps.size());
    }

    @Test public void aSenderWhoseCodeIsOnScreenIsNotTakenForOneThatLeft() throws Exception {
        fixture = new ReceiverFixture(builder -> builder.pairingCodes(screen)
                .pairedSenders(memory).idleLimitMs(300));
        FakeSender sender = fixture.sender(new FakeSender.Options());
        sender.connect();
        sender.requestCode();
        String code = screen.code;
        // The user reads the code and types it: three idle limits pass without a request.
        Thread.sleep(900);
        assertEquals(code, screen.code);
        sender.enterCode(code);
        assertEquals(1, memory.size());
        // The code is proved: a sender that then says nothing is closed as any other.
        assertTrue(sender.awaitClosedByReceiver(5_000));
    }

    @Test public void aSenderThatClosesItsConnectionWhileItsUserTypesStillPairs()
            throws Exception {
        fixture = receiverThatShowsCodes();
        FakeSender first = fixture.sender(new FakeSender.Options());
        first.connect();
        first.requestCode();
        String code = screen.code;
        first.close();
        assertEquals("its connection is released", new TreeSet<>(),
                ReceiverFixture.awaitOnlyThreads(5_000, "airplay-accept",
                        "airplay-pairing-code"));
        // The user takes twelve seconds to type the code; the sender then connects again.
        clock.now += 12_000;
        FakeSender second = fixture.sender(new FakeSender.Options());
        second.connect();
        second.enterCode(code);
        assertEquals("the code that was read is the one that pairs", 1, screen.shown);
        assertEquals(1, memory.size());
        assertNull(screen.code);
        assertTrue(fixture.log(), fixture.log().contains(
                "the connection that used the code closed"));
        assertEquals(List.of(), clock.sleeps);
    }

    @Test public void aCodeNobodyComesBackForLeavesWithItsLifetime() throws Exception {
        fixture = receiverThatShowsCodes();
        FakeSender first = fixture.sender(new FakeSender.Options());
        first.connect();
        first.requestCode();
        String code = screen.code;
        first.close();
        clock.now += PinPairingDesk.CODE_LIFETIME_MS;
        // Whoever asks next finds no code on screen, and is shown a new one.
        FakeSender second = fixture.sender(new FakeSender.Options());
        second.connect();
        try {
            second.enterCode(code);
        } catch (SenderException refused) {
            // The new code is another one, 9999 times in 10000.
        }
        assertEquals("a second code was shown", 2, screen.shown);
        assertTrue(screen.hidden >= 1);
    }

    /**
     * A receiver with as many connections as it keeps closes, for a newcomer, the one that
     * asked nothing for the longest among those that hold nothing. The sender whose user
     * types a code is silent meanwhile, and was that one.
     */
    @Test public void aCrowdedReceiverKeepsTheConnectionWhoseCodeIsOnScreen() throws Exception {
        fixture = receiverThatShowsCodes();
        FakeSender sender = fixture.sender(new FakeSender.Options());
        sender.connect();
        sender.requestCode();
        String code = screen.code;
        List<Socket> idle = new java.util.ArrayList<>();
        try {
            // Three times what the receiver keeps: each newcomer has it close an older one.
            for (int i = 0; i < 192; i++) {
                idle.add(new Socket(fixture.host(), fixture.receiver.port()));
            }
            idle.get(0).setSoTimeout(20_000);
            assertEquals("the oldest connection that holds nothing went for a newcomer", -1,
                    idle.get(0).getInputStream().read());
            assertTrue(fixture.log(), fixture.log().contains("Too many control connections"));
            sender.enterCode(code);
            assertEquals("on the connection that asked for it", 1, screen.shown);
            assertEquals(1, memory.size());
        } finally {
            for (Socket socket : idle) socket.close();
        }
    }

    @Test public void aReceiverThatClosesTakesItsCodeAway() throws Exception {
        fixture = receiverThatShowsCodes();
        FakeSender sender = fixture.sender(new FakeSender.Options());
        sender.connect();
        sender.requestCode();
        assertNotNull(screen.code);
        fixture.receiver.close();
        assertNull(screen.code);
        assertEquals("threads left after the receiver", new TreeSet<>(),
                ReceiverFixture.awaitOnlyThreads(5_000));
    }

    static byte[] seed() {
        byte[] seed = new byte[32];
        new SecureRandom().nextBytes(seed);
        return seed;
    }

    static byte[] publicKey(byte[] seed) {
        return new Ed25519PrivateKeyParameters(seed, 0).generatePublicKey().getEncoded();
    }

    /** The screen of the host: remembers the code on it. */
    static final class ShownCode implements PairingCodeListener {
        volatile String code;
        volatile int shown;
        volatile int hidden;

        @Override public void onCodeShown(String shownCode) {
            code = shownCode;
            shown++;
        }

        @Override public void onCodeHidden() {
            code = null;
            hidden++;
        }
    }

    /** A clock that moves only when it is slept on, and writes the sleeps down. */
    static final class SteppedClock implements PairingClock {
        volatile long now = 1_000_000;
        final List<Long> sleeps = new java.util.concurrent.CopyOnWriteArrayList<>();

        @Override public long nowMs() { return now; }

        @Override public synchronized void sleep(long millis) {
            sleeps.add(millis);
            now += millis;
        }
    }
}
