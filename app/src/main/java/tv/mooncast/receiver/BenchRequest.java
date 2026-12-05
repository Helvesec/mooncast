package tv.mooncast.receiver;

/**
 * Reads the options of a bench out of a start request, which carries them as extras under
 * the names of {@link BenchOptions}. An option the request does not carry is the ordinary
 * receiver's, whatever an earlier request asked for.
 */
final class BenchRequest {
    /** The extras of a start request. */
    interface Extras {
        boolean has(String name);

        /** The number under {@code name}; asked only of an extra the request has. */
        int number(String name);

        /** The text under {@code name}, or null when the request has none. */
        String text(String name);

        /** The yes or no under {@code name}, or {@code absent} when the request has none. */
        boolean flag(String name, boolean absent);
    }

    private static final String[] NAMES = {
        BenchOptions.EXTRA_CONTROL_PORT, BenchOptions.EXTRA_SESSION_PORTS,
        BenchOptions.EXTRA_TRUST_PROXY_HEADER, BenchOptions.EXTRA_MEDIA_PLAYBACK,
        BenchOptions.EXTRA_START_HOLD_MS, BenchOptions.EXTRA_READ_AS_LOADED,
        BenchOptions.EXTRA_TRACK_INFO, BenchOptions.EXTRA_PLAYER, BenchOptions.EXTRA_NAME,
        BenchOptions.EXTRA_REQUIRE_CODE, BenchOptions.EXTRA_DEVICE_KIND,
        BenchOptions.EXTRA_PAUSED_AWAKE_MS, BenchOptions.EXTRA_LITTLE_MEMORY,
        BenchOptions.EXTRA_REMOTE_SCREEN, BenchOptions.EXTRA_SETTINGS_PACKAGE,
    };

    private BenchRequest() {}

    /**
     * The options {@code extras} ask for, or null when they name none of them: the receiver
     * then keeps the options it runs under.
     */
    static BenchOptions read(Extras extras) throws InvalidBenchOptionException {
        if (!asksForAny(extras)) return null;
        return BenchOptions.parse(numberOrNull(extras, BenchOptions.EXTRA_CONTROL_PORT),
                extras.text(BenchOptions.EXTRA_SESSION_PORTS),
                extras.flag(BenchOptions.EXTRA_TRUST_PROXY_HEADER, false),
                extras.flag(BenchOptions.EXTRA_MEDIA_PLAYBACK, true),
                numberOrNull(extras, BenchOptions.EXTRA_START_HOLD_MS),
                extras.flag(BenchOptions.EXTRA_READ_AS_LOADED, false),
                extras.text(BenchOptions.EXTRA_PLAYER))
                .withTrackInfo(extras.flag(BenchOptions.EXTRA_TRACK_INFO, true))
                .withName(extras.text(BenchOptions.EXTRA_NAME))
                // Three states: required, required of none, or the rule of the app.
                .withRequiredCode(extras.has(BenchOptions.EXTRA_REQUIRE_CODE)
                        ? extras.flag(BenchOptions.EXTRA_REQUIRE_CODE, false) : null)
                .withDeviceKind(extras.text(BenchOptions.EXTRA_DEVICE_KIND))
                .withLittleMemory(extras.flag(BenchOptions.EXTRA_LITTLE_MEMORY, false))
                .withRemoteScreen(extras.text(BenchOptions.EXTRA_REMOTE_SCREEN),
                        extras.text(BenchOptions.EXTRA_SETTINGS_PACKAGE))
                .withPausedAwake(numberOrNull(extras, BenchOptions.EXTRA_PAUSED_AWAKE_MS));
    }

    private static boolean asksForAny(Extras extras) {
        for (String name : NAMES) {
            if (extras.has(name)) return true;
        }
        return false;
    }

    private static Integer numberOrNull(Extras extras, String name) {
        return extras.has(name) ? extras.number(name) : null;
    }
}
