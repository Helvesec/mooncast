package tv.mooncast.receiver;

import android.app.Activity;
import android.app.Application;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.PowerManager;
import android.widget.Toast;
import tv.mooncast.receiver.airplay.ReceiverLog;

/**
 * What a {@link ScreenWatch} needs of Android: it hears from the app which of its screens
 * are up, reads whether the app may display over other apps, and tells the viewer by a
 * notification of a channel of its own, important enough to come over what is in front.
 * Pressing the notification, or its action "Ouvrir", opens the home screen, which offers
 * the permission.
 *
 * <p>On a television the viewer is told by a toast as well; see {@link ToastGate}. What is
 * said is put into words by {@link UnshownWords}.
 *
 * <p>Used from the main thread only.
 */
final class ScreenAlerts implements ScreenWatch.Host, Application.ActivityLifecycleCallbacks {
    private static final String CHANNEL = "alerts";
    /** The notification of the service has 1. */
    private static final int NOTIFICATION_ID = 2;

    private final Service service;
    private final Handler main;
    private final ReceiverLog log;
    private final ScreenWatch watch;
    private final NotificationManager notifications;
    private final ToastGate toasts;

    /** @param missed what hears of a screen that did not come; see {@link ScreenWatch.Missed} */
    ScreenAlerts(Service service, Handler main, ReceiverLog log, ScreenWatch.Missed missed) {
        this.service = service;
        this.main = main;
        this.log = log;
        watch = new ScreenWatch(this, missed, log);
        notifications = service.getSystemService(NotificationManager.class);
        toasts = new ToastGate(television());
    }

    void open() {
        service.getApplication().registerActivityLifecycleCallbacks(this);
    }

    void close() {
        service.getApplication().unregisterActivityLifecycleCallbacks(this);
        watch.close();
    }

    /** The system was asked to open {@code screen}; see {@link ScreenWatch#onAsked}. */
    void onAsked(Class<?> screen, String name, String sender) {
        watch.onAsked(screen, name, sender);
    }

    /** What the home screen has to say of a screen that did not come, or null. */
    Unshown unshown() {
        return watch.unshown(access());
    }

    /** The viewer answered the card that said {@code said}; see {@link ScreenWatch#answered}. */
    void answered(Unshown said) {
        watch.answered(said);
    }

    @Override public MirrorScreenAccess access() {
        return OverlayAccess.read(service);
    }

    private boolean television() {
        return service.getPackageManager().hasSystemFeature(PackageManager.FEATURE_LEANBACK);
    }

    @Override public void after(long delayMs, Runnable task) {
        main.postDelayed(task, delayMs);
    }

    @Override public void cancel(Runnable task) {
        main.removeCallbacks(task);
    }

    @Override public void tell(Unshown unshown) {
        if (!notifications.areNotificationsEnabled()) {
            log.info("Notifications are not allowed for this app: only its home screen says"
                    + " what could not be shown");
        }
        // The words in the language of the app, asked now (AppLanguage): the service goes
        // back to the language of the device when its configuration changes under it.
        Context words = AppLanguage.of(service);
        // Each time, so that the settings of the system name the channel in its language.
        notifications.createNotificationChannel(new NotificationChannel(CHANNEL,
                words.getString(R.string.alert_channel), NotificationManager.IMPORTANCE_HIGH));
        UnshownWords.Texts texts = words::getString;
        boolean displayOn = service.getSystemService(PowerManager.class).isInteractive();
        if (toasts.onTold(unshown, displayOn)) toast(unshown);
        String remedy = UnshownWords.remedy(texts, unshown);
        PendingIntent home = PendingIntent.getActivity(service, NOTIFICATION_ID,
                new Intent(service, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        notifications.notify(NOTIFICATION_ID, new Notification.Builder(service, CHANNEL)
                .setSmallIcon(R.drawable.app_icon)
                .setContentTitle(UnshownWords.what(texts, unshown))
                .setContentText(remedy)
                .setStyle(new Notification.BigTextStyle().bigText(remedy))
                .setContentIntent(home)
                .addAction(ScreenOpenAction.of(words, home))
                .setCategory(Notification.CATEGORY_ERROR)
                .setAutoCancel(true)
                .build());
    }

    @Override public void takeBack() {
        toasts.onTakenBack();
        notifications.cancel(NOTIFICATION_ID);
    }

    /**
     * The display came on: a toast that would have gone by in the dark is shown now, to
     * whoever turned the device on.
     */
    void onDisplayOn() {
        // A permission given meanwhile takes back all that was told, that toast with it.
        unshown();
        Unshown kept = toasts.onDisplayOn();
        if (kept == null) return;
        log.info("The device woke up: the viewer is told by a toast of the screen that did"
                + " not come while it slept (" + kept + ")");
        toast(kept);
    }

    private void toast(Unshown unshown) {
        UnshownWords.Texts texts = AppLanguage.of(service)::getString;
        Toast.makeText(service, UnshownWords.toast(texts, unshown), Toast.LENGTH_LONG).show();
    }

    @Override public void onActivityStarted(Activity started) {
        if (started instanceof MainActivity) {
            watch.onHomeUp();
        } else {
            watch.onUp(started.getClass());
        }
    }

    @Override public void onActivityStopped(Activity stopped) {
        watch.onDown(stopped.getClass());
    }

    @Override public void onActivityCreated(Activity created, Bundle savedState) {}

    @Override public void onActivityResumed(Activity resumed) {}

    @Override public void onActivityPaused(Activity paused) {}

    @Override public void onActivitySaveInstanceState(Activity saved, Bundle state) {}

    @Override public void onActivityDestroyed(Activity destroyed) {}
}
