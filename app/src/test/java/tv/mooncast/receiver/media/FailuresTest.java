package tv.mooncast.receiver.media;

import static org.junit.Assert.assertEquals;

import java.io.IOException;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.security.cert.CertPathValidatorException;
import java.security.cert.CertificateException;
import java.security.cert.CertificateExpiredException;
import java.security.cert.CertificateNotYetValidException;
import javax.net.ssl.SSLHandshakeException;
import javax.net.ssl.SSLPeerUnverifiedException;
import org.junit.Test;
import tv.mooncast.receiver.airplay.SenderRefusalException;

/**
 * Which cause the screen is given for which error: the numbers are those media3 gave on
 * the bench for each kind of video it gave up, the exceptions those Android throws.
 */
public class FailuresTest {
    /** A day the clock of a device may well say: after the rule of the clock was written. */
    private static final long NOW = ClockDoubt.WRITTEN_MS + 86_400_000L;
    /** What a television that lost its time says: 1 January 2019. */
    private static final long LOST = 1_546_340_400_000L;

    private static FailureCause media3(int code) {
        return Failures.ofMedia3(code, false, 0, null, NOW);
    }

    private static FailureCause media3(int code, boolean guarded, int status,
            Throwable thrown) {
        return Failures.ofMedia3(code, guarded, status, thrown, NOW);
    }

    /** What Android throws for a certificate it refuses, down to why. */
    private static Throwable handshake(Throwable why) {
        return new IOException("Unable to connect", new SSLHandshakeException(
                "Chain validation failed").initCause(new CertificateException(
                        "Chain validation failed", why)));
    }

    @Test public void aFormatOrACodingThisDeviceDoesNotReadIsUnsupported() {
        // An AIFF file, read as a file and then as a playlist: 3003, then 3002.
        assertEquals(FailureCause.UNSUPPORTED, media3(3003));
        assertEquals(FailureCause.UNSUPPORTED, media3(3002));
        assertEquals(FailureCause.UNSUPPORTED, media3(3001));
        assertEquals(FailureCause.UNSUPPORTED, media3(3004));
        // HEVC Main 10 on the emulator: 4003. No decoder at all: 4001.
        assertEquals(FailureCause.UNSUPPORTED, media3(4003));
        assertEquals(FailureCause.UNSUPPORTED, media3(4001));
        assertEquals(FailureCause.UNSUPPORTED, media3(4005));
        assertEquals(FailureCause.UNSUPPORTED, media3(5001));
    }

    @Test public void protectedContentIsToldAsSuchWhoeverRefusedIt() {
        // A guard of the app refused the reading: the number is that of any other playlist.
        assertEquals(FailureCause.PROTECTED, media3(3004, true, 0, null));
        assertEquals(FailureCause.PROTECTED, media3(3003, true, 0, null));
        // media3 found rights to manage, and was given nothing to manage them with.
        assertEquals(FailureCause.PROTECTED, media3(6001));
        assertEquals(FailureCause.PROTECTED, media3(6000));
        assertEquals(FailureCause.PROTECTED, media3(6008));
    }

    @Test public void aDecoderReclaimedByTheSystemIsNotAnUnsupportedFormat() {
        assertEquals(FailureCause.DECODER_RECLAIMED, media3(4006));
        for (int code = 4001; code <= 4005; code++) {
            assertEquals("decoder error " + code, FailureCause.UNSUPPORTED, media3(code));
        }
    }

    @Test public void aReclaimedDecoderDoesNotHideAProtectionOrServerRefusal() {
        assertEquals(FailureCause.PROTECTED, media3(4006, true, 0, null));
        assertEquals(FailureCause.REFUSED, media3(4006, false, 403, null));
        assertEquals(FailureCause.UNTRUSTED,
                media3(4006, false, 0, handshake(new CertificateExpiredException())));
    }

