package tv.mooncast.receiver.harness;

import java.io.File;
import java.io.PrintStream;
import java.util.Map;
import java.util.function.Function;

/**
 * Plays an H.264 file and a tone to a receiver from the command line, to try a receiver (the
 * harness, or the Android application in an emulator) without a phone:
 *
 * <pre>FakeSenderMain HOST PORT FILE.h264 SECONDS FPS [options]</pre>
 *
 * <p>The defaults are those of the end-to-end tests: pictures stamped with the instant they
 * are sent. A Mac that mirrors its screen is played with {@code --screen-lead-ms 100
 * --audio-lead-ms 160}; one that plays its music with {@code --no-screen --alac
 * --audio-lead-ms 1740 --audio-burst 16 --audio-first-sync 125 --flush-after 0}. A sender of
 * music also says what it plays, to a receiver that asks for it (feature bits 15 to 17,
 * see {@link TrackAsked}): {@code --title}, {@code --artist}, {@code --album},
 * {@code --artwork} and {@code --track-length} say it in the form the public description
 * of the protocol gives.
 *
 * <p>An iPhone that mirrors its screen over Wi-Fi hands its pictures over after the instant
 * they are stamped with, each by a time of its own (2 to 94 ms were measured): it is played
 * with {@code --screen-lead-ms -20 --screen-jitter-ms 60}. A network that is busy for a
 * while is {@code --late-ms 150 --late-from 10 --late-for 20}, one that is busy for three
 * seconds every half minute {@code --late-ms 150 --late-from 10 --late-for 3 --late-every
 * 30}, and one that lets nothing through for a moment {@code --stall-at 10 --stall-ms
 * 2000}; all hold the pictures and the sound back alike, with their stamps unchanged. A
 * network that loses a frame of sound in ten is {@code --audio-drop-every 10}, and one that
 * loses with it the first request the receiver makes for it, or its answer,
 * {@code --audio-drop-every 10 --resend-on-second-request}.
 *
 * <p>The sound is numbered from a random sequence number and a random timestamp, as a real
 * sender numbers it: two runs of this sender are then two streams that cannot be taken for
 * one another, which a receiver that keeps the same ports from one session to the next
 * relies on.
 */
public final class FakeSenderMain {
    private static final String USAGE = String.join("\n",
            "Usage: FakeSenderMain HOST PORT FILE.h264 SECONDS FPS [options]",
            "  --name NAME           name the sender announces",
            "  --no-audio            send the screen only",
            "  --no-screen           send the sound only (FILE is not read; give -)",
            "  --screen-lead-ms N    stamp pictures N ms ahead of sending them (default 0);",
            "                        negative stamps them behind that instant",
            "  --screen-jitter-ms N  hold each picture back by up to N ms, its stamp unchanged",
            "  --audio-jitter-ms N   hold each audio frame back by up to N ms, due as before",
            "  --late-ms N           hold pictures and sound back by N ms more for a while:",
            "  --late-from S         from second S of the stream on (default 0),",
            "  --late-for S          for S seconds (default: to the end),",
            "  --late-every S        and again every S seconds, counted from start to start",
            "  --stall-at S          let nothing leave from second S of the stream on,",
            "  --stall-ms N          for N ms; what was held back then leaves at once",
            "  --audio-lead-ms N     sound is due N ms after it is sent (default 250)",
            "  --alac                send the sound as Apple Lossless frames",
            "  --audio-rate HZ       announce and pace the sound at 44100 (default) or 48000",
            "  --audio-burst N       send the sound N frames at a time (default 1)",
            "  --audio-first-sync N  first synchronisation packet with frame N (default 0)",
            "  --audio-no-sync       send no synchronisation packet",
            "  --no-pair-setup       start with pair-verify",
            "  --pair-code CODE      ask the receiver to show a pairing code, and enter CODE",
            "  --pair-code-file FILE ask for a code, then wait (110 s at most) for FILE to",
            "                        hold the four digits read on the receiver's screen",
            "  --code-request-only   ask for a code, then close the connection and end: a",
            "                        sender that does not stay connected while the code is typed",
            "  --code-already-shown  with --pair-code or --pair-code-file: do not ask for a",
            "                        code, enter the one that is on screen (a sender that",
            "                        comes back after --code-request-only)",
            "  --identity FILE       keep the key the sender is known by in FILE, to come",
            "                        back as the same sender (with --no-pair-setup)",
            "  --timing LAYOUT       compact (default), ntp, silent or absent",
            "  --clock-start-ms N    what the sender's clock reads at start (default 1000000)",
            "  --drift-ppm X         how much faster than this machine the sender's clock runs",
            "  --audio-drop-every N  lose one audio frame in every N",
            "  --no-resend           do not answer requests for lost audio frames",
            "  --resend-on-second-request",
            "                        answer a request for a lost audio frame only from the",
            "                        second one that names the frame on",
            "  --volume DB           volume to set once streaming, -30 to 0",
            "  --volumes LIST        set these volumes on the session, in decibels and separated",
            "                        by commas, one a second while it streams: what the volume",
            "                        keys of an iPhone send (-1.875 a step, -144 for none)",
            "  --volumes-after S     the first of them S seconds after streaming starts",
            "                        (default 3), and not before the FLUSH of --flush-after",
            "  --flush-after S       send a FLUSH after S seconds; 0 sends it before the",
            "                        first frame, which it names",
            "  --audio-mode MODE     name the kind of sound once streaming (an iPhone: default)",
            "  --title TEXT          title of the track that plays, said once streaming to a",
            "                        receiver that asks for it, as each of the four below",
            "  --artist TEXT         its artist",
            "  --album TEXT          its album",
            "  --artwork FILE        its cover, a JPEG file",
            "  --track-length S      its length, said as a progress",
            "  --track-position S    how far into it the sound starts (default 0)",
            "  --device ID           the device the sender says it is, six bytes written as",
            "                        " + MirroredHandOver.DEFAULT_DEVICE + ": in the SETUP of its session and in",
            "                        every request of what it hands over, as an iPhone says it",
            "  --hand-over URL       while it mirrors, hand over the video at URL on other",
            "                        connections, as an iPhone does with the video its page",
            "                        plays; without --device it says it is the device above",
            "  --hand-over-after S   after S seconds of the session (default 5)",
            "  --hand-over-for S     and stop it S seconds later (default 10); 0 leaves the",
            "                        video to its own end",
            "  --hand-over-start S   where in the video it starts (default 0)");

