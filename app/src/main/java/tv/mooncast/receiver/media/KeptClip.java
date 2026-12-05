package tv.mooncast.receiver.media;

/** Keeps the card and device presence through a bounded gap, with no player kept alive. */
final class KeptClip {
    private final MainThread main;
    private final Runnable expired;
    private final Runnable deadline = this::expire;
    private boolean on;
    private Boolean paused;
    private boolean presenceKept;

    KeptClip(MainThread main, Runnable expired) {
        this.main = main;
        this.expired = expired;
    }

    boolean on() { return on; }

    boolean unpaused() { return on && !Boolean.TRUE.equals(paused); }

    void viewer(ViewerCommand order, SoundInCard card, Presence presence) {
        if (!on || order.hud() || order.jumps()) return;
        if (order == ViewerCommand.PLAY_PAUSE) paused = !Boolean.TRUE.equals(paused);
        else if (order == ViewerCommand.PAUSE) paused = true;
        else if (order == ViewerCommand.PLAY) paused = false;
        else return;
        card.pauseBetweenClips(paused);
        presence.pauseBetweenClips(paused);
    }

    /** Releases only the player; the card and device presence pass to the next clip. */
    boolean keep(boolean eligible, Runnable releasePlayer, SoundInCard card, Presence presence) {
        if (on) return true;
        if (!eligible) return false;
        begin();
        presenceKept = true;
        releasePlayer.run();
        card.betweenClips();
        presence.betweenClips();
        return true;
    }

    /** A successor consumes the deadline before opening its player. */
    void opened(LinkPlayer player, Presence presence) {
        boolean continued = on && presenceKept;
        if (paused != null) player.initially(paused ? ViewerCommand.PAUSE : ViewerCommand.PLAY);
        end();
        if (continued) presence.followed(player); else presence.opened(player);
    }

    /** Leaving the kept screen transfers its remaining wait, without reopening a presence. */
    boolean leftScreen(MusicClips clips, MediaPresenter.Host host) {
        clips.heardAlone();
        long remaining = clips.remainingMs();
        boolean kept = !clips.direct() && clips.canFollow() && remaining > 0;
        if (kept) begin(remaining);
        if (clips.music() && !clips.direct()) host.onClipUnseen(true);
        return kept;
    }

    void begin() { begin(MusicClips.FOLLOW_MS); }

    private void begin(long remainingMs) {
        if (on) return;
        on = true;
        main.postDelayed(deadline, remainingMs);
    }

    void end() {
        on = false;
        paused = null;
        presenceKept = false;
        main.removeCallbacks(deadline);
    }

    private void expire() {
        if (!on) return;
        end();
        expired.run();
    }
}
