package tv.mooncast.receiver.protocol;

/** The time a pairing by code is measured with, and the wait that slows a guesser down. */
public interface PairingClock {
    long nowMs();

    void sleep(long millis) throws InterruptedException;

    PairingClock SYSTEM = new PairingClock() {
        @Override public long nowMs() { return System.nanoTime() / 1_000_000L; }
        @Override public void sleep(long millis) throws InterruptedException {
            Thread.sleep(millis);
        }
    };
}