    private FakeSenderMain() {}

    public static void main(String[] args) throws Exception {
        int status = run(args, System.out, System.err);
        if (status != 0) System.exit(status);
    }

    /**
     * Plays one session as the command line says.
     *
     * @return 0 when everything was sent and the receiver closed the session, 1 when the
     *         session was dropped or did not end, 2 when the command line is wrong
     */
    static int run(String[] args, PrintStream out, PrintStream err) throws Exception {
        return run(args, out, err, sender -> ScreenSender.Pacing.REAL_TIME);
    }

    static int run(String[] args, PrintStream out, PrintStream err,
            Function<FakeSender, ScreenSender.Pacing> screenPacing) throws Exception {
        if (args.length < 5) {
            err.println(USAGE);
            return 2;
        }
        String host = args[0];
        int port = Integer.parseInt(args[1]);
        boolean screen = !java.util.Arrays.asList(args).contains("--no-screen");
        H264Clip clip = screen ? H264Clip.read(new File(args[2])) : null;
        double seconds = Double.parseDouble(args[3]);
        double fps = Double.parseDouble(args[4]);
        if (seconds <= 0 || fps <= 0) throw new IllegalArgumentException("SECONDS and FPS are positive");

        FakeSender.Options options = new FakeSender.Options();
        java.security.SecureRandom random = new java.security.SecureRandom();
        options.audioStart(random.nextInt(1 << 16), random.nextInt() & 0xffffffffL);
        boolean audio = true;
        boolean resend = true;
        boolean secondRequest = false;
        int dropEvery = 0;
        Double volume = null;
        double[] volumes = {};
        int volumesAfter = 3;
        double flushAfter = -1;
        int burst = 1;
        long firstSync = 0;
        long screenJitterMs = 0;
        long audioJitterMs = 0;
        long lateMs = 0;
        double lateFrom = 0;
        double lateFor = -1;
        double lateEvery = -1;
        double stallAt = -1;
        long stallMs = 0;
        int audioRate = AudioTone.SAMPLE_RATE;
        String audioMode = null;
        String title = null;
        String artist = null;
        String album = null;
        byte[] artwork = null;
        double trackLength = -1;
        double trackPosition = 0;
        String pairCode = null;
        File pairCodeFile = null;
        boolean codeRequestOnly = false;
        boolean codeAlreadyShown = false;
        String device = null;
        MirroredHandOver handOver = null;
        double handOverAfter = 5;
        double handOverFor = 10;
        double handOverStart = 0;
        for (int i = 5; i < args.length; i++) {
            switch (args[i]) {
                case "--name": options.name(args[++i]); break;
                case "--no-audio": audio = false; break;
                case "--no-screen": break;
                case "--screen-lead-ms": options.screenLeadMs(Long.parseLong(args[++i])); break;
                case "--screen-jitter-ms": screenJitterMs = Long.parseLong(args[++i]); break;
                case "--audio-jitter-ms": audioJitterMs = Long.parseLong(args[++i]); break;
                case "--late-ms": lateMs = Long.parseLong(args[++i]); break;
                case "--late-from": lateFrom = Double.parseDouble(args[++i]); break;
                case "--late-for": lateFor = Double.parseDouble(args[++i]); break;
                case "--late-every": lateEvery = Double.parseDouble(args[++i]); break;
                case "--stall-at": stallAt = Double.parseDouble(args[++i]); break;
                case "--stall-ms": stallMs = Long.parseLong(args[++i]); break;
                case "--audio-lead-ms": options.audioLatencyMs(Long.parseLong(args[++i])); break;
                case "--alac": options.audioAlac(true); break;
                case "--audio-rate": audioRate = Integer.parseInt(args[++i]); break;
                case "--audio-burst": burst = Integer.parseInt(args[++i]); break;
                case "--audio-first-sync": firstSync = Long.parseLong(args[++i]); break;
                case "--audio-no-sync": firstSync = Long.MAX_VALUE; break;
                case "--no-pair-setup": options.pairSetup(false); break;
                case "--device": device = args[++i]; break;
                case "--hand-over": handOver = new MirroredHandOver(args[++i]); break;
                case "--hand-over-after": handOverAfter = Double.parseDouble(args[++i]); break;
                case "--hand-over-for": handOverFor = Double.parseDouble(args[++i]); break;
                case "--hand-over-start": handOverStart = Double.parseDouble(args[++i]); break;
                case "--pair-code": pairCode = args[++i]; break;
                case "--pair-code-file": pairCodeFile = new File(args[++i]); break;
                case "--code-request-only": codeRequestOnly = true; break;
                case "--code-already-shown": codeAlreadyShown = true; break;
                case "--identity": options.identity(identitySeed(new File(args[++i]))); break;
                case "--timing":
                    options.timing(TimingLayout.valueOf(args[++i].toUpperCase(java.util.Locale.ROOT)));
                    break;
                case "--clock-start-ms":
                    options.clockStartNs = Long.parseLong(args[++i]) * 1_000_000L;
                    break;
                case "--drift-ppm": options.clockDriftPpm = Double.parseDouble(args[++i]); break;
                case "--audio-drop-every": dropEvery = Integer.parseInt(args[++i]); break;
                case "--no-resend": resend = false; break;
                case "--resend-on-second-request": secondRequest = true; break;
                case "--volume": volume = Double.parseDouble(args[++i]); break;
                case "--volumes": volumes = VolumeList.decibels(args[++i]); break;
                case "--volumes-after": volumesAfter = Integer.parseInt(args[++i]); break;
                case "--flush-after": flushAfter = Double.parseDouble(args[++i]); break;
                case "--audio-mode": audioMode = args[++i]; break;
                case "--title": title = args[++i]; break;
                case "--artist": artist = args[++i]; break;
                case "--album": album = args[++i]; break;
                case "--artwork":
                    artwork = java.nio.file.Files.readAllBytes(new File(args[++i]).toPath());
                    break;
                case "--track-length": trackLength = Double.parseDouble(args[++i]); break;
                case "--track-position": trackPosition = Double.parseDouble(args[++i]); break;
                default:
                    err.println("Unknown option " + args[i] + "\n" + USAGE);
                    return 2;
            }
        }
        if (!SenderAudioFormat.announces(audioRate)) {
            err.println("--audio-rate is 44100 or 48000\n" + USAGE);
            return 2;
        }
        options.audioSampleRate(audioRate);
        if (dropEvery > 0) {
            AudioLoss loss = AudioLoss.everyNth(dropEvery, resend);
            options.audioLoss(secondRequest ? loss.losingFirstRequests() : loss);
        }
        options.audioBursts(burst, firstSync);
        if (!screen && !audio) throw new IllegalArgumentException("Nothing to send");
        boolean track = title != null || artist != null || album != null;
        if (!audio && (track || artwork != null || trackLength >= 0 || audioMode != null)) {
            err.println("A track and an audio mode are those of the sound: not with --no-audio\n"
                    + USAGE);
            return 2;
        }
        boolean spellWithoutTime = lateMs <= 0 && (lateFrom != 0 || lateFor >= 0);
        boolean againWithoutEnd = lateEvery >= 0 && (lateMs <= 0 || lateFor < 0
                || lateEvery <= lateFor);
        if (spellWithoutTime || againWithoutEnd || (stallMs > 0) != (stallAt >= 0)) {
            err.println("--late-from and --late-for go with --late-ms, --late-every with a "
                    + "shorter --late-for, --stall-at with --stall-ms\n" + USAGE);
            return 2;
        }
        // What the network does to both media alike; each has a jitter of its own.
        ArrivalDelay network = ArrivalDelay.NONE;
        if (lateMs > 0) {
            long fromNs = (long) (lateFrom * 1e9);
            network = network.late(lateMs * 1_000_000L, fromNs,
                    lateFor < 0 ? Long.MAX_VALUE : fromNs + (long) (lateFor * 1e9));
            if (lateEvery >= 0) network = network.lateEvery((long) (lateEvery * 1e9));
        }
        if (stallMs > 0) network = network.stall((long) (stallAt * 1e9), stallMs * 1_000_000L);
        options.screenHold(network.jitter(screenJitterMs * 1_000_000L));
        options.audioHold(network.jitter(audioJitterMs * 1_000_000L));

        if (handOver != null) {
            handOver.afterSeconds = handOverAfter;
            handOver.forSeconds = handOverFor;
            handOver.startSeconds = handOverStart;
            if (device == null) device = MirroredHandOver.DEFAULT_DEVICE;
        }
        if (device != null) options.device(device);
        long pictures = Math.round(seconds * fps);
        long audioFrames = Math.round(seconds * audioRate / AudioTone.SAMPLES_PER_FRAME);
        try (FakeSender sender = new FakeSender(host, port, options)) {
            sender.connect();
            Map<String, Object> info = sender.info();
            out.println("Receiver: " + info.get("name"));
            Object features = info.get("features");
            long announced = features instanceof Number ? ((Number) features).longValue() : 0;
            TrackAsked asked = TrackAsked.by(announced);
            if (codeRequestOnly) {
                sender.requestCode();
                out.println("The receiver was asked to show a pairing code; the sender leaves");
                return 0;
            }
            if (pairCode != null || pairCodeFile != null) {
                // A sender that pairs by code is known by the key it hands over then.
                options.pairSetup(false);
                if (!codeAlreadyShown) {
                    sender.requestCode();
                    out.println("The receiver was asked to show a pairing code");
                }
                try {
                    sender.enterCode(pairCode != null ? pairCode : awaitCode(pairCodeFile));
                } catch (SenderException refused) {
                    out.println("The code was refused: " + refused.getMessage());
                    return 1;
                }
                out.println("Paired by the code");
            }
            sender.pair();
            sender.setupSession();
            if (screen) sender.setupScreen();
            if (audio) sender.setupAudio();
            sender.record();
            if (volume != null) sender.setVolume(volume);
            long streamingSinceNs = System.nanoTime();
            if (screen) sender.screen().start(clip, fps, pictures, screenPacing.apply(sender));
            // A FLUSH at the start, answered before the first frame leaves: sent after the
            // first burst, it would name the frame after it and ask to discard the burst.
            boolean flushFirst = audio && flushAfter == 0 && flushAfter < seconds;
            if (flushFirst) {
                sender.audio().refuseOnceStarted("The FLUSH of --flush-after 0");
                sender.flush();
            }
            if (audio) sender.startAudio(audioFrames);
            if (handOver != null) handOver.start(sender, out);
            if (audioMode != null) sender.audioMode(audioMode);
            // Only what the receiver asks for, as an iPhone does.
            String unasked = asked.unasked(track, artwork != null, trackLength >= 0);
            if (!unasked.isEmpty()) {
                out.println("The receiver does not ask for " + unasked + " of the track"
                        + " (features 0x" + Long.toHexString(announced) + "): not said");
            }
            if (track && asked.texts) sender.setTrackInfo(title, artist, album);
            if (artwork != null && asked.cover) sender.setArtwork(artwork);
            if (trackLength >= 0 && asked.progress) {
                // Positions of the stream: in its samples, at the rate it is announced at.
                long now = sender.audioPosition();
                long start = now - Math.round(trackPosition * audioRate);
                sender.setProgress(start, now, start + Math.round(trackLength * audioRate));
            }
            long limitMs = (long) (seconds * 1000) + 30_000 + lateMs + stallMs;
            if (!flushFirst && flushAfter >= 0 && flushAfter < seconds) {
                Thread.sleep((long) (flushAfter * 1000));
                sender.flush();
            }
            // A sender whose session was dropped stops at once, as a real one does: sound
            // sent on to the ports of a session that is gone would reach the next one.
            long deadline = System.nanoTime() + limitMs * 1_000_000L;
            boolean done = false;
            boolean dropped = false;
            int volumesSet = 0;
            long lastVolumeNs = 0;
            while (!done && !dropped && System.nanoTime() < deadline) {
                // The volume keys, pressed one a second while the session streams; a whole
                // second after the one before still when the first comes late, as after the
                // wait for a FLUSH at a fraction of a second.
                long nowNs = System.nanoTime();
                long streamedS = (nowNs - streamingSinceNs) / 1_000_000_000L;
                if (volumesSet < volumes.length && streamedS >= volumesAfter
                        && (volumesSet == 0 || nowNs - lastVolumeNs >= 1_000_000_000L)) {
                    sender.setVolume(volumes[volumesSet]);
                    out.println("t+" + streamedS + " s: volume " + volumes[volumesSet]
                            + " dB set on the session");
                    volumesSet++;
                    lastVolumeNs = nowNs;
                }
                done = (!screen || sender.screen().awaitFinished(50))
                        && (!audio || sender.audio().awaitFinished(50));
                dropped = sender.sessionLost() || (screen && sender.screen().failure() != null);
            }
            if (volumesSet < volumes.length && !dropped) {
                out.println((volumes.length - volumesSet) + " of the volumes were not set: "
                        + "the stream ended first");
            }
            if (dropped) {
                out.println("The receiver dropped the session"
                        + (screen && sender.screen().failure() != null
                                ? ": " + sender.screen().failure() : ""));
                sender.close();
                return 1;
            }
            if (done && screen && !sender.screen().finishAndAwaitDrained(5_000)) {
                out.println("The receiver did not drain the screen stream");
                done = false;
            }
            out.println("Sent "
                    + (screen ? sender.screen().framesSent() + " pictures, " : "")
                    + (audio ? sender.audio().framesSent() + " audio frames ("
                            + sender.audio().framesLost() + " withheld, "
                            + sender.audio().framesResent() + " sent again), " : "")
                    + sender.timingAnswers() + " timing answers");
            // What was sent last is due up to the audio lead later: let it be played.
            if (audio) Thread.sleep(Math.max(0, options.audioLatencyMs));
            sender.teardownStreams();
            boolean closed = sender.teardownSession(5_000);
            return done && closed ? 0 : 1;
        }
    }

