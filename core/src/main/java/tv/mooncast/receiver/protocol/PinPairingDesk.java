package tv.mooncast.receiver.protocol;

import java.math.BigInteger;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import org.bouncycastle.math.ec.rfc8032.Ed25519;
import tv.mooncast.receiver.net.ServingThreads;

/**
 * Pairing by a code shown on screen, for one receiver: a sender asks for a code, proves that
 * whoever holds it can read the screen, and hands over the public key it will be known by.
 *
 * <p>The exchange, in the order a sender takes it:
 * <ol>
 * <li>{@code POST /pair-pin-start}, no body: a code of four digits is shown.</li>
 * <li>{@code POST /pair-setup-pin} with {@code method} "pin" and {@code user}, the name the
 *     sender gives itself: answered by {@code salt} and {@code pk}, the receiver's SRP public
 *     value. The code is the SRP password; it never travels.</li>
 * <li>{@code POST /pair-setup-pin} with {@code pk}, the sender's SRP public value, and
 *     {@code proof}: answered by the receiver's {@code proof} when the sender's shows it
 *     used the code on screen. The code then leaves the screen.</li>
 * <li>{@code POST /pair-setup-pin} with {@code epk} and {@code authTag}, the sender's
 *     Ed25519 public key sealed under the secret both ends now share: answered by the
 *     receiver's own, sealed alike. The sender's key is remembered in {@link PairedSenders},
 *     and proves the sender in every later pair-verify.</li>
 * </ol>
 *
 * <p>The observed exchange used the variant named in the log
 * (counted key, generator unpadded, key sealed as message 1). The
 * SRP arithmetic is that of RFC 5054 and RFC 2945, over the 2048-bit group of RFC 5054 and
 * SHA-1. Where the RFCs leave a choice, or where the form first supposed differs from them,
 * a proof made either way is still accepted, and the log says which came; the other forms
 * remain supposed (see {@link PinPairingKeys}).
 *
 * <p>One code is shown at a time, and one exchange runs on it, whatever connections its
 * requests come on. A code ends when it is proved, when it was tried {@link #TRIES_PER_CODE}
 * times, when it grows older than its lifetime, or when it is sent away on the receiver. It does not end with the connection that
 * asked for it: the iPhone of 16 November 2026 closed the connection that asked for the code
 * and proved it on another, which finds its code still good.
 *
 * <p>Every refusal is told the same way. A wrong code makes every next answer wait, whoever
 * asks: one second, then twice as long at each wrong code, up to a minute. Past
 * {@link #WRONG_CODES_ALLOWED} wrong codes with no right one between them, the pairing by
 * code is suspended: no code is shown and every request is refused, for a quarter of an
 * hour, then twice as long at each further wrong code, up to a day. A right code, a day
 * without a wrong one, or a receiver that starts again clears the count. A device left to
 * try codes on a receiver nobody watches thus gets twelve tries the first day and six a
 * day at most afterwards, of ten thousand codes. A request that
 * tried no code (a proof when none was asked, a key when none was proved) is refused after a
 * second of its own: it costs nobody else a wait, and undoes nothing of an exchange in
 * progress, since any device of the network can send one.
 */
public final class PinPairingDesk implements AutoCloseable {
    public static final long CODE_LIFETIME_MS = 120_000;
    /** How long a sender has, once its code is proved, to hand its key over. */
    public static final long HANDOVER_LIFETIME_MS = 10_000;
    public static final int TRIES_PER_CODE = 3;
    public static final long FIRST_DELAY_MS = 1_000;
    public static final long LONGEST_DELAY_MS = 60_000;
    /** How many wrong codes in a row are only made to wait; the next suspends the pairing. */
    public static final int WRONG_CODES_ALLOWED = 5;
    public static final long FIRST_SUSPENSION_MS = 900_000;
    public static final long LONGEST_SUSPENSION_MS = 86_400_000;
    /** Wrong codes are forgotten once this long has passed since the last and its suspension. */
    public static final long FORGIVEN_AFTER_MS = 86_400_000;
    private static final int MAX_USER_CHARS = 128;
    private static final int MAX_LOGGED_FIELDS = 8;
    private static final int SALT_BYTES = 16;
    private static final int KEY_BYTES = 32;
    private static final Srp6a.Group GROUP = Srp6a.Group.RFC5054_2048;

