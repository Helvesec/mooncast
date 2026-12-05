package tv.mooncast.receiver.media;

import java.io.IOException;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.security.cert.CertPathValidatorException;
import java.security.cert.CertificateException;
import java.security.cert.CertificateNotYetValidException;
import javax.net.ssl.SSLException;
import javax.net.ssl.SSLPeerUnverifiedException;
import tv.mooncast.receiver.airplay.SenderRefusalException;

/**
 * Which {@link FailureCause} an error is, from what was at the bottom of it. media3
 * gives a number, the status a server answered when one did, and the exceptions the
 * error came from; the fetch of the relay gives an exception, and the sender it asks a
 * reason. The numbers read here are
 * those of {@code androidx.media3.common.PlaybackException}, written out so that the
 * rule is tested without media3.
 */
final class Failures {
    /** How far down what an error came from is looked at. */
    private static final int DEPTH = 12;

    private Failures() {}

    /**
     * Why media3 gave a video up.
     *
     * @param code the error code of media3
     * @param guarded the reading was refused by a guard of this app, for protected content
     * @param status what a server answered instead of the video, or 0 when none did
     * @param thrown what the error came from, or null
     * @param nowMs the time by the clock of the device, in milliseconds since 1970
     */
    static FailureCause ofMedia3(int code, boolean guarded, int status, Throwable thrown,
            long nowMs) {
        // 6000 to 6999: rights that media3 was asked to manage, which nothing here does.
        if (guarded || code >= 6000 && code <= 6999) return FailureCause.PROTECTED;
        if (status > 0) return FailureCause.answered(status);
        FailureCause certificate = certificate(thrown, nowMs);
        if (certificate != null) return certificate;
        // 2004 without a status, and 2005: its server, or its address, has no such thing.
        if (code == 2004 || code == 2005) return FailureCause.NOT_FOUND;
        // 2000 to 2999: fetching. 1003 is media3 tired of waiting for something.
        if (code >= 2000 && code <= 2999 || code == 1003) return FailureCause.UNREACHABLE;
        // 4006: the system took the decoder back; it did not reject the format.
        if (code == 4006) return FailureCause.DECODER_RECLAIMED;
        // 3000 to 5999: a container, a playlist, a decoder or a sound output that does
        // not take what the video is made of.
        if (code >= 3000 && code <= 5999) return FailureCause.UNSUPPORTED;
        return unreached(thrown) ? FailureCause.UNREACHABLE : FailureCause.OTHER;
    }

    /**
     * Why a playlist could not be fetched from the web for the relay.
     *
     * @param nowMs the time by the clock of the device, in milliseconds since 1970
     */
    static FailureCause ofFetch(IOException thrown, long nowMs) {
        if (thrown instanceof WebFetch.AnsweredException) {
            return FailureCause.answered(((WebFetch.AnsweredException) thrown).status);
        }
        FailureCause certificate = certificate(thrown, nowMs);
        if (certificate != null) return certificate;
        return unreached(thrown) ? FailureCause.UNREACHABLE : FailureCause.OTHER;
    }

    /**
     * Why a sender did not give a resource of its video to the relay. One that said
     * nothing, because it has no channel open, was not reached on it or did not answer
     * in time, is a server that is not reached: the network between the two may be
     * lost, and may come back. One that answered no, or was asked for what no sender
     * gives, is no better for being asked again.
     */
    static FailureCause ofSender(SenderRefusalException.Reason reason) {
        switch (reason) {
            case NO_CHANNEL:
            case NOT_SENT:
            case CHANNEL_CLOSED:
            case TIMED_OUT:
                return FailureCause.UNREACHABLE;
            default:
                return FailureCause.OTHER;
        }
    }

    /**
     * The cause when a certificate was refused, null when none was: the clock of the
     * device when it seems wrong ({@link ClockDoubt}), or when the certificate was
     * refused as one that is not valid yet, which no server is given; the certificate
     * of the server otherwise. One refused as expired is not blamed on a clock that
     * may be ahead: it is far more often the certificate that was not renewed.
     */
    private static FailureCause certificate(Throwable thrown, long nowMs) {
        boolean refused = false;
        for (int depth = 0; thrown != null && depth < DEPTH; depth++) {
            if (thrown instanceof CertificateNotYetValidException
                    || thrown instanceof CertPathValidatorException
                    && ((CertPathValidatorException) thrown).getReason()
                            == CertPathValidatorException.BasicReason.NOT_YET_VALID) {
                return FailureCause.CLOCK;
            }
            refused |= thrown instanceof CertificateException
                    || thrown instanceof CertPathValidatorException
                    || thrown instanceof SSLPeerUnverifiedException;
            thrown = thrown.getCause();
        }
        if (!refused) return null;
        return ClockDoubt.seemsWrong(nowMs) ? FailureCause.CLOCK : FailureCause.UNTRUSTED;
    }

    /** True when the server was not reached, or the connection to it was lost. */
    private static boolean unreached(Throwable thrown) {
        for (int depth = 0; thrown != null && depth < DEPTH; depth++) {
            // A SocketException is also a connection refused, and a host with no route to it.
            if (thrown instanceof UnknownHostException || thrown instanceof SocketException
                    || thrown instanceof SocketTimeoutException
                    || thrown instanceof SSLException) {
                return true;
            }
            thrown = thrown.getCause();
        }
        return false;
    }
}
