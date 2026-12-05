package tv.mooncast.receiver;

import android.animation.Animator;
import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.view.Gravity;
import android.view.PixelCopy;
import android.view.Surface;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;
import tv.mooncast.receiver.card.CardFont;
import tv.mooncast.receiver.card.CardMotion;
import tv.mooncast.receiver.card.GlassPill;
import tv.mooncast.receiver.card.ThinRingDrawable;
import tv.mooncast.receiver.playback.LetterboxLayout;
import tv.mooncast.receiver.volume.VolumeView;

/**
 * The screen a session is shown on: the sender's picture, full screen, centred with its own
 * proportions on black. The service opens it when a session has pictures and closes it when the
 * session ends. Leaving it, with Home or Back, ends the session; Back leaves the app as well
 * ({@link SessionExit}). It is not left when a video
 * of the sender of the session covers it: it then waits under the media screen, and shows the
 * session again when that screen has closed. Until the first picture of the sender is drawn,
 * a pill says after half a second that the screen connects to the device
 * ({@link FirstPicture}).
 */
public final class MirrorActivity extends Activity
        implements ReceiverService.Screen, SurfaceHolder.Callback, ServiceConnection {
    private View root;
    private SurfaceView surfaceView;
    /** The volume its sender sets, read from the service while this screen is seen. */
    private VolumeView volume;
    private ReceiverService service;
    private Surface surface;
    private boolean bound;
    private boolean visible;
    private boolean attached;
    /** Back was pressed before the service was bound: it leaves the app once it is. */
    private boolean backAsked;
    private boolean endedBySession;
    private int pictureWidth;
    private int pictureHeight;
    /** The pill that says the screen connects to the device, until the first picture. */
    private GlassPill connecting;
    private final FirstPicture firstPicture = new FirstPicture();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable look = this::lookForPicture;
    /** What a copy of the surface is made into: one pixel is enough to know it was drawn. */
    private final Bitmap probe = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888);
    private Animator connectingMove;

    @Override protected void onCreate(Bundle savedState) {
        super.onCreate(savedState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        setContentView(R.layout.mirror_activity);
        root = findViewById(R.id.mirror_root);
        surfaceView = findViewById(R.id.mirror_surface);
        volume = findViewById(R.id.volume);
        surfaceView.getHolder().addCallback(this);
        sayConnecting();
        // Posted: a size must not be changed in the middle of the layout pass that reports it.
        root.addOnLayoutChangeListener((view, left, top, right, bottom, oldLeft, oldTop,
                oldRight, oldBottom) -> root.post(this::layoutPicture));
        WindowInsetsController insets = getWindow().getInsetsController();
        if (insets != null) {
            insets.hide(WindowInsets.Type.systemBars());
            insets.setSystemBarsBehavior(
                    WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        }
    }

    @Override protected void onStart() {
        super.onStart();
        visible = true;
        if (bound) {
            // It waited under what covered its session, and is seen again.
            if (service != null) service.onScreenVisible(this);
            if (service != null && attached) service.volumes().read(volume);
            return;
        }
        bound = bindService(new Intent(this, ReceiverService.class), this,
                Context.BIND_AUTO_CREATE);
        if (!bound) finish();
    }

    /**
     * No longer visible: the user went elsewhere, or the session ended and this screen is
     * closing. A mirror screen is never kept in the background; it would come back empty.
     */
    @Override protected void onStop() {
        visible = false;
        if (service != null) service.volumes().leave(volume);
        if (service != null && attached && service.keepsScreenUnder(this)) {
            // The media screen covers this one for a video of the same sender: the
            // session goes on under it, and its surface comes back with this screen.
            super.onStop();
            return;
        }
        if (service != null && attached) {
            attached = false;
            service.detachScreen(this, !endedBySession);
        }
        if (bound) {
            unbindService(this);
            bound = false;
        }
        if (!isFinishing()) finish();
        super.onStop();
    }

    /**
     * Back leaves the app as it is pressed, before Android stops this screen: once. Pressed
     * before the service is bound, it leaves once it is.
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
        attached = false;
        SessionExit.withBack(this, service);
    }

    /** Reached without {@link #onStop} having let go, for a screen that waited under. */
    @Override protected void onDestroy() {
        main.removeCallbacks(look);
        if (service != null && attached) {
            attached = false;
            service.detachScreen(this, false);
        }
        if (bound) {
            unbindService(this);
            bound = false;
        }
        super.onDestroy();
    }

    @Override public void onServiceConnected(ComponentName name, IBinder binder) {
        service = ((ReceiverService.Connection) binder).service();
        if (!visible) return;
        if (!service.attachScreen(this)) {
            // The session ended before this screen was up.
            endedBySession = true;
            finish();
            return;
        }
        if (backAsked) {
            SessionExit.withBack(this, service);
            return;
        }
        attached = true;
        if (surface != null) service.setSurface(surface);
        service.volumes().read(volume);
    }

    @Override public void onServiceDisconnected(ComponentName name) {
        // Same process: this only happens when the service is gone for good.
        attached = false;
    }

    @Override public void surfaceCreated(SurfaceHolder holder) {
        surface = holder.getSurface();
        if (attached) service.setSurface(surface);
        main.removeCallbacks(look);
        main.postDelayed(look, FirstPicture.LOOK_EVERY_MS);
    }

    @Override public void surfaceChanged(SurfaceHolder holder, int format, int width,
            int height) {
        // The decoder scales its pictures to whatever size the surface has.
    }

    /** Must not return while the decoder still draws: the surface is invalid afterwards. */
    @Override public void surfaceDestroyed(SurfaceHolder holder) {
        if (service != null) service.clearSurface(holder.getSurface());
        surface = null;
    }

    @Override public void onPictureSize(int width, int height) {
        pictureWidth = width;
        pictureHeight = height;
        layoutPicture();
    }

    @Override public void onSessionEnded() {
        endedBySession = true;
        attached = false;
        if (surface != null) service.clearSurface(surface);
        finish();
    }

    /**
     * Lays the pill that says the screen connects to the device: the glass, the ring, the
     * font of its words; it shows after the delay of a wait, fading in.
     */
    private void sayConnecting() {
        connecting = findViewById(R.id.mirror_connecting);
        android.content.res.Resources resources = getResources();
        connecting.glaze(resources.getDimension(R.dimen.card_corner));
        ThinRingDrawable ring = ThinRingDrawable.small(resources);
        ((ImageView) findViewById(R.id.mirror_connecting_ring)).setImageDrawable(ring);
        ring.start();
        ((TextView) findViewById(R.id.mirror_connecting_words))
                .setTypeface(CardFont.TEXT.typeface(resources));
        connectingMove = new CardMotion(resources).appearAfterWait(connecting);
    }

    /** Asks Android whether something was drawn on the surface yet: {@link FirstPicture}. */
    private void lookForPicture() {
        if (!firstPicture.waiting() || surface == null || !surface.isValid()) return;
        PixelCopy.request(surfaceView, probe, result -> {
            if (firstPicture.copied(FirstPicture.Copy.of(result))) {
                main.postDelayed(look, FirstPicture.LOOK_EVERY_MS);
            } else {
                pictureCame();
            }
        }, main);
    }

    /** The first picture is drawn: the pill goes, or never shows. */
    private void pictureCame() {
        if (connectingMove != null) connectingMove.cancel();
        connecting.animate().alpha(0)
                .setDuration(getResources().getInteger(R.integer.card_wait_fade_millis))
                .withEndAction(() -> connecting.setVisibility(View.GONE));
    }

    /** Gives the surface the proportions of the picture, so that scaling never stretches it. */
    private void layoutPicture() {
        if (pictureWidth <= 0 || pictureHeight <= 0 || root.getWidth() <= 0) return;
        LetterboxLayout fit = LetterboxLayout.fit(pictureWidth, pictureHeight, root.getWidth(),
                root.getHeight());
        FrameLayout.LayoutParams params =
                (FrameLayout.LayoutParams) surfaceView.getLayoutParams();
        if (params.width == fit.width && params.height == fit.height) return;
        params.width = fit.width;
        params.height = fit.height;
        params.gravity = Gravity.CENTER;
        surfaceView.setLayoutParams(params);
    }
}
