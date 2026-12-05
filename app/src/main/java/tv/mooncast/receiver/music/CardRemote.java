package tv.mooncast.receiver.music;

import android.view.KeyEvent;
import java.util.BitSet;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.keys.OkPress;
import tv.mooncast.receiver.media.ViewerKeys;

/**
 * The card of the music laid over the other apps, while it holds the remote: its three stops,
 * in the order Down goes through them, and what each key does on each. The card takes the
 * remote only when it is given it ({@link #take}); a
 * window laid over another app never hears its keys, and only a service the viewer turned
 * on hears them first. Without it the card never holds the remote, and every key goes where
 * it went before.
 *
 * <table>
 * <tr><th>Key</th><th>Frame</th><th>Bar</th><th>Button</th></tr>
 * <tr><td>Down</td><td>to the bar</td><td>to the button</td><td>-</td></tr>
 * <tr><td>Up</td><td>gives the remote back</td><td>to the frame</td><td>to the bar</td></tr>
 * <tr><td>OK, Enter</td><td>opens the screen of the music, gives the remote back</td>
 * <td>-</td><td>play/pause</td></tr>
 * <tr><td>Left, right</td><td>-</td><td>moves 10 s back, on</td><td>-</td></tr>
 * <tr><td>Back</td><td colspan="3">gives the remote back as it goes down; for a music, hides
 * the card as it is let go</td></tr>
 * <tr><td>Home</td><td colspan="3">gives the remote back, and goes on to the system</td></tr>
 * <tr><td>The volume, the media keys, any other</td><td colspan="3">go on, unless a media
 * toggle duplicates an OK that the card kept</td></tr>
 * </table>
 *
 * <p>The keys of the table are kept from the app in front while the card holds the remote:
 * their press, their repeats and their release. The same applies to a duplicate media toggle
 * and to the key that gave the remote back, so that the app in front never hears half a key.
 * A card taken away keeps
 * nothing more: the release of a key it kept, when it comes after the card left (a code or a
 * card of a failure came, the session ended, a clip took the screen), goes to the app in
 * front, which never heard its press. The screens of MoonCast act on a press, and no effect of
 * such a release was found on the launcher. A
 * key held down moves once, and acts once.
 *
 * <p>Back hides the card of a music. It gives
 * the remote back as it goes down, and hides as it is let go, its release kept as well: the
 * card gone, the service gives up the keys, and a release that came after would go to the
 * launcher, which never heard the press. Another key pressed in between, Back pressed again
 * without its release, or the card taken away, and nothing hides. Up from the frame, Home and
 * the {@link #IDLE_MS} give the remote back without hiding. The card of a clip heard alone is
 * not hidden: MoonCast opened again did not bring the video back to its screen on a Philips
 * television, and hidden it would play on with no way back to it.
 *
 * <p>The bar takes OK without acting. Its sides move the track: a clip heard alone, which
 * MoonCast plays itself, jumps locally; a music previews its target while asking its sender
 * to move ({@link BarAim}). A held side repeats after Android's
 * first-repeat delay, then every {@link ViewerKeys#HELD_JUMP_EVERY_MS}.
 *
 * <p>The service that hears the keys never hears a key repeat: Android makes the repeats of
 * a key held down after the service heard it, and repeats no key the service kept (bench of
 * 19 November: Right held 1.5 s on the bar of a clip jumped once). So the card repeats a side
 * held down on the bar itself, as Android would: Android's wait before the first
 * repeat after its press, then every {@link ViewerKeys#HELD_JUMP_EVERY_MS}, until its release,
 * another key going down, the card leaving the bar or giving the remote back, it jumps through
 * {@link Jumps}, each jump counting as a key for the {@link #IDLE_MS}. A press let go before
 * that wait jumps once. A repeat that comes anyway is kept and does nothing more.
 *
 * <p>The card gives the remote back by itself {@link #IDLE_MS} after the last key, and for
 * good once it is taken away ({@link #stop}): one card at a time, the music over, MoonCast
 * opened.
 * Nothing of a key is read but its code, whether it went down, how often it repeated and
 * when, and nothing of it is kept but which keys are down. Android's constants of
 * {@link KeyEvent} are all this takes of Android. Not thread-safe: the keys come on the main
 * thread.
 */
public final class CardRemote {
    /** How long the card holds the remote without a key before it gives it back. */
    public static final long IDLE_MS = 20_000;

    /** A stop of the card that holds the remote, in the order Down goes through them. */
    public enum Stop {
        /** The whole card. */
        FRAME,
        /** The bar of the position of the track, with its times. */
        BAR,
        /** The round button. */
        BUTTON
    }

