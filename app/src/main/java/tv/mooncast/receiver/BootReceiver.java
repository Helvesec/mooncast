package tv.mooncast.receiver;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * Starts the receiver when the device has booted and when the app was updated, so that it
 * is found without opening the app: on a television, and on no other device. What starts
 * it, and where, is {@link ClosedStart}; this is its hold on the system.
 */
public final class BootReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        LogcatLog log = new LogcatLog();
        ClosedStart.on(intent.getAction(), new ClosedStart.Device() {
            @Override public DeviceKind kind() {
                return ThisDevice.kind(context);
            }

            @Override public void startService() {
                context.startForegroundService(new Intent(context, ReceiverService.class));
            }

            @Override public void keepRefusal() {
                new ForegroundPlace(new RefusalMark(context.getFilesDir(), log))
                        .onStartRefused();
            }
        }, log);
    }
}
