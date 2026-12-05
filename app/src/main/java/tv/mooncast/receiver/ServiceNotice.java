package tv.mooncast.receiver;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import tv.mooncast.receiver.airplay.ReceiverLog;

/**
 * The notification that keeps the service in the foreground, and what it says of the
 * receiver. Used from the main thread only.
 */
final class ServiceNotice {
    private static final String NOTIFICATION_CHANNEL = "receiver";
    private static final int NOTIFICATION_ID = 1;

    private final Service service;
    /** The place in the foreground, and whether the system refused it since it was told. */
    private final ForegroundPlace foreground;
    private final ReceiverLog log;
    /** What the notification last said, as a string resource; 0 before it said anything. */
    private int notifiedText;

    ServiceNotice(Service service, ForegroundPlace foreground, ReceiverLog log) {
        this.service = service;
        this.foreground = foreground;
        this.log = log;
    }

    /** Puts the service in the foreground, with a notification that says {@code now}. */
    void enter(Readiness now) {
        service.getSystemService(NotificationManager.class).createNotificationChannel(
                new NotificationChannel(NOTIFICATION_CHANNEL,
                        AppLanguage.of(service).getString(R.string.notification_channel),
                        NotificationManager.IMPORTANCE_LOW));
        try {
            service.startForeground(NOTIFICATION_ID, notification(now),
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);
            foreground.onEntered();
        } catch (RuntimeException refused) {
            // Started from a place the system does not allow a foreground service from. The
            // receiver still runs, without the protection of the foreground.
            foreground.onRefused();
            log.warn("The service could not enter the foreground: the home screen says so"
                    + " when it is next opened", refused);
        }
    }

    /** Both service entry points share the existing channel, never the notification id. */
    static String channel(Service service) {
        NotificationManager manager = service.getSystemService(NotificationManager.class);
        if (manager.getNotificationChannel(NOTIFICATION_CHANNEL) == null) {
            manager.createNotificationChannel(new NotificationChannel(NOTIFICATION_CHANNEL,
                    AppLanguage.of(service).getString(R.string.notification_channel),
                    NotificationManager.IMPORTANCE_LOW));
        }
        return NOTIFICATION_CHANNEL;
    }

    /** Only acknowledges a started placement endpoint; never updates the receiver notice. */
    static Notification placementStart(Service service) {
        return new Notification.Builder(service, channel(service))
                .setSmallIcon(R.drawable.app_icon)
                .setContentTitle(AppLanguage.of(service).getString(R.string.app_name))
                .setCategory(Notification.CATEGORY_SERVICE)
                .build();
    }

    /** The receiver is at {@code now}: the notification says so, if it said something else. */
    void follow(Readiness now) {
        if (foreground.held() && notifiedText != notificationText(now)) {
            service.getSystemService(NotificationManager.class)
                    .notify(NOTIFICATION_ID, notification(now));
        }
    }

    private static int notificationText(Readiness now) {
        switch (now.phase) {
            case READY: return R.string.notification_ready;
            case SESSION: return R.string.notification_session;
            case NO_NETWORK: return R.string.notification_no_network;
            default: return R.string.notification_not_ready;
        }
    }

    private Notification notification(Readiness now) {
        notifiedText = notificationText(now);
        // The words in the language of the app, asked now (AppLanguage): the service goes
        // back to the language of the device when its configuration changes under it.
        Context words = AppLanguage.of(service);
        PendingIntent open = PendingIntent.getActivity(service, 0,
                new Intent(service, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(service, NOTIFICATION_CHANNEL)
                .setSmallIcon(R.drawable.app_icon)
                .setContentTitle(now.name)
                .setContentText(words.getString(notifiedText))
                .setContentIntent(open)
                .addAction(ScreenOpenAction.of(words, open))
                .setCategory(Notification.CATEGORY_SERVICE)
                .setOngoing(true)
                .build();
    }
}
