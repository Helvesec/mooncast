package tv.mooncast.receiver;

/**
 * The kind of device the app runs on, which decides how long its receiver lives; see
 * {@link Lifetime}. A television, or a box plugged into one, stays where it is and on the
 * network of its home: its receiver is there for whoever wants it, like the television. A
 * telephone or a tablet goes out with its owner and joins the networks it meets, where a
 * receiver nobody asked for has no business being announced.
 */
enum DeviceKind {
    /** A television or a box: the receiver starts with the device and lives on. */
    TELEVISION("television"),
    /** A telephone or a tablet: the receiver lives while the app is open. */
    HANDHELD("handheld");

    /** The name a bench imposes the kind by, and the log tells it by. */
    final String word;

    DeviceKind(String word) {
        this.word = word;
    }

    /**
     * The kind of a device, from what its system says of it.
     *
     * @param televisionMode whether the mode of its interface is the television
     * @param televisionLauncher whether it declares the launcher of a television
     *     ({@code android.software.leanback}): some boxes do, whose interface says another
     *     mode
     */
    static DeviceKind of(boolean televisionMode, boolean televisionLauncher) {
        return televisionMode || televisionLauncher ? TELEVISION : HANDHELD;
    }

    /** The kind {@code word} names, or null when it names none. */
    static DeviceKind named(String word) {
        for (DeviceKind kind : values()) {
            if (kind.word.equals(word)) return kind;
        }
        return null;
    }
}