    @Test public void aServerThatDeniesAccessOrSaysTheLinkIsGoneRefusedTheVideo() {
        for (int status : new int[] {401, 403, 407, 410, 451}) {
            assertEquals("answered " + status, FailureCause.REFUSED,
                    media3(2004, false, status, null));
            assertEquals(FailureCause.REFUSED, FailureCause.answered(status));
        }
    }

    @Test public void aServerThatHasNothingAtTheAddressDidNotFindTheVideo() {
        assertEquals(FailureCause.NOT_FOUND, media3(2004, false, 404, null));
        assertEquals(FailureCause.NOT_FOUND, media3(2004, false, 400, null));
        assertEquals(FailureCause.NOT_FOUND, media3(2004, false, 416, null));
        // A bad status that nobody read, and a file that is not there.
        assertEquals(FailureCause.NOT_FOUND, media3(2004));
        assertEquals(FailureCause.NOT_FOUND, media3(2005));
    }

    @Test public void aServerThatDoesNotAnswerOrANetworkThatIsLostIsUnreachable() {
        assertEquals(FailureCause.UNREACHABLE, media3(2001));
        assertEquals(FailureCause.UNREACHABLE, media3(2002));
        assertEquals(FailureCause.UNREACHABLE, media3(2000));
        assertEquals(FailureCause.UNREACHABLE, media3(1003));
        for (int status : new int[] {408, 429, 500, 502, 503, 504}) {
            assertEquals("answered " + status, FailureCause.UNREACHABLE,
                    media3(2004, false, status, null));
        }
        // An error media3 has no number for, that came from the network all the same.
        assertEquals(FailureCause.UNREACHABLE, media3(1000, false, 0,
                new IllegalStateException(new UnknownHostException("cdn.example"))));
        assertEquals(FailureCause.UNREACHABLE, media3(1000, false, 0,
                new IOException(new ConnectException("Connection refused"))));
    }

    /**
     * A television whose clock went back to the day it was made refuses every
     * certificate as one that starts in the future: the viewer is told to set the clock.
     */
    @Test public void aCertificateRefusedAsNotValidYetIsTheClockOfTheDevice() {
        assertEquals(FailureCause.CLOCK, media3(2001, false, 0, handshake(
                new CertPathValidatorException("timestamp check failed",
                        new CertificateNotYetValidException("Certificate not valid until "
                                + "Tue Sep 01 02:00:00 GMT 2026 (compared to Thu Jan 01 "
                                + "01:03:20 GMT 2015)")))));
        // By its reason alone, when nothing is under it.
        assertEquals(FailureCause.CLOCK, media3(2001, false, 0, handshake(
                new CertPathValidatorException("timestamp check failed", null, null, -1,
                        CertPathValidatorException.BasicReason.NOT_YET_VALID))));
        assertEquals(FailureCause.CLOCK,
                Failures.ofFetch((IOException) handshake(
                        new CertificateNotYetValidException()), NOW));
    }

    /**
     * What the bench's emulator threw with its clock set to 1 January 2019, for a public
     * stream whose certificate is good: nothing of a date. The clock is judged by itself.
     */
    @Test public void aCertificateRefusedWhileTheClockSaysADayBeforeThisRuleIsTheClock() {
        Throwable thrown = handshake(new CertPathValidatorException(
                "Trust anchor for certification path not found."));
        assertEquals(FailureCause.CLOCK, Failures.ofMedia3(2001, false, 0, thrown, LOST));
        assertEquals(FailureCause.CLOCK, Failures.ofMedia3(2001, false, 0, thrown, 0));
        assertEquals(FailureCause.CLOCK,
                Failures.ofMedia3(2001, false, 0, thrown, ClockDoubt.WRITTEN_MS - 1));
        assertEquals(FailureCause.UNTRUSTED,
                Failures.ofMedia3(2001, false, 0, thrown, ClockDoubt.WRITTEN_MS));
        assertEquals(FailureCause.CLOCK, Failures.ofFetch((IOException) thrown, LOST));
        // A wrong clock is the reason of nothing else: only a certificate is dated.
        assertEquals(FailureCause.UNREACHABLE, Failures.ofMedia3(2001, false, 0,
                new IOException(new java.net.ConnectException("refused")), LOST));
        assertEquals(FailureCause.NOT_FOUND, Failures.ofMedia3(2004, false, 404, null, LOST));
        assertEquals(FailureCause.UNSUPPORTED, Failures.ofMedia3(4003, false, 0, null, LOST));
    }

