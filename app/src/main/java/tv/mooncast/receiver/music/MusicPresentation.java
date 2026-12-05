package tv.mooncast.receiver.music;

/**
 * The music's card and evidence that its screen or card really reached the viewer.
 *
 * <p>A viewer who leaves the screen, with Home, leaves the sound alone: it plays from the service,
 * and the session goes on; Back ends the session ({@link NowPlaying#onSessionClosed}). The music
 * then shows in its card, a small window laid over what the viewer went to, which takes no focus:
 * the design rule of 17 November, "on transforme en popup quand on appuie sur la touche Home". The
 * card stays or goes after the sound closed as the screen does, and comes with the next sound; it
 * goes under what stands in front of it ({@link CardCover}) and comes back after it. Without the
 * permission to display over other apps there is no card, and the sound plays on with nothing on
 * screen. The screen comes back, and the card goes, when the viewer opens the app while music plays
 * or keeps a known pause ({@link NowPlaying#onAppOpened}), and for a while after a video or a photo
 * of its sender seen on its screen and not left ({@link NowPlaying#onMediaSeen}). A screen that
 * something else hides, a television that sleeps or the video its sender hands over, was not left.
 *
 */
final class MusicPresentation {
    private final MusicHost host;
    private final MusicScreenAttachment screen;
    private final CardCover cover;
    private final Runnable heardAgain;
    /** The card laid over what the viewer went to, or null. */
    private NowPlaying.Screen card;
    /** A screen or card really arrived; merely asking for a window is not a presentation. */
    private boolean presented;

    MusicPresentation(MusicHost host, MusicScreenAttachment screen, CardCover cover,
            Runnable heardAgain) {
        this.host = host;
        this.screen = screen;
        this.cover = cover;
        this.heardAgain = heardAgain;
    }

    boolean hasCard() { return card != null; }

    boolean attach(NowPlaying.Screen up, boolean active, boolean shown, boolean left) {
        if (!screen.opening) return false;
        screen.attach(up);
        presented = true;
        if (cover.otherCard()) up.onOtherCard(true);
        host.onMusicPresentationKept(kept(active, shown, left));
        return true;
    }

    void ended() { presented = false; }

    /** A presentation retains focus while shown, or waiting under its temporary cover. */
    boolean kept(boolean active, boolean shown, boolean left) {
        return active && shown && presented
                && (screen.attached != null || screen.opening || card != null
                    || cover.lent() || left && cover.cardComesBack());
    }

    void changed() {
        if (screen.attached != null) screen.attached.onTrackChanged();
        if (card != null) card.onTrackChanged();
    }

    /**
     * A sound silenced by the viewer is heard again once nothing says it is silenced: no
     * screen, no card, nor a card that comes back once what stands in front of it is gone.
     */
    void heardUnlessSaid(boolean left, boolean shown) {
        if (screen.attached != null || screen.opening || card != null) return;
        if (left && shown && cover.cardComesBack()) return;
        heardAgain.run();
    }

    /**
     * Lays the card or takes it away, as it is wanted now: the viewer left the screen, the
     * music is shown, and nothing stands in front of the card. A card that could not be
     * laid, for want of the permission, is asked for again at the next change; meanwhile
     * nothing says a silence, and the sound is heard again. Kept for a card that never
     * came, the silence lasted until the end of the session, with no key left to end it.
     */
    void settle(boolean active, boolean shown, boolean left) {
        NowPlaying.Screen before = card;
        boolean wanted = active && left && shown && cover.clear();
        if (wanted && card == null) {
            card = host.layMusicCard();
            if (card != null) presented = true;
            if (card == null) heardUnlessSaid(left, shown);
        } else if (!wanted && card != null) {
            NowPlaying.Screen lifted = card;
            card = null;
            lifted.onMusicEnded();
        }
        if (cover.playPauseTurned() && card != null) card.onTrackChanged();
        presented = screen.attached != null || card != null
                || presented && (screen.opening || cover.lent() || left && cover.cardComesBack());
        host.onMusicPresentationKept(kept(active, shown, left));
        if (card != null && card != before) host.onMusicCardLaid();
    }
}