    /** What the card does for a key. */
    public enum Act {
        /** Nothing more than where the mark is. */
        NONE,
        /** OK on the frame: the screen of the music opens, and the card gives the remote back. */
        OPEN,
        /** OK on the button: what the play/pause key does. */
        PLAY_PAUSE,
        /** Left on the bar: it jumps back, or asks the sender of a music to move back. */
        JUMP_BACK,
        /** Right on the bar: it jumps on, or asks the sender of a music to move on. */
        JUMP_ON,
        /** A side of the music bar was let go; no jump accompanies its release. */
        BACK_UP, ON_UP,
        /** The card gives the remote back. */
        RELEASED,
        /** The release of the Back that gave the remote back: the viewer hid the card. */
        HIDE
    }

    /** What a key does: the act, and whether the key is kept from the app in front. */
    public static final class Answer {
        static final Answer PASSES = new Answer(Act.NONE, false);
        static final Answer KEPT = new Answer(Act.NONE, true);

        public final Act act;
        /** The key is the card's: the app in front does not hear it. */
        public final boolean kept;

        Answer(Act act, boolean kept) {
            this.act = act;
            this.kept = kept;
        }

        @Override public String toString() {
            return act + (kept ? ", kept" : ", passes");
        }
    }

    /** Where the card draws the mark of the stop that has the remote. */
    public interface Marks {
        /** The stop that has the remote now, or null once the card gave it back. */
        void mark(Stop at);
    }

    /** Runs a task later, on the thread of the keys. */
    public interface Later {
        void later(Runnable task, long delayMs);
    }

    /** Where the jumps of a side held down on the bar go, as no key answers them. */
    public interface Jumps {
        /** {@link Act#JUMP_BACK} or {@link Act#JUMP_ON}, while the side is still held down. */
        void jump(Act jump);
    }

    private final OkPress ok = new OkPress();
    private final ReceiverLog log;
    private final Marks marks;
    private final Later later;
    private final Jumps jumps;
    /** Android's wait before the first repeat of a key held down. */
    private final long firstRepeatMs;
    /** The keys whose press was kept and whose release has not come yet. */
    private final BitSet down = new BitSet();
    /** A side keeps its original meaning through repeats and release, even if the layout moves. */
    private final BitSet mirroredSides = new BitSet();
    private boolean holds;
    /** The card was taken away: it never holds the remote again. */
    private boolean stopped;
    private Stop at = Stop.FRAME;
    /** Counts the keys and the holds: the wait of an earlier one is over. */
    private int lastKey;
    /** Counts the presses: only the side pressed last, still held down, jumps again. */
    private int lastPress;
    /** Back gave the remote back, and no other key went down since: its release hides. */
    private boolean backHides;

    /**
     * @param firstRepeatMs Android's wait before the first repeat of a key held down,
     *        {@code ViewConfiguration.getKeyRepeatTimeout()}
     */
    public CardRemote(Marks marks, Later later, Jumps jumps, long firstRepeatMs) {
        this(marks, later, jumps, firstRepeatMs, ReceiverLog.NONE);
    }

    public CardRemote(Marks marks, Later later, Jumps jumps, long firstRepeatMs, ReceiverLog log) {
        this.log = log;
        this.marks = marks;
        this.later = later;
        this.jumps = jumps;
        this.firstRepeatMs = firstRepeatMs;
    }

    /** Whether the card holds the remote. */
    public boolean holds() {
        return holds;
    }

    /** The stop that has the remote, or null when the card does not hold it. */
    public Stop at() {
        return holds ? at : null;
    }

    /** The card takes the remote, on its frame. */
    public void take() {
        if (holds || stopped) return;
        holds = true;
        move(Stop.FRAME);
        waitForAKey();
    }

    /** The card gives the remote back; the releases of the keys still down stay kept. */
    public void release() {
        if (!holds) return;
        holds = false;
        lastKey++;
        marks.mark(null);
    }

    /** The card is taken away: it gives the remote back, and never takes it again. */
    public void stop() {
        stopped = true;
        backHides = false;
        release();
    }

    /**
     * What the card does with a key: see the table.
     *
     * @param code the code of the key, one of {@link KeyEvent}'s
     * @param down the key went down, or repeats; false for its release
     * @param repeats how many times it repeated since it went down; 0 when it just did
     * @param atMs when, on a clock that does not go back
     * @param clip the card shows a clip heard alone, not a music
     */
    public Answer key(int code, boolean down, int repeats, long atMs, boolean clip) {
        return key(code, down, repeats, atMs, clip, false);
    }