    /** The 32 private bytes kept in {@code file}, made and written there on first use. */
    /**
     * The 32 private bytes of the key in {@code file}; a new key, written there, when there
     * is no such file yet.
     */
    static byte[] identitySeed(File file) throws java.io.IOException {
        if (file.isFile()) {
            byte[] seed = java.nio.file.Files.readAllBytes(file.toPath());
            if (seed.length != 32) {
                throw new IllegalArgumentException(file + " does not hold a key of 32 bytes");
            }
            return seed;
        }
        byte[] seed = new byte[32];
        new java.security.SecureRandom().nextBytes(seed);
        java.nio.file.Files.write(file.toPath(), seed);
        return seed;
    }

    /** Waits for whoever reads the receiver's screen to write the code into {@code file}. */
    private static String awaitCode(File file) throws Exception {
        long deadline = System.nanoTime() + 110_000_000_000L;
        while (System.nanoTime() < deadline) {
            if (file.isFile()) {
                String text = new String(java.nio.file.Files.readAllBytes(file.toPath()),
                        java.nio.charset.StandardCharsets.US_ASCII).trim();
                if (text.matches("[0-9]{4}")) return text;
            }
            Thread.sleep(200);
        }
        throw new SenderException(SenderException.Reason.WRONG_STATE,
                "No code of four digits came in " + file + " within 110 s");
    }
}
