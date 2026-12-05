package tv.mooncast.receiver.protocol;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.math.BigInteger;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters;
import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.Timeout;

public final class PinPairingDeskTest {
    @Rule public final Timeout limit = Timeout.seconds(30);

    private static final Srp6a.Group GROUP = Srp6a.Group.RFC5054_2048;

    private final SecureRandom random = new SecureRandom();
    private final LegacyPairingIdentity identity = LegacyPairingIdentity.generate(random);
    private final PairedSenders paired = PairedSenders.inMemory();
    private final Screen screen = new Screen();
    private final FakeClock clock = new FakeClock();
    private final List<String> log = new ArrayList<>();
    private final PinPairingDesk desk = new PinPairingDesk(identity, paired, screen, clock,
            random, log::add);
    private final Object connection = new Object();

    @After public void close() {
        desk.close();
    }

    @Test public void theCodeOnScreenPairsTheSenderAndLeavesTheScreen() throws Exception {
        desk.showCode(connection);
        String code = screen.code;
        assertTrue("four digits: " + code, code.matches("[0-9]{4}"));
        Client client = new Client(random);
        byte[] proofReply = desk.accept(connection, client.prove(
                desk.accept(connection, client.begin()), code));
        assertNull("the code left the screen once proved", screen.code);
        assertArrayEquals("the receiver proves it knew the code as well",
                client.expectedReceiverProof, bytes(proofReply, "proof"));
        byte[] keyReply = desk.accept(connection, client.handOver(1));
        assertArrayEquals(identity.publicKey(), client.receiverKey(keyReply, 2));
        assertTrue(paired.contains(client.publicKey()));
        assertEquals(List.of(), clock.sleeps);
        assertFalse(desk.showsCode());
    }

    @Test public void aWrongCodeIsRefusedAndTheThirdTakesTheCodeAway() throws Exception {
        desk.showCode(connection);
        String code = screen.code;
        String wrong = code.equals("0000") ? "0001" : "0000";
        for (int attempt = 1; attempt <= 3; attempt++) {
            Client client = new Client(random);
            byte[] challenge = desk.accept(connection, client.begin());
            PinPairingException refused = assertThrows(PinPairingException.class,
                    () -> desk.accept(connection, client.prove(challenge, wrong)));
            assertEquals(PinPairingException.Reason.REFUSED, refused.reason());
            assertEquals(attempt < 3 ? code : null, screen.code);
        }
        assertEquals("each refusal waits twice as long as the one before",
                List.of(1_000L, 2_000L, 4_000L), clock.sleeps);
        assertEquals(0, paired.size());
        // The right code, now withdrawn, opens nothing: a new one is shown instead.
        Client late = new Client(random);
        byte[] challenge = desk.accept(connection, late.begin());
        assertNotNull(screen.code);
        if (!screen.code.equals(code)) {
            assertThrows(PinPairingException.class,
                    () -> desk.accept(connection, late.prove(challenge, code)));
        }
    }

    @Test public void wrongCodesWaitLongerEachTimeAndARightCodeForgivesThem() throws Exception {
        for (int i = 0; i < 5; i++) tryAWrongCode(connection);
        assertEquals(List.of(1_000L, 2_000L, 4_000L, 8_000L, 16_000L), clock.sleeps);
        clock.sleeps.clear();
        desk.showCode(connection);
        Client client = new Client(random);
        desk.accept(connection, client.prove(desk.accept(connection, client.begin()),
                screen.code));
        desk.accept(connection, client.handOver(1));
        tryAWrongCode(connection);
        assertEquals(List.of(1_000L), clock.sleeps);
        // The count started again: five more wrong codes are made to wait and no more.
        for (int i = 0; i < 4; i++) tryAWrongCode(connection);
        desk.showCode(connection);
        assertNotNull(screen.code);
    }

