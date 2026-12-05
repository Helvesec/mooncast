package tv.mooncast.receiver.media;

import android.content.Context;
import android.content.Intent;
import android.media.MediaMetadata;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.PowerManager;
import android.os.SystemClock;
import android.view.KeyEvent;
import tv.mooncast.receiver.AppLanguage;
import tv.mooncast.receiver.LogcatLog;
import tv.mooncast.receiver.keys.KeyDelay;
import tv.mooncast.receiver.keys.OkPress;
import tv.mooncast.receiver.R;
import tv.mooncast.receiver.airplay.PlaybackStatus;

/**
 * The media session of Android as {@link Presence} uses it: one session of the platform
 * for each video, made when the video is asked for and released with it. Everything it
 * receives is passed to the presenter as an order of the viewer, on the main thread, with
 * whether the device is awake as it comes ({@link MediaPresenter#onSessionOrder}).
 *
 * <p>A media key that reaches the session is read from the table of the screen's own
 * keys ({@link ViewerKeys}), not by the session's own reading of it: that one waits to
 * see whether a play/pause is the first of two presses, and starts a video that waits
 * for data instead of pausing it.
 */
final class AndroidSession implements Presence.Session {
    private static final String NAME = "MoonCast";
    private static final long ORDERS_TAKEN = PlaybackState.ACTION_PLAY
            | PlaybackState.ACTION_PAUSE | PlaybackState.ACTION_PLAY_PAUSE
            | PlaybackState.ACTION_STOP;
    private static final long MOVES_TAKEN = PlaybackState.ACTION_SEEK_TO
            | PlaybackState.ACTION_FAST_FORWARD | PlaybackState.ACTION_REWIND;

    /** The platform calls, kept in their order without constructing Android objects in tests. */
    interface Platform {
        void open();
        void setMetadata(long durationMs, String title, String artist);
        void setPlaybackState(int state, long positionMs, float speed, long actions);
        void setActive(boolean active);
        void release();
    }

    interface Labels {
        String untitled();
        String origin(String sender);
    }

    private final Platform platform;
    private final Labels labels;
    private boolean opened;
    /** What the session was last told, for what is only told when it changes. */
    private SessionFacts said;

    AndroidSession(Context context, Handler main, MediaPresenter orders) {
        Context application = context.getApplicationContext();
        platform = new AndroidPlatform(application, main, orders);
        labels = new AppLabels(application);
    }

    AndroidSession(Platform platform, Labels labels) {
        this.platform = platform;
        this.labels = labels;
    }

    /** What Android calls what a video does. */
    static int stateOf(PlaybackStatus status) {
        switch (status) {
            case PLAYING: return PlaybackState.STATE_PLAYING;
            case PAUSED: return PlaybackState.STATE_PAUSED;
            case LOADING: return PlaybackState.STATE_BUFFERING;
            default: return PlaybackState.STATE_STOPPED;
        }
    }

    /**
     * The orders the session says it takes: to play, pause and stop for every video, to
     * move and to jump for one that may be moved. One that is asked of it all the same
     * is carried out as far as the video allows, which for a move may be not at all.
     */
    static long ordersTaken(boolean moves) {
        return moves ? ORDERS_TAKEN | MOVES_TAKEN : ORDERS_TAKEN;
    }

    @Override public void open(SessionFacts initial) {
        said = null;
        platform.open();
        opened = true;
        // The active-session list must see the real loading state from its first publication.
        say(initial);
        platform.setActive(true);
    }

    @Override public void say(SessionFacts facts) {
        if (!opened) return;
        if (facts.describedOtherwiseThan(said)) {
            String title = facts.title != null ? facts.title
                    : facts.named ? labels.untitled() : null;
            String artist = facts.saysOrigin() ? labels.origin(facts.origin) : facts.artist;
            platform.setMetadata(facts.durationMs > 0 ? facts.durationMs : -1, title, artist);
        }
        said = facts;
        platform.setPlaybackState(stateOf(facts.status), facts.positionMs, (float) facts.speed,
                ordersTaken(facts.moves));
    }

