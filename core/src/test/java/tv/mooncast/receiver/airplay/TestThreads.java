package tv.mooncast.receiver.airplay;

import tv.mooncast.receiver.net.ServingThreads;

/** The threads of what a test makes outside a session: a fault of one is printed, and closes nothing. */
final class TestThreads {
    private TestThreads() {}

    static ServingThreads printing() {
        return new ServingThreads((line, fault) -> {
            System.err.println(line);
            fault.printStackTrace();
        }, () -> { });
    }
}
