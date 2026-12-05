package tv.mooncast.receiver;

/**
 * The builds of the app that honour what a bench asks of it: its options, a crash on
 * request. They were the debuggable builds; but the runtime of Android runs no code compiled
 * ahead of time in a debuggable app, and a duration judged there is not the duration of the
 * app (on the bench, the same code, the relay rewrites the first list of a long video ten
 * to twenty times slower in a debuggable build).
 * The trial build is not debuggable and honours the bench, so that what is measured is what
 * the runtime runs. The release build honours nothing: trusting a relay header lets whoever
 * connects name any sender address.
 *
 * <p>A build is named by its type, as {@code BuildConfig.BUILD_TYPE} gives it. Any type not
 * named here honours nothing.
 */
final class BenchBuilds {
    /** The build type that is not debuggable and honours the bench (app/build.gradle). */
    static final String TRIAL = "trial";
    private static final String DEBUG = "debug";

    private BenchBuilds() {}

    /** Whether this build, of the type its {@code BuildConfig} names, honours a bench. */
    static boolean thisBuildHonoursBench() {
        return honoursBench(BuildConfig.BUILD_TYPE);
    }

    /** Whether the build of type {@code buildType} honours what a bench asks of it. */
    static boolean honoursBench(String buildType) {
        return DEBUG.equals(buildType) || TRIAL.equals(buildType);
    }
}
