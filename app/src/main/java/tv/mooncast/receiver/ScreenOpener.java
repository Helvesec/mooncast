package tv.mooncast.receiver;

import android.content.Context;
import android.content.Intent;
import java.util.function.BooleanSupplier;
import java.util.function.LongConsumer;
import java.util.function.LongSupplier;
import tv.mooncast.receiver.airplay.ReceiverLog;

/**
 * Opens one of the screens a sender brings up, and tells the watch of those screens that it
 * was asked for. Used from the main thread only.
 */
final class ScreenOpener {
    private final Context context;
    /** Tells the viewer of a screen the system did not open. */
    private final ScreenAlerts alerts;
    private final ReceiverLog log;
    private final BooleanSupplier musicWake;
    private final LongSupplier musicRequest;
    private final LongConsumer musicAsleep;

    ScreenOpener(Context context, ScreenAlerts alerts, ReceiverLog log,
            BooleanSupplier musicWake, LongSupplier musicRequest, LongConsumer musicAsleep) {
        this.context = context;
        this.alerts = alerts;
        this.log = log;
        this.musicWake = musicWake;
        this.musicRequest = musicRequest;
        this.musicAsleep = musicAsleep;
    }

    /**
     * Opens one of the screens a sender brings up, for the session of {@code sender}; see
     * {@link SessionDesk#openMirrorScreen}.
     *
     * @return whether the request reached Android without a refusal
     */
    boolean open(Class<?> screen, String name, String sender) {
        boolean wake = screen == MusicActivity.class && musicWake.getAsBoolean();
        long id = screen == MusicActivity.class ? musicRequest.getAsLong() : 0;
        MirrorScreenAccess access = alerts.access();
        if (access == MirrorScreenAccess.CAN_BE_GRANTED) {
            log.info("\"Display over other apps\" is not allowed: the " + name
                    + " screen opens only if this app is already in front");
        } else if (access == MirrorScreenAccess.UNAVAILABLE) {
            log.info("This low-memory device cannot allow \"Display over other apps\": the "
                    + name + " screen opens only if this app is already in front");
        }
        if (screen == MusicActivity.class && !wake && !MusicDisplay.lit(context)) {
            musicAsleep.accept(id);
            return false;
        }
        boolean started = true;
        try {
            Intent request = new Intent(context, screen).addFlags(ScreenLaunch.flags(screen));
            if (screen == MusicActivity.class) {
                request.putExtra(MusicDisplay.WAKE, wake).putExtra(MusicDisplay.REQUEST, id);
            }
            context.startActivity(request);
        } catch (RuntimeException refused) {
            started = false;
            log.warn("The " + name + " screen could not be opened", refused);
        }
        alerts.onAsked(screen, name, sender);
        return started;
    }
}
