package tv.mooncast.receiver.harness;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.PrintWriter;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import tv.mooncast.receiver.airplay.MediaSelection;
import tv.mooncast.receiver.airplay.Photo;
import tv.mooncast.receiver.airplay.PlaybackListener;
import tv.mooncast.receiver.airplay.PlaybackRequest;
import tv.mooncast.receiver.airplay.PlaybackSink;
import tv.mooncast.receiver.airplay.PlaybackState;
import tv.mooncast.receiver.airplay.PlaybackStatus;
import tv.mooncast.receiver.airplay.ReceiverLog;

/**
 * The playback sink of a trial with a real sender: it plays nothing, records playback events
 * (in the log and in {@code playback/requests.log} of the output directory),
 * keeps each photo as a file, and answers as a player would so that the sender goes on.
 *
 * <p>The player it stands for is a clock: a video of a fixed length whose position advances
 * with time at the speed the sender set. That is enough for a sender to draw its progress
 * bar, seek, pause and see the video end, which is what a trial is there to observe.
 *
 * <p>Like the player of the app, the clock of what a web page hands over is first held on
 * "loading": its sender is told "loading" and reads a video that is not ready, of no length,
 * at the position it will start from, and only after the hold is it told "playing", and
 * does the clock start. An iPhone does not run the clock of its page for a video that is
 * ready at once, and a trial with a phone on this receiver must not show that as if it were
 * the app's doing. What an app hands over is not held, as in the app. The app's rule and its
 * reasons are in {@code StartHold} of the app, which this module cannot see:
 * {@link #RULE_HOLD_MS} repeats its length and changes with it.
 */
final class LoggingPlaybackSink implements PlaybackSink {
    /**
     * How long the app holds a video of a web page as a rule: {@code StartHold.RULE_MS}
     * there.
     */
    static final long RULE_HOLD_MS = 1_500;
    /** The hold of a trial that asks for none of its own: that of the app's rule. */
    static final long BY_RULE = -1;
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm:ss.SSS");

    private final File directory;
    private final ReceiverLog log;
    private final double durationSeconds;
    private final long holdMs;
    /** Ends the holds; a daemon, so that it never keeps a trial from ending. */
    private final ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor(
            task -> {
                Thread thread = new Thread(task, "playback-hold");
                thread.setDaemon(true);
                return thread;
            });
    private PrintWriter journal;
    private int photos;

    private PlaybackListener listener;
    private boolean playing;
    /** The video asked for last is still held on "loading". */
    private boolean held;
    /** Counts the videos asked for: the end of a hold is for the video it was set for. */
    private int video;
    /** How many times the video was read while it was held. */
    private int loadingReads;
    private double rate;
    /** The position at {@link #anchorNs}; it has advanced since at {@link #rate}. */
    private double anchorSeconds;
    private long anchorNs;

    /**
     * @param holdMs how long each video is kept on "loading" before its clock starts; 0
     *        for a video that plays at once, {@link #BY_RULE} for the rule of the app:
     *        {@link #RULE_HOLD_MS} for what a web page hands over, no hold for the rest
     */
    LoggingPlaybackSink(File root, ReceiverLog log, double durationSeconds, long holdMs) {
        this.directory = new File(root, "playback");
        this.log = log;
        this.durationSeconds = durationSeconds;
        this.holdMs = holdMs;
    }

    @Override public synchronized void onPlay(PlaybackRequest request,
            PlaybackListener listener) {
        note("play " + request);
        note("  start share " + request.startFraction + ", start seconds "
                + request.startSeconds + ", rate " + request.rate);
        this.listener = listener;
        playing = true;
        rate = request.rate;
        anchorSeconds = Double.isNaN(request.startSeconds)
                ? request.startFraction * durationSeconds : request.startSeconds;
        anchorNs = System.nanoTime();
        int asked = ++video;
        loadingReads = 0;
        listener.onPlaybackStatus(PlaybackStatus.LOADING);
        long hold = holdMs != BY_RULE ? holdMs : request.fromAWebPage() ? RULE_HOLD_MS : 0;
        if (hold > 0) {
            held = true;
            timer.schedule(() -> endHold(asked, hold), hold, TimeUnit.MILLISECONDS);
        } else {
            held = false;
            listener.onPlaybackStatus(rate > 0 ? PlaybackStatus.PLAYING : PlaybackStatus.PAUSED);
        }
    }

