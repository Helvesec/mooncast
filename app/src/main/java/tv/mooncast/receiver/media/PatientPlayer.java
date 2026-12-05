package tv.mooncast.receiver.media;

import android.view.SurfaceHolder;
import java.io.IOException;
import java.util.Locale;
import tv.mooncast.receiver.airplay.ReceiverLog;

/**
 * A player that waits for its network: one of the players of the app, whose every order
 * is passed on as it is and whose every report is passed back, but for the failures
 * {@link NetworkWait} says to wait out. Whoever hears its reports is told, in place of
 * such a failure, that the video waits for data; the player is told to load again after
 * each one, and the news that it has data again ends the wait. A failure that is not
 * waited out is passed back as it came, and so is the last one of a wait that ran out:
 * the video then fails as it always did. The wait is counted from the moment the player
 * said that it waits for data, when it said so before it gave up.
 *
 * <p>The video stands where it stopped all that time: the player keeps its place when it
 * gives up, loads again from there, and its screen keeps the last picture.
 *
 * <p>Made and used on the main thread, where the player reports as well.
 */
final class PatientPlayer implements PlatformPlayer, PlatformPlayer.Reports {
    private final PlatformPlayer player;
    private final Reports reports;
    private final MainThread main;
    private final ReceiverLog log;
    private final NetworkWait wait = new NetworkWait();
    private final Runnable askAgain = this::askAgain;
    private final Runnable waitExpired = this::onWaitExpired;
    private boolean loaded;
    private boolean released;
    /** Since when the player waits for data, outside a wait; less than 0 when it does not. */
    private long stalledSinceMs = -1;
    /** The failure last waited out, which is what the video fails for if the wait runs out. */
    private FailureCause lastCause;
    private String lastSaid;

    /** @param players what makes the player whose network is waited for */
    PatientPlayer(Factory players, Reports reports, MainThread main, ReceiverLog log) {
        this.reports = reports;
        this.main = main;
        this.log = log;
        this.player = players.create(this);
    }

    /** True while the video is kept although its player gave it up: its network is waited for. */
    boolean awaitsNetwork() { return wait.underway(); }

    /**
     * True when a failure of the relay of the video is one the video is kept through:
     * one that would be waited out had the player said it. The player, which was
     * answered that what it asked for cannot be given now, asks again by itself, and
     * says so when it has had enough; the wait begins then.
     */
    boolean keepsThrough(FailureCause cause, String why) {
        if (released || !NetworkWait.waitedFor(cause, loaded)) return false;
        log.info("Player: its relay lost the network (" + why + "); left to its player, "
                + "which asks again");
        return true;
    }

    // ---- Orders, passed on ----

    @Override public void setVolume(float gain) { player.setVolume(gain); }

    @Override public void load(String location) throws IOException { player.load(location); }

    @Override public boolean loadAgain() { return player.loadAgain(); }

    @Override public void setDisplay(SurfaceHolder holder) { player.setDisplay(holder); }

    @Override public void setPicturesNeeded(boolean needed) { player.setPicturesNeeded(needed); }

    @Override public void seekTo(long positionMs) { player.seekTo(positionMs); }

    @Override public void start() { player.start(); }

    @Override public void pause() { player.pause(); }

    @Override public void setSpeed(float speed) { player.setSpeed(speed); }

    @Override public boolean isLive() { return player.isLive(); }

    @Override public long positionMs() { return player.positionMs(); }

    @Override public long earliestMs() { return player.earliestMs(); }

    @Override public long latestMs() { return player.latestMs(); }

    @Override public int droppedUnsaid() { return player.droppedUnsaid(); }

    @Override public void release() {
        released = true;
        endWait();
        player.release();
    }

    // ---- Reports, passed back ----

    @Override public void onLoaded(long durationMs, int width, int height) {
        loaded = true;
        reports.onLoaded(durationMs, width, height);
    }

    @Override public void onMoved() { reports.onMoved(); }

    @Override public void onNews(PlayerNews news, String said) {
        if (wait.underway()) {
            // Whoever listens was told that the video waits when its network was lost.
            if (news == PlayerNews.STALLED) return;
            if (news == PlayerNews.RESUMED) {
                log.info("Player: its network is back after " + wait.lastedMs(main.nowMs())
                        + " ms without data; the video goes on from " + place() + " s");
                endWait();
            }
        } else if (news == PlayerNews.STALLED) {
            // Where a wait is counted from, should this one end in a failure.
            if (stalledSinceMs < 0) stalledSinceMs = main.nowMs();
        } else if (news == PlayerNews.RESUMED) {
            stalledSinceMs = -1;
        }
        reports.onNews(news, said);
    }

    @Override public void onBuffered(int percent) { reports.onBuffered(percent); }

    @Override public void onPictureSize(int width, int height) {
        reports.onPictureSize(width, height);
    }

    @Override public void onVideoTrack() { reports.onVideoTrack(); }

    @Override public void onTitle(String title) { reports.onTitle(title); }

    @Override public void onTracks(HudTracks played) { reports.onTracks(played); }

    @Override public void onEnd() {
        endWait();
        reports.onEnd();
    }

    @Override public void onError(FailureCause cause, String said) {
        if (released) return;
        long nowMs = main.nowMs();
        boolean first = !wait.underway();
        if (!wait.holds(cause, loaded, nowMs, stalledSinceMs < 0 ? nowMs : stalledSinceMs)) {
            String waited = wait.underway() ? ", after " + wait.lastedMs(nowMs)
                    + " ms without data" : "";
            endWait();
            reports.onError(cause, said + waited);
            return;
        }
        lastCause = cause;
        lastSaid = said;
        main.removeCallbacks(askAgain);
        main.postDelayed(askAgain, NetworkWait.ASKS_AGAIN_AFTER_MS);
        if (!first) {
            log.info("Player: still without its network, " + wait.lastedMs(nowMs)
                    + " ms without data (" + said + ")");
            return;
        }
        log.info("Player: its network is lost at " + place() + " s, " + wait.lastedMs(nowMs)
                + " ms after it ran out of data (" + said + "); it is waited for, "
                + wait.leftMs(nowMs) / 1000 + " s more at the most");
        main.postDelayed(waitExpired, wait.leftMs(nowMs));
        reports.onNews(PlayerNews.STALLED, "its network is lost");
    }

    // ---- The wait ----

    private void askAgain() {
        if (released || !wait.underway()) return;
        log.info("Player: told to load again, after " + wait.lastedMs(main.nowMs())
                + " ms without data");
        boolean asked;
        try {
            asked = player.loadAgain();
        } catch (RuntimeException refused) {
            asked = false;
        }
        if (!asked) giveUp("; its player cannot load again");
    }

    private void onWaitExpired() {
        if (released || !wait.underway()) return;
        giveUp("; without data for " + NetworkWait.LASTS_MS / 1000
                + " s, its network is waited for no longer");
    }

    private void giveUp(String why) {
        endWait();
        reports.onError(lastCause, lastSaid + why);
    }

    private void endWait() {
        wait.over();
        stalledSinceMs = -1;
        main.removeCallbacks(askAgain);
        main.removeCallbacks(waitExpired);
    }

    /** Where the video stands, for the log. */
    private String place() {
        try {
            return String.format(Locale.ROOT, "%.3f", player.positionMs() / 1000.0);
        } catch (RuntimeException unknown) {
            return "?";
        }
    }
}