    private enum Phase { IDLE, SHOWN, CHALLENGED, PROVEN }

    private final LegacyPairingIdentity identity;
    private final PairedSenders paired;
    private final PairingCodeListener listener;
    private final PairingClock clock;
    private final SecureRandom random;
    private final Consumer<String> log;
    private final long codeLifetimeMs;

    private Phase phase = Phase.IDLE;
    private String code;
    private int triesLeft;
    /** When the exchange in progress ends by itself. */
    private long deadlineMs;
    private Object holder;
    private String user;
    private byte[] salt;
    private BigInteger verifier;
    private BigInteger serverPrivate;
    private byte[] serverPublic;
    private byte[] sessionKey;
    /** The wrong codes since the last right one. */
    private int wrongCodes;
    private long lastWrongCodeMs;
    /** Until when no code is shown and every request refused; in the past when not suspended. */
    private long suspendedUntilMs;
    private long notBeforeMs;
    private Thread watcher;
    private boolean closed;

    public PinPairingDesk(LegacyPairingIdentity identity, PairedSenders paired,
            PairingCodeListener listener, PairingClock clock, SecureRandom random,
            Consumer<String> log) {
        this(identity, paired, listener, clock, random, log, CODE_LIFETIME_MS);
    }

    PinPairingDesk(LegacyPairingIdentity identity, PairedSenders paired,
            PairingCodeListener listener, PairingClock clock, SecureRandom random,
            Consumer<String> log, long codeLifetimeMs) {
        this.identity = Objects.requireNonNull(identity, "identity");
        this.paired = Objects.requireNonNull(paired, "paired");
        this.listener = Objects.requireNonNull(listener, "listener");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.random = Objects.requireNonNull(random, "random");
        this.log = Objects.requireNonNull(log, "log");
        this.codeLifetimeMs = codeLifetimeMs;
    }

    /** {@code POST /pair-pin-start}: shows a new code, in place of the one shown if any. */
    public void showCode(Object connection) throws PinPairingException {
        awaitTurn();
        Refusal refusal;
        synchronized (this) {
            if (closed) throw new PinPairingException(PinPairingException.Reason.REFUSED, "closed");
            expireIfDue();
            refusal = suspended();
            if (refusal == null) refusal = handingOverElsewhere(connection);
            if (refusal == null) {
                open(connection);
                return;
            }
        }
        pause(refusal.delayMs);
        throw new PinPairingException(PinPairingException.Reason.REFUSED, refusal.why);
    }

    /**
     * {@code POST /pair-setup-pin}: one of the three requests that follow the code.
     *
     * @return the body of the answer, a binary property list
     */
    public byte[] accept(Object connection, byte[] body) throws PinPairingException {
        Map<String, Object> message;
        try {
            // Anyone may send it, before any pairing: read bounded as a tree, like the
            // body of every request.
            message = BplistCodec.readTreeDictionary(body);
        } catch (BplistException unreadable) {
            throw malformed("not a property list dictionary (" + body.length + " bytes)");
        }
        log.accept("Code pairing request " + shape(message));
        awaitTurn();
        Object refused;
        synchronized (this) {
            Object outcome = step(connection, message);
            if (outcome instanceof byte[]) return (byte[]) outcome;
            refused = outcome;
        }
        Refusal refusal = (Refusal) refused;
        pause(refusal.delayMs);
        throw new PinPairingException(PinPairingException.Reason.REFUSED, refusal.why);
    }

