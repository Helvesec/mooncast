package tv.mooncast.receiver.card;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.view.KeyEvent;
import tv.mooncast.receiver.LogcatLog;
import tv.mooncast.receiver.MediaActivity;
import tv.mooncast.receiver.keys.OkPress;

/** The card window's keys: Back belongs to the card; other unhandled keys to its screen. */
final class CardDialog extends Dialog {
    private final Activity activity;
    private final Runnable back;

    CardDialog(Context context, int theme, Activity activity, Runnable back) {
        super(context, theme);
        this.activity = activity;
        this.back = back;
    }

    @SuppressWarnings("deprecation")
    @Override public void onBackPressed() { back.run(); }

    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        if (activity != null && OkPress.afterCardOpen(event, activity instanceof MediaActivity,
                new LogcatLog())) return true;
        return super.dispatchKeyEvent(event);
    }

    @Override public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode != KeyEvent.KEYCODE_BACK && activity != null
                && activity.onKeyDown(keyCode, event)) return true;
        return super.onKeyDown(keyCode, event);
    }

    @Override public boolean onKeyUp(int keyCode, KeyEvent event) {
        if (keyCode != KeyEvent.KEYCODE_BACK && activity != null
                && activity.onKeyUp(keyCode, event)) return true;
        return super.onKeyUp(keyCode, event);
    }
}