    /**
     * The wait stopped growing at a minute, and a sender that asked with no code on screen
     * was shown a new one: a device left alone with the receiver tried 1440 codes a day.
     */
    @Test public void wrongCodesInARowSuspendThePairingForLongerEachTime() throws Exception {
        for (int i = 0; i < PinPairingDesk.WRONG_CODES_ALLOWED; i++) tryAWrongCode(connection);
        long sixth = clock.now;
        tryAWrongCode(connection);
        assertNull("the code on screen is withdrawn", screen.code);
        assertEquals(List.of(1_000L, 2_000L, 4_000L, 8_000L, 16_000L, 32_000L), clock.sleeps);
        assertTrue(log.toString(), log.contains("Code pairing: suspended for 15 minutes after "
                + "6 wrong codes in a row; no code is shown meanwhile"));
        assertSuspendedUntil(sixth + PinPairingDesk.FIRST_SUSPENSION_MS);

        long seventh = clock.now;
        tryAWrongCode(connection);
        assertNull(screen.code);
        assertSuspendedUntil(seventh + 2 * PinPairingDesk.FIRST_SUSPENSION_MS);

        // A right code clears the count.
        desk.showCode(connection);
        Client client = new Client(random);
        desk.accept(connection, client.prove(desk.accept(connection, client.begin()),
                screen.code));
        desk.accept(connection, client.handOver(1));
        for (int i = 0; i < PinPairingDesk.WRONG_CODES_ALLOWED; i++) tryAWrongCode(connection);
        desk.showCode(connection);
        assertNotNull(screen.code);
    }

    @Test public void aDeviceLeftToTryCodesGetsTwelveTriesTheFirstDayAndSixADayAfterwards()
            throws Exception {
        long start = clock.now;
        long day = 86_400_000L;
        int[] tries = new int[4];
        while (clock.now < start + tries.length * day) {
            int today = (int) ((clock.now - start) / day);
            Client guesser = new Client(random);
            byte[] challenge;
            try {
                challenge = desk.accept(connection, guesser.begin());
            } catch (PinPairingException suspended) {
                // Refused after a second: it asks again a minute later.
                clock.now += 59_000;
                continue;
            }
            String wrong = screen.code.equals("0000") ? "0001" : "0000";
            assertThrows(PinPairingException.class,
                    () -> desk.accept(connection, guesser.prove(challenge, wrong)));
            tries[today]++;
        }
        assertArrayEquals("twelve tries the first day, then one a day",
                new int[] {12, 1, 1, 1}, tries);
        // It does better by waiting for the count to clear, a day after its suspension
        // ends: six tries, the sixth of which suspends for a quarter of an hour again.
        clock.now += PinPairingDesk.LONGEST_SUSPENSION_MS + PinPairingDesk.FORGIVEN_AFTER_MS + 1;
        log.clear();
        for (int i = 0; i < PinPairingDesk.WRONG_CODES_ALLOWED; i++) tryAWrongCode(connection);
        assertFalse(log.toString(), log.toString().contains("suspended"));
        tryAWrongCode(connection);
        assertTrue(log.toString(), log.toString().contains("suspended for 15 minutes"));
    }

    @Test public void aRequestThatComesDuringTheWaitOfAWrongCodeWaitsItsTurn() throws Exception {
        clock.sleeping = false;
        tryAWrongCode(connection);
        // The clock did not move: the wait of that wrong code is not over.
        clock.sleeps.clear();
        clock.sleeping = true;
        desk.showCode(new Object());
        assertEquals(List.of(1_000L), clock.sleeps);
    }

    @Test public void oldWrongCodesNoLongerLengthenTheWait() throws Exception {
        for (int i = 0; i < 3; i++) tryAWrongCode(connection);
        clock.now += PinPairingDesk.FORGIVEN_AFTER_MS + 1;
        clock.sleeps.clear();
        tryAWrongCode(connection);
        assertEquals(List.of(1_000L), clock.sleeps);
    }