    /**
     * A connection is gone. The code it was using stays on screen for its whole lifetime:
     * the sender may come back on another connection with the code its user has read, and
     * would otherwise prove it against a new one it was never shown.
     */
    public synchronized void release(Object connection) {
        if (connection != holder) return;
        holder = null;
        if (phase != Phase.SHOWN && phase != Phase.CHALLENGED) return;
        log.accept("Code pairing: the connection that used the code closed; the code stays "
                + "on screen for a sender that comes back");
    }

    /**
     * The code {@code shown} was sent away on the receiver itself: whoever is in front of
     * the screen did not ask for it, or does not want it any more. It is good for nothing
     * from then on. A code that is not on its screen must not pair anyone, and the one who
     * sends it away by mistake asks for another. Nothing happens when {@code shown} is not
     * the code on screen any more.
     */
    public synchronized void dismiss(String shown) {
        if (code == null || !code.equals(shown)) return;
        log.accept("Code pairing: the code was sent away on the receiver and is withdrawn");
        withdraw();
    }

    /** True while a code is on screen that {@code connection} was the last to use. */
    public synchronized boolean isHeldBy(Object connection) {
        return connection == holder && showsCode();
    }

    /** True while a code is on screen. */
    public synchronized boolean showsCode() {
        expireIfDue();
        return phase == Phase.SHOWN || phase == Phase.CHALLENGED;
    }

    @Override public synchronized void close() {
        closed = true;
        withdraw();
    }

    // ---- The three requests, under the lock ----

    /** Returns the body of the answer, or the {@link Refusal} to make once the lock is left. */
    private Object step(Object connection, Map<String, Object> message)
            throws PinPairingException {
        Object method = message.get("method");
        Object name = message.get("user");
        Object key = message.get("pk");
        Object proof = message.get("proof");
        Object sealedKey = message.get("epk");
        Object tag = message.get("authTag");
        if (closed) return stray("the receiver is closing");
        expireIfDue();
        Refusal suspended = suspended();
        if (suspended != null) return suspended;
        if (method instanceof String && name instanceof String) {
            return challenge(connection, (String) method, (String) name);
        }
        if (key instanceof byte[] && proof instanceof byte[]) {
            return prove(connection, (byte[]) key, (byte[]) proof);
        }
        if (sealedKey instanceof byte[] && tag instanceof byte[]) {
            return handOver((byte[]) sealedKey, (byte[]) tag);
        }
        throw malformed("neither a method, nor a proof, nor a key: " + shape(message));
    }

    private Object challenge(Object connection, String method, String name)
            throws PinPairingException {
        if (!method.equals("pin")) {
            throw malformed("a method of " + method.length() + " characters that is not \"pin\"");
        }
        if (name.isEmpty() || name.length() > MAX_USER_CHARS) {
            throw malformed("a user name of " + name.length() + " characters");
        }
        Refusal busy = handingOverElsewhere(connection);
        if (busy != null) return busy;
        // A sender that asks without having asked for a code first is shown one now.
        if (phase == Phase.IDLE || phase == Phase.PROVEN) open(connection);
        hold(connection);
        user = name;
        salt = new byte[SALT_BYTES];
        random.nextBytes(salt);
        verifier = Srp6a.verifier(GROUP, Srp6a.privateKey(salt, name, code));
        byte[] secret = new byte[32];
        do {
            // A public value as long as the prime is hashed the same padded or not.
            random.nextBytes(secret);
            serverPrivate = Srp6a.number(secret);
            serverPublic = Srp6a.bytes(Srp6a.serverPublic(GROUP, verifier, serverPrivate));
        } while (serverPublic.length != GROUP.bytes());
        Arrays.fill(secret, (byte) 0);
        phase = Phase.CHALLENGED;
        Map<String, Object> reply = new LinkedHashMap<>();
        reply.put("pk", serverPublic.clone());
        reply.put("salt", salt.clone());
        return encode(reply);
    }

