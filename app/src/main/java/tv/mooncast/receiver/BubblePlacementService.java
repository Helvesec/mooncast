package tv.mooncast.receiver;

import android.app.AppOpsManager;
import android.app.Service;
import android.app.Notification;
import android.content.pm.ServiceInfo;
import android.content.Intent;
import android.os.IBinder;
import tv.mooncast.receiver.bubble.BubblePlacementBinder;

/** Explicit bound endpoint of the cooperative selected-launcher placement contract, version 1. */
public final class BubblePlacementService extends Service {
    private static final int START_NOTIFICATION_ID = 3;
    private BubblePlacementBinder endpoint;

    @Override public void onCreate() {
        super.onCreate();
        endpoint = new BubblePlacementBinder(getSystemService(AppOpsManager.class),
                ((ReceiverApp) getApplication()).bubblePlacement().requests());
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        try {
            // A caller may use startForegroundService even though placement only uses binding.
            Notification notice = ServiceNotice.placementStart(this);
            startForeground(START_NOTIFICATION_ID, notice,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);
        } catch (RuntimeException refused) {
            // A plain background start may not enter the foreground on newer Android.
        } finally {
            stopForeground(STOP_FOREGROUND_REMOVE);
            stopSelf(startId); // Keep an existing binding, but never a started lifetime.
        }
        return START_NOT_STICKY;
    }

    @Override public IBinder onBind(Intent intent) { return endpoint; }

    @Override public void onDestroy() {
        ((ReceiverApp) getApplication()).bubblePlacement().revoke();
        endpoint = null;
        super.onDestroy();
    }
}
