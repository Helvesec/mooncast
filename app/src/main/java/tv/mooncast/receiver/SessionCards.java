package tv.mooncast.receiver;

import android.content.Context;
import android.graphics.Bitmap;
import android.os.Handler;
import android.os.SystemClock;
import android.view.KeyEvent;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;
import java.util.function.Supplier;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.media.FailureCause;
import tv.mooncast.receiver.media.MediaPresenter;
import tv.mooncast.receiver.media.SoundCard;
import tv.mooncast.receiver.media.ViewerCommand;
import tv.mooncast.receiver.music.NowPlaying;
import tv.mooncast.receiver.protocol.PairingCodeListener;

/**
 * The cards of the sessions, held together for the service, which only makes them and hands
 * on what a session says: the pairing code a sender asked for, the card that says why a video
 * failed and the screens of the session brought back under it, the card of the music and the
 * one of a sound laid over the other apps, and the rule that keeps one card on screen at a
 * time ({@link OneCardAtATime}). This coordinator keeps those card lifecycles out of the
 * receiver service.
 *
 * <p>Used from the main thread only.
 */
final class SessionCards implements SessionDesk.Cards {
    /** The pairing code a sender asked for, while it is good. */
    private final PairingCodeBoard codes;
    /** One card at a time: the card of the music goes under that of a code or a failure. */
    private final OneCardAtATime cards;
    /** The card that says why a video failed. */
    private final FailureBoard failures;
    /** The mirror and the music of the session, brought back under that card. */
    private final ScreensUnderCard underCard;
    /** Lays the card of the music over the other apps once its screen was left. */
    private final MusicCardWindow musicCard;
    /** Lays the card of a sound handed over by its address over the other apps. */
    private final SoundCardWindow soundCard;
    private final ScreensUnderCard.Door door;
    private final Handler main;

    /**
     * @param soundPlaying whether the sound of the session arrives
     * @param sender the name the sender of the session gave, or null
     * @param dismissal what withdraws a code whose screen the viewer left
     * @param door what opens a screen a sender brings up, for that sender
     * @param volumes the volume a sender sets, which the cards laid over the other apps show
     *        and which goes under the card of a code or of a failure
     */
    SessionCards(Context context, Handler main, ReceiverLog log, NowPlaying<Bitmap> music,
            MediaPresenter media, BooleanSupplier soundPlaying, Supplier<String> sender,
            PairingCodeBoard.Dismissal dismissal, ScreensUnderCard.Door door,
            VolumeBoard volumes) {
        this.door = door;
        this.main = main;
        // A code ends the words of a failure through this class: the board of the failures
        // is made after the cards, and a reference to its method would be taken while it is
        // still null.
        cards = new OneCardAtATime(this::endFailure, music::onOtherCard, media::onOtherCard,
                volumes::onOtherCard);
        codes = new PairingCodeBoard(dismissal, cards::onCode);
        failures = new FailureBoard(new FailureCards(context, main, log, cards));
        underCard = new ScreensUnderCard(failures, door);
        musicCard = new MusicCardWindow(context, main, music, soundPlaying, volumes,
                cardOrders(context, music, media), CardRemoteLink.ON_MAIN, log);
        soundCard = new SoundCardWindow(context, main, sender, volumes,
                (order, heldMs) -> media.onSessionOrder(order, true, heldMs), log);
    }

    /**
     * What the card of the music does once it holds the remote: it opens the app as its icon
     * does, commands the sender of a music with the local mute fallback and asks it to move
     * its track from the sides of the bar, gives a
     * clip heard alone the orders of its media session, the device awake as a key of its remote
     * comes, and goes when the viewer hides it.
     */
    private static LaidCardRemote.Orders cardOrders(Context context, NowPlaying<Bitmap> music,
            MediaPresenter media) {
        return cardOrders(context, music, media, SystemClock::uptimeMillis);
    }

    static LaidCardRemote.Orders cardOrders(Context context, NowPlaying<Bitmap> music,
            MediaPresenter media, LongSupplier uptimeMs) {
        return new LaidCardRemote.Orders() {
            @Override public void open() {
                context.startActivity(CardTouch.launch(context));
            }

            @Override public void musicSeekCancelled(String reason) {
                music.barAim().cancelSilence(reason);
            }

            @Override public void musicPlayPause() {
                music.onViewerKey(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE);
            }

            @Override public void musicMove(boolean forward, boolean held) {
                musicMove(forward, held ? 1 : 0);
            }

            @Override public void musicMove(boolean forward, int repeats) {
                music.barAim().side(forward, repeats, uptimeMs.getAsLong(), false);
            }

            @Override public void musicMove(boolean forward, int repeats, long eventMs) {
                music.barAim().side(forward, repeats, eventMs, false);
            }

            @Override public void musicMoveReleased(boolean forward, int repeats) {
                music.barAim().up(forward, repeats, uptimeMs.getAsLong(), false);
            }

            @Override public void musicBarLeft() {
                music.barAim().endGesture();
            }

            @Override public void clipOrder(ViewerCommand order) {
                media.onSessionOrder(order, true);
            }

            @Override public void clipOrder(ViewerCommand order, long heldMs) {
                media.onSessionOrder(order, true, heldMs);
            }

            @Override public void hide() {
                music.onViewerHidTheCard();
            }
        };
    }

    /** The pairing code to show, for the screen that shows it. */
    PairingCodeBoard codes() {
        return codes;
    }

    /** Why the last video failed, for the card that says it. */
    FailureBoard failures() {
        return failures;
    }

    /**
     * What hears that a sender asked for a pairing code, or that its code has served, on a
     * thread of the receiver core; the board hears it on the main thread, while
     * {@code ended} is false. The code is shown on a screen of its own, over whatever is in
     * front, and is never written in the log.
     */
    PairingCodeListener codesAsked(BooleanSupplier ended) {
        return new CodesAsked(main::post, ended, codes, door);
    }

    /** Shows the mirror screen of the session, under the card while one says why. */
    @Override public void openMirror() {
        underCard.openMirror();
    }

    /** Shows the music screen of the session, under the card while one says why. */
    @Override public void openMusic() {
        underCard.openMusic();
    }

    /** A video failed for {@code cause}: a card says why over what its screen covered. */
    void sayFailure(FailureCause cause) {
        underCard.sayFailure(cause);
    }

    /** Something else is shown, or stopped: the card of the last failure goes. */
    void endFailure() {
        underCard.endFailure();
    }

    /** Lays the card of the music; null when none can be laid. */
    @Override public NowPlaying.Screen layMusicCard() {
        return musicCard.lay();
    }

    /** Lays the card of a sound; null when none can be laid. */
    SoundCard laySoundCard() {
        return soundCard.lay();
    }

    /** Whether a card of a sound may be laid now: the app may display over other apps. */
    boolean mayLaySoundCards() {
        return soundCard.allowed();
    }

    /** The service ends: the words of a failure are over. */
    void close() {
        failures.over();
    }
}