    private Object prove(Object connection, byte[] clientPublic, byte[] proof)
            throws PinPairingException {
        if (clientPublic.length == 0 || clientPublic.length > GROUP.bytes()
                || proof.length != Srp6a.HASH_BYTES) {
            throw malformed("a public value of " + clientPublic.length + " bytes and a proof of "
                    + proof.length);
        }
        if (phase != Phase.CHALLENGED) return stray("a proof without a code being asked");
        hold(connection);
        BigInteger a = Srp6a.number(clientPublic);
        if (!Srp6a.isUsable(GROUP, a)) return wrongCode("an unusable public value");
        BigInteger secret = Srp6a.serverSecret(GROUP, a, verifier,
                Srp6a.scrambler(GROUP, a, Srp6a.number(serverPublic)), serverPrivate);
        byte[] padded = Srp6a.pad(GROUP, secret);
        byte[] plain = Srp6a.bytes(secret);
        byte[][] keys = {PinPairingKeys.sessionKey(padded), PinPairingKeys.sessionKey(plain),
                Srp6a.interleavedKey(plain)};
        String[] keyNames = {"counted key", "counted key of the unpadded secret",
                "interleaved key of RFC 2945"};
        byte[] agreed = null;
        String form = null;
        for (int k = 0; k < keys.length && agreed == null; k++) {
            for (int g = 0; g < 2 && agreed == null; g++) {
                byte[] expected = Srp6a.clientProof(GROUP, g == 1, user, salt, clientPublic,
                        serverPublic, keys[k]);
                if (MessageDigest.isEqual(expected, proof)) {
                    agreed = keys[k].clone();
                    form = keyNames[k] + (g == 1 ? ", generator padded" : ", generator unpadded");
                }
            }
        }
        for (byte[] candidate : keys) Arrays.fill(candidate, (byte) 0);
        Arrays.fill(padded, (byte) 0);
        Arrays.fill(plain, (byte) 0);
        if (agreed == null) return wrongCode("the proof does not match the code on screen");
        log.accept("Code pairing: the code was proved (" + form + ")");
        byte[] ownProof = Srp6a.serverProof(clientPublic, proof, agreed);
        // The code has served: it leaves the screen, and the sender has a moment for its key.
        hideCode();
        wipeChallenge();
        sessionKey = agreed;
        phase = Phase.PROVEN;
        wrongCodes = 0;
        deadlineMs = clock.nowMs() + HANDOVER_LIFETIME_MS;
        notifyAll();
        Map<String, Object> reply = new LinkedHashMap<>();
        reply.put("proof", ownProof);
        return encode(reply);
    }

    private Object handOver(byte[] sealedKey, byte[] tag) throws PinPairingException {
        if (sealedKey.length != KEY_BYTES || tag.length != PinPairingKeys.TAG_BYTES) {
            throw malformed("a sealed key of " + sealedKey.length + " bytes and a tag of "
                    + tag.length);
        }
        if (phase != Phase.PROVEN) return stray("a key without a proved code");
        // The sender's key is supposed to be sealed as message 1; one sealed as message 0
        // is accepted as well, and the answer is sealed as the message after the sender's.
        int step = 1;
        byte[] senderKey = PinPairingKeys.open(sessionKey, step, sealedKey, tag);
        if (senderKey == null) {
            step = 0;
            senderKey = PinPairingKeys.open(sessionKey, step, sealedKey, tag);
        }
        // Anyone can send a key that does not open: the one who proved the code keeps its turn.
        if (senderKey == null) return stray("the sealed key does not open");
        if (!Ed25519.validatePublicKeyFull(senderKey, 0)) {
            // Only who proved the code can seal: its exchange is over.
            withdraw();
            return stray("what was handed over is not an Ed25519 public key");
        }
        boolean written = paired.add(senderKey);
        byte[] sealed = PinPairingKeys.seal(sessionKey, step + 1, identity.publicKey());
        log.accept("Code pairing: the sender is paired (key sealed as message "
                + step + "), " + paired.size() + " remembered"
                + (written ? "" : "; the memory could not be written down"));
        withdraw();
        Map<String, Object> reply = new LinkedHashMap<>();
        reply.put("epk", Arrays.copyOf(sealed, KEY_BYTES));
        reply.put("authTag", Arrays.copyOfRange(sealed, KEY_BYTES, sealed.length));
        return encode(reply);
    }

