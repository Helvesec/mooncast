package tv.mooncast.receiver;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.res.Resources;
import android.os.Handler;
import android.view.ContextThemeWrapper;
import android.view.LayoutInflater;
import android.view.ViewConfiguration;
import java.util.function.BiConsumer;
import java.util.function.Supplier;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.airplay.TrackInfo;
import tv.mooncast.receiver.card.BubbleContentChange;
import tv.mooncast.receiver.card.CardWindow;
import tv.mooncast.receiver.card.MusicCard;
import tv.mooncast.receiver.card.MusicCardGlassDrawable;
import tv.mooncast.receiver.media.Overlay;
import tv.mooncast.receiver.media.SoundCard;
import tv.mooncast.receiver.media.SoundFace;
import tv.mooncast.receiver.media.ViewerCommand;

/**
 * Lays the card of a sound handed over by its address over what is in front, for the
 * presenter of the media ({@link tv.mooncast.receiver.media.MediaPresenter.Host#laySoundCard}):
 * the card of the music (res/layout/music_card.xml), in the same corner, as a window that
 * takes no focus ({@link CardWindow#overApps}), saying what {@link SoundFace} says (states 30 to 32
 * of the design). Play/pause reaches the sound through the media session
 * the sound has of its own. Without the permission to display over other apps, none is laid,
 * and the sound shows on its screen, the scene of MoonCast with the same card in its middle.
 * The card laid shows the volume its sender sets, as the card of the music does.
 * A music clip heard alone enables the same touch and remote controls as the music card;
 * it already has a media session for play/pause and does not open another one.
 *
 * <p>Used from the main thread only.
 */
final class SoundCardWindow {
    private final Context context;
    private final Handler main;
    private final BiConsumer<ViewerCommand, Long> clipOrder;
    /** The name of the sender of the session in progress, or null. */
    private final Supplier<String> senderName;
    /** The volume its sender sets, which the card shows while it is laid. */
    private final VolumeBoard volumes;
    private final ReceiverLog log;

    SoundCardWindow(Context context, Handler main, Supplier<String> senderName,
            VolumeBoard volumes, BiConsumer<ViewerCommand, Long> clipOrder, ReceiverLog log) {
        this.context = context;
        this.main = main;
        this.clipOrder = clipOrder;
        this.senderName = senderName;
        this.volumes = volumes;
        this.log = log;
    }

    /** Whether a card may be laid now: the app may display over other apps. */
    boolean allowed() {
        return OverlayAccess.allowed(context);
    }

    /** Lays a card; null when none can be laid. */
    @SuppressLint("InflateParams") // The card root is attached to its own CardWindow.
    SoundCard lay() {
        if (!OverlayAccess.allowed(context)) {
            log.info("\"Display over other apps\" is not allowed: the sound stays on its screen");
            return null;
        }
        // The words of the card in the language of the app (AppLanguage), asked now.
        Context drawn = new ContextThemeWrapper(AppLanguage.of(context), R.style.ReceiverTheme);
        MusicCard card = (MusicCard) LayoutInflater.from(drawn)
                .inflate(R.layout.music_card, null, false);
        MusicCardGlassDrawable glass = card.dressForBubble();
        // Ordinary sounds take no touch; a music clip enables its controls below.
        Resources resources = drawn.getResources();
        CardWindow window = CardWindow.overApps(drawn, card, new CardWindow.Look(
                glass.corner(), 1, false, "MoonCast card"), glass);
        BubbleContentChange changes = new BubbleContentChange(card, window);
        card.resizeWith(changes);
        CornerPlace corner = new CornerPlace(resources, window, card, changes);
        corner.place();
        // Choose the launcher area before show() measures the glass and starts its entry.
        corner.follow(context);
        if (!window.show()) {
            corner.stop();
            return null;
        }
        String sender = TrackInfo.clean(senderName.get());
        volumes.read(card);
        log.info("The card of the sound is laid over what is in front");
        return new SoundCard() {
            private LaidCardRemote remote;
            private boolean lifted;

            @Override public void forMusicClip(Runnable hide) {
                if (lifted || remote != null) return;
                CardTouch.wire(context, card);
                remote = new LaidCardRemote(card::mark, main::postDelayed, () -> true,
                        new ClipCardOrders(() -> context.startActivity(CardTouch.launch(context)),
                                clipOrder, hide), log, ViewConfiguration.getKeyRepeatTimeout(),
                        android.os.SystemClock::uptimeMillis);
                remote.mirrorBar(card::mirroredThumbnail);
                CardRemoteLink.ON_MAIN.laid(remote);
            }

            @Override public void show(Overlay now) {
                if (lifted) return;
                SoundFace face = SoundFace.of(now);
                card.showSound(face, sender);
                // The window keeps the device awake while the sound plays.
                card.setKeepScreenOn(face.keepsAwake);
            }

            @Override public void lift() {
                if (lifted) return;
                lifted = true;
                if (remote != null) CardRemoteLink.ON_MAIN.lifted(remote);
                if (remote != null) remote.lifted();
                card.setOnClickListener(null);
                card.setKeepScreenOn(false);
                volumes.leave(card);
                corner.stop();
                changes.close();
                window.leave(() -> { });
            }
        };
    }
}
