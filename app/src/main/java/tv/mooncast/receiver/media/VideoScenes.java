package tv.mooncast.receiver.media;

import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.media.MediaScreens.Content;

/** Recall of a clip from the app's scenes, including a departure before its window arrives. */
final class VideoScenes {
    boolean recalled;
    boolean backFromUnseen;
    private final SoundInCard card;
    private final Supplier<LinkPlayer> player;
    private final BooleanSupplier unseen;
    private final Runnable seen;
    private final BooleanSupplier heard;
    private final MediaPresenter.Host host;
    private final MediaScreens<MediaPresenter.Screen> screens;
    private final ScreenWait videoWait;
    private final ReceiverLog log;

    VideoScenes(SoundInCard card, Supplier<LinkPlayer> player, BooleanSupplier unseen,
            Runnable seen, BooleanSupplier heard, MediaPresenter.Host host,
            MediaScreens<MediaPresenter.Screen> screens, ScreenWait videoWait, ReceiverLog log) {
        this.card = card;
        this.player = player;
        this.unseen = unseen;
        this.seen = seen;
        this.heard = heard;
        this.host = host;
        this.screens = screens;
        this.videoWait = videoWait;
        this.log = log;
    }

    void asked(boolean asked) {
        if (asked && screens.attached() == null) recalled = true;
    }

    void clear() { recalled = false; backFromUnseen = false; }

    /**
     * The home screen of the app came in front, or went: the card of the sound hears of it.
     * Gone {@code underASession}, Android closed it under a screen of a session come in front,
     * that of the video, not attached yet, as a rule: the video waits for it. Its clip was
     * left to its sound 0.26 s later on a Philips television.
     * In front again while the video so waits, the home screen asks for that screen again: the
     * video asked for nothing, and was given up at the end of the first wait.
     */
    void appHome(boolean inFront, boolean underASession) {
        boolean waitsUnderNoScene = recalled && !card.sceneInFront();
        card.homeInFront(inFront, player.get());
        String which = "the home screen of the app";
        if (inFront && waitsUnderNoScene) {
            log.info("Player: " + which + " is in front again: the video asks for its screen");
            host.openMediaScreen();
            videoWait.end();
            videoWait.begin();
        } else if (inFront) seenAgain(which); else if (!underASession) sceneGone(which);
    }

    /** The screen of the music came in front, or went: the card of the sound hears of it. */
    void musicInFront(boolean inFront) {
        card.musicInFront(inFront, player.get());
        String which = "the screen of the music";
        if (inFront) seenAgain(which); else sceneGone(which);
    }

    /**
     * A scene of the app, {@code which}, came in front of a video heard alone: the video
     * asks for its screen again, where it is, and the card of the music goes.
     */
    private void seenAgain(String which) {
        if (!unseen.getAsBoolean()) return;
        recalled = true;
        backFromUnseen = true;
        seen.run();
        if (player.get() == null) return;
        log.info("Player: " + which + " is in front: the video is on its screen again");
        if (screens.show(Content.VIDEO)) host.openMediaScreen();
        videoWait.end();
        videoWait.begin();
    }

    /**
     * The scene of the app, {@code which}, that brought a video heard alone back to its
     * screen, or requested the screen of the clip of its music, went before that
     * screen came ({@link #recalled}): it plays on for its sound, under the card of the
     * music. Home pressed at once after MoonCast was opened kept the screen from coming, and
     * the video played with neither until it was given up for it. The screen that came
     * attached before the scene under it stopped ({@link VideoShow#showOn}); a video it shows is left as any other.
     */
    boolean sceneGone(String which) {
        if (!recalled) return false;
        log.info("Player: " + which + " went before the screen of the video came: it plays"
                + " on for its sound, without its screen");
        return heard.getAsBoolean();
    }
}
