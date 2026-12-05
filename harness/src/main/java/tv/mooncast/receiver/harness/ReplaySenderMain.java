package tv.mooncast.receiver.harness;

import java.io.File;
import java.io.IOException;
import java.io.PrintStream;
import java.util.List;
import java.util.Locale;

/**
 * Replays a session the harness recorded to a receiver, from the command line, so that what
 * a real sender did once (a phone turned over, a sound that stops) can be played again to
 * the harness or to the Android application without that sender:
 *
 * <pre>ReplaySenderMain HOST PORT DIRECTORY [options]</pre>
 *
 * <p>The streams go in clear, as those of {@link FakeSenderMain}. The pictures leave in
 * their order with the gaps they arrived with, each format announced where it was, and the
 * sound with its sample positions, modulo 2<sup>32</sup> since that is what a frame carries;
 * both are due as far ahead as they were.
 */
public final class ReplaySenderMain {
    private static final String USAGE = String.join("\n",
            "Usage: ReplaySenderMain HOST PORT DIRECTORY [options]",
            "  DIRECTORY     a session directory of the harness: video.h264, video-frames.csv,",
            "                audio.frames, audio-frames.csv (either pair may be missing)",
            "  --start S     replay from S seconds after the recorded session opened (default 0);",
            "                the pictures from the last key frame before S are sent first, at",
            "                once, so that the decoder can show the picture at S",
            "                the sound keeps its sample positions modulo 2^32: 4294967296 less",
            "                than recorded when the sender's counter wrapped before S",
            "  --duration S  replay S seconds of the recording (default: to its end)",
            "  --speed X     replay X times as fast (default 1); sound is then not playable",
            "  --no-audio    send the screen only; the recorded sound is then not read at all",
            "  --name NAME   name the sender announces");

    private ReplaySenderMain() {}

    public static void main(String[] args) throws Exception {
        int status = run(args, System.out, System.err);
        if (status != 0) System.exit(status);
    }

    /**
     * Does what the command line asks and returns the status the process ends with: 0 when
     * the part asked for was replayed to its end and the session closed, 1 when it was not,
     * 2 when the command line cannot be read. Apart from {@link #main} so that it can be
     * called, and its status looked at, without ending the caller.
     */
    static int run(String[] args, PrintStream out, PrintStream err) throws InterruptedException {
        if (args.length < 3) {
            err.println(USAGE);
            return 2;
        }
        String host = args[0];
        File directory = new File(args[2]);
        int port;
        double start = 0;
        double duration = Double.POSITIVE_INFINITY;
        double speed = 1;
        boolean withAudio = true;
        FakeSender.Options options = new FakeSender.Options().name("Replay Sender");
        try {
            port = Integer.parseInt(args[1]);
            for (int i = 3; i < args.length; i++) {
                switch (args[i]) {
                    case "--start": start = Double.parseDouble(args[++i]); break;
                    case "--duration": duration = Double.parseDouble(args[++i]); break;
                    case "--speed": speed = Double.parseDouble(args[++i]); break;
                    case "--no-audio": withAudio = false; break;
                    case "--name": options.name(args[++i]); break;
                    default:
                        err.println("Unknown option " + args[i] + "\n" + USAGE);
                        return 2;
                }
            }
        } catch (NumberFormatException | ArrayIndexOutOfBoundsException unreadable) {
            err.println("A port or the value of an option is missing or is not a number\n" + USAGE);
            return 2;
        }
        if (!(start >= 0) || !(duration > 0) || !(speed > 0) || Double.isInfinite(speed)) {
            err.println("--start is not negative; --duration and --speed are positive\n" + USAGE);
            return 2;
        }
        try (RecordedSession session = RecordedSession.open(directory, withAudio)) {
            ReplayWindow window = ReplayWindow.of(session, start, duration, withAudio);
            if (window.isEmpty()) {
                err.println("Nothing to replay: no picture and no sound in that part of "
                        + directory + ends(session));
                return 1;
            }
            SessionReplay replay = new SessionReplay(session, window, speed);
            out.println(describe(session, window, speed));
            try (FakeSender sender = new FakeSender(host, port, replay.options(options))) {
                return replay(replay, window, speed, sender, out) ? 0 : 1;
            }
        } catch (IOException failure) {
            err.println("Cannot replay " + directory + " to " + host + ":" + args[1] + ": "
                    + failure.getMessage());
            return 1;
        }
    }