    public Answer key(int code, boolean down, int repeats, long atMs, boolean clip,
            boolean mirroredBar) {
        boolean fresh = down && repeats == 0;
        boolean side = code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT;
        if (fresh) {
            lastPress++;
            backHides = false;
            if ((!clip || code != KeyEvent.KEYCODE_MEDIA_PLAY)
                    && ok.duplicate(code, repeats, atMs, log)) {
                this.down.set(code);
                return Answer.KEPT;
            }
        }
        if (!holds) return finishKeptKey(code, down, fresh);
        waitForAKey();
        if (code == KeyEvent.KEYCODE_HOME) {
            if (!fresh) return Answer.PASSES;
            release();
            return new Answer(Act.RELEASED, false);
        }
        if (!ofTheTable(code)) return finishKeptKey(code, down, fresh);
        if (!down) {
            // The release of a press the card did not keep is the app's in front.
            if (!this.down.get(code)) return Answer.PASSES;
            this.down.clear(code);
            if (!clip && side) return new Answer(forward(code) ? Act.ON_UP : Act.BACK_UP, true);
            return Answer.KEPT;
        }
        if (fresh) this.down.set(code);
        else if (!this.down.get(code)) return Answer.PASSES;
        if (!fresh) return Answer.KEPT;
        if (ok.ignore(code, repeats, atMs, log)) return Answer.KEPT;
        if (side) {
            mirroredSides.set(code, mirroredBar);
            return side(code);
        }
        return pressed(code, clip);
    }

    /** Left or right just pressed: the bar asks to jump, and again while it is held. */
    private Answer side(int code) {
        if (at != Stop.BAR) return Answer.KEPT;
        Act jump = forward(code) ? Act.JUMP_ON : Act.JUMP_BACK;
        jumpWhileHeld(code, jump, lastPress, firstRepeatMs);
        return new Answer(jump, true);
    }

    private boolean forward(int code) {
        return (code == KeyEvent.KEYCODE_DPAD_RIGHT) != mirroredSides.get(code);
    }

    /**
     * Jumps again {@code inMs} from now if the side pressed as {@code press} is still held
     * down then, on the bar of the card that holds the remote, and no key went down since;
     * and then every {@link ViewerKeys#HELD_JUMP_EVERY_MS}.
     */
    private void jumpWhileHeld(int code, Act jump, int press, long inMs) {
        later.later(() -> {
            if (press != lastPress || !holds || at != Stop.BAR || !down.get(code)) return;
            waitForAKey();
            jumps.jump(jump);
            jumpWhileHeld(code, jump, press, ViewerKeys.HELD_JUMP_EVERY_MS);
        }, inMs);
    }

    /** Keeps the rest of an intercepted key that would otherwise pass to the app in front. */
    private Answer finishKeptKey(int code, boolean down, boolean fresh) {
        if (!this.down.get(code)) return Answer.PASSES;
        if (fresh) {
            // Its release never came: the card has nothing more of that key.
            this.down.clear(code);
            return Answer.PASSES;
        }
        if (down) return Answer.KEPT;
        this.down.clear(code);
        if (code != KeyEvent.KEYCODE_BACK || !backHides) return Answer.KEPT;
        backHides = false;
        return new Answer(Act.HIDE, true);
    }

    /** A key of the table that just went down, on the card of a clip heard alone or not. */
    private Answer pressed(int code, boolean clip) {
        switch (code) {
            case KeyEvent.KEYCODE_DPAD_DOWN:
                if (at != Stop.BUTTON) move(Stop.values()[at.ordinal() + 1]);
                return Answer.KEPT;
            case KeyEvent.KEYCODE_DPAD_UP:
                if (at == Stop.FRAME) return giveBack();
                move(Stop.values()[at.ordinal() - 1]);
                return Answer.KEPT;
            case KeyEvent.KEYCODE_BACK:
                backHides = !clip;
                return giveBack();
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
                if (at == Stop.FRAME) {
                    ok.openedCard(!clip);
                    release();
                    return new Answer(Act.OPEN, true);
                }
                return at == Stop.BUTTON ? new Answer(Act.PLAY_PAUSE, true) : Answer.KEPT;
            default:
                return Answer.KEPT;
        }
    }

    /** Gives the remote back {@link #IDLE_MS} from now, unless a key comes before. */
    private void waitForAKey() {
        int key = ++lastKey;
        later.later(() -> {
            if (key == lastKey) release();
        }, IDLE_MS);
    }

    private Answer giveBack() {
        release();
        return new Answer(Act.RELEASED, true);
    }

    private void move(Stop to) {
        at = to;
        marks.mark(to);
    }

    /** The keys the card keeps while it holds the remote. */
    private static boolean ofTheTable(int code) {
        switch (code) {
            case KeyEvent.KEYCODE_DPAD_UP:
            case KeyEvent.KEYCODE_DPAD_DOWN:
            case KeyEvent.KEYCODE_DPAD_LEFT:
            case KeyEvent.KEYCODE_DPAD_RIGHT:
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_BACK:
                return true;
            default:
                return false;
        }
    }
}
