package tv.mooncast.receiver.media;

import android.view.KeyEvent;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

/** Remote navigation of one current-video choice list. */
public final class TrackMenu {
    private IntConsumer select;
    private int count;
    private int selected;
    private int cursor;
    private boolean speed;

    public boolean open() { return select != null; }
    public int selected() { return selected; }
    public int cursor() { return cursor; }

    public void open(TelevisionTracks.Menu entries, TelevisionTracks tracks) {
        begin(entries.choices.size(), entries.selected,
                index -> tracks.choose(entries.choices.get(index)));
    }

    public boolean openSpeed(Overlay shown, Consumer<Float> choose) {
        if (shown.speed <= 0) return false;
        begin(VideoSpeeds.OPTIONS.size(), VideoSpeeds.OPTIONS.indexOf(shown.speed),
                index -> choose.accept(VideoSpeeds.OPTIONS.get(index)));
        speed = true;
        return true;
    }

    private void begin(int count, int selected, IntConsumer select) {
        close();
        this.count = count;
        this.selected = selected;
        this.select = select;
        cursor = Math.max(0, selected);
    }

    public void close() {
        select = null;
        speed = false;
    }

    public void choose(int index) {
        if (!open() || index < 0 || index >= count) return;
        IntConsumer action = select;
        close();
        action.accept(index);
    }

    public boolean key(int key) {
        if (!open()) return false;
        switch (key) {
            case KeyEvent.KEYCODE_DPAD_UP:
                cursor = Math.max(0, cursor - 1);
                return true;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                cursor = Math.min(Math.max(0, count - 1), cursor + 1);
                return true;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
                if (count != 0) choose(cursor);
                else close();
                return true;
            case KeyEvent.KEYCODE_BACK:
                close();
                return true;
            default:
                return stilled(key);
        }
    }

    /**
     * The keys an open list of the HUD takes and does nothing with: none moves the video
     * under it. System Back and a gamepad button retain Android's normal fallback.
     */
    static boolean stilled(int key) {
        switch (key) {
            case KeyEvent.KEYCODE_DPAD_LEFT:
            case KeyEvent.KEYCODE_DPAD_RIGHT:
            case KeyEvent.KEYCODE_MEDIA_PLAY:
            case KeyEvent.KEYCODE_MEDIA_PAUSE:
            case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE:
            case KeyEvent.KEYCODE_MEDIA_FAST_FORWARD:
            case KeyEvent.KEYCODE_MEDIA_REWIND:
            case KeyEvent.KEYCODE_MEDIA_SKIP_FORWARD:
            case KeyEvent.KEYCODE_MEDIA_SKIP_BACKWARD:
            case KeyEvent.KEYCODE_MEDIA_NEXT:
            case KeyEvent.KEYCODE_MEDIA_PREVIOUS:
            case KeyEvent.KEYCODE_MEDIA_STOP:
                return true;
            default:
                return false;
        }
    }

    public Overlay hold(Overlay shown) {
        if (shown.sound || shown.covered || speed && shown.speed <= 0) close();
        return open() ? shown.withTrackMenu() : shown;
    }

    public static TelevisionTracks.Kind kind(HudFocus.Control focus) {
        if (focus == HudFocus.Control.QUALITY) return TelevisionTracks.Kind.QUALITY;
        if (focus == HudFocus.Control.AUDIO) return TelevisionTracks.Kind.AUDIO;
        if (focus == HudFocus.Control.SUBTITLES) return TelevisionTracks.Kind.SUBTITLES;
        return null;
    }
}
