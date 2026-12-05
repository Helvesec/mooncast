package tv.mooncast.receiver;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.os.IBinder;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import tv.mooncast.receiver.music.BarAim;
import tv.mooncast.receiver.keys.OkPress;
import tv.mooncast.receiver.keys.KeyDelay;
import tv.mooncast.receiver.music.NowPlaying;
import tv.mooncast.receiver.card.CardScene;
import tv.mooncast.receiver.card.MusicScreenView;
import tv.mooncast.receiver.music.SilenceKeys;
import tv.mooncast.receiver.music.ViewerElsewhere;
import tv.mooncast.receiver.volume.VolumeView;

/**
 * The sound-only session's music screen: its blurred cover, track and remote-led controls.
 * The service still owns playback and focus. An identified track in a declared pause
 * keeps this screen after the stream closes and lets the television sleep normally.
 * Home leaves the sound playing under its card; Back leaves the app, the session ended. A
 * screensaver, standby or a clip from the same sender only covers this screen; it is there
 * again when uncovered.
 */
public final class MusicActivity extends Activity
        implements NowPlaying.Screen, ServiceConnection, PairingCodeBoard.Under {
    private MusicScreenView card;
    /** The volume its sender sets, read from the service while this screen is seen. */
    private VolumeView volume;
    private ReceiverService service;
    private PairingCodeBoard codes;
    private NowPlaying<Bitmap> music;
    private boolean bound;
    /** What the system said of a viewer who brings something else to the front. */
    private final ViewerElsewhere viewer = new ViewerElsewhere();
    private boolean attached;
    /** Back was pressed before the service was bound: it leaves the app once it is. */
    private boolean backAsked;
    /** Started, and not stopped since: seen, unless only something of the app covers it. */
    private boolean seen;
    /** Android stopped this instance, even if its service has not connected yet. */
    private boolean stopped;
    /** Resumed, and not paused since: in front, with no card of the app over it. */
    private boolean resumed;
    /** Only the current deliberate opening may wake the device, never its later returns. */
    private boolean wakeRequested;
    /** Android rebuilding an existing presentation does not create a new screen request. */
    private boolean restored;
    /** The request delivered to this window, not whichever request the service has now. */
    private long requestId;
    /** The hint is only a departure if this instance stops before coming back in front. */
    private long leaveHintRequest;
    /** A confirmed Home keeps its request even if a new Intent arrives before binding. */
    private long leftBeforeAttachment;
    private int revealKey = -1;
    private OkPress ok;
    /** Sides whose current press reached the aim, even if the mark later moved. */
    private int aimedSides;

    @Override protected void onCreate(Bundle savedState) {
        super.onCreate(savedState);
        restored = savedState != null;
        requestId = MusicDisplay.requestId(getIntent());
        wakeRequested = !restored && MusicDisplay.requested(getIntent());
        setTurnScreenOn(wakeRequested);
        setContentView(R.layout.music_activity);
        card = findViewById(R.id.music_content);
        card.scene((CardScene) findViewById(R.id.music_scene));
        if (savedState != null) card.restoreCommands(savedState.getFloatArray("music.commands"));
        volume = findViewById(R.id.volume);
        card.addOnLayoutChangeListener((view, left, top, right, bottom, oldLeft, oldTop,
                oldRight, oldBottom) -> volume.keepClearOf(card.getWidth() * .17f,
                        card.getWidth() * .83f));
        WindowInsetsController insets = getWindow().getInsetsController();
        if (insets != null) {
            insets.hide(WindowInsets.Type.systemBars());
            insets.setSystemBarsBehavior(
                    WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        }
        // Bound for as long as the screen exists, shown or hidden.
        bound = bindService(new Intent(this, ReceiverService.class), this,
                Context.BIND_AUTO_CREATE);
        if (!bound) finish();
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        long next = MusicDisplay.requestId(intent);
        if (next != requestId) viewer.onBeforeViewer();
        requestId = next;
        restored = false;
        wakeRequested = MusicDisplay.requested(intent);
        setTurnScreenOn(wakeRequested);
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        if (card != null) state.putFloatArray("music.commands", card.commandsState());
    }

    @Override protected void onStart() {
        super.onStart();
        stopped = false;
        seen = true;
        leaveHintRequest = 0;
        viewer.onBeforeViewer();
        if (attached) music.onScreenSeen(this);
        tellInFront();
        if (attached) service.volumes().read(volume);
    }

    /**
     * In front, also after something that only covered the screen went again: the screen
     * was not stopped under it, and does not start again.
     */
    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        leaveHintRequest = 0;
        viewer.onBeforeViewer();
        if (attached) service.onMusicScreenLeaving(false);
    }

    /** Covered, by a card of the app laid over it, or about to be stopped. */
    @Override protected void onPause() {
        // A screensaver can pause this opening before its window reads the wake request.
        // Keep it until onStop; a new automatic Intent also disarms it.
        resumed = false;
        revealKey = -1;
        if (attached) music.barAim().endGesture();
        super.onPause();
    }

    /**
     * A card of the app the viewer leaves for elsewhere takes this screen with it only from
     * under it: opened in front of that card, it was not left ({@link NowPlaying}). Under the
     * card the screen is still seen, through it, and is in front for the player
     * ({@link #tellInFront}); it is not uncovered.
     */
    @Override public boolean uncovered() {
        return resumed;
    }

    /**
     * The viewer brings something else to the front, as Home does: the service hears that
     * the viewer is leaving, until this screen is stopped or in front again.
     */
    @Override protected void onUserLeaveHint() {
        super.onUserLeaveHint();
        viewer.onLeaveHint();
        if (attached) {
            music.barAim().cancelSilence("home");
            service.onMusicScreenLeaving(true);
        }
        else leaveHintRequest = requestId;
    }

    /** Reports once after binding, without transferring an old gesture to a newer request. */
    private boolean reportPendingHome() {
        if (music == null || leftBeforeAttachment == 0) return false;
        long left = leftBeforeAttachment;
        leftBeforeAttachment = 0;
        music.onScreenRequestLeft(left);
        return left == requestId;
    }

    /**
     * No longer shown. A viewer who went elsewhere, as with Home, left it, and the
     * screen goes: the sound does not need it, and its card takes its place. A television
     * that goes to sleep, or its screensaver, only hides it: it stays the screen of the
     * music, keeps counting the time of the track, and is there again when the television
     * is. So does the media screen of a video its sender hands over, which is not opened as
     * a move of the viewer ({@link ScreenLaunch}). The service hears of a viewer who left
     * it: the clip of the track whose screen has not come plays on for its sound.
     */
    @Override protected void onStop() {
        // A screen started while asleep can stop without ever reaching onPause.
        if (wakeRequested) { wakeRequested = false; setTurnScreenOn(false); }
        stopped = true;
        seen = false;
        tellInFront();
        if (service != null) service.volumes().leave(volume);
        boolean rebuilding = isChangingConfigurations();
        if (!attached && !rebuilding && viewer.wentElsewhere()) {
            leftBeforeAttachment = leaveHintRequest;
            reportPendingHome();
        }
        boolean viewerLeft = attached && !rebuilding
                && (isFinishing() || viewer.wentElsewhere());
        boolean gone = attached
                ? music.onScreenHidden(this, !rebuilding && isFinishing(),
                        !rebuilding && viewer.wentElsewhere())
                : !rebuilding && viewer.wentElsewhere();
        if (gone) {
            attached = false;
            card.stopFollowing();
            // Unbinding discards the connection callback: report Home before closing.
            boolean pendingHome = bound && service == null && leftBeforeAttachment != 0;
            if (!isFinishing() && !pendingHome) finish();
        }
        if (viewerLeft) service.onMusicScreenLeft();
        // The replacement inherits the departure; a settings panel may still cover it.
        if (service != null && !rebuilding) service.onMusicScreenLeaving(false);
        super.onStop();
    }

    /** Closed, or taken away by the system while it was hidden: the viewer left nothing. */
    @Override protected void onDestroy() {
        if (card != null) card.stopFollowing();
        if (codes != null) codes.unwatchCover(this);
        if (attached) {
            attached = false;
            if (isChangingConfigurations()) music.recreating(this, viewer.wentElsewhere());
            else music.detach(this, false);
        }
        if (bound) {
            unbindService(this);
            bound = false;
        }
        super.onDestroy();
    }

    /**
     * Back leaves the app and ends the session, the music playing or in pause, its clip with
     * it ({@link SessionExit}), as it is pressed: {@link #onStop} comes 0.45 to 4 s later. A
     * second Back finds the screen attached no more. Pressed before the service is bound, a
     * moment after the screen opens, it leaves once it is.
     */
    @SuppressWarnings("deprecation")
    @Override public void onBackPressed() {
        if (bound && service == null && !backAsked) {
            backAsked = true;
            return;
        }
        if (!attached) {
            super.onBackPressed();
            return;
        }
        music.barAim().cancelSilence("back");
        attached = false;
        SessionExit.withBack(this, service);
    }

    /**
     * Real viewer keys command the sender; unsupported play/pause keeps its local fallback.
     * Left and Right on the selected bar ask the sender to move the track ({@link BarAim}),
     * also while held; elsewhere they do nothing.
     */
    @Override public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (resumed && attached && SilenceKeys.onScreen(keyCode)) {
            if (event.getRepeatCount() == 0 && OkPress.isOk(keyCode))
                music.barAim().cancelSilence("ok");
            if (ok == null) ok = new OkPress();
            if (ok.ignore(keyCode, event.getRepeatCount(), event.getEventTime(),
                    new LogcatLog())) return true;
            if (event.getRepeatCount() == 0) music.onViewerKey(keyCode);
            return true;
        }
        if (resumed && attached && (keyCode == KeyEvent.KEYCODE_DPAD_LEFT
                || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT)) {
            int side = keyCode == KeyEvent.KEYCODE_DPAD_RIGHT ? 2 : 1;
            if (event.getRepeatCount() == 0) aimedSides &= ~side;
            if (card.barMarked()) {
                aimedSides |= side;
                music.barAim().side(keyCode == KeyEvent.KEYCODE_DPAD_RIGHT,
                        event.getRepeatCount(), event.getEventTime());
            }
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    @Override public boolean onKeyUp(int keyCode, KeyEvent event) {
        if (attached && (keyCode == KeyEvent.KEYCODE_DPAD_LEFT
                || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT)) {
            int side = keyCode == KeyEvent.KEYCODE_DPAD_RIGHT ? 2 : 1;
            music.barAim().up(keyCode == KeyEvent.KEYCODE_DPAD_RIGHT,
                    event.getRepeatCount(), event.getEventTime(), (aimedSides & side) != 0);
            aimedSides &= ~side;
            return true;
        }
        return super.onKeyUp(keyCode, event);
    }

    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        if (OkPress.afterCardOpen(event, false, new LogcatLog())) return true;
        int key = event.getKeyCode();
        if (resumed && attached) KeyDelay.screen(key, event.getEventTime(),
                SystemClock.uptimeMillis(), new LogcatLog());
        if (resumed && card != null && key != KeyEvent.KEYCODE_BACK
                && key != KeyEvent.KEYCODE_ESCAPE && !KeyEvent.isGamepadButton(key)) {
            if (event.getAction() == KeyEvent.ACTION_DOWN) {
                boolean marked = card.barMarked();
                boolean revealOnly = card.remoteKey(key, event.getRepeatCount());
                if (attached && marked && !card.barMarked()) {
                    switch (key) {
                        case KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.KEYCODE_MEDIA_PREVIOUS,
                                KeyEvent.KEYCODE_MEDIA_FAST_FORWARD, KeyEvent.KEYCODE_MEDIA_REWIND ->
                                music.barAim().abandon();
                        default -> music.barAim().endGesture();
                    }
                }
                if (revealOnly || revealKey == key) {
                    revealKey = key;
                    return true;
                }
            } else if (event.getAction() == KeyEvent.ACTION_UP) {
                if (revealKey == key) {
                    revealKey = -1;
                    return true;
                }
            }
        }
        return super.dispatchKeyEvent(event);
    }

    @Override public void onServiceConnected(ComponentName name, IBinder binder) {
        service = ((ReceiverService.Connection) binder).service();
        music = service.music();
        codes = service.pairingCodes();
        if (reportPendingHome()) { finish(); return; }
        if (isFinishing() && !backAsked) return;
        // A request can reach its service after the display went off. Unlike a silent
        // refusal before binding, this also cancels the service's pending presentation.
        // An instance already stopped without Home keeps its presentation hidden instead.
        if (!attached && !restored && !stopped && !wakeRequested && !MusicDisplay.lit(this)) {
            music.onScreenRequestAsleep(requestId);
            finish();
            return;
        }
        if (!music.attach(this, requestId)) {
            // The music ended before this screen was up.
            finish();
            return;
        }
        if (backAsked) {
            SessionExit.withBack(this, service);
            return;
        }
        attached = true;
        if (stopped) music.onScreenHidden(this, false, false);
        codes.watchCover(this);
        card.follow(music, service::soundPlaying, DeviceWord.of(this));
        tellInFront();
        service.volumes().read(volume);
    }

    @Override public void onPendingLeaveHint() {
        viewer.onLeaveHint();
        if (service != null) service.onMusicScreenLeaving(true);
    }

    /**
     * Tells the player whether this screen is in front, attached and seen: a sound handed
     * over by its address then lays no card on its card, and takes a screen of its own,
     * which covers this one as the screen of a video does.
     */
    private void tellInFront() {
        if (service != null) service.media().onMusicScreenInFront(attached && seen);
    }

    @Override public void onServiceDisconnected(ComponentName name) {
        // Same process: this only happens when the service is gone for good.
        attached = false;
        card.stopFollowing();
    }

    @Override public void onTrackChanged() {
        card.refresh();
    }

    /** A requested code may still be entering: its own frames say when it is opaque. */
    @Override public void onOtherCard(boolean up) {
        card.wordsCoveredByCard(up);
        if (up && codes != null && codes.showsCode()) return;
        card.coveredByOpaqueCard(up && !OverlayAccess.allowed(this));
    }

    @Override public void onCodeCover(boolean opaque) {
        card.coveredByOpaqueCard(opaque);
    }

    @Override public void onMusicEnded() {
        attached = false;
        card.stopFollowing();
        finish();
    }

}
