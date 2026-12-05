package tv.mooncast.receiver;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.content.Intent;
import android.content.pm.ResolveInfo;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.accessibility.AccessibilityEvent;
import java.util.ArrayList;
import java.util.List;
import tv.mooncast.receiver.music.CardReach;
import tv.mooncast.receiver.keys.KeyDelay;
import tv.mooncast.receiver.music.Launchers;

/**
 * The service of accessibility the viewer may turn on, once, in the settings of Android, so
 * that Down at the bottom of the launcher gives the card of the music laid over it the remote.
 * Android lets no window laid
 * over another app hear the keys meant for that app; a service of accessibility hears them
 * first. Android starts it only once the viewer turned it on; without it nothing changes.
 *
 * <p>What it asks for and reads is bounded, and the tests hold it (CardRemoteServiceTest):
 * <ul>
 *   <li>it asks for no content of the screens: it never reads what a window shows;
 *   <li>at rest it hears only that a window came in front, and which app it is of, as the
 *       description the viewer reads in the settings says: the launcher comes in front before
 *       the card is laid, as the viewer leaves the screen of the music, and this is how the
 *       service knows it is there. While a card of the music is laid, it asks for the keys and
 *       for the moves of the focus too, and gives them up as the card goes
 *       ({@link CardRemoteLink});
 *   <li>of an event it reads its type and its app; of a key its code, whether it went down,
 *       its repeats and its time. Its key diagnostics record only elapsed milliseconds, as
 *       {@code Key late late_ms=N} or {@code Key duplicate_ok interval_ms=N};
 *   <li>it writes no file: Android turns it off when MoonCast is stopped by force, and the
 *       home card offers it again at each opening of the app while it is off
 *       ({@link RemoteOffer});
 *   <li>stopped, or dead with the app, it holds no key: the remote is the launcher's again;
 *   <li>on a telephone or a tablet it turns itself off.
 * </ul>
 * What it does with what it hears is {@link CardRemoteHearing}'s, which hands it on to
 * {@link CardReach} (when the card takes the remote) and to the card ({@link LaidCardRemote}).
 * This class only reads what Android gives it, and asks Android for it.
 */
public final class CardRemoteService extends AccessibilityService
        implements CardRemoteLink.Service {
    private final Handler main = new Handler(Looper.getMainLooper());
    private final CardRemoteLink link = CardRemoteLink.ON_MAIN;
    private CardRemoteHearing hearing;

    @Override protected void onServiceConnected() {
        LogcatLog log = new LogcatLog();
        if (ThisDevice.kind(this) != DeviceKind.TELEVISION) {
            log.info("The service of the card's remote is for a television: it turns itself off");
            disableSelf();
            return;
        }
        hearing = new CardRemoteHearing(getPackageName(), main::postDelayed, link);
        log.info("The service of the card's remote is on");
        link.connected(this);
        // Turned on in the settings the home card opened: the home screen comes back, once,
        // with the launcher right under it. The settings, which nothing closes, lie under the
        // launcher: unseen around the home card, and not where Back from MoonCast leads (bench
        // of 20 November 2026: with a new task alone they stayed seen, and came back).
        if (((ReceiverApp) getApplication()).remoteReturn()
                .serviceConnected(SystemClock.elapsedRealtime())) {
            log.info("The service of the card's remote brings the home screen back");
            startActivity(new Intent(this, MainActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_TASK_ON_HOME));
        }
    }

    /** A card of the music is laid, or none is any more: the keys are asked for, or given up. */
    @Override public void cardLaid(boolean laid) {
        AccessibilityServiceInfo info = getServiceInfo();
        if (info == null) return;
        if (laid) {
            info.flags |= AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS;
            info.eventTypes |= AccessibilityEvent.TYPE_VIEW_FOCUSED;
            hearing.laid(homeAnswers());
        } else {
            info.flags &= ~AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS;
            info.eventTypes &= ~AccessibilityEvent.TYPE_VIEW_FOCUSED;
            hearing.lifted();
        }
        setServiceInfo(info);
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent event) {
        if (hearing == null) return;
        CharSequence of = event.getPackageName();
        if (event.getEventType() == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            ((ReceiverApp) getApplication()).bubblePlacement()
                    .windowSeen(of == null ? null : of.toString());
        }
        hearing.event(event.getEventType(), of == null ? null : of.toString(),
                SystemClock.uptimeMillis());
    }

    /** A key, before the app in front: kept when the card that holds the remote takes it. */
    @Override protected boolean onKeyEvent(KeyEvent key) {
        if (hearing == null) return false;
        KeyDelay.card(key.getEventTime(), SystemClock.uptimeMillis(), new LogcatLog());
        return hearing.key(key.getKeyCode(), key.getAction() == KeyEvent.ACTION_DOWN,
                key.getRepeatCount(), key.getEventTime());
    }

    @Override public void onInterrupt() {
        // Nothing is spoken or shown that an interruption would stop.
    }

    @Override public boolean onUnbind(Intent intent) {
        disconnect();
        return super.onUnbind(intent);
    }

    @Override public void onDestroy() {
        disconnect();
        super.onDestroy();
    }

    private void disconnect() {
        if (hearing == null) return;
        link.disconnected(this);
        hearing = null;
        new LogcatLog().info("The service of the card's remote is off");
    }

    /**
     * Every activity that answers MAIN/HOME, with its priority, the default or not
     * ({@link Launchers}): the manifest asks to see them.
     */
    private List<Launchers.Candidate> homeAnswers() {
        List<Launchers.Candidate> answers = new ArrayList<>();
        for (ResolveInfo home : getPackageManager().queryIntentActivities(
                new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)) {
            if (home.activityInfo == null) continue;
            answers.add(new Launchers.Candidate(home.activityInfo.packageName, home.priority));
        }
        return answers;
    }
}
