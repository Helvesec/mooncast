package tv.mooncast.receiver;

/**
 * The options of a bench the process of the app runs under: those the service was last
 * asked for, {@link BenchOptions#NONE} until it was asked for any. They last as long as
 * the process, and no longer than it. The service used to hold them itself, which came to
 * the same while nothing ended it before its process; the service of a device held in
 * hand ends a minute after its app was left, and the one that starts when the app is
 * opened again is the receiver of the same trial: same ports, same name, same kind of
 * device, which is itself one of these options.
 *
 * <p>Only the service writes here, and it takes the options of a bench in the debug and
 * trial builds only ({@link BenchBuilds}): in any other build this never holds anything
 * but {@link BenchOptions#NONE}.
 */
final class BenchRun {
    private static volatile BenchOptions options = BenchOptions.NONE;

    private BenchRun() {}

    static BenchOptions options() {
        return options;
    }

    static void keep(BenchOptions asked) {
        options = asked;
    }
}