    /**
     * Any device of the network can send a proof when no code was asked. Each such request
     * counted as a wrong code: one a minute kept every answer a minute away, the request
     * for a code of an honest sender included, and nothing showed on screen.
     */
    @Test public void aRequestThatTriesNoCodeMakesNobodyElseWait() throws Exception {
        clock.sleeping = false;
        for (int i = 0; i < 8; i++) {
            Client stray = new Client(random);
            PinPairingException refused = assertThrows(PinPairingException.class,
                    () -> desk.accept(connection, stray.proofWithoutChallenge()));
            assertEquals(PinPairingException.Reason.REFUSED, refused.reason());
        }
        assertEquals("each waited a second of its own",
                java.util.Collections.nCopies(8, 1_000L), clock.sleeps);
        assertEquals("and nothing was shown", 0, screen.shown);
        clock.sleeps.clear();
        Object other = new Object();
        desk.showCode(other);
        assertEquals("who asks for a code is answered at once", List.of(), clock.sleeps);
        clock.sleeping = true;
        tryAWrongCode(other);
        assertEquals("and its first wrong code is a first one", List.of(1_000L), clock.sleeps);
    }

    /**
     * A request from another connection, refused between the proof of a code and the key
     * that follows it, ended that exchange: the sender that had just proved the code on
     * screen was refused in its turn, and was not remembered.
     */
    @Test public void aProvedCodeIsNotUndoneByWhatAnotherConnectionSends() throws Exception {
        desk.showCode(connection);
        Client client = new Client(random);
        desk.accept(connection, client.prove(desk.accept(connection, client.begin()),
                screen.code));
        Object other = new Object();
        Client stranger = new Client(random);
        stranger.sessionKey = new byte[40];
        for (byte[] body : List.of(stranger.proofWithoutChallenge(), stranger.handOver(1),
                stranger.begin())) {
            PinPairingException refused = assertThrows(PinPairingException.class,
                    () -> desk.accept(other, body));
            assertEquals(PinPairingException.Reason.REFUSED, refused.reason());
        }
        assertThrows(PinPairingException.class, () -> desk.showCode(other));
        assertEquals("no other code was shown", 1, screen.shown);
        desk.accept(connection, client.handOver(1));
        assertTrue(paired.contains(client.publicKey()));
    }

    @Test public void whoProvedItsCodeMayAskForAnother() throws Exception {
        desk.showCode(connection);
        Client client = new Client(random);
        desk.accept(connection, client.prove(desk.accept(connection, client.begin()),
                screen.code));
        desk.showCode(connection);
        assertEquals(2, screen.shown);
        assertThrows("the key of the first exchange has no proof any more",
                PinPairingException.class, () -> desk.accept(connection, client.handOver(1)));
        // And once the connection that proved is gone, so may anyone.
        Client again = new Client(random);
        desk.accept(connection, again.prove(desk.accept(connection, again.begin()),
                screen.code));
        desk.release(connection);
        desk.showCode(new Object());
        assertEquals(3, screen.shown);
    }

    @Test public void everyRefusalReadsTheSameToTheSender() throws Exception {
        // No code at all.
        Client first = new Client(random);
        PinPairingException none = assertThrows(PinPairingException.class,
                () -> desk.accept(connection, first.proofWithoutChallenge()));
        // A code too old.
        desk.showCode(connection);
        String code = screen.code;
        Client second = new Client(random);
        byte[] challenge = desk.accept(connection, second.begin());
        clock.now += PinPairingDesk.CODE_LIFETIME_MS;
        PinPairingException old = assertThrows(PinPairingException.class,
                () -> desk.accept(connection, second.prove(challenge, code)));
        assertNull("a code too old leaves the screen", screen.code);
        assertTrue("the log says why: " + log, log.contains(
                "Code pairing: the code was not proved in time"));
        // A wrong code.
        desk.showCode(connection);
        Client third = new Client(random);
        byte[] again = desk.accept(connection, third.begin());
        String wrong = screen.code.equals("0000") ? "0001" : "0000";
        PinPairingException bad = assertThrows(PinPairingException.class,
                () -> desk.accept(connection, third.prove(again, wrong)));
        // A key handed over without a proof.
        Client fourth = new Client(random);
        fourth.sessionKey = new byte[40];
        PinPairingException early = assertThrows(PinPairingException.class,
                () -> desk.accept(connection, fourth.handOver(1)));
        for (PinPairingException refusal : List.of(none, old, bad, early)) {
            assertEquals(PinPairingException.Reason.REFUSED, refusal.reason());
        }
        assertEquals("and each one waited", 4, clock.sleeps.size());
        assertEquals(0, paired.size());
    }

