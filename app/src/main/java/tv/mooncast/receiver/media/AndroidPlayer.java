package tv.mooncast.receiver.media;

import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.view.SurfaceHolder;
import java.io.IOException;

/**
 * The player of Android as a {@link PlatformPlayer}: every order passed as is, and every
 * report with the numbers the player gave, said in the words of the receiver
 * ({@link PlayerNews#of}).
 */
final class AndroidPlayer implements PlatformPlayer, MediaPlayer.OnPreparedListener,
        MediaPlayer.OnCompletionListener, MediaPlayer.OnErrorListener,
        MediaPlayer.OnInfoListener, MediaPlayer.OnSeekCompleteListener,
        MediaPlayer.OnBufferingUpdateListener, MediaPlayer.OnVideoSizeChangedListener {
    static final Factory FACTORY = AndroidPlayer::new;

    private final MediaPlayer player = new MediaPlayer();
    private final Reports reports;

    private AndroidPlayer(Reports reports) {
        this.reports = reports;
        player.setAudioAttributes(new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                .build());
        player.setOnPreparedListener(this);
        player.setOnCompletionListener(this);
        player.setOnErrorListener(this);
        player.setOnInfoListener(this);
        player.setOnSeekCompleteListener(this);
        player.setOnBufferingUpdateListener(this);
        player.setOnVideoSizeChangedListener(this);
    }

    @Override public void setVolume(float gain) { player.setVolume(gain, gain); }

    @Override public void load(String location) throws IOException {
        player.setDataSource(location);
        player.prepareAsync();
    }

    /** What this player gave up it plays no more: a new one would have to be made. */
    @Override public boolean loadAgain() { return false; }

    @Override public void setDisplay(SurfaceHolder holder) { player.setDisplay(holder); }

    @Override public void seekTo(long positionMs) {
        player.seekTo(positionMs, MediaPlayer.SEEK_CLOSEST);
    }

    @Override public void start() { player.start(); }

    @Override public void pause() { player.pause(); }

    @Override public void setSpeed(float speed) {
        player.setPlaybackParams(player.getPlaybackParams().setSpeed(speed).setPitch(1f));
    }

    @Override public long positionMs() { return player.getCurrentPosition(); }

    @Override public long earliestMs() { return 0; }

    /**
     * The player of the platform gives no length to what has no end: -1, none known.
     * Asked before the video is loaded it throws nothing and reports an error of its
     * own instead, "player error -38 (0)", which ends the video: measured on the bench,
     * where every video failed within a second of its request while the media session
     * asked at each look whether it may be moved.
     */
    @Override public long latestMs() { return player.getDuration(); }

    @Override public void release() { player.release(); }

    @Override public void onPrepared(MediaPlayer prepared) {
        reports.onLoaded(prepared.getDuration(), prepared.getVideoWidth(),
                prepared.getVideoHeight());
    }

    @Override public void onSeekComplete(MediaPlayer moved) { reports.onMoved(); }

    @Override public boolean onInfo(MediaPlayer source, int what, int extra) {
        reports.onNews(PlayerNews.of(what), "player info " + what + ", " + extra);
        return true;
    }

    @Override public void onBufferingUpdate(MediaPlayer source, int percent) {
        reports.onBuffered(percent);
    }

    @Override public void onVideoSizeChanged(MediaPlayer source, int width, int height) {
        reports.onPictureSize(width, height);
    }

    @Override public void onCompletion(MediaPlayer finished) { reports.onEnd(); }

    @Override public boolean onError(MediaPlayer broken, int what, int extra) {
        // Its numbers say too little of why to tell one cause from another.
        reports.onError(FailureCause.OTHER, "player error " + what + " (" + extra + ")");
        // Handled: the player must not report the end of a video that broke.
        return true;
    }
}
