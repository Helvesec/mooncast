package tv.mooncast.receiver;

/** A deliberate opening of the app grants one music request, not each later service binding. */
final class HomeMusicOpening {
    private boolean requested;

    void read(boolean restored, int flags, boolean returningFromSettings) {
        requested = !returningFromSettings && LaunchRequest.isNew(restored, flags);
    }

    boolean take() {
        boolean pending = requested;
        requested = false;
        return pending;
    }
}