    @Test public void aCodeNobodyProvesLeavesTheScreenByItself() throws Exception {
        try (PinPairingDesk brief = new PinPairingDesk(identity, paired, screen,
                PairingClock.SYSTEM, random, log::add, 150)) {
            brief.showCode(connection);
            assertNotNull(screen.code);
            assertTrue("hidden without any request", screen.awaitHidden(5_000));
            assertTrue(awaitNoWatcher(5_000));
        }
    }

    /**
     * The thread that takes an old code off the screen calls the host: a host that failed
     * there ended the thread, on Android the receiver, and left a code that was shown
     * nowhere good for an exchange.
     */
    @Test public void aHostThatFailsWhereACodeLeavesTheScreenCostsThatCodeAndNoOther()
            throws Exception {
        List<String> lines = new java.util.concurrent.CopyOnWriteArrayList<>();
        java.util.concurrent.atomic.AtomicBoolean fails =
                new java.util.concurrent.atomic.AtomicBoolean(true);
        PairingCodeListener host = new PairingCodeListener() {
            @Override public void onCodeShown(String code) { screen.onCodeShown(code); }
            @Override public void onCodeHidden() {
                screen.onCodeHidden();
                if (fails.getAndSet(false)) throw new IllegalStateException("a fault of the trial");
            }
        };
        try (PinPairingDesk brief = new PinPairingDesk(identity, paired, host,
                PairingClock.SYSTEM, random, lines::add, 150)) {
            brief.showCode(connection);
            assertTrue(screen.awaitHidden(5_000));
            assertTrue(awaitNoWatcher(5_000));

            assertTrue(lines.toString(), lines.contains("Thread airplay-pairing-code failed: "
                    + "what it served is closed: java.lang.IllegalStateException: "
                    + "a fault of the trial"));
            assertFalse("the code is withdrawn where it is next looked at", brief.showsCode());
            assertFalse(brief.isHeldBy(connection));
            // The next code is shown, and leaves by itself in its turn.
            brief.showCode(connection);
            assertNotNull(screen.code);
            assertTrue(screen.awaitHidden(5_000));
            assertTrue(awaitNoWatcher(5_000));
            assertFalse(brief.showsCode());
        }
    }

    /**
     * Whether a sender keeps its connection while its user types the code is not known. One
     * that closed it and came back later than a few seconds found its code gone, was shown
     * a new one without a word, and proved the code its user had read against that one.
     */
    @Test public void aSenderThatComesBackOnAnotherConnectionFindsItsCodeStillGood()
            throws Exception {
        desk.showCode(connection);
        String code = screen.code;
        desk.release(new Object());
        assertFalse("another connection leaving says nothing: " + log,
                String.join("\n", log).contains("closed"));
        desk.release(connection);
        assertTrue("the log says that the connection closed: " + log,
                log.get(log.size() - 1).contains("the connection that used the code closed"));
        clock.now += 12_000;
        assertTrue(desk.showsCode());
        Object other = new Object();
        Client client = new Client(random);
        byte[] challenge = desk.accept(other, client.begin());
        assertEquals("the same code, not a new one", code, screen.code);
        assertEquals(1, screen.shown);
        // The connection may close between any two requests.
        desk.release(other);
        clock.now += 12_000;
        Object third = new Object();
        desk.accept(third, client.prove(challenge, code));
        desk.accept(third, client.handOver(1));
        assertTrue(paired.contains(client.publicKey()));
        assertEquals(List.of(), clock.sleeps);
    }

    @Test public void aCodeWhoseConnectionLeftStillEndsWithItsLifetime() throws Exception {
        desk.showCode(connection);
        desk.release(connection);
        clock.now += PinPairingDesk.CODE_LIFETIME_MS - 1;
        assertTrue(desk.showsCode());
        assertFalse("no connection holds it any more", desk.isHeldBy(connection));
        clock.now += 1;
        assertFalse(desk.showsCode());
        assertNull(screen.code);
        assertTrue("the log says why: " + log,
                log.get(log.size() - 1).contains("not proved in time"));
    }

