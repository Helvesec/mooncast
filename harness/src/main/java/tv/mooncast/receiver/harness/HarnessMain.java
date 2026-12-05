package tv.mooncast.receiver.harness;

import java.io.File;
import java.io.IOException;
import java.net.InetAddress;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import tv.mooncast.receiver.airplay.AirPlayReceiver;
import tv.mooncast.receiver.airplay.ReceiverConfig;
import tv.mooncast.receiver.airplay.ReceiverIdentity;
import tv.mooncast.receiver.airplay.ReceiverInfo;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.protocol.PairedSenders;
import tv.mooncast.receiver.protocol.PairingCodeListener;

/**
 * Runs the receiver core on a desktop JVM and records what a sender delivers, so sessions with
 * real senders can be measured without an Android device.
 *
 * <p>{@code --playback} also announces that the receiver plays a video from its address and
 * shows photos, and serves those requests with a sink that records playback events: see
 * {@link LoggingPlaybackSink}. {@code --playback-duration SECONDS} sets the
 * length of the video it pretends to play (600 by default). {@code --playback-hold MS}
 * sets how long each video is first kept on "loading", whoever hands it over, and 0 for a
 * video that is "playing" at once. By default the receiver holds as the app does: 1500 ms
 * what a web page hands over, and not at all what an app hands over.
 *
 * <p>{@code --pairing-code} serves the pairing by code to a sender that asks for it: the
 * code is written in the log, which is the screen of this receiver, on a line that starts
 * with "PAIRING CODE". {@code --require-code} also refuses every sender that has not
 * paired by code, and says so in what is announced. The senders that paired are
 * remembered in the state directory.
 *
 * <p>Unlike the app, which does both as its rule, this receiver asks senders of music for
 * their track and requires the code only when told to ({@code --features 0x803C280},
 * {@code --require-code}): it shows nothing of a track, and only the
 * {@code SET_PARAMETER} lines of its log tell one. With {@code --playback --require-code
 * --features 0x803C280} it announces what the app announces to a real sender.
 */
public final class HarnessMain {
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm:ss.SSS");

    private HarnessMain() {}

