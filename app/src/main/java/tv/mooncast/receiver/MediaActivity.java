package tv.mooncast.receiver;

import android.animation.Animator;
import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.os.IBinder;
import android.os.SystemClock;
import android.os.PowerManager;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import java.util.function.BooleanSupplier;
import tv.mooncast.receiver.airplay.TrackInfo;
import tv.mooncast.receiver.card.CardMotion;
import tv.mooncast.receiver.card.CentredCard;
import tv.mooncast.receiver.media.HudRemote;
import tv.mooncast.receiver.keys.OkPress;
import tv.mooncast.receiver.keys.KeyDelay;
import tv.mooncast.receiver.media.HudTouch;
import tv.mooncast.receiver.media.MediaPresenter;
import tv.mooncast.receiver.media.Overlay;
import tv.mooncast.receiver.media.PhotoFrame;
import tv.mooncast.receiver.media.ScreenStop;
import tv.mooncast.receiver.media.ViewerCommand;
import tv.mooncast.receiver.media.ViewerKeys;
import tv.mooncast.receiver.playback.LetterboxLayout;
import tv.mooncast.receiver.volume.VolumeRoom;
import tv.mooncast.receiver.volume.VolumeView;

/**
 * The screen a video played from its address, or a photo, is shown on: full screen, centred
 * with its own proportions on black. The service opens it when a sender hands one over and
 * closes it when that is stopped, ends or is cleared, unless kept briefly for a successor.
 * Home or another screen stops ordinary videos and tells their sender. Music clips
 * play on for sound with their video decoder released: under the music session's card
 * ({@link ScreenLoan}), or the address-sound card for a recognized direct music clip.
 * Leaving a kept music clip chooses its card for the next track too. Back leaves the app: what
 * is shown ends, whatever it is, and the session of its sender with it. The remote pauses a
 * video, jumps in it and stops it; on a telephone a touch raises its HUD and works the controls
 * of it. A device that sleeps, or shows its screen saver, under a paused video ends nothing:
 * the screen is back with the video when the device is awake again. The device wakes, or ends
 * its screen saver, for this screen each time it is opened or asked back: the manifest asks
 * Android for that ({@code turnScreenOn}). Under a video may wait the mirror screen of the
 * sender that handed it over: the end of the video returns to it, Home and Back leave both, and
 * so does a device that takes the screen from anything but a paused video.
 */