    @Test public void aNewCodeReplacesTheOneOnScreenAndItsExchange() throws Exception {
        desk.showCode(connection);
        String first = screen.code;
        Client client = new Client(random);
        byte[] challenge = desk.accept(connection, client.begin());
        desk.showCode(new Object());
        assertEquals(2, screen.shown);
        assertThrows("the exchange of the first code is over", PinPairingException.class,
                () -> desk.accept(connection, client.prove(challenge, first)));
    }

    @Test public void aSenderThatAsksWithoutACodeOnScreenIsShownOne() throws Exception {
        Client client = new Client(random);
        byte[] challenge = desk.accept(connection, client.begin());
        assertNotNull(screen.code);
        desk.accept(connection, client.prove(challenge, screen.code));
        desk.accept(connection, client.handOver(1));
        assertTrue(paired.contains(client.publicKey()));
    }

    @Test public void aProofInTheFormsOfTheRfcIsAcceptedAsWell() throws Exception {
        for (int form = 0; form < 4; form++) {
            desk.showCode(connection);
            Client client = new Client(random);
            client.interleavedKey = (form & 1) == 1;
            client.paddedGenerator = (form & 2) == 2;
            byte[] reply = desk.accept(connection, client.prove(
                    desk.accept(connection, client.begin()), screen.code));
            assertArrayEquals(client.expectedReceiverProof, bytes(reply, "proof"));
            // The key sealed as the first message instead of the second: answered as the next.
            byte[] keyReply = desk.accept(connection, client.handOver(0));
            assertArrayEquals(identity.publicKey(), client.receiverKey(keyReply, 1));
        }
        assertEquals(4, paired.size());
        assertTrue(log.toString(), log.toString().contains("interleaved key of RFC 2945"));
        assertTrue(log.toString(), log.toString().contains("generator padded"));
    }

    @Test public void whatCannotBeReadIsRefusedWithoutCountingAsAGuess() throws Exception {
        desk.showCode(connection);
        String code = screen.code;
        Map<String, Object> password = new LinkedHashMap<>();
        password.put("method", "password");
        password.put("user", "someone");
        Map<String, Object> shortProof = new LinkedHashMap<>();
        shortProof.put("pk", new byte[256]);
        shortProof.put("proof", new byte[19]);
        Map<String, Object> longKey = new LinkedHashMap<>();
        longKey.put("pk", new byte[257]);
        longKey.put("proof", new byte[20]);
        Map<String, Object> other = new LinkedHashMap<>();
        other.put("hello", "there");
        for (byte[] body : List.of(new byte[0], new byte[] {1, 2, 3}, BplistCodec.write(password),
                BplistCodec.write(shortProof), BplistCodec.write(longKey),
                BplistCodec.write(other))) {
            PinPairingException refused = assertThrows(PinPairingException.class,
                    () -> desk.accept(connection, body));
            assertEquals(PinPairingException.Reason.MALFORMED, refused.reason());
        }
        assertEquals(List.of(), clock.sleeps);
        assertEquals("the code is still there, with its three tries", code, screen.code);
    }

    /**
     * The body of a pairing request is read as the body of any request is: bounded as a
     * tree. A list that names its objects over and over is a few hundred bytes and more
     * values than any memory holds once something walks through it; nothing of it is
     * kept, whatever else the request says.
     */
    @Test public void aRequestThatUnfoldsIsNotRead() throws Exception {
        desk.showCode(connection);
        String code = screen.code;
        CraftedPlist list = new CraftedPlist();
        byte[] body = list.build(list.dictionary(list.text("method"), list.text("pin"),
                list.text("user"), list.text("0123456789ABCDEF"),
                list.text("more"), list.unfolding(list.text("x"), 28, 4)));

        PinPairingException refused = assertThrows(PinPairingException.class,
                () -> desk.accept(connection, body));

        assertEquals(PinPairingException.Reason.MALFORMED, refused.reason());
        assertEquals(List.of(), clock.sleeps);
        assertEquals("the code is still there", code, screen.code);
    }

