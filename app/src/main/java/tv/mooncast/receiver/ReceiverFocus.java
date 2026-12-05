package tv.mooncast.receiver;

import android.app.Application;
import android.media.AudioManager;
import android.os.Handler;
import java.util.function.Consumer;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.media.HandlerMainThread;
import tv.mooncast.receiver.music.AndroidSoundFocus;
import tv.mooncast.receiver.music.SharedFocus;

/** Audio focus follows playback windows already observed by the application process. */
final class ReceiverFocus implements AutoCloseable {
    private final SharedFocus focus;
    private final PlaybackWindows.Front windows;
    private final Consumer<Boolean> changed;
    private boolean closed;

    ReceiverFocus(Application app, AudioManager audio, Handler main, ReceiverLog log) {
        this(((ReceiverApp) app).playbackWindows(), platform(audio, main, log));
    }

    ReceiverFocus(PlaybackWindows.Front windows, SharedFocus focus) {
        this.windows = windows;
        this.focus = focus;
        changed = focus::screenInFront;
        windows.follow(changed);
    }

    private static SharedFocus platform(AudioManager audio, Handler main, ReceiverLog log) {
        AndroidSoundFocus platform = new AndroidSoundFocus(audio, main, log);
        SharedFocus shared = new SharedFocus(platform, new HandlerMainThread(main));
        platform.tell(shared);
        return shared;
    }

    SharedFocus.Part part() { return focus.part(); }

    @Override public void close() {
        if (closed) return;
        closed = true;
        windows.unfollow(changed);
    }
}