    @Override public void close() {
        if (!opened) return;
        platform.setActive(false);
        platform.release();
        opened = false;
    }

    private static final class AppLabels implements Labels {
        private final Context context;

        AppLabels(Context context) { this.context = context; }

        @Override public String untitled() {
            return AppLanguage.of(context).getString(R.string.music_card_untitled);
        }

        @Override public String origin(String sender) {
            return sender.isEmpty()
                    ? AppLanguage.of(context).getString(R.string.music_card_origin_unnamed)
                    : AppLanguage.of(context).getString(R.string.music_card_origin, sender);
        }
    }

    private static final class AndroidPlatform implements Platform {
        private final Context context;
        private final Handler main;
        private final MediaPresenter orders;
        private final PowerManager power;
        private final ViewerKeys keys = new ViewerKeys();
        private final OkPress ok = new OkPress();
        private MediaSession session;

        AndroidPlatform(Context context, Handler main, MediaPresenter orders) {
            this.context = context;
            this.main = main;
            this.orders = orders;
            power = context.getSystemService(PowerManager.class);
        }

        @Override public void open() {
            session = new MediaSession(context, NAME);
            session.setCallback(new Orders(), main);
        }

        @Override public void setMetadata(long durationMs, String title, String artist) {
            MediaMetadata.Builder described = new MediaMetadata.Builder()
                    .putLong(MediaMetadata.METADATA_KEY_DURATION, durationMs);
            if (title != null) described.putString(MediaMetadata.METADATA_KEY_TITLE, title);
            if (artist != null) described.putString(MediaMetadata.METADATA_KEY_ARTIST, artist);
            session.setMetadata(described.build());
        }

        @Override public void setPlaybackState(int state, long positionMs, float speed,
                long actions) {
            session.setPlaybackState(new PlaybackState.Builder().setActions(actions)
                    .setState(state, positionMs, speed).build());
        }

        @Override public void setActive(boolean active) { session.setActive(active); }

        @Override public void release() {
            session.release();
            session = null;
        }

        private final class Orders extends MediaSession.Callback {
            @Override public boolean onMediaButtonEvent(Intent button) {
                KeyEvent key = button.getParcelableExtra(Intent.EXTRA_KEY_EVENT);
                ViewerCommand order = key == null ? null : ViewerKeys.of(key.getKeyCode());
                if (order == null) return false;
                KeyDelay.screen(key.getKeyCode(), key.getEventTime(),
                        SystemClock.uptimeMillis(), new LogcatLog());
                if (key.getAction() == KeyEvent.ACTION_DOWN && order != ViewerCommand.PLAY
                        && ok.ignore(key.getKeyCode(),
                        key.getRepeatCount(), key.getEventTime(), new LogcatLog())) return true;
                if (key.getAction() == KeyEvent.ACTION_DOWN
                        && keys.due(order, key.getRepeatCount(), key.getEventTime())) {
                    orders.onSessionOrder(order, power == null || power.isInteractive(),
                            keys.heldMs());
                }
                return true;
            }

            @Override public void onPlay() { give(ViewerCommand.PLAY); }

            @Override public void onPause() { give(ViewerCommand.PAUSE); }

            @Override public void onStop() { give(ViewerCommand.STOP); }

            @Override public void onFastForward() { give(ViewerCommand.FORWARD); }

            @Override public void onRewind() { give(ViewerCommand.BACK); }

            /** A place asked for from outside is a move like one the sender asks for. */
            @Override public void onSeekTo(long positionMs) { orders.onSeek(positionMs / 1000.0); }

            /** With whether the device is awake: a device going to sleep pauses what plays. */
            private void give(ViewerCommand order) {
                orders.onSessionOrder(order, power == null || power.isInteractive());
            }
        }
    }
}