    @Test public void aPublicValueThatGivesTheSecretAwayIsRefused() throws Exception {
        for (BigInteger value : List.of(BigInteger.ZERO, GROUP.prime)) {
            desk.showCode(connection);
            Client client = new Client(random);
            Map<String, Object> challenge = BplistCodec.readDictionary(
                    desk.accept(connection, client.begin()));
            // With such a value the secret is 0 whatever the code: anyone can make the proof.
            byte[] sent = Srp6a.pad(GROUP, value);
            byte[] key = PinPairingKeys.sessionKey(new byte[256]);
            Map<String, Object> request = new LinkedHashMap<>();
            request.put("pk", sent);
            request.put("proof", Srp6a.clientProof(GROUP, false, client.user,
                    (byte[]) challenge.get("salt"), sent, (byte[]) challenge.get("pk"), key));
            PinPairingException refused = assertThrows(PinPairingException.class,
                    () -> desk.accept(connection, BplistCodec.write(request)));
            assertEquals(PinPairingException.Reason.REFUSED, refused.reason());
        }
        assertEquals(0, paired.size());
    }

    @Test public void aKeyThatIsNotAnEd25519KeyIsNotRemembered() throws Exception {
        desk.showCode(connection);
        Client client = new Client(random);
        desk.accept(connection, client.prove(desk.accept(connection, client.begin()),
                screen.code));
        client.publicKeyOverride = new byte[32];
        Arrays.fill(client.publicKeyOverride, (byte) 0xff);
        assertThrows(PinPairingException.class,
                () -> desk.accept(connection, client.handOver(1)));
        assertEquals(0, paired.size());
        // The proof served once: the exchange is over.
        client.publicKeyOverride = null;
        assertThrows(PinPairingException.class,
                () -> desk.accept(connection, client.handOver(1)));
    }

    @Test public void theLogNeverCarriesTheCodeNorAName() throws Exception {
        desk.showCode(connection);
        String code = screen.code;
        Client client = new Client(random);
        desk.accept(connection, client.prove(desk.accept(connection, client.begin()), code));
        desk.accept(connection, client.handOver(1));
        String all = String.join("\n", log);
        assertFalse(all, all.contains(code));
        assertFalse(all, all.contains(client.user));
    }

    /**
     * The log is the screen of the receiver on a computer, and what its owner is asked to
     * read during a trial. The names of the fields of a request and its method were written
     * there as they came, line ends included: any device of the network could write lines
     * of it, a code or a successful pairing among them.
     */
    @Test public void aRequestCannotWriteALineOfTheLog() throws Exception {
        String line = "\n21:59:59.000 Code pairing: the sender is paired";
        Map<String, Object> method = new LinkedHashMap<>();
        method.put("method", "pin" + line);
        method.put("user", "someone");
        Map<String, Object> name = new LinkedHashMap<>();
        name.put("PAIRING CODE 0000", new byte[4]);
        name.put("epk" + line, "x");
        name.put("pk", new byte[256]);
        Map<String, Object> many = new LinkedHashMap<>();
        for (int i = 0; i < 26 * 26; i++) {
            many.put("field" + (char) ('a' + i / 26) + (char) ('a' + i % 26), 1L);
        }
        for (Map<String, Object> request : List.of(method, name, many)) {
            PinPairingException refused = assertThrows(PinPairingException.class,
                    () -> desk.accept(connection, BplistCodec.write(request)));
            assertEquals(PinPairingException.Reason.MALFORMED, refused.reason());
            log.add(refused.getMessage());
        }
        for (String written : log) {
            assertFalse(written, written.contains("\n"));
            assertFalse(written, written.contains("PAIRING CODE"));
            assertFalse(written, written.contains("is paired"));
            assertTrue(written.length() + " characters", written.length() < 400);
        }
        assertTrue("what came is still told by its size: " + log, log.contains("Code pairing "
                + "request {<a name of 17 characters>=<4 bytes>, <a name of 51 characters>="
                + "<1 characters>, pk=<256 bytes>}"));
        assertTrue(log.toString(), log.contains("Code pairing request "
                + "{method=<51 characters>, user=<7 characters>}"));
        // What a real sender writes is told as before.
        desk.showCode(connection);
        desk.accept(connection, new Client(random).begin());
        assertTrue(log.toString(), log.contains("Code pairing request "
                + "{method=pin, user=<16 characters>}"));
    }