    // ---- The code, under the lock ----

    private void open(Object connection) {
        wipeChallenge();
        wipe(sessionKey);
        sessionKey = null;
        code = String.format(Locale.ROOT, "%04d", random.nextInt(10_000));
        phase = Phase.SHOWN;
        triesLeft = TRIES_PER_CODE;
        holder = connection;
        deadlineMs = clock.nowMs() + codeLifetimeMs;
        if (watcher == null) {
            // What a watcher that fails left undone is done where the code is next looked at.
            watcher = new ServingThreads((line, fault) -> log.accept(line + ": " + fault),
                    () -> { }).daemon("airplay-pairing-code", this::watch);
            watcher.start();
        } else {
            notifyAll();
        }
        log.accept("Code pairing: a code is shown");
        listener.onCodeShown(code);
    }

    /** A connection uses the code: it is not closed for its silence meanwhile. */
    private void hold(Object connection) {
        holder = connection;
    }

    private void hideCode() {
        if (code == null) return;
        code = null;
        listener.onCodeHidden();
    }

    /** Ends the exchange in progress, whatever its state, and takes its code off the screen. */
    private void withdraw() {
        hideCode();
        wipeChallenge();
        wipe(sessionKey);
        sessionKey = null;
        holder = null;
        phase = Phase.IDLE;
        notifyAll();
    }

    private void expireIfDue() {
        if (phase == Phase.IDLE || clock.nowMs() < deadlineMs) return;
        log.accept(phase == Phase.PROVEN ? "Code pairing: no key came after the proof"
                : "Code pairing: the code was not proved in time");
        withdraw();
    }

    /** Takes the code off the screen when its time is up and no request came to notice. */
    private synchronized void watch() {
        try {
            while (!closed && phase != Phase.IDLE) {
                long left = deadlineMs - clock.nowMs();
                if (left <= 0) {
                    expireIfDue();
                } else {
                    wait(left);
                }
            }
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
        } finally {
            watcher = null;
        }
    }

    // ---- Refusals ----

    private static final class Refusal {
        final String why;
        final long delayMs;

        Refusal(String why, long delayMs) {
            this.why = why;
            this.delayMs = delayMs;
        }
    }

    /**
     * Counts a wrong code, under the lock: the code loses one of its tries, and every next
     * answer waits longer.
     */
    private Refusal wrongCode(String why) {
        long now = clock.nowMs();
        if (wrongCodes > 0
                && now - Math.max(lastWrongCodeMs, suspendedUntilMs) > FORGIVEN_AFTER_MS) {
            wrongCodes = 0;
        }
        wrongCodes++;
        lastWrongCodeMs = now;
        long delay = Math.min(LONGEST_DELAY_MS, FIRST_DELAY_MS << Math.min(wrongCodes - 1, 16));
        notBeforeMs = now + delay;
        String detail = why;
        wipeChallenge();
        phase = Phase.SHOWN;
        triesLeft--;
        if (triesLeft <= 0) {
            withdraw();
            detail += "; the code was tried " + TRIES_PER_CODE + " times and is withdrawn";
        } else {
            detail += "; " + triesLeft + " tries left for this code";
        }
        if (wrongCodes > WRONG_CODES_ALLOWED) {
            long suspension = Math.min(LONGEST_SUSPENSION_MS,
                    FIRST_SUSPENSION_MS << Math.min(wrongCodes - WRONG_CODES_ALLOWED - 1, 16));
            suspendedUntilMs = now + suspension;
            if (phase != Phase.IDLE) withdraw();
            log.accept("Code pairing: suspended for " + suspension / 60_000 + " minutes after "
                    + wrongCodes + " wrong codes in a row; no code is shown meanwhile");
        }
        return new Refusal(detail + "; answered after " + delay + " ms", delay);
    }

