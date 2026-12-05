package tv.mooncast.receiver;

import android.content.ContentResolver;
import android.database.ContentObserver;
import android.os.Build;
import android.os.Handler;
import android.provider.Settings;
import tv.mooncast.receiver.airplay.ReceiverLog;

/**
 * The name of the device, read where Android keeps it: the "device name" its user sets in
 * the settings of the system. See {@link NameSources} for what stands in for it, and
 * {@link Rename} for what a change of it does.
 */
final class DeviceName {
    private final ContentResolver settings;
    private final String spare;
    private final ReceiverLog log;
    private ContentObserver watcher;

    /** @param spare the name of a receiver whose device has neither a name nor a model */
    DeviceName(ContentResolver settings, String spare, ReceiverLog log) {
        this.settings = settings;
        this.spare = spare;
        this.log = log;
    }

    /** The name the receiver is to be announced under now; {@code imposed} is a bench's. */
    String nameUnder(String imposed) {
        return NameSources.pick(imposed, imposed == null ? inSettings() : null, Build.MODEL,
                spare);
    }

    /** Runs {@code changed} on the thread of {@code main} each time the user renames the device. */
    void watch(Handler main, Runnable changed) {
        ContentObserver observer = new ContentObserver(main) {
            @Override public void onChange(boolean selfChange) {
                changed.run();
            }
        };
        try {
            settings.registerContentObserver(
                    Settings.Global.getUriFor(Settings.Global.DEVICE_NAME), false, observer);
            watcher = observer;
        } catch (RuntimeException refused) {
            // The receiver then keeps the name it started under until its next start.
            log.warn("Changes of the name of the device cannot be watched", refused);
        }
    }

    void close() {
        if (watcher != null) settings.unregisterContentObserver(watcher);
        watcher = null;
    }

    private String inSettings() {
        try {
            return Settings.Global.getString(settings, Settings.Global.DEVICE_NAME);
        } catch (RuntimeException refused) {
            // A system that keeps this setting to itself: the model stands in for it.
            log.warn("The name of the device cannot be read", refused);
            return null;
        }
    }
}
