package tv.mooncast.receiver.card;

import tv.mooncast.receiver.airplay.TrackInfo;

/** One shown track's late times retain their own arrival even while that track departs. */
public final class MusicProgressFade {
    public TrackInfo track;
    private boolean shown;
    private long began = -1;
    private float departing = -1;

    public MusicProgressFade(TrackInfo track) { this.track = track; }

    public void enrich(TrackInfo told) {
        if (track.title.isEmpty() && !told.title.isEmpty()
                || track.artist.isEmpty() && !told.artist.isEmpty()) {
            track = new TrackInfo(told.title.isEmpty() ? track.title : told.title,
                    told.artist.isEmpty() ? track.artist : told.artist, "");
        }
    }

    public void update(boolean shown, long now, boolean animate, boolean wordsVisible) {
        if (shown && !this.shown) began = animate && wordsVisible ? now : -1;
        this.shown = shown;
        if (!animate) began = -1;
    }

    /** A late arrival cannot brighten once its track starts leaving. */
    public void depart(long now) {
        if (departing < 0) departing = arrival(now);
    }

    public float alpha(long now, float content, boolean animate) {
        if (!animate) return content;
        return Math.min(content, departing < 0 ? arrival(now) : departing);
    }

    private float arrival(long now) {
        return began < 0 ? 1 : CardCurve.FAST_OUT_SLOW_IN.at(
                (now - began) / (float) MusicContentTransition.FADE_MILLIS);
    }

    public boolean moving(long now) {
        return shown && departing < 0 && began >= 0
                && now - began < MusicContentTransition.FADE_MILLIS;
    }

    public void delay(long hidden) { if (began >= 0) began += hidden; }

    /** Display snapshots keep their identity through enrichment of a missing field. */
    public static boolean same(TrackInfo first, TrackInfo second) {
        if (first == null || second == null) return first == second;
        boolean unknownFirst = first.title.isEmpty() && first.artist.isEmpty();
        boolean unknownSecond = second.title.isEmpty() && second.artist.isEmpty();
        return unknownFirst == unknownSecond && !conflicts(first.title, second.title)
                && !conflicts(first.artist, second.artist);
    }

    private static boolean conflicts(String first, String second) {
        return !first.isEmpty() && !second.isEmpty() && !first.equals(second);
    }
}
