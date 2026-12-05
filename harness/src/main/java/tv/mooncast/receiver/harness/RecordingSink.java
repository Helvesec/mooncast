package tv.mooncast.receiver.harness;

import java.io.BufferedOutputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.PrintWriter;
import java.util.Locale;
import tv.mooncast.receiver.airplay.AudioFormat;
import tv.mooncast.receiver.airplay.AudioFrame;
import tv.mooncast.receiver.airplay.MediaSink;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.airplay.SenderClock;
import tv.mooncast.receiver.airplay.SessionInfo;
import tv.mooncast.receiver.airplay.VideoFormat;
import tv.mooncast.receiver.airplay.VideoFrame;

/**
 * Writes each session to its own directory: the H.264 stream, the audio frames, and one line
 * per frame with its arrival time and its time on the sender's clock. A summary is logged
 * every five seconds.
 */
final class RecordingSink implements MediaSink {
    private final File root;
    private final ReceiverLog log;
    private int sessions;

    private File directory;
    private SenderClock clock;
    private long startedNs;
    private FileOutputStream video;
    private PrintWriter videoIndex;
    private DataOutputStream audio;
    private PrintWriter audioIndex;
    private Thread reporter;

    private long videoFrames;
    private long videoBytes;
    private long keyFrames;
    private long lastVideoArrival;
    private long maxVideoGapNs;
    private long videoTransitMinNs = Long.MAX_VALUE;
    private long videoTransitMaxNs = Long.MIN_VALUE;
    private long audioFrames;
    private long audioLost;
    private long audioLeadMinNs = Long.MAX_VALUE;
    private long audioLeadMaxNs = Long.MIN_VALUE;

    RecordingSink(File root, ReceiverLog log) {
        this.root = root;
        this.log = log;
    }

    @Override public synchronized void onSessionOpened(SessionInfo session) {
        directory = new File(root, String.format(Locale.ROOT, "session-%02d", ++sessions));
        directory.mkdirs();
        clock = session.clock;
        startedNs = System.nanoTime();
        videoFrames = videoBytes = keyFrames = audioFrames = audioLost = 0;
        lastVideoArrival = 0;
        resetWindow();
        reporter = new Thread(this::report, "harness-report");
        reporter.setDaemon(true);
        reporter.start();
        log.info("Recording to " + directory);
    }

    @Override public synchronized void onVideoFormat(VideoFormat format) {
        try {
            if (video == null) {
                video = new FileOutputStream(new File(directory, "video.h264"));
                videoIndex = new PrintWriter(new File(directory, "video-frames.csv"));
                videoIndex.println("frame,arrival_ms,sender_ms,transit_ms,bytes,key");
            }
            video.write(format.sps);
            video.write(format.pps);
        } catch (IOException failure) {
            log.warn("Cannot record video", failure);
        }
    }

    @Override public synchronized void onVideoFrame(VideoFrame frame) {
        if (video == null) return;
        try {
            video.write(frame.annexB);
        } catch (IOException failure) {
            log.warn("Cannot record video", failure);
        }
        long transit = frame.arrivalNanoTime - clock.toLocalNanoTime(frame.senderTimeNs);
        videoIndex.printf(Locale.ROOT, "%d,%.3f,%.3f,%.3f,%d,%d%n", videoFrames,
                (frame.arrivalNanoTime - startedNs) / 1e6, frame.senderTimeNs / 1e6,
                transit / 1e6, frame.annexB.length, frame.keyFrame ? 1 : 0);
        videoFrames++;
        videoBytes += frame.annexB.length;
        if (frame.keyFrame) keyFrames++;
        if (lastVideoArrival != 0) {
            maxVideoGapNs = Math.max(maxVideoGapNs, frame.arrivalNanoTime - lastVideoArrival);
        }
        lastVideoArrival = frame.arrivalNanoTime;
        videoTransitMinNs = Math.min(videoTransitMinNs, transit);
        videoTransitMaxNs = Math.max(videoTransitMaxNs, transit);
    }

    @Override public synchronized void onVideoClosed() {
        closeVideo();
    }

    @Override public synchronized void onAudioFormat(AudioFormat format) {
        try {
            if (audio != null) audio.close();
            audio = new DataOutputStream(new BufferedOutputStream(
                    new FileOutputStream(new File(directory, "audio.frames"))));
            audioIndex = new PrintWriter(new File(directory, "audio-frames.csv"));
            audioIndex.println("# " + format);
            audioIndex.println("position,arrival_ms,due_ms,lead_ms,bytes");
        } catch (IOException failure) {
            log.warn("Cannot record audio", failure);
        }
    }

