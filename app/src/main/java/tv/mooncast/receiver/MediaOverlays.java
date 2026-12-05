package tv.mooncast.receiver;

import android.content.res.Resources;
import android.graphics.Rect;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;
import java.util.function.Consumer;
import tv.mooncast.receiver.card.CardFont;
import tv.mooncast.receiver.card.GlassPill;
import tv.mooncast.receiver.card.MusicCard;
import tv.mooncast.receiver.card.ThinRingDrawable;
import tv.mooncast.receiver.hud.CaptionRoom;
import tv.mooncast.receiver.media.BottomPlace;
import tv.mooncast.receiver.media.HudFocus;
import tv.mooncast.receiver.media.HudTouch;
import tv.mooncast.receiver.media.Overlay;
import tv.mooncast.receiver.media.SoundFace;
import tv.mooncast.receiver.volume.VolumeRoom;
import tv.mooncast.receiver.volume.VolumeView;

/**
 * The views laid over a video played from its address. They draw what an {@link Overlay}
 * says and decide nothing: when each shows is the rule of
 * {@link tv.mooncast.receiver.media.OverlayRules}. A video has the HUD of the reference layout
 * ({@link MediaHud}); a sound without pictures has its card in the middle of the scene of
 * MoonCast, which says what {@link SoundFace} says. The rest comes and goes with
 * a short fade: the sign of a wait, the thin ring in a pill of glass in the middle before a
 * video ever played and the small one in a dark disc at the bottom left once it did, and
 * the message that the network is lost, in glass at the bottom, which takes the place of
 * either ring (states 21, 26 and 27 of the design). The disc and the
 * message stand above the band of the HUD that is up. The HUD shows the focus the screen
 * keeps among its controls, and says what of it a touch reached; no view takes a key or a
 * touch itself. The captions are told what of the bottom of the screen to stay above, and
 * the HUD how high they are. The subtitles open a side panel at the right
 * ({@link HudCaptionPanel}), which captions stay left of and the volume does not cover.
 */
final class MediaOverlays {
    /** How long a view takes to come or to go. */
    private static final long FADE_MS = 200;

    private final View root;
    /** Black over the picture of the video before, on a screen kept for the next. */
    private final View curtain;
    private final GlassPill waiting;
    /** The dark disc of a wait in the course of a video, at the bottom left. */
    private final View waitDisc;
    private final GlassPill network;
    private final MediaHud hud;
    private final HudChoices choices;
    private final HudCaptionPanel captionPanel;
    /** The volume a sender sets, kept clear of the side panel; null on a screen without it. */
    private final VolumeView volume;
    private final CaptionView captions;
    private final HudCaptionMotion captionMotion;
    private Overlay shownHud;
    private HudFocus.Control focused;
    /** The card of a sound without pictures, in the middle of its scene. */
    private final MusicCard soundCard;
    /** The name of the sender of what plays, as the card of a sound says it; or empty. */
    private String sender = "";
    /** How much of the HUD of a video is up ({@link Overlay#videoHudState}). */
    private Overlay.Hud videoHud = Overlay.Hud.HIDDEN;

    MediaOverlays(View root, Consumer<Float> chooseSpeed) {
        curtain = root.findViewById(R.id.media_curtain);
        waiting = root.findViewById(R.id.media_waiting);
        network = root.findViewById(R.id.media_network);
        waitDisc = root.findViewById(R.id.media_wait_disc);
        glaze(root, waiting, network, waitDisc);
        this.root = root;
        // The screen and the message are measured once laid out, the message once it shows.
        root.addOnLayoutChangeListener((view, left, top, right, bottom, oldLeft, oldTop,
                oldRight, oldBottom) -> keepCaptionsClear());
        network.addOnLayoutChangeListener((view, left, top, right, bottom, oldLeft, oldTop,
                oldRight, oldBottom) -> keepCaptionsClear());
        hud = new MediaHud(root);
        captions = root.findViewById(R.id.media_captions);
        volume = root.findViewById(R.id.volume);
        // Before the glass list, which stays the last view of the screen.
        captionPanel = new HudCaptionPanel(root);
        captionPanel.moved(this::keepClearOfPanel);
        choices = new HudChoices(root, chooseSpeed);
        captions.heightsTo(hud::captions);
        captionMotion = new HudCaptionMotion(new HudCaptionMotion.Screen() {
            @Override public float hudRoom() { return hud.room(); }
            @Override public void showHud() {
                if (shownHud != null) hud.show(shownHud);
                hud.focus(drawnFocus());
            }
            @Override public void captionsMoved() { keepCaptionsClear(); }
        });
        hud.frames(captionMotion::hudMoved);
        soundCard = root.findViewById(R.id.media_sound_card);
        // Before any caption is drawn, once the views it reads are found.
        keepCaptionsClear();
    }