    public static void main(String[] args) throws Exception {
        String name = "MoonCast Harness";
        String bind = null;
        int port = 7000;
        File state = new File("state");
        File out = new File("out");
        String announce = "none";
        boolean proxy = false;
        long features = ReceiverConfig.DEFAULT_FEATURES;
        String model = null;
        String sourceVersion = null;
        int[] display = {1920, 1080, 60, 60};
        int[] ports = null;
        boolean playback = false;
        double playbackDuration = 600;
        long playbackHoldMs = LoggingPlaybackSink.BY_RULE;
        boolean pairingCode = false;
        boolean requireCode = false;
        for (int i = 0; i < args.length; i++) {
            switch (args[i]) {
                case "--name": name = args[++i]; break;
                case "--bind": bind = args[++i]; break;
                case "--port": port = Integer.parseInt(args[++i]); break;
                case "--state": state = new File(args[++i]); break;
                case "--out": out = new File(args[++i]); break;
                case "--announce": announce = args[++i]; break;
                case "--proxy": proxy = true; break;
                case "--features": features = Long.decode(args[++i]); break;
                case "--model": model = args[++i]; break;
                case "--srcvers": sourceVersion = args[++i]; break;
                case "--display": display = integers(args[++i]); break;
                case "--ports": ports = integers(args[++i]); break;
                case "--playback": playback = true; break;
                case "--pairing-code": pairingCode = true; break;
                case "--require-code": pairingCode = true; requireCode = true; break;
                case "--playback-duration":
                    playbackDuration = Double.parseDouble(args[++i]);
                    break;
                case "--playback-hold":
                    playbackHoldMs = Long.parseLong(args[++i]);
                    break;
                default: throw new IllegalArgumentException("Unknown option " + args[i]);
            }
        }
        ReceiverLog log = new ReceiverLog() {
            @Override public void info(String message) {
                System.out.println(LocalTime.now().format(CLOCK) + " " + message);
            }

            @Override public void warn(String message, Throwable cause) {
                System.out.println(LocalTime.now().format(CLOCK) + " ! " + message
                        + (cause == null ? "" : ": " + cause));
            }
        };
        ReceiverConfig.Builder builder = ReceiverConfig
                .builder(name, ReceiverIdentity.loadOrCreate(state))
                .controlPort(port)
                .display(display[0], display[1], display[2], display[3])
                .features(features)
                .trustProxyHeader(proxy)
                .mediaPlayback(playback)
                .log(log);
        if (pairingCode) {
            builder.pairingCodes(new PairingCodeListener() {
                @Override public void onCodeShown(String code) {
                    log.info("PAIRING CODE " + code);
                }

                @Override public void onCodeHidden() {
                    log.info("The pairing code is withdrawn");
                }
            }).pairedSenders(PairedSenders.inDirectory(state)).requirePairingCode(requireCode);
        }
        if (bind != null) builder.bindAddress(InetAddress.getByName(bind));
        if (model != null) builder.model(model);
        if (sourceVersion != null) builder.sourceVersion(sourceVersion);
        if (ports != null) builder.sessionPorts(ports[0], ports[1], ports[2], ports[3], ports[4]);
        ReceiverConfig config = builder.build();

        AirPlayReceiver receiver = new AirPlayReceiver(config, new RecordingSink(out, log),
                playback ? new LoggingPlaybackSink(out, log, playbackDuration, playbackHoldMs)
                        : null);
        receiver.start();
        if (playback) {
            log.info("Media playback announced: features 0x"
                    + Long.toHexString(config.announcedFeatures())
                    + (playbackHoldMs == LoggingPlaybackSink.BY_RULE
                            ? ", videos of web pages held on loading for "
                                    + LoggingPlaybackSink.RULE_HOLD_MS + " ms as a rule"
                            : playbackHoldMs > 0
                            ? ", videos held on loading for " + playbackHoldMs + " ms"
                            : ", videos not held on loading"));
        }
        List<Process> announcers = announce(announce, receiver.info(), receiver.port(), log,
                command -> new ProcessBuilder(command).redirectErrorStream(true)
                        .redirectOutput(ProcessBuilder.Redirect.DISCARD).start());
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            for (Process announcer : announcers) announcer.destroy();
            receiver.close();
        }));
        Thread.currentThread().join();
    }

    @FunctionalInterface
    interface AnnouncementLauncher {
        Process start(List<String> command) throws IOException;
    }

    static List<Process> announce(String tool, ReceiverInfo info, int port, ReceiverLog log,
            AnnouncementLauncher launcher) throws IOException {
        List<Process> processes = new ArrayList<>();
        if (tool.equals("none")) return processes;
        String[][] services = {
            {info.airPlayInstanceName(), ReceiverInfo.AIRPLAY_SERVICE_TYPE},
            {info.raopInstanceName(), ReceiverInfo.RAOP_SERVICE_TYPE},
        };
        List<Map<String, String>> records = List.of(info.airPlayTxt(), info.raopTxt());
        for (int i = 0; i < services.length; i++) {
            List<String> command = new ArrayList<>();
            if (tool.equals("print")) {
                // One line per service, for a wrapper that announces from another host.
                StringBuilder line = new StringBuilder("ANNOUNCE\t" + services[i][1] + "\t"
                        + services[i][0] + "\t" + port);
                for (Map.Entry<String, String> entry : records.get(i).entrySet()) {
                    line.append('\t').append(entry.getKey()).append('=').append(entry.getValue());
                }
                System.out.println(line);
                continue;
            }
            if (tool.equals("avahi")) {
                command.add("avahi-publish-service");
                command.add(services[i][0]);
                command.add(services[i][1]);
                command.add(Integer.toString(port));
            } else if (tool.equals("dns-sd")) {
                command.add("dns-sd");
                command.add("-R");
                command.add(services[i][0]);
                command.add(services[i][1]);
                command.add("local");
                command.add(Integer.toString(port));
            } else {
                throw new IllegalArgumentException("Unknown announcer " + tool);
            }
            for (Map.Entry<String, String> entry : records.get(i).entrySet()) {
                command.add(entry.getKey() + '=' + entry.getValue());
            }
            processes.add(launcher.start(command));
            log.info("Announced " + services[i][1]);
        }
        return processes;
    }

    private static int[] integers(String text) {
        String[] parts = text.split("[x@,]");
        int[] values = new int[parts.length];
        for (int i = 0; i < parts.length; i++) values[i] = Integer.parseInt(parts[i].trim());
        return values;
    }
}
