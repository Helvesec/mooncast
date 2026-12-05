package tv.mooncast.receiver;

/** The text of the app the home screen tells in how long the receiver lives. */
final class LifetimeWords {
    private LifetimeWords() {}

    /**
     * What the home screen says on a device of {@code kind}, as a string resource: that
     * the receiver stays active while the app is open, where it ends with the app; 0, for
     * nothing, on a television, whose receiver is there like the television.
     */
    static int text(DeviceKind kind) {
        return Lifetime.endsWithApp(kind) ? R.string.lifetime_while_open : 0;
    }
}