    /** Replays the window through {@code sender} and ends the session; false when it did not go to its end. */
    private static boolean replay(SessionReplay replay, ReplayWindow window, double speed,
            FakeSender sender, PrintStream out) throws IOException, InterruptedException {
        replay.open(sender);
        replay.start(sender);
        // The primer is given the time it took to record: no decoder is slower.
        long deadline = System.nanoTime() + (long) ((primerMs(window)
                + window.lengthMs() / speed + 30_000) * 1_000_000L);
        boolean done = false;
        // A sender whose session was dropped stops at once, as a real one does.
        while (!done && !sender.sessionLost() && System.nanoTime() < deadline) {
            done = replay.awaitFinished(50);
        }
        if (!done) replay.stop();
        out.println(String.format(Locale.ROOT, "Sent %d pictures behind %d announcements of a format "
                + "(%d ahead of the window, the others at most %.1f ms late), %d audio "
                + "frames (%d withheld, %d synchronisations, at most %.1f ms late), "
                + "%d timing answers", replay.picturesSent(), replay.formatsSent(),
                replay.picturesPrimed(), replay.maxPictureLateMs(),
                replay.audioFramesSent(), replay.audioFramesWithheld(),
                replay.syncsSent(), replay.maxAudioLateMs(), sender.timingAnswers()));
        if (!done || replay.failure() != null) {
            out.println(sender.sessionLost() || replay.failure() != null
                    ? "The receiver dropped the session"
                            + (replay.failure() == null ? "" : ": " + replay.failure())
                    : "The replay did not finish in time");
            return false;
        }
        // What was sent last is due a little later: let it be played.
        Thread.sleep(replay.tailMs());
        sender.teardownStreams();
        return sender.teardownSession(5_000);
    }

    /** How long the pictures that lead up to the window took to arrive, in milliseconds. */
    private static double primerMs(ReplayWindow window) {
        return window.primer.isEmpty() ? 0
                : window.pictures.get(0).arrivalMs - window.primer.get(0).arrivalMs;
    }

    /** Where the recording ends, for whoever asked for a part past it. */
    private static String ends(RecordedSession session) {
        double endMs = 0;
        if (session.video() != null && !session.video().pictures().isEmpty()) {
            List<RecordedVideo.Picture> pictures = session.video().pictures();
            endMs = pictures.get(pictures.size() - 1).arrivalMs;
        }
        if (session.audio() != null) {
            for (RecordedAudio.Frame frame : session.audio().frames()) {
                endMs = Math.max(endMs, frame.arrivalMs);
            }
        }
        return String.format(Locale.ROOT, " (the recording ends at %.3f s)", endMs / 1000);
    }

    private static String describe(RecordedSession session, ReplayWindow window, double speed) {
        StringBuilder text = new StringBuilder(String.format(Locale.ROOT,
                "Replaying %.3f s from %.3f s of the recording", window.lengthMs() / 1000,
                window.originMs / 1000));
        if (speed != 1) text.append(String.format(Locale.ROOT, " at %.2fx", speed));
        text.append(": ");
        if (window.pictures.isEmpty()) {
            text.append("no picture");
        } else {
            int keyFrames = 0;
            int formats = 0;
            for (RecordedVideo.Picture picture : window.pictures) {
                if (picture.keyFrame) keyFrames++;
                formats += picture.announcements.size();
            }
            text.append(String.format(Locale.ROOT,
                    "pictures %d to %d (%d key frames, %d announcements of a format)",
                    window.pictures.get(0).index,
                    window.pictures.get(window.pictures.size() - 1).index, keyFrames, formats));
            if (!window.primer.isEmpty()) {
                text.append(String.format(Locale.ROOT, " behind the %d pictures since the key "
                        + "frame at %.3f s, sent at once", window.primer.size(),
                        window.primer.get(0).arrivalMs / 1000));
            }
        }
        if (!window.audioFrames.isEmpty()) {
            text.append(String.format(Locale.ROOT, ", %d %s frames", window.audioFrames.size(),
                    session.audio().codec()));
        }
        return text.toString();
    }
}
