package tv.mooncast.receiver;

import android.content.Context;
import android.content.Intent;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.PowerManager;
import android.os.SystemClock;
import android.view.KeyEvent;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;
import java.util.function.Consumer;
import tv.mooncast.receiver.airplay.MusicCommand;
import tv.mooncast.receiver.music.CardOrders;
import tv.mooncast.receiver.keys.OkPress;
import tv.mooncast.receiver.keys.KeyDelay;
import tv.mooncast.receiver.music.SilenceKeys;

/**
 * The media keys of the remote while the card of the music is laid over another app,
 * which has the focus: a media session of Android, active for as long as the card is, that
 * asks the sender to play, pause or change track. Unsupported play/pause keeps the local
 * mute fallback. Android gives
 * the media keys that the app in front leaves to the session of the app that plays sound,
 * which this service is.
 *
 * <p>The session follows the card's playback state and takes play, pause and previous/next
 * track media keys, including while paused.
 * An order that comes while Android says the device is not
 * awake is not the viewer's, and turns nothing: the assistant of Google TV orders a pause as
 * the device sleeps. Nor is a transport order with no key that comes just after such an order,
 * the end of a burst of the assistant that Android hands over once the device woke up
 * ({@link CardOrders}). Used from the main thread only.
 */
final class MusicCardKeys {
    private static final String NAME = "MoonCast music";
    private static final long ORDERS_TAKEN = PlaybackState.ACTION_PLAY
            | PlaybackState.ACTION_PAUSE | PlaybackState.ACTION_PLAY_PAUSE
            | PlaybackState.ACTION_SKIP_TO_NEXT | PlaybackState.ACTION_SKIP_TO_PREVIOUS
            | PlaybackState.ACTION_FAST_FORWARD | PlaybackState.ACTION_REWIND;

    private final Context context;
    private final Handler main;
    private final BooleanSupplier soundPlaying;
    private final IntConsumer viewerKey;
    private final Consumer<MusicCommand> viewerCommand;
    private final Runnable viewerOk;
    /** Whether the device is awake, asked at each order; null where Android has none. */
    private final PowerManager power;
    private final CardOrders orders = new CardOrders();
    private final OkPress ok = new OkPress();
    private MediaSession session;
    private int publishedState = PlaybackState.STATE_NONE;

    /** Play/pause callbacks use explicit commands; keys and track callbacks use key codes. */
    MusicCardKeys(Context context, Handler main, IntConsumer viewerKey,
            Consumer<MusicCommand> viewerCommand, Runnable viewerOk, BooleanSupplier soundPlaying) {
        this.viewerOk = viewerOk;
        this.context = context.getApplicationContext();
        this.main = main;
        this.soundPlaying = soundPlaying;
        this.viewerKey = viewerKey;
        this.viewerCommand = viewerCommand;
        this.power = this.context.getSystemService(PowerManager.class);
    }

    void open() {
        if (session != null) return;
        session = new MediaSession(context, NAME);
        session.setCallback(new MediaSession.Callback() {
            /** The form with a class is from Android 13; the app starts at Android 11. */
            @SuppressWarnings("deprecation")
            @Override public boolean onMediaButtonEvent(Intent button) {
                KeyEvent key = button.getParcelableExtra(Intent.EXTRA_KEY_EVENT);
                if (key == null || !SilenceKeys.throughSession(key.getKeyCode())) return false;
                KeyDelay.card(key.getEventTime(), SystemClock.uptimeMillis(), new LogcatLog());
                if (key.getAction() == KeyEvent.ACTION_DOWN && key.getRepeatCount() == 0
                        && OkPress.isOk(key.getKeyCode())) viewerOk.run();
                if (key.getAction() == KeyEvent.ACTION_DOWN && ok.ignore(key.getKeyCode(),
                        key.getRepeatCount(), key.getEventTime(), new LogcatLog())) return true;
                if (key.getAction() == KeyEvent.ACTION_DOWN && key.getRepeatCount() == 0) {
                    order(true, key.getKeyCode());
                }
                return true;
            }

            @Override public void onPlay() { command(MusicCommand.PLAY); }

            @Override public void onPause() { command(MusicCommand.PAUSE); }
            @Override public void onSkipToNext() { order(false, KeyEvent.KEYCODE_MEDIA_NEXT); }
            @Override public void onSkipToPrevious() {
                order(false, KeyEvent.KEYCODE_MEDIA_PREVIOUS);
            }
            @Override public void onFastForward() {
                order(false, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD);
            }
            @Override public void onRewind() { order(false, KeyEvent.KEYCODE_MEDIA_REWIND); }
        }, main);
        refreshPlayback();
        session.setActive(true);
    }

    /** Samples playback for the card and reports changes to Android while the session is active. */
    boolean refreshPlayback() {
        boolean playing = soundPlaying.getAsBoolean();
        int state = playing ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED;
        if (session != null && state != publishedState) {
            session.setPlaybackState(new PlaybackState.Builder()
                    .setActions(ORDERS_TAKEN)
                    .setState(state, PlaybackState.PLAYBACK_POSITION_UNKNOWN, playing ? 1f : 0f)
                    .build());
            publishedState = state;
        }
        return playing;
    }

    /**
     * An order of the session, a {@code key} of the remote or a transport order with no key: the
     * sender is commanded only when it is the viewer's.
     */
    private void order(boolean key, int code) {
        boolean awake = power == null || power.isInteractive();
        if (orders.fromViewer(awake, key, SystemClock.uptimeMillis())) viewerKey.accept(code);
    }

    private void command(MusicCommand command) {
        boolean awake = power == null || power.isInteractive();
        if (orders.fromViewer(awake, false, SystemClock.uptimeMillis())) {
            viewerCommand.accept(command);
        }
    }

    void close() {
        if (session == null) return;
        session.setActive(false);
        session.release();
        session = null;
        publishedState = PlaybackState.STATE_NONE;
    }
}
