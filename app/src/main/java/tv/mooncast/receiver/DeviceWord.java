package tv.mooncast.receiver;

import android.content.Context;

/**
 * The words a card names this device by, where the design says "la TV"
 * (states 4, 36 and 46): "Connectez la TV et votre appareil au même réseau", "Son coupé sur
 * la TV", "Vérifiez la date de la TV". A telephone or a tablet is not a TV:
 * the texts take the words of {@link #of(DeviceKind, int)} where the design wrote them,
 * each with its own article, so that no language has to join it to the word before.
 */
final class DeviceWord {
    /**
     * The smallest width, in dp, from which a handheld device is a tablet: the width Android
     * itself takes for the layouts of a tablet ({@code sw600dp}).
     */
    static final int TABLET_WIDTH_DP = 600;

    private DeviceWord() {}

    /**
     * The text, as a string resource, that names a device of {@code kind} whose screen is
     * {@code smallestWidthDp} wide at its narrowest.
     */
    static int of(DeviceKind kind, int smallestWidthDp) {
        if (kind == DeviceKind.TELEVISION) return R.string.device_television;
        return smallestWidthDp >= TABLET_WIDTH_DP ? R.string.device_tablet
                : R.string.device_telephone;
    }

    /** The words that name this device, in the language of the app. */
    static String of(Context context) {
        return context.getString(of(ThisDevice.kind(context),
                context.getResources().getConfiguration().smallestScreenWidthDp));
    }
}
