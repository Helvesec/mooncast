package tv.mooncast.receiver;

import java.security.GeneralSecurityException;

/** One control connection's authenticated legacy media-key exchange. */
public interface MirrorMediaKeyExchange extends AutoCloseable {
    /** Processes one complete FPLY request in protocol order and returns its complete reply. */
    byte[] acceptFpSetup(byte[] request) throws GeneralSecurityException;

    /** Returns a fresh 16-byte key only after the FPLY confirmation and ekey authenticate. */
    byte[] unwrapMediaKey(byte[] ekey) throws GeneralSecurityException;

    @Override void close();

    @FunctionalInterface
    interface Factory {
        MirrorMediaKeyExchange create();
    }
}
