package tv.mooncast.receiver;

import tv.mooncast.receiver.airplay.ReceiverName;

/**
 * Where the name of the receiver comes from. The app has no setting of its own: its name
 * is the one the user gave the device in the settings of Android, which is also what the
 * other devices of the house already call it. A device that was given none is announced
 * as its model, and one that does not tell its model under the name the app always had.
 * A source counts only when something of it can be announced (see {@link ReceiverName}).
 */
final class NameSources {
    /** What a device says of a model it does not know, as {@code android.os.Build.UNKNOWN}. */
    static final String UNKNOWN_MODEL = "unknown";

    private NameSources() {}

    /**
     * The name to announce, as the core will announce it.
     *
     * @param imposed the name a bench imposes, or null: the ordinary case
     * @param deviceName the name of the device in the settings of Android, or null
     * @param model the model of the device as its maker names it, or null
     * @param spare the name of a receiver that has no other; it can be announced
     */
    static String pick(String imposed, String deviceName, String model, String spare) {
        String named = announceable(imposed);
        if (named == null) named = announceable(deviceName);
        if (named == null && !UNKNOWN_MODEL.equals(model)) named = announceable(model);
        return named == null ? spare : named;
    }

    /** What is announced of {@code source}, or null when it is absent or nothing is. */
    private static String announceable(String source) {
        if (source == null) return null;
        String name = ReceiverName.announceable(source);
        return name.isEmpty() ? null : name;
    }
}
