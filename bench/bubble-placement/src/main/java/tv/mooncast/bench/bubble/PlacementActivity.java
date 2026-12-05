package tv.mooncast.bench.bubble;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Binder;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.Settings;
import android.util.Log;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** A small HOME app for manually exercising the public contract on an emulator. */
public final class PlacementActivity extends Activity {
    private static final String TAG = "BubblePlacementBench";
    private static final int[] PREFERRED = {500, 1500, 6000, 8500};
    private static final int[] CARD_REGION = {5000, 1500, 8800, 6300};
    private final IBinder activityLifetime = new Binder();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService calls = Executors.newSingleThreadExecutor();
    private final ServiceConnection connection = new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName name, IBinder binder) {
            service = binder;
            say("Connected. The bench must be the selected HOME app.");
            if (resumed) send("Resume", PREFERRED);
        }
        @Override public void onServiceDisconnected(ComponentName name) {
            service = null;
            say("Disconnected.");
        }
    };
    private IBinder service;
    private boolean bound;
    private volatile boolean resumed;
    private TextView status;
    private Runnable delayed;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        int padding = dp(28);
        column.setPadding(padding, padding, padding, padding);
        TextView title = new TextView(this);
        title.setText("Bubble placement — emulator fixture");
        title.setTextSize(24);
        column.addView(title);
        status = new TextView(this);
        status.setTextSize(18);
        column.addView(status);
        button(column, "Request upper-left area", () -> send("Request", PREFERRED));
        button(column, "Request AirPlay card (V2)", () -> send("Card", CARD_REGION, false, true));
        button(column, "Withdraw area", () -> send("Clear", null));
        button(column, "Too small: use the default corner",
                () -> send("Small", new int[] {500, 1500, 600, 1600}));
        button(column, "Out of screen: ignore the request",
                () -> send("Outside", new int[] {-1, 1500, 6000, 8500}));
        button(column, "Send twelve requests", this::burst);
        button(column, "Open Settings (withdraw on pause)", this::openSettings);
        button(column, "Violate lifecycle: request 3 s after opening Settings", () -> {
            if (delayed != null) main.removeCallbacks(delayed);
            delayed = () -> send("Deliberate background request", PREFERRED, true, false);
            main.postDelayed(delayed, 3000);
            openSettings();
        });
        ScrollView scroll = new ScrollView(this);
        scroll.addView(column);
        setContentView(scroll);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        Intent request = new Intent().setComponent(new ComponentName(
                PlacementClient.PACKAGE, PlacementClient.SERVICE));
        bound = bindService(request, connection, BIND_AUTO_CREATE);
        if (!bound) say("Receiver service not available.");
    }

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        if (service != null) send("Resume", PREFERRED);
    }

    @Override protected void onPause() {
        resumed = false;
        send("Pause: withdraw", null);
        super.onPause();
    }

    @Override protected void onDestroy() {
        if (delayed != null) main.removeCallbacks(delayed);
        send("Destroy: withdraw", null);
        if (bound) unbindService(connection);
        bound = false;
        calls.shutdown();
        super.onDestroy();
    }

    private void send(String action, int[] region) {
        send(action, region, false, false);
    }

    private void send(String action, int[] region, boolean deliberateBackground, boolean card) {
        IBinder binder = service;
        if (binder == null) { say(action + ": not connected"); return; }
        calls.execute(() -> {
            if (region != null && !resumed && !deliberateBackground) {
                say(action + ": activity already paused");
                return;
            }
            try {
                boolean queued = PlacementClient.send(binder, getPackageName(),
                        activityLifetime, region, card);
                say(action + (queued ? ": queued (not a promise of placement)" : ": ignored"));
            } catch (Exception failed) {
                say(action + ": " + failed.getClass().getSimpleName());
            }
        });
    }

    private void burst() {
        for (int i = 0; i < 12; i++) send("Burst " + (i + 1), PREFERRED);
    }

    private void openSettings() {
        try { startActivity(new Intent(Settings.ACTION_SETTINGS)); }
        catch (RuntimeException absent) { say("No Settings activity: leave with Home instead."); }
    }

    private void say(String text) {
        Log.i(TAG, text);
        main.post(() -> { if (!isDestroyed()) status.setText(text); });
    }

    private void button(LinearLayout column, String text, Runnable action) {
        Button button = new Button(this);
        button.setText(text);
        button.setTextSize(18);
        button.setOnClickListener(view -> action.run());
        column.addView(button);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