public final class MediaActivity extends Activity
        implements MediaPresenter.Screen, SurfaceHolder.Callback, ServiceConnection {
    private View root;
    private SurfaceView surfaceView;
    private ImageView photoView;
    /** The scene of MoonCast with the card of a sound in its middle. */
    private View soundView;
    /** That card, as large as it may be. */
    private CentredCard soundCard;
    /** Where the glass of that card stands as it was last fitted, from the left. */
    private VolumeRoom.Avoided soundGlass = VolumeRoom.Avoided.NOTHING;
    private CardMotion motion;
    /** The card of the sound going under another card of the app, or coming back after it. */
    private Animator soundCardMove;
    private MediaOverlays overlays;
    private CaptionView captions;
    /** The volume its sender sets, read from the service while this screen is attached. */
    private VolumeView volume;
    private final HudRemote remote = new HudRemote();
    private OkPress ok;
    private GestureDetector taps;
    private MediaPresenter presenter;
    private ReceiverService service;
    private SurfaceHolder holder;
    private Bitmap photo;
    private boolean bound;
    private boolean visible;
    private boolean attached;
    /** Back was pressed before the service was bound: it leaves the app once it is. */
    private boolean backAsked;
    /** The session and presentation that may receive Back after this screen lets go. */
    private BooleanSupplier backOnMusicReturn;
    /** Back went down with no HUD or panel to close, and has not been released yet. */
    private boolean backLeaving;
    /** A tracked Back belongs to the controls that were up when it went down. */
    private boolean backControls;
    private boolean showsVideo;
    private boolean endedByMedia;
    /** Android said, since this screen was last in front, that its viewer chose to leave it. */
    private boolean viewerLeaving;
    /** The device took this screen from under a paused video, which stays: see onStop. */
    private boolean takenByDevice;
    /** This screen keeps the device from sleeping and from its screen saver. */
    private boolean awake;
    private int videoWidth;
    private int videoHeight;

    @Override protected void onCreate(Bundle savedState) {
        super.onCreate(savedState);
        keepAwake(true);
        setContentView(R.layout.media_activity);
        root = findViewById(R.id.media_root);
        surfaceView = findViewById(R.id.media_surface);
        photoView = findViewById(R.id.media_photo);
        soundView = findViewById(R.id.media_sound);
        overlays = new MediaOverlays(root, rate -> {
            if (presenter != null) presenter.onVideoSpeed(rate);
        });
        volume = findViewById(R.id.volume);
        soundCard = new CentredCard(soundView, overlays.soundCard(), this::soundGlassAt);
        motion = new CardMotion(getResources());
        captions = findViewById(R.id.media_captions);
        surfaceView.getHolder().addCallback(this);
        taps = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onSingleTapUp(MotionEvent tap) {
                touched(tap.getX(), tap.getY());
                return true;
            }
        });
        // A finger held still is a tap when it lifts, as on any button: the detector would
        // keep a press of more than 400 ms for itself, and nothing would come of it.
        taps.setIsLongpressEnabled(false);
        // Two taps near each other are two taps: the listener is also one of double taps,
        // and the detector would keep the second for a double tap that nothing reads.
        taps.setOnDoubleTapListener(null);
        // Posted: a size must not be changed in the middle of the layout pass that reports it.
        root.addOnLayoutChangeListener((view, left, top, right, bottom, oldLeft, oldTop,
                oldRight, oldBottom) -> root.post(this::layoutContent));
        WindowInsetsController insets = getWindow().getInsetsController();
        if (insets != null) {
            insets.hide(WindowInsets.Type.systemBars());
            insets.setSystemBarsBehavior(
                    WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        }
    }

    @Override protected void onStart() {
        super.onStart();
        // Asked back while the device sleeps, it is started and stopped at once, unseen.
        visible = !ScreenStop.startedUnseen(takenByDevice,
                getSystemService(PowerManager.class).isInteractive());
        if (!visible) return;
        takenByDevice = false;
        bound = bindService(new Intent(this, ReceiverService.class), this,
                Context.BIND_AUTO_CREATE);
        if (!bound) finish();
    }

    @Override protected void onResume() {
        super.onResume();
        viewerLeaving = false;
        if (attached) service.music().onMediaLeaving(false);
    }

    /** Home, or another screen opened over this one: not a device that sleeps. */
    @Override protected void onUserLeaveHint() {
        viewerLeaving = true;
        backLeaving = false;
        backControls = false;
        backOnMusicReturn = null;
        if (attached) service.music().onMediaLeaving(true);
        leaveKeptScreen();
        super.onUserLeaveHint();
    }

    /**
     * Leaves the screen kept between two videos ({@link MediaPresenter#keepsScreen}) at the
     * word of its viewer, with Home, and not once Android stops it,
     * 0.55 to 0.71 s after: the time it is kept would run out first, the screen given
     * back as at the end of a video, and the screen of the music that waited under it opened
     * in front of where the viewer went. Home tells the music first that its viewer went
     * elsewhere, as under a video: from a music clip the screen of the music goes though
     * Android has not stopped it yet. The screen closes then, whatever Android does next: under
     * a screen laid over it that lets it be seen, the card of the app or a panel of the
     * device, it is never stopped, and it came back in front, black and attached to nothing,
     * once that screen was gone.
     */
    private void leaveKeptScreen() {
        if (!attached || service == null || !presenter.keepsScreen()) return;
        attached = false;
        service.music().onViewerWentElsewhere(presenter.keepsMusicClip());
        presenter.leaveKeptScreen(this, ScreenStop.VIEWER_LEFT, false, () -> false);
        if (!isFinishing()) finish();
    }

    /**
     * The screen was turned or changed its size. It is not made anew for that, which
     * would take the video off it: the glass of the card of a sound, which took its width
     * from the screen it was made on, takes it again, and the captions keep clear of the HUD
     * as its sizes now are.
     */
    @Override public void onConfigurationChanged(Configuration changed) {
        super.onConfigurationChanged(changed);
        soundCard.placeGlass();
        overlays.sized();
    }

    /**
     * No longer visible: the viewer went elsewhere, what was shown is over and this
     * screen is closing, or the device took the screen to sleep or to show its screen
     * saver ({@link ScreenStop}). A media screen is never kept in the background behind
     * another: a video would go on playing unseen. Only a paused video the device took
     * the screen of keeps it, stopped, and is on it again when the device is awake.
     */
    @Override protected void onStop() {
        visible = false;
        backLeaving = false;
        backControls = false;
        backOnMusicReturn = null;
        overlays.tracks(null);
        // Started unseen under a device that still sleeps, it is the device's as before.
        takenByDevice &= !endedByMedia;
        if (presenter != null) presenter.captions().leave(captions);
        if (service != null) service.volumes().leave(volume);
        if (presenter != null && attached) {
            boolean closing = isFinishing();
            takenByDevice = stopped(ScreenStop.of(endedByMedia, closing, viewerLeaving), closing);
        }
        if (bound) {
            unbindService(this);
            bound = false;
            service = null;
        }
        if (!takenByDevice && !isFinishing()) finish();
        super.onStop();
    }

    /**
     * This screen is seen no longer for {@code why}: what it shows hears it now, once, and
     * this screen is attached no more. True when what it showed stays, the screen not to close.
     */
    private boolean stopped(ScreenStop why, boolean closing) {
        attached = false;
        ReceiverService leftFrom = service;
        boolean musicLeft = why.leavesTheMusicUnder(closing);
        return presenter.onScreenStopped(this, why, closing, leftFrom == null
                ? () -> false : () -> leftFrom.onMediaScreenLeftForElsewhere(musicLeft));
    }

    /**
     * Back leaves the app ({@link SessionExit}): the video or the photo ends, a music clip and
     * the music under it as well, and so does the screen kept between two videos. A second
     * Back finds the screen attached no more. Pressed before the service is bound, a moment
     * after the screen opens, it leaves once it is. A Back already in flight as this window
     * returns to the music leaves that same session, even if Android cancels its release.
     *
     * <p>Before that, the interaction rule of 20 November 2026: Back with a HUD of the video
     * up, full or minimal, hides it and does nothing else, the video going on; Back leaves
     * only once no HUD is up ({@link HudRemote#back}). Back is the system's key, and this is
     * called once for each press, as it is let go: a HUD that the key raised would be hidden
     * by it, and none does.
     */
    @SuppressWarnings("deprecation")
    @Override public void onBackPressed() {
        if (overlays.closeChoices()) {
            if (presenter != null) presenter.onViewer(ViewerCommand.SHOW_HUD);
            return;
        }
        if (bound && service == null && !backAsked) {
            backAsked = true;
            return;
        }
        if (!attached) {
            if (!leaveReturnedMusic()) super.onBackPressed();
            return;
        }
        // Nothing plays on the screen kept between two videos: no HUD there holds Back.
        ViewerCommand hide = showsVideo && !presenter.keepsScreen() ? remote.back() : null;
        if (hide != null) {
            new LogcatLog().info("Back on the screen of the video: its "
                    + remote.drawn().name().toLowerCase(java.util.Locale.ROOT)
                    + " HUD was up, it is hidden");
            presenter.onViewer(hide);
            overlays.focus(remote.focused());
            return;
        }
        attached = false;
        backOnMusicReturn = null;
        backLeaving = false;
        SessionExit.withBack(this, service);
    }

    /** The old window may still receive a queued Back after its music screen was requested. */
    private boolean leaveReturnedMusic() {
        if (!endedByMedia || !visible || viewerLeaving || service == null
                || backOnMusicReturn == null || !backOnMusicReturn.getAsBoolean()) return false;
        backOnMusicReturn = null;
        backLeaving = false;
        SessionExit.withBack(this, service);
        return true;
    }

    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        return OkPress.afterCardOpen(event, true, new LogcatLog()) || super.dispatchKeyEvent(event);
    }

    /**
     * The keys of the remote that are the video's: what each does by how much of the
     * HUD is up, and how often when held, is the table of {@link ViewerKeys}; with the
     * full HUD up, where the focus goes and what it does there is that of
     * {@link tv.mooncast.receiver.media.HudFocus}, the two served by {@link HudRemote}. A
     * photo has none.
     */
    @Override public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (attached && showsVideo) KeyDelay.screen(keyCode, event.getEventTime(),
                SystemClock.uptimeMillis(), new LogcatLog());
        if (keyCode == KeyEvent.KEYCODE_BACK && event.getRepeatCount() == 0) {
            backControls = false;
            if (!attached && !overlays.choicesOpen() && leaveReturnedMusic()) return true;
            backControls = overlays.choicesOpen() || attached
                    && showsVideo && !presenter.keepsScreen() && remote.back() != null;
            backLeaving = attached && !backControls;
        }
        if (!attached || !showsVideo) return super.onKeyDown(keyCode, event);
        if (ok == null) ok = new OkPress();
        if (keyCode != KeyEvent.KEYCODE_MEDIA_PLAY
                && ok.ignore(keyCode, event.getRepeatCount(), event.getEventTime(),
                new LogcatLog())) return true;
        if (overlays.choiceKey(remote.focused(), keyCode, event.getRepeatCount())) {
            presenter.onViewer(ViewerCommand.SHOW_HUD);
            return true;
        }
        remote.choicesOnRow(overlays.choicesOnRow());
        ViewerKeys.Pressed pressed = remote.pressed(keyCode, event.getRepeatCount(),
                event.getEventTime());
        for (ViewerCommand order : pressed.orders) presenter.onViewer(order, pressed.heldMs);
        overlays.focus(remote.focused());
        return pressed.system ? super.onKeyDown(keyCode, event) : true;
    }

    @Override public boolean onKeyUp(int keyCode, KeyEvent event) {
        if (attached && showsVideo) KeyDelay.screen(keyCode, event.getEventTime(),
                SystemClock.uptimeMillis(), new LogcatLog());
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            boolean controlsClosed = backControls && endedByMedia && !attached
                    && !overlays.choicesOpen();
            backLeaving = false;
            backControls = false;
            // Controls of a window already given back cannot act on its successor. While
            // the screen is still kept, Back uses the controls present when it is released.
            if (controlsClosed) return true;
        }
        return super.onKeyUp(keyCode, event);
    }

    /**
     * A touch of the screen of a video, which no view takes: a tap, at the place of the
     * window it touched, is {@link HudTouch}'s. A photo takes none.
     */
    @Override public boolean onTouchEvent(MotionEvent event) {
        if (!attached || !showsVideo) return super.onTouchEvent(event);
        taps.onTouchEvent(event);
        return true;
    }

    private void touched(float x, float y) {
        if (!attached || !showsVideo) return;
        HudTouch.Touched touched = remote.touched(overlays.touched(x, y));
        for (ViewerCommand order : touched.orders) presenter.onViewer(order);
        if (touched.moves) presenter.onViewerAt(overlays.along(x));
        overlays.focus(remote.focused());
    }

    @Override public void onServiceConnected(ComponentName name, IBinder binder) {
        service = ((ReceiverService.Connection) binder).service();
        presenter = service.media();
        overlays.tracks(presenter.televisionTracks());
        if (!visible) return;
        // Told again as it attaches whether another card is up: see onOtherCard.
        placeSoundCard(false);
        if (!presenter.attach(this)) {
            // What was to be shown ended before this screen was up.
            endedByMedia = true;
            finish();
            return;
        }
        if (backAsked) {
            SessionExit.withBack(this, service);
            return;
        }
        attached = true;
        backOnMusicReturn = service.backOnMusicReturn();
        // Home pressed before the service was bound counts as much as Home pressed after.
        service.music().onMediaLeaving(viewerLeaving);
        overlays.from(TrackInfo.clean(service.senderName()));
        presenter.captions().read(captions);
        service.volumes().read(volume);
    }

    @Override public void onServiceDisconnected(ComponentName name) {
        // Same process: this only happens when the service is gone for good.
        attached = false;
    }

    @Override public void surfaceCreated(SurfaceHolder created) {
        holder = created;
        offerDisplay();
    }

    @Override public void surfaceChanged(SurfaceHolder changed, int format, int width,
            int height) {
        // The player scales its pictures to whatever size the surface has.
    }

    /** Must not return while the player still draws: the surface is invalid afterwards. */
    @Override public void surfaceDestroyed(SurfaceHolder destroyed) {
        if (presenter != null) presenter.clearDisplay(destroyed);
        holder = null;
    }

    @Override public void onVideo() {
        keepAwake(true);
        showsVideo = true;
        photo = null;
        photoView.setImageBitmap(null);
        photoView.setVisibility(View.GONE);
        // Until the video is loaded nobody knows that it is a sound.
        soundView.setVisibility(View.GONE);
        keepVolumeClear();
        overlays.clear();
        remote.video();
        // Making the view visible is what creates its surface.
        surfaceView.setVisibility(View.VISIBLE);
        offerDisplay();
    }

    @Override public void onVideoSize(int width, int height) {
        videoWidth = width;
        videoHeight = height;
        layoutContent();
    }

    /**
     * The surface stays under the scene of the sound, hidden by it: the player still counts
     * on a screen, and pictures that come after all are drawn on it.
     */
    @Override public void onSoundOnly(boolean soundOnly) {
        soundView.setVisibility(soundOnly && showsVideo ? View.VISIBLE : View.GONE);
        keepVolumeClear();
    }

    /** The glass of the card of a sound was fitted from {@code start} to {@code end}. */
    private void soundGlassAt(float start, float end) {
        soundGlass = new VolumeRoom.Avoided(start, end);
        keepVolumeClear();
    }

    /**
     * The volume is not drawn over the card of a sound, as on a screen narrower than a
     * television it was, and is drawn again over a video
     * or a photo once the scene of that card is gone.
     */
    private void keepVolumeClear() {
        volume.keepClearOf(soundGlass.whileSeen(soundView.getVisibility() == View.VISIBLE));
    }

    /**
     * One card at a time: the card of a code or of a failure is up over this screen, which
     * keeps its scene and lets the card of a sound in its middle go, with the move of the
     * cards, until that card is gone. The card of the code lay over it, its sides past it and
     * its title read through it. Told whatever this screen shows: a card not in sight is set at
     * once, ready for a sound found meanwhile.
     */
    @Override public void onOtherCard(boolean up) {
        if (soundView.getVisibility() != View.VISIBLE) {
            placeSoundCard(up);
            return;
        }
        if (soundCardMove != null) soundCardMove.cancel();
        View card = overlays.soundCard();
        soundCardMove = up ? motion.leave(card, null) : motion.enter(card);
    }

    /** Sets the card of the sound gone or in its place at once, without a move. */
    private void placeSoundCard(boolean gone) {
        if (soundCardMove != null) soundCardMove.cancel();
        soundCardMove = null;
        View card = overlays.soundCard();
        card.setAlpha(gone ? 0 : 1);
        card.setTranslationY(0);
    }

    @Override public void onOverlay(Overlay shown) {
        shown = overlays.holdChoices(shown);
        keepAwake(shown.awake);
        remote.seen(shown);
        overlays.show(shown);
        overlays.focus(remote.focused());
    }

    @Override public void onPhoto(Bitmap shown) {
        keepAwake(true);
        showsVideo = false;
        photo = shown;
        soundView.setVisibility(View.GONE);
        keepVolumeClear();
        overlays.clear();
        surfaceView.setVisibility(View.GONE);
        photoView.setImageBitmap(shown);
        photoView.setVisibility(View.VISIBLE);
        layoutContent();
    }

    @Override public void onMediaEnded() {
        endedByMedia = true;
        attached = false;
        if (holder != null) presenter.clearDisplay(holder);
        // Finish can cancel the tracked key before its release. The intent captured while
        // this window had the key remains valid only for the same session's music return.
        // That return can be requested later in this very turn of the main thread.
        if (backLeaving) root.post(this::leaveReturnedMusic);
        finish();
    }

    /**
     * Keeps the device from sleeping and from its screen saver while this screen is
     * seen, or leaves it to its own rules: a video left paused for long does the second
     * ({@link tv.mooncast.receiver.media.Wakefulness}), everything else the first. Nothing
     * but this flag of the window keeps the device awake here.
     */
    private void keepAwake(boolean kept) {
        if (kept == awake) return;
        awake = kept;
        if (kept) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        } else {
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }
    }

    /** A screen that is not seen offers no surface: a video would play on it unseen. */
    private void offerDisplay() {
        if (visible && presenter != null && showsVideo && holder != null) {
            presenter.setDisplay(holder);
        }
    }

    /** Gives what is shown its own proportions, so that scaling never stretches it. */
    private void layoutContent() {
        if (root.getWidth() <= 0 || root.getHeight() <= 0) return;
        if (showsVideo && videoWidth > 0 && videoHeight > 0) {
            LetterboxLayout fit = LetterboxLayout.fit(videoWidth, videoHeight, root.getWidth(),
                    root.getHeight());
            resize(surfaceView, fit.width, fit.height);
            captions.picture(fit.width, fit.height);
        } else if (photo != null) {
            // The photo was stood upright when it was decoded.
            PhotoFrame frame = PhotoFrame.fit(photo.getWidth(), photo.getHeight(), 0,
                    root.getWidth(), root.getHeight());
            resize(photoView, frame.width, frame.height);
        }
    }

    private static void resize(View view, int width, int height) {
        FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) view.getLayoutParams();
        if (params.width == width && params.height == height) return;
        params.width = width;
        params.height = height;
        params.gravity = Gravity.CENTER;
        view.setLayoutParams(params);
    }
}