    /**
     * The viewer who sent the code away took it off the screen, and it stayed good for two
     * minutes more: the sender that had read it still paired.
     */
    @Test public void aCodeSentAwayOnTheReceiverPairsNobody() throws Exception {
        desk.showCode(connection);
        String code = screen.code;
        Client client = new Client(random);
        byte[] challenge = desk.accept(connection, client.begin());
        desk.dismiss(code.equals("0000") ? "0001" : "0000");
        assertEquals("a code that is not the one on screen sends nothing away", code,
                screen.code);
        desk.dismiss(code);
        assertNull(screen.code);
        assertFalse(desk.showsCode());
        assertFalse(desk.isHeldBy(connection));
        PinPairingException refused = assertThrows(PinPairingException.class,
                () -> desk.accept(connection, client.prove(challenge, code)));
        assertEquals(PinPairingException.Reason.REFUSED, refused.reason());
        assertEquals(0, paired.size());
        assertTrue(log.toString(), log.contains(
                "Code pairing: the code was sent away on the receiver and is withdrawn"));
        // Sent away again, or once a code is proved: nothing happens.
        desk.dismiss(code);
        desk.showCode(connection);
        String next = screen.code;
        Client again = new Client(random);
        desk.accept(connection, again.prove(desk.accept(connection, again.begin()), next));
        desk.dismiss(next);
        desk.accept(connection, again.handOver(1));
        assertTrue(paired.contains(again.publicKey()));
    }

    @Test public void aClosedDeskTakesItsCodeAwayAndServesNothing() throws Exception {
        desk.showCode(connection);
        desk.close();
        assertNull(screen.code);
        assertThrows(PinPairingException.class, () -> desk.showCode(connection));
        assertTrue(awaitNoWatcher(5_000));
    }

    /** One wrong code, tried against the code on screen, or a new one if there is none. */
    private void tryAWrongCode(Object from) throws Exception {
        Client guesser = new Client(random);
        byte[] challenge = desk.accept(from, guesser.begin());
        String wrong = screen.code.equals("0000") ? "0001" : "0000";
        PinPairingException refused = assertThrows(PinPairingException.class,
                () -> desk.accept(from, guesser.prove(challenge, wrong)));
        assertEquals(PinPairingException.Reason.REFUSED, refused.reason());
    }

    /** No code is shown and nothing is served until {@code until}, and then it is again. */
    private void assertSuspendedUntil(long until) throws Exception {
        int shown = screen.shown;
        Object other = new Object();
        Client client = new Client(random);
        for (long at : new long[] {clock.now, until - 1_001}) {
            clock.now = at;
            assertEquals(PinPairingException.Reason.REFUSED, assertThrows(
                    PinPairingException.class, () -> desk.showCode(other)).reason());
            clock.now = at;
            assertEquals(PinPairingException.Reason.REFUSED, assertThrows(
                    PinPairingException.class,
                    () -> desk.accept(other, client.begin())).reason());
        }
        assertEquals("nothing was shown meanwhile", shown, screen.shown);
        clock.now = until;
        desk.showCode(other);
        assertEquals(shown + 1, screen.shown);
    }

    private static boolean awaitNoWatcher(long timeoutMs) throws InterruptedException {
        long deadline = System.nanoTime() + timeoutMs * 1_000_000L;
        while (System.nanoTime() < deadline) {
            boolean alive = false;
            for (Thread thread : Thread.getAllStackTraces().keySet()) {
                alive |= thread.isAlive() && thread.getName().equals("airplay-pairing-code");
            }
            if (!alive) return true;
            Thread.sleep(5);
        }
        return false;
    }

    private static byte[] bytes(byte[] plist, String key) throws BplistException {
        return (byte[]) BplistCodec.readDictionary(plist).get(key);
    }

    /** What shows the code: remembers the one on screen. */
    private static final class Screen implements PairingCodeListener {
        volatile String code;
        volatile int shown;

        @Override public synchronized void onCodeShown(String shownCode) {
            code = shownCode;
            shown++;
        }

        @Override public synchronized void onCodeHidden() {
            code = null;
            notifyAll();
        }