    /** Lays the glass of the two pills, the rings of a wait, the fonts of the message. */
    private static void glaze(View root, GlassPill waiting, GlassPill network, View waitDisc) {
        Resources resources = root.getResources();
        waiting.glaze(resources.getDimension(R.dimen.card_corner));
        ThinRingDrawable ring = ThinRingDrawable.small(resources);
        ((ImageView) waiting.findViewById(R.id.media_waiting_ring)).setImageDrawable(ring);
        ring.start();
        ThinRingDrawable discRing = ThinRingDrawable.small(resources);
        ((ImageView) waitDisc.findViewById(R.id.media_wait_disc_ring))
                .setImageDrawable(discRing);
        discRing.start();
        network.glaze(resources.getDimension(R.dimen.card_network_corner));
        TextView title = network.findViewById(R.id.media_network_title);
        title.setTypeface(CardFont.MEDIUM.typeface(resources));
        TextView sentence = network.findViewById(R.id.media_network_sentence);
        sentence.setTypeface(CardFont.TEXT.typeface(resources));
    }

    void tracks(tv.mooncast.receiver.media.TelevisionTracks tracks) {
        hud.tracks(tracks);
        captionPanel.attach(tracks);
        choices.attach(tracks);
    }

    boolean choicesOnRow() { return hud.choicesOnRow(); }

    Overlay holdChoices(Overlay shown) { return choices.hold(captionPanel.hold(shown)); }

    /** Back with a list or the side panel up: up one page of the panel, or it closes. */
    boolean closeChoices() { return captionPanel.back() || choices.close(); }

    /** A Back already held belongs to a list or panel even before its next HUD frame. */
    boolean choicesOpen() { return captionPanel.open() || choices.open(); }

    boolean choiceKey(HudFocus.Control focus, int code, int repeat) {
        return captionPanel.key(focus, code, repeat) || choices.key(focus, code, repeat);
    }

    /**
     * The captions and the volume keep clear of the side panel where it stands now, and the
     * HUD draws the focus on its controls only while the panel is closed.
     */
    private void keepClearOfPanel() {
        hud.focus(drawnFocus());
        keepCaptionsClear();
        if (volume == null) return;
        Rect at = captionPanel.shown();
        volume.keepClearOfPanel(at == null ? VolumeRoom.Avoided.NOTHING
                : new VolumeRoom.Avoided(at.left, at.right));
    }

    /** The card of a sound, the one this screen has: kept in the middle of its scene. */
    MusicCard soundCard() { return soundCard; }

    /**
     * The screen was turned: the captions keep clear of the HUD as its sizes are now
     * (the measured play row). Under a pause nothing else tells them, and turned
     * they stood where the HUD of the other way ends.
     */
    void sized() {
        keepCaptionsClear();
    }

    /** What plays was handed over by the sender of this name, which the card of a sound says. */
    void from(String senderName) {
        sender = senderName;
    }

    /** Draws what is laid over the video now. */
    void show(Overlay shown) {
        curtain.setVisibility(shown.covered ? View.VISIBLE : View.GONE);
        fade(waiting, shown.waitInTheMiddle());
        fade(waitDisc, shown.waitInTheCorner());
        fade(network, shown.networkMessage());
        if (shown.sound) soundCard.showSound(SoundFace.of(shown), sender);
        shownHud = shown;
        Overlay.Hud nextHud = shown.videoHudState();
        if (nextHud != Overlay.Hud.HIDDEN) videoHud = nextHud;
        captionMotion.show();
        keepCaptionsClear();
    }

    /**
     * Shows the focus on that control of the HUD of a video, or on none for null; none
     * shows without a HUD of a video up ({@link tv.mooncast.receiver.media.HudLook}).
     */
    void focus(HudFocus.Control focused) {
        this.focused = focused;
        hud.focus(drawnFocus());
    }

    /**
     * The control of the HUD drawn with the focus: none while the side panel is open, whose
     * highlighted row has it; the remote keeps its own, which Back gives the HUD again.
     */
    private HudFocus.Control drawnFocus() { return captionPanel.open() ? null : focused; }

