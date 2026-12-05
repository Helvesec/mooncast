package tv.mooncast.receiver;

import android.app.Notification;
import android.app.PendingIntent;
import android.content.Context;
import android.graphics.drawable.Icon;

/**
 * The action "Ouvrir" of a notification of the app (design, state 38): it opens what
 * pressing the notification opens. The notification keeps the form the system gives it.
 */
final class ScreenOpenAction {
    private ScreenOpenAction() {}

    static Notification.Action of(Context context, PendingIntent open) {
        return new Notification.Action.Builder(
                Icon.createWithResource(context, R.drawable.app_icon),
                context.getString(R.string.notification_open), open).build();
    }
}