    /**
     * The hold of video {@code asked}, of {@code holdMs}, is over: its clock starts, if it is
     * still wanted.
     */
    private synchronized void endHold(int asked, long holdMs) {
        if (asked != video || !playing || !held) return;
        held = false;
        anchorNs = System.nanoTime();
        note(String.format(Locale.ROOT, "held on loading for %d ms, read as loading %d times,"
                + " starts at %.3f s", holdMs, loadingReads, anchorSeconds));
        listener.onPlaybackStatus(rate > 0 ? PlaybackStatus.PLAYING : PlaybackStatus.PAUSED);
    }

    @Override public synchronized void onSeek(double positionSeconds) {
        note(String.format(Locale.ROOT, "seek to %.3f s (was at %.3f s)", positionSeconds,
                position()));
        anchorSeconds = Math.min(positionSeconds, durationSeconds);
        anchorNs = System.nanoTime();
    }

    @Override public synchronized void onRate(double value) {
        note(String.format(Locale.ROOT, "rate %.3f at %.3f s", value, position()));
        anchorSeconds = position();
        anchorNs = System.nanoTime();
        rate = value;
        // A held video is still "loading" for its sender, whatever speed it asks for.
        if (playing && !held) {
            listener.onPlaybackStatus(rate > 0 ? PlaybackStatus.PLAYING : PlaybackStatus.PAUSED);
        }
    }

    @Override public synchronized void onMuted(boolean muted) {
        note(String.format(Locale.ROOT, "%s at %.3f s", muted ? "muted" : "sound back",
                position()));
    }

    @Override public synchronized void onVolume(double decibels) {
        note(String.format(Locale.ROOT, "volume %.3f dB set on its sender's session, at %.3f s",
                decibels, position()));
    }

    @Override public synchronized void onSelection(MediaSelection chosen) {
        note("tracks chosen: groups=" + chosen.groups.size());
    }

    @Override public synchronized void onStop() {
        note(String.format(Locale.ROOT, "stop at %.3f s", position()));
        playing = false;
    }

    @Override public synchronized PlaybackState playbackState() {
        if (!playing) return PlaybackState.NOT_READY;
        if (held) {
            loadingReads++;
            return PlaybackState.builder().position(anchorSeconds).build();
        }
        double position = position();
        if (position >= durationSeconds) {
            note("the video reached its end");
            playing = false;
            listener.onPlaybackStatus(PlaybackStatus.ENDED);
        }
        return PlaybackState.builder().duration(durationSeconds).position(position).rate(rate)
                .readyToPlay(true).buffer(false, true, true)
                .loaded(0, durationSeconds).seekable(0, durationSeconds).build();
    }

    @Override public synchronized void onPhoto(Photo photo) {
        String extension = photo.contentType.contains("png") ? "png"
                : photo.contentType.contains("heic") ? "heic" : "jpg";
        File file = new File(directory, String.format(Locale.ROOT, "photo-%04d.%s", ++photos,
                extension));
        directory.mkdirs();
        try (FileOutputStream out = new FileOutputStream(file)) {
            out.write(photo.data);
            note("photo " + photo + " written to " + file);
        } catch (IOException failure) {
            log.warn("Cannot write " + file, failure);
        }
    }

    @Override public synchronized void onPhotoCleared() {
        note("photo cleared");
    }

    private double position() {
        if (!playing || held) return anchorSeconds;
        double moved = (System.nanoTime() - anchorNs) / 1e9 * rate;
        return Math.max(0, Math.min(durationSeconds, anchorSeconds + moved));
    }

    private void note(String line) {
        log.info("Playback sink: " + line);
        try {
            if (journal == null) {
                directory.mkdirs();
                journal = new PrintWriter(new File(directory, "requests.log"));
            }
            journal.println(LocalTime.now().format(CLOCK) + " " + line);
            journal.flush();
        } catch (IOException failure) {
            log.warn("Cannot write the playback journal", failure);
        }
    }
}