    /** An expired certificate is far more often the server's doing than a clock ahead. */
    @Test public void aCertificateRefusedForAnythingElseIsNotBlamedOnTheClock() {
        assertEquals(FailureCause.UNTRUSTED, media3(2001, false, 0, handshake(
                new CertPathValidatorException("timestamp check failed",
                        new CertificateExpiredException("Certificate expired at ...")))));
        assertEquals(FailureCause.UNTRUSTED, media3(2001, false, 0, handshake(
                new CertPathValidatorException("Trust anchor for certification path not found."))));
        assertEquals(FailureCause.UNTRUSTED, media3(2001, false, 0,
                new IOException(new SSLPeerUnverifiedException("Hostname not verified"))));
    }

    /** A handshake that broke for no certificate is a connection that was not made. */
    @Test public void aSecureConnectionThatBrokeWithoutACertificateRefusedIsUnreachable() {
        assertEquals(FailureCause.UNREACHABLE, media3(2001, false, 0,
                new IOException(new SSLHandshakeException("connection closed by peer"))));
    }

    @Test public void whatSaysNothingOfWhyIsToldAsNothingMore() {
        assertEquals(FailureCause.OTHER, media3(1000));
        assertEquals(FailureCause.OTHER, media3(1002));
        assertEquals(FailureCause.OTHER, media3(7000));
        assertEquals(FailureCause.OTHER, media3(1000, false, 0,
                new IllegalStateException("playback stuck")));
        assertEquals(FailureCause.OTHER, FailureCause.answered(302));
    }

    /** A sender that is silent may be heard again; one that says no says it again. */
    @Test public void aSenderThatSaysNothingIsNotReachedAndOneThatSaysNoIsNot() {
        for (SenderRefusalException.Reason silent : new SenderRefusalException.Reason[] {
                SenderRefusalException.Reason.NO_CHANNEL,
                SenderRefusalException.Reason.NOT_SENT,
                SenderRefusalException.Reason.CHANNEL_CLOSED,
                SenderRefusalException.Reason.TIMED_OUT}) {
            assertEquals(silent.name(), FailureCause.UNREACHABLE, Failures.ofSender(silent));
        }
        for (SenderRefusalException.Reason said : new SenderRefusalException.Reason[] {
                SenderRefusalException.Reason.REFUSED,
                SenderRefusalException.Reason.VIDEO_OVER,
                SenderRefusalException.Reason.BAD_ADDRESS}) {
            assertEquals(said.name(), FailureCause.OTHER, Failures.ofSender(said));
        }
        assertEquals("a reason added to the core is placed here on purpose", 7,
                SenderRefusalException.Reason.values().length);
    }

    @Test public void aPlaylistTheRelayCannotFetchIsToldByWhatTheWebDid() {
        assertEquals(FailureCause.REFUSED,
                Failures.ofFetch(new WebFetch.AnsweredException(403), NOW));
        assertEquals(FailureCause.NOT_FOUND,
                Failures.ofFetch(new WebFetch.AnsweredException(404), NOW));
        assertEquals(FailureCause.UNREACHABLE,
                Failures.ofFetch(new WebFetch.AnsweredException(503), NOW));
        assertEquals(FailureCause.UNREACHABLE,
                Failures.ofFetch(new SocketTimeoutException("Read timed out"), NOW));
        assertEquals(FailureCause.UNREACHABLE,
                Failures.ofFetch(new UnknownHostException("x"), NOW));
        // Too large, or no playlist: nothing the viewer can do anything about.
        assertEquals(FailureCause.OTHER, Failures.ofFetch(new IOException("no playlist"), NOW));
    }
}