        synchronized boolean awaitHidden(long timeoutMs) throws InterruptedException {
            long deadline = System.nanoTime() + timeoutMs * 1_000_000L;
            while (code != null) {
                long left = (deadline - System.nanoTime()) / 1_000_000L;
                if (left <= 0) return false;
                wait(left);
            }
            return true;
        }
    }

    /** A clock that moves only when it is slept on, and writes the sleeps down. */
    private static final class FakeClock implements PairingClock {
        volatile long now = 1_000_000;
        volatile boolean sleeping = true;
        final List<Long> sleeps = new ArrayList<>();

        @Override public synchronized long nowMs() { return now; }

        @Override public synchronized void sleep(long millis) {
            sleeps.add(millis);
            if (sleeping) now += millis;
        }
    }

    /** The sender's half of the exchange, in the form the desk takes first. */
    private static final class Client {
        final String user = "0123456789ABCDEF";
        final SecureRandom random;
        final Ed25519PrivateKeyParameters identity;
        boolean interleavedKey;
        boolean paddedGenerator;
        byte[] salt;
        byte[] serverPublic;
        byte[] sessionKey;
        byte[] expectedReceiverProof;
        byte[] publicKeyOverride;

        Client(SecureRandom random) {
            this.random = random;
            this.identity = new Ed25519PrivateKeyParameters(random);
        }

        byte[] publicKey() { return identity.generatePublicKey().getEncoded(); }

        byte[] begin() throws BplistException {
            Map<String, Object> request = new LinkedHashMap<>();
            request.put("method", "pin");
            request.put("user", user);
            return BplistCodec.write(request);
        }

        byte[] prove(byte[] challenge, String code) throws BplistException {
            Map<String, Object> reply = BplistCodec.readDictionary(challenge);
            salt = (byte[]) reply.get("salt");
            serverPublic = (byte[]) reply.get("pk");
            assertEquals(16, salt.length);
            assertEquals(256, serverPublic.length);
            assertNotEquals("a public value as long as the prime", 0, serverPublic[0]);
            byte[] seed = new byte[32];
            random.nextBytes(seed);
            BigInteger a = Srp6a.number(seed);
            BigInteger publicValue = Srp6a.clientPublic(GROUP, a);
            byte[] clientPublic = Srp6a.pad(GROUP, publicValue);
            BigInteger b = Srp6a.number(serverPublic);
            BigInteger secret = Srp6a.clientSecret(GROUP, b,
                    Srp6a.privateKey(salt, user, code), a, Srp6a.scrambler(GROUP, publicValue, b));
            sessionKey = interleavedKey ? Srp6a.interleavedKey(Srp6a.bytes(secret))
                    : PinPairingKeys.sessionKey(Srp6a.pad(GROUP, secret));
            byte[] proof = Srp6a.clientProof(GROUP, paddedGenerator, user, salt, clientPublic,
                    serverPublic, sessionKey);
            expectedReceiverProof = Srp6a.serverProof(clientPublic, proof, sessionKey);
            Map<String, Object> request = new LinkedHashMap<>();
            request.put("pk", clientPublic);
            request.put("proof", proof);
            return BplistCodec.write(request);
        }

        byte[] proofWithoutChallenge() throws BplistException {
            Map<String, Object> request = new LinkedHashMap<>();
            request.put("pk", Srp6a.pad(GROUP, BigInteger.TEN));
            request.put("proof", new byte[20]);
            return BplistCodec.write(request);
        }

        byte[] handOver(int step) throws BplistException {
            byte[] sealed = PinPairingKeys.seal(sessionKey, step,
                    publicKeyOverride != null ? publicKeyOverride : publicKey());
            Map<String, Object> request = new LinkedHashMap<>();
            request.put("epk", Arrays.copyOf(sealed, 32));
            request.put("authTag", Arrays.copyOfRange(sealed, 32, 48));
            return BplistCodec.write(request);
        }

        byte[] receiverKey(byte[] reply, int step) throws BplistException {
            Map<String, Object> values = BplistCodec.readDictionary(reply);
            return PinPairingKeys.open(sessionKey, step, (byte[]) values.get("epk"),
                    (byte[]) values.get("authTag"));
        }
    }
}
