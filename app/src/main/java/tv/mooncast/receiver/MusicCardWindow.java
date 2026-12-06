package tv.mooncast.receiver;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Bitmap;
import android.os.Handler;
import android.view.ContextThemeWrapper;
import android.view.LayoutInflater;
import android.view.ViewConfiguration;
import java.util.function.BooleanSupplier;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.card.BubbleContentChange;
import tv.mooncast.receiver.card.CardWindow;
import tv.mooncast.receiver.card.MusicCard;
import tv.mooncast.receiver.card.MusicCardGlassDrawable;
import tv.mooncast.receiver.music.NowPlaying;

/**
 * Lays the card of the music over what the viewer went to, for {@link NowPlaying}: the
 * small card of the design (states 34 to 36), in the bottom left corner, 5 % of the
 * width from the left and 12 % of the height from the bottom, as a window that takes no
 * focus ({@link CardWindow#overApps}). While it is laid, playback and track orders reach it
 * through Android's media session ({@link MusicCardKeys}); the service the viewer may turn on gives
 * it the remote ({@link CardRemoteLink}, {@link LaidCardRemote}). Without the permission to
 * display over other apps, none is laid, and the sound plays on with nothing on screen.
 *
 * <p>Used from the main thread only.
 */
final class MusicCardWindow {
    private final Context context;
    private final Handler main;
    private final NowPlaying<Bitmap> music;
    /** Whether sound arrives, as opposed to a sender that paused. */
    private final BooleanSupplier soundArrives;
    private final ReceiverLog log;
    /** The volume its sender sets, which the card shows while it is laid. */
    private final VolumeBoard volumes;
    /** What the card does when it holds the remote. */
    private final LaidCardRemote.Orders orders;
    /** Where the card meets the service that may give it the remote. */
    private final CardRemoteLink link;

    MusicCardWindow(Context context, Handler main, NowPlaying<Bitmap> music,
            BooleanSupplier soundArrives, VolumeBoard volumes, LaidCardRemote.Orders orders,
            CardRemoteLink link, ReceiverLog log) {
        this.context = context;
        this.main = main;
        this.music = music;
        this.soundArrives = soundArrives;
        this.volumes = volumes;
        this.orders = orders;
        this.link = link;
        this.log = log;
    }

    /**
     * Lays a card; null when none can be laid. See
     * {@link tv.mooncast.receiver.music.MusicHost#layMusicCard}.
     */
    @SuppressLint("InflateParams") // The card root is attached to its own CardWindow.
    NowPlaying.Screen lay() {
        if (!OverlayAccess.allowed(context)) {
            log.info("\"Display over other apps\" is not allowed: the music plays on without"
                    + " its card");
            return null;
        }
        // The words of the card in the language of the app (AppLanguage), asked now.
        Context drawn = new ContextThemeWrapper(AppLanguage.of(context), R.style.ReceiverTheme);
        MusicCard card = (MusicCard) LayoutInflater.from(drawn)
                .inflate(R.layout.music_card, null, false);
        MusicCardGlassDrawable glass = card.dressForBubble();
        CardTouch.wire(context, card);
        android.content.res.Resources resources = drawn.getResources();
        CardWindow window = CardWindow.overApps(drawn, card, new CardWindow.Look(
                glass.corner(), 1, false, "MoonCast card"), glass);
        BubbleContentChange changes = new BubbleContentChange(card, window);
        card.resizeWith(changes);
        MusicCardKeys keys = new MusicCardKeys(context, main, music::onViewerKey,
                music::onViewerCommand, () -> music.barAim().cancelSilence("ok"), soundArrives);
        card.follow(music, keys::refreshPlayback, false, DeviceWord.of(drawn));
        CornerPlace corner = new CornerPlace(resources, window, card, changes);
        corner.place();
        // Choose the launcher area before show() measures the glass and starts its entry.
        corner.follow(context);
        if (!window.show()) {
            corner.stop();
            card.stopFollowing();
            return null;
        }
        corner.shown();
        // A clip heard alone has keys of its own, which pause it: see CardCover.
        if (music.takesPlayPause()) keys.open();
        volumes.read(card);
        LaidCardRemote remote = new LaidCardRemote(card::mark, main::postDelayed,
                () -> !music.takesPlayPause(), orders, log,
                ViewConfiguration.getKeyRepeatTimeout(), android.os.SystemClock::uptimeMillis);
        remote.mirrorBar(card::mirroredThumbnail);
        link.laid(remote);
        log.info("The card of the music is laid over what is in front");
        return new NowPlaying.Screen() {
            @Override public void onTrackChanged() {
                if (music.takesPlayPause()) keys.open(); else keys.close();
                card.refresh();
            }

            @Override public void onMusicEnded() {
                log.info("The card of the music is taken away");
                link.lifted(remote);
                remote.lifted();
                changes.close();
                card.stopFollowing();
                volumes.leave(card);
                corner.leave();
                keys.close();
            }
        };
    }
}
