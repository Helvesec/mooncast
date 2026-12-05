package tv.mooncast.receiver;

import android.view.KeyEvent;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.media.ViewerCommand;
import tv.mooncast.receiver.music.CardRemote;

/**
 * The remote of the card of the music laid over the other apps ({@link MusicCardWindow}):
 * what {@link CardRemote} says each key does, carried out. The frame opens the music screen,
 * as a click on the card does. For music, the button asks the sender; unavailable
 * play/pause keeps its local fallback; the sides of the bar ask it to move the track. For a
 * clip heard alone, which MoonCast plays,
 * the button and the bar give it the orders its media session
 * gives it. Back let go hides the card of a music. The log says when the card takes the remote
 * and gives it back, and that the viewer hid it, never a key.
 *
 * <p>Used from the main thread only.
 */
final class LaidCardRemote implements CardRemoteLink.Card {
    /** What the card has done. */
    interface Orders {
        /** Opens the screen of the music. */
        void open();

        /** Asks the music sender to play or pause, with its local mute fallback. */
        void musicPlayPause();

        /** A key that ends local seek silence, even when its transport order is filtered. */
        default void musicSeekCancelled(String reason) {}

        /**
         * Asks the music sender to move its track back or on, from a side of the bar pressed
         * afresh, or {@code held} down and jumping again.
         */
        void musicMove(boolean forward, boolean held);

        /** A press or synthesized repeat, retaining its count for the shared gesture cadence. */
        default void musicMove(boolean forward, int repeats) {
            musicMove(forward, repeats > 0);
        }

        /** The original event time, or uptime when a synthesized repeat runs. */
        default void musicMove(boolean forward, int repeats, long eventMs) {
            musicMove(forward, repeats);
        }

        /** A side was let go, with the repeat count received from Android. */
        default void musicMoveReleased(boolean forward, int repeats) {}

        /** The bar lost its mark, including the card giving the remote back. */
        default void musicBarLeft() {}

        /** An order to the clip heard alone, given as its media session gives it. */
        void clipOrder(ViewerCommand order);

        default void clipOrder(ViewerCommand order, long heldMs) { clipOrder(order); }

        /** The viewer hid the card: the music plays on without it. */
        void hide();
    }

    private final CardRemote remote;
    private final CardRemote.Later later;
    /** Whether the card shows a clip heard alone, as opposed to a music. */
    private final BooleanSupplier clip;
    private final Orders orders;
    private final ReceiverLog log;
    private boolean held;
    private boolean heldJumpClip;
    private boolean barMarked;
    private int heldRepeats;
    private long heldEventMs;
    private final long firstRepeatMs;
    private BooleanSupplier mirroredBar = () -> false;

    /**
     * @param marks where the card draws the mark of the stop that has the remote
     * @param later runs a task later on the main thread
     * @param firstRepeatMs Android's wait before the first repeat of a key held down
     */
    LaidCardRemote(CardRemote.Marks marks, CardRemote.Later later, BooleanSupplier clip,
            Orders orders, ReceiverLog log, long firstRepeatMs) {
        this(marks, later, clip, orders, log, firstRepeatMs, null);
    }

    LaidCardRemote(CardRemote.Marks marks, CardRemote.Later later, BooleanSupplier clip,
            Orders orders, ReceiverLog log, long firstRepeatMs, LongSupplier eventClock) {
        this.clip = clip;
        this.firstRepeatMs = firstRepeatMs;
        this.later = later;
        this.orders = orders;
        this.log = log;
        remote = new CardRemote(at -> {
            boolean leftBar = barMarked && at != CardRemote.Stop.BAR;
            barMarked = at == CardRemote.Stop.BAR;
            if (leftBar && !this.clip.getAsBoolean()) orders.musicBarLeft();
            if (held != (at != null)) {
                held = at != null;
                log.info(held ? "The card of the music takes the remote"
                        : "The card of the music gives the remote back");
            }
            marks.mark(at);
        }, later, jump -> {
            if (heldJumpClip == clip.getAsBoolean()) {
                long repeatAt = heldEventMs + firstRepeatMs
                        + heldRepeats++ * tv.mooncast.receiver.media.ViewerKeys.HELD_JUMP_EVERY_MS;
                carryOut(jump, heldJumpClip, heldRepeats,
                        eventClock == null ? repeatAt : eventClock.getAsLong());
            }
        }, firstRepeatMs, log);
    }

    @Override public boolean holds() {
        return remote.holds();
    }

    void mirrorBar(BooleanSupplier mirroredBar) { this.mirroredBar = mirroredBar; }

    @Override public void take() {
        remote.take();
    }

    @Override public void release() {
        remote.release();
    }

    @Override public boolean key(int code, boolean down, int repeats, long atMs) {
        boolean heardAlone = clip.getAsBoolean();
        if (!heardAlone && remote.holds() && down && repeats == 0) {
            if (code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER)
                orders.musicSeekCancelled("ok");
            else if (code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_HOME)
                orders.musicSeekCancelled(code == KeyEvent.KEYCODE_BACK ? "back" : "home");
        }
        if (down && repeats == 0) {
            heldJumpClip = heardAlone;
            heldRepeats = 0;
            heldEventMs = atMs;
        }
        CardRemote.Answer answer = remote.key(code, down, repeats, atMs, heardAlone,
                mirroredBar.getAsBoolean());
        carryOut(answer.act, heardAlone, repeats, atMs);
        return answer.kept;
    }

    /**
     * Carries out the key for music or a local clip. A held side never crosses between them.
     */
    private void carryOut(CardRemote.Act act, boolean heardAlone, int repeats, long eventMs) {
        switch (act) {
            case OPEN:
                orders.open();
                break;
            case PLAY_PAUSE:
                if (heardAlone) orders.clipOrder(ViewerCommand.PLAY_PAUSE);
                else orders.musicPlayPause();
                break;
            case JUMP_BACK:
                if (heardAlone) orders.clipOrder(ViewerCommand.BACK, eventMs - heldEventMs);
                else orders.musicMove(false, repeats, eventMs);
                break;
            case JUMP_ON:
                if (heardAlone) orders.clipOrder(ViewerCommand.FORWARD, eventMs - heldEventMs);
                else orders.musicMove(true, repeats, eventMs);
                break;
            case BACK_UP:
                orders.musicMoveReleased(false, repeats);
                break;
            case ON_UP:
                orders.musicMoveReleased(true, repeats);
                break;
            case HIDE:
                log.info("The viewer hid the card of the music");
                // A turn later: the card gone, the service gives up the keys, and Android has
                // the answer of this one, kept, before.
                later.later(orders::hide, 0);
                break;
            default:
                break;
        }
    }

    /** The card is taken away: it gives the remote back, for good. */
    void lifted() {
        remote.stop();
    }
}