    /** The refusal of any request while the pairing by code is suspended; null when it is not. */
    private Refusal suspended() {
        long left = suspendedUntilMs - clock.nowMs();
        if (left <= 0) return null;
        return stray("pairing by code is suspended for another " + (left + 999) / 1_000
                + " s after too many wrong codes");
    }

    /**
     * A request that tried no code. It is refused as a wrong code is, after a wait of its
     * own, and changes nothing: neither the wait of anyone else, nor the exchange in
     * progress.
     */
    private static Refusal stray(String why) {
        return new Refusal(why + "; answered after " + FIRST_DELAY_MS + " ms", FIRST_DELAY_MS);
    }

    /**
     * The refusal of a new code while the sender of another connection, which proved its
     * code a moment ago, has yet to hand its key over; null when a new code may be shown.
     */
    private Refusal handingOverElsewhere(Object connection) {
        if (phase != Phase.PROVEN || holder == null || holder == connection) return null;
        return stray("another sender proved its code and is handing its key over");
    }

    /** Waits until the last wrong code has been paid for, whoever tried it. */
    private void awaitTurn() throws PinPairingException {
        for (int round = 0; round < 2; round++) {
            long wait;
            synchronized (this) {
                wait = notBeforeMs - clock.nowMs();
            }
            if (wait <= 0) return;
            pause(wait);
        }
    }

    private void pause(long millis) throws PinPairingException {
        try {
            clock.sleep(millis);
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
            throw new PinPairingException(PinPairingException.Reason.REFUSED, "interrupted");
        }
    }

    // ---- Helpers ----

    private void wipeChallenge() {
        user = null;
        wipe(salt);
        salt = null;
        verifier = null;
        serverPrivate = null;
        serverPublic = null;
    }

    private static void wipe(byte[] bytes) {
        if (bytes != null) Arrays.fill(bytes, (byte) 0);
    }

    private static PinPairingException malformed(String what) {
        return new PinPairingException(PinPairingException.Reason.MALFORMED, what);
    }

    private static byte[] encode(Map<String, Object> reply) {
        try {
            return BplistCodec.write(reply);
        } catch (BplistException impossible) {
            throw new IllegalStateException("A pairing answer cannot be encoded", impossible);
        }
    }

    /**
     * The known fields of a request and the size of what they carry, for the log.
     * Unknown field names are represented by length.
     */
    static String shape(Map<String, Object> message) {
        StringBuilder text = new StringBuilder("{");
        int written = 0;
        for (Map.Entry<String, Object> entry : message.entrySet()) {
            if (written == MAX_LOGGED_FIELDS) {
                text.append(", and ").append(message.size() - written).append(" more");
                break;
            }
            if (written++ > 0) text.append(", ");
            Object value = entry.getValue();
            text.append(loggedName(entry.getKey())).append('=');
            if (value instanceof byte[]) {
                text.append('<').append(((byte[]) value).length).append(" bytes>");
            } else if (value instanceof String) {
                String string = (String) value;
                // "pin" is written because it is the one method served, not because it came.
                text.append(entry.getKey().equals("method") && string.equals("pin") ? "pin"
                        : "<" + string.length() + " characters>");
            } else {
                text.append(value == null ? "null" : value.getClass().getSimpleName());
            }
        }
        return text.append('}').toString();
    }

    private static String loggedName(String name) {
        return switch (name) {
            case "method", "user", "pk", "proof", "epk", "authTag" -> name;
            default -> "<a name of " + name.length() + " characters>";
        };
    }
}
