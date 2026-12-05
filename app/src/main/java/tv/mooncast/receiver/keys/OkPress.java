package tv.mooncast.receiver.keys;

import android.view.KeyEvent;
import java.util.BitSet;
import tv.mooncast.receiver.airplay.ReceiverLog;

/** Suppresses a second hardware OK within 150 ms. Used on the main thread only. */
public final class OkPress {
    /** The opening card's window survives its removal and the receiving activity's creation. */
    private static OkPress opening;
    private static boolean openingMusic;
    private static final BitSet openingDuplicates = new BitSet();
    private boolean seen;
    private long previousMs;

    /** Music's physical PLAY is a toggle too; explicit video PLAY bypasses this guard. */
    public static boolean isOk(int code) {
        return code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER
                || code == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE || code == KeyEvent.KEYCODE_MEDIA_PLAY;
    }

    /** Repeats have their existing handling and never extend the fresh-press window. */
    public boolean ignore(int code, int repeats, long eventMs, ReceiverLog log) {
        if (!isOk(code) || repeats != 0) return false;
        boolean duplicate = duplicate(code, repeats, eventMs, log);
        seen = true;
        previousMs = eventMs;
        return duplicate;
    }

    /** Checks only an existing window; keys belonging to the foreground app never arm it. */
    public boolean duplicate(int code, int repeats, long eventMs, ReceiverLog log) {
        if (!isOk(code) || repeats != 0) return false;
        long intervalMs = eventMs - previousMs;
        boolean duplicate = seen && intervalMs >= 0 && intervalMs < 150;
        if (duplicate) {
            previousMs = eventMs;
            log.info("Key duplicate_ok interval_ms=" + intervalMs);
        }
        return duplicate;
    }

    /** Hands the opening OK window to the service and screens that may receive its twin. */
    public void openedCard(boolean music) {
        opening = new OkPress();
        opening.seen = seen;
        opening.previousMs = previousMs;
        openingMusic = music;
    }

    public static boolean afterCardOpen(KeyEvent event, boolean video, ReceiverLog log) {
        int action = event.getAction();
        if (action != KeyEvent.ACTION_DOWN && action != KeyEvent.ACTION_UP) return false;
        return afterCardOpen(event.getKeyCode(), action == KeyEvent.ACTION_DOWN,
                event.getRepeatCount(), event.getEventTime(), video, log);
    }

    /** The window which takes the focus may receive the rest of an intercepted duplicate. */
    public static boolean afterCardOpen(int code, boolean down, int repeats, long eventMs,
            boolean video, ReceiverLog log) {
        if (!isOk(code)) return false;
        if (down && repeats > 0) return openingDuplicates.get(code);
        boolean intercepted = openingDuplicates.get(code);
        openingDuplicates.clear(code);
        if (!down) return intercepted;
        if (code == KeyEvent.KEYCODE_MEDIA_PLAY && (video || !openingMusic)) return false;
        if (opening == null || !opening.duplicate(code, repeats, eventMs, log)) return false;
        openingDuplicates.set(code);
        return true;
    }
}
