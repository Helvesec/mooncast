package tv.mooncast.receiver.harness;

import java.util.function.BooleanSupplier;

/** Bounded waits on a condition, for state that announces its changes to nobody. */
final class Await {
    private Await() {}

    /** Polls {@code condition} until it holds; false if it still does not after {@code timeoutMs}. */
    static boolean until(BooleanSupplier condition, long timeoutMs) throws InterruptedException {
        long deadline = System.nanoTime() + timeoutMs * 1_000_000L;
        while (!condition.getAsBoolean()) {
            if (System.nanoTime() > deadline) return false;
            Thread.sleep(2);
        }
        return true;
    }
}