    @Override public synchronized void onAudioFrame(AudioFrame frame) {
        if (audio == null) return;
        try {
            // Each frame: its length on four bytes, then its bytes; a lost frame has length -1.
            audio.writeInt(frame.lost() ? -1 : frame.payload.length);
            if (!frame.lost()) audio.write(frame.payload);
        } catch (IOException failure) {
            log.warn("Cannot record audio", failure);
        }
        long lead = 0;
        boolean timed = frame.senderTimeNs != Long.MIN_VALUE;
        if (timed) {
            lead = clock.toLocalNanoTime(frame.senderTimeNs) - frame.arrivalNanoTime;
            audioLeadMinNs = Math.min(audioLeadMinNs, lead);
            audioLeadMaxNs = Math.max(audioLeadMaxNs, lead);
        }
        audioIndex.printf(Locale.ROOT, "%d,%.3f,%s,%s,%d%n", frame.samplePosition,
                (frame.arrivalNanoTime - startedNs) / 1e6,
                timed ? String.format(Locale.ROOT, "%.3f", frame.senderTimeNs / 1e6) : "",
                timed ? String.format(Locale.ROOT, "%.3f", lead / 1e6) : "",
                frame.lost() ? -1 : frame.payload.length);
        audioFrames++;
        if (frame.lost()) audioLost++;
    }

    @Override public synchronized void onAudioFlush() {
        log.info("Audio flushed by the sender");
    }

    @Override public synchronized void onAudioClosed() {
        closeAudio();
    }

    @Override public void onVolume(double decibels) {
        log.info("Volume " + decibels + " dB");
    }

    /**
     * The bench has no screen to lend: a session its own sender covers with a video or a
     * photo is recorded on as it was, and the log says when it is covered and when it has
     * the screen back, so that a trial with a real sender is read from it.
     */
    @Override public boolean onSessionCovered(SessionInfo session, boolean withSound,
            long cover) {
        log.info("Mirror sink: the session is under a " + (withSound ? "video" : "photo")
                + " of its own sender, its streams are recorded on");
        return true;
    }

    @Override public void onSessionUncovered(SessionInfo session, long cover) {
        log.info("Mirror sink: the screen is the session's again");
    }

    @Override public synchronized void onSessionClosed(SessionInfo session) {
        closeVideo();
        closeAudio();
        if (reporter != null) reporter.interrupt();
        log.info(String.format(Locale.ROOT, "Session lasted %.1f s: %d video frames (%d key), "
                + "%d audio frames (%d lost)", (System.nanoTime() - startedNs) / 1e9, videoFrames,
                keyFrames, audioFrames, audioLost));
    }

    private void report() {
        long lastFrames = 0;
        long lastBytes = 0;
        long lastAudio = 0;
        try {
            while (true) {
                Thread.sleep(5_000);
                synchronized (this) {
                    log.info(String.format(Locale.ROOT, "t=%3.0fs video %4.1f fps %5.0f kbit/s gap<=%3.0f ms "
                            + "transit %s | audio %5.1f fr/s lead %s | clock %s offset %.3f s",
                            (System.nanoTime() - startedNs) / 1e9,
                            (videoFrames - lastFrames) / 5.0,
                            (videoBytes - lastBytes) * 8 / 5000.0, maxVideoGapNs / 1e6,
                            range(videoTransitMinNs, videoTransitMaxNs),
                            (audioFrames - lastAudio) / 5.0,
                            range(audioLeadMinNs, audioLeadMaxNs),
                            clock.measured() ? "measured" : "estimated",
                            clock.offsetNs() / 1e9));
                    lastFrames = videoFrames;
                    lastBytes = videoBytes;
                    lastAudio = audioFrames;
                    resetWindow();
                }
            }
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
        }
    }

    private void resetWindow() {
        maxVideoGapNs = 0;
        videoTransitMinNs = Long.MAX_VALUE;
        videoTransitMaxNs = Long.MIN_VALUE;
        audioLeadMinNs = Long.MAX_VALUE;
        audioLeadMaxNs = Long.MIN_VALUE;
    }

    private static String range(long minNs, long maxNs) {
        if (minNs == Long.MAX_VALUE) return "-";
        return String.format(Locale.ROOT, "%.0f..%.0f ms", minNs / 1e6, maxNs / 1e6);
    }

    private void closeVideo() {
        try {
            if (video != null) video.close();
        } catch (IOException ignored) {
            // The recording is then simply shorter.
        }
        if (videoIndex != null) videoIndex.close();
        video = null;
        videoIndex = null;
    }

    private void closeAudio() {
        try {
            if (audio != null) audio.close();
        } catch (IOException ignored) {
            // The recording is then simply shorter.
        }
        if (audioIndex != null) audioIndex.close();
        audio = null;
        audioIndex = null;
    }
}
