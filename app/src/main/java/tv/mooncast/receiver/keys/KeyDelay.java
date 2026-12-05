package tv.mooncast.receiver.keys;

import tv.mooncast.receiver.airplay.ReceiverLog;

/** Measures dispatch delay on Android's uptime clock, without changing key handling. */
public final class KeyDelay {
    private KeyDelay() {}

    public static void screen(int code, long eventMs, long nowMs, ReceiverLog log) {
        long lateMs = nowMs - eventMs;
        if (lateMs > 150) log.info("Key late late_ms=" + lateMs + " code=" + code);
    }

    /** The accessibility route never writes the code or direction of a key. */
    public static void card(long eventMs, long nowMs, ReceiverLog log) {
        long lateMs = nowMs - eventMs;
        if (lateMs > 150) log.info("Key late late_ms=" + lateMs);
    }
}