    /** What a touch at ({@code x}, {@code y}) of the window reached of the full HUD. */
    HudTouch.Target touched(float x, float y) {
        return hud.touched(x, y);
    }

    /**
     * How far along the bar of the HUD a touch at {@code x} of the window is, in
     * thousandths.
     */
    int along(float x) {
        return hud.along(x);
    }

    /**
     * Keeps the glass of the message and the disc of a wait above the band of the HUD that
     * is up, or else 9 % of the height of the screen above its bottom, the disc 5 % of the
     * width from its left, whatever the size of the screen ({@link BottomPlace}); and the
     * captions clear of the bands of the HUD and of the message ({@link CaptionRoom}).
     */
    private void keepCaptionsClear() {
        Resources sizes = root.getResources();
        int height = root.getHeight();
        int taken = HudMotion.captionBoundary(
                below(videoHud), hud.distance(), captionMotion.room());
        network.setTranslationY(network.room().bottom - message(taken));
        waitDisc.setTranslationX(
                root.getWidth() * sizes.getFraction(R.fraction.card_wait_disc_left, 1, 1));
        waitDisc.setTranslationY(-BottomPlace.above(height,
                sizes.getFraction(R.fraction.card_wait_disc_bottom, 1, 1), taken));
        captions.clearOf(captionsBelow(taken),
                above(hud.fullDrawn() ? Overlay.Hud.FULL : Overlay.Hud.HIDDEN));
        captions.clearBeside(captionPanel.besideRight());
        // The title of the HUD stands above the captions as they stand under the full HUD,
        // up or not: in its place from the first picture of the HUD.
        captions.heightsUnder(captionsBelow(Overlay.Hud.FULL), above(Overlay.Hud.FULL));
    }

    /** How far above the bottom the glass of the message stands over a HUD that takes this. */
    private int message(int taken) {
        return BottomPlace.above(root.getHeight(),
                root.getResources().getFraction(R.fraction.card_network_bottom, 1, 1), taken);
    }

    /**
     * What of the bottom of the screen captions stay above under {@code videoHud}: its band,
     * or the glass of the message while it shows.
     */
    private int captionsBelow(Overlay.Hud videoHud) {
        return captionsBelow(below(videoHud));
    }

    private int captionsBelow(int taken) {
        Rect room = network.room();
        return BottomPlace.captions(taken, Boolean.TRUE.equals(network.getTag()),
                message(taken) + network.getHeight() - room.top - room.bottom);
    }

    /** What of the bottom of the screen the band of the HUD takes under {@code videoHud}. */
    private int below(Overlay.Hud videoHud) {
        return CaptionRoom.below(videoHud,
                Math.round(hud.captionsBottom()),
                // The button of the minimal HUD stands where that of the full one does.
                Math.round(hud.captionsBottom()));
    }

    /** What of the top of the screen captions stay under with {@code videoHud}. */
    private int above(Overlay.Hud videoHud) {
        Resources sizes = root.getResources();
        return CaptionRoom.above(videoHud,
                sizes.getDimensionPixelSize(R.dimen.hud_top_padding_vertical),
                sizes.getDimensionPixelSize(R.dimen.hud_icon_box));
    }

    /** Nothing is laid over what the screen shows from now on, until told otherwise. */
    void clear() {
        choices.close();
        curtain.setVisibility(View.GONE);
        hide(waiting);
        hide(waitDisc);
        hide(network);
        captionPanel.close();
        videoHud = Overlay.Hud.HIDDEN;
        shownHud = null;
        captionMotion.clear();
        hud.clear();
        captions.clearOf(0, 0);
    }

    private static void hide(View view) {
        view.setTag(false);
        view.animate().cancel();
        view.setVisibility(View.GONE);
    }

    /** Brings a view in or takes it out; one that is already asked the same is left alone. */
    private static void fade(View view, boolean in) {
        if (in == Boolean.TRUE.equals(view.getTag())) return;
        view.setTag(in);
        // An end that was to take the view away is dropped with what it ended.
        view.animate().cancel();
        if (in) {
            if (view.getVisibility() != View.VISIBLE) {
                view.setAlpha(0);
                view.setVisibility(View.VISIBLE);
            }
            view.animate().alpha(1).setDuration(FADE_MS).withEndAction(null);
        } else {
            view.animate().alpha(0).setDuration(FADE_MS)
                    .withEndAction(() -> view.setVisibility(View.GONE));
        }
    }
}
