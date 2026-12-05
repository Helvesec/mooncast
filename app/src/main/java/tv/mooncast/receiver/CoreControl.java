package tv.mooncast.receiver;

import android.os.Handler;
import java.io.File;
import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Supplier;
import tv.mooncast.receiver.airplay.AirPlayReceiver;
import tv.mooncast.receiver.airplay.DacpDiscovery;
import tv.mooncast.receiver.airplay.ReceiverConfig;
import tv.mooncast.receiver.airplay.ReceiverIdentity;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.airplay.SessionInfo;
import tv.mooncast.receiver.media.MediaPresenter;
import tv.mooncast.receiver.playback.PlaybackSink;
import tv.mooncast.receiver.protocol.PairedSenders;
import tv.mooncast.receiver.protocol.PairingCodeListener;

/**
 * The receiver core in use: starts it, starts it again when it could not start, when the
 * port it wants is free again or when the device was renamed, closes it, and passes it what
 * it is asked. Its state lives on the main thread; the core is started, closed and told what
 * it is asked on one worker thread, {@code receiver-control}, because those calls open or
 * close sockets and wait for threads.
 */
final class CoreControl {
    /** What the service does when the receiver core changes; called on the main thread. */
    interface Host {
        /** Something of what the home screen and the notification say has changed. */
        void onCoreChanged();

        /** {@code listening} has started: it is to be announced. */
        void onListening(AirPlayReceiver listening);

        /** The receiver core is about to close: its announcement and sessions go with it. */
        void onStopping();

        /** Whether closing the receiver core now would cut a sender off. */
        boolean servesASender();
    }

    private final Handler main;
    private final ExecutorService control =
            Executors.newSingleThreadExecutor(task -> new Thread(task, "receiver-control"));
    private final ReceiverLog log;
    private final Supplier<File> files;
    private final DeviceName deviceName;
    private final Supplier<DisplaySize> announcedDisplaySize;
    private final PlaybackSink sink;
    /** Plays the video and shows the photo a sender hands over. */
    private final MediaPresenter media;
    private final PairingCodeListener showsCodes;
    private final Runnable senderConnected;
    private final Host host;
    private final DacpDiscovery dacpDiscovery;
    private final Runnable retryStart = this::retryStart;
    private final Runnable lookAtWantedPort = this::lookAtWantedPort;
    private final Runnable lookAtName = this::lookAtName;
    private final Rename rename = new Rename();

    // Main thread only.
    /** The name the receiver core in use was started under. */
    private String receiverName;
    /** Why the last start of the receiver core failed; null when it did not. */
    private String startFailure;
    /** What a bench asked of this process, of this service or of one that ended before it. */
    private BenchOptions options = BenchRun.options();
    private AirPlayReceiver announcedReceiver;
    /** The service is going away. */
    private boolean destroyed;
    /** Counts the starts of the receiver core: what an earlier one reports is out of date. */
    private int starts;
    /** How many starts failed in a row. */
    private int startFailures;

    /** The receiver core in use; written on the control thread. */
    private volatile AirPlayReceiver receiver;

    /**
     * @param files the folder of the app, where the identity and the paired senders are kept
     * @param showsCodes told on a thread of the receiver core of the pairing codes to show
     * @param senderConnected run on a thread of the receiver core when a sender connects
     */
    CoreControl(Handler main, ReceiverLog log, Supplier<File> files, DeviceName deviceName,
            Supplier<DisplaySize> announcedDisplaySize, PlaybackSink sink, MediaPresenter media,
            PairingCodeListener showsCodes, Runnable senderConnected, Host host,
            DacpDiscovery dacpDiscovery) {
        this.main = main;
        this.log = log;
        this.files = files;
        this.deviceName = deviceName;
        this.announcedDisplaySize = announcedDisplaySize;
        this.sink = sink;
        this.media = media;
        this.showsCodes = showsCodes;
        this.senderConnected = senderConnected;
        this.host = host;
        this.dacpDiscovery = dacpDiscovery;
    }

    /** What a bench asked of the receiver core in use. */
    BenchOptions options() {
        return options;
    }

    /** The name the receiver core in use was started under. */
    String name() {
        return receiverName;
    }

    /** Why the last start of the receiver core failed; null when it did not. */
    String startFailure() {
        return startFailure;
    }

    /** The receiver core that listens and is announced; null when none is. */
    AirPlayReceiver listening() {
        return announcedReceiver;
    }

    /** Starts the receiver core under the options it has; see {@link #startReceiver}. */
    void start() {
        startReceiver(options);
    }

    /** A bench asked for {@code requested}: the receiver core starts again under them. */
    void restartUnder(BenchOptions requested) {
        options = requested;
        BenchRun.keep(requested);
        stop();
        startReceiver(requested);
    }

    /**
     * Starts the receiver core on the control port {@code bench} names, or on a port the
     * system picks when another app holds that one. A start that fails is tried again by
     * itself: what made it fail may pass.
     */
    private void startReceiver(BenchOptions bench) {
        int start = ++starts;
        main.removeCallbacks(retryStart);
        main.removeCallbacks(lookAtWantedPort);
        String name = deviceName.nameUnder(bench.name);
        receiverName = name;
        host.onCoreChanged();
        media.trial().holdStarts(bench.startHoldMs);
        media.trial().readAsLoaded(bench.readAsLoaded);
        media.trial().playWith(bench.player);
        media.trial().awakeWhilePaused(bench.pausedAwakeMs);
        media.trial().littleMemory(bench.littleMemory);
        DisplaySize announced = announcedDisplaySize.get();
        control.execute(() -> {
            try {
                ReceiverIdentity identity = ReceiverIdentity.loadOrCreate(files.get());
                AirPlayReceiver started = ControlPort.open(bench.controlPort,
                        port -> listenOn(port, name, bench, identity, announced));
                receiver = started;
                main.post(() -> onReceiverStarted(start, started, bench.controlPort));
            } catch (IOException | RuntimeException failure) {
                log.warn("The receiver could not start ("
                        + failure.getClass().getSimpleName() + ")", null);
                main.post(() -> onStartFailed(start, String.valueOf(failure.getMessage())));
            }
        });
    }

    /** A receiver core that listens on {@code port}; on the control thread. */
    private AirPlayReceiver listenOn(int port, String name, BenchOptions bench,
            ReceiverIdentity identity, DisplaySize announced) throws IOException {
        ReceiverConfig config = CoreConfig.of(name, identity, port, announced, bench,
                showsCodes, PairedSenders.inDirectory(files.get()), senderConnected, dacpDiscovery, log);
        // Without the presenter the core refuses the media requests as well as not
        // announcing them: a bench that cuts them gets a receiver that only mirrors.
        AirPlayReceiver opening = new AirPlayReceiver(config, sink,
                bench.mediaPlayback ? media : null);
        try {
            opening.start();
            return opening;
        } catch (IOException | RuntimeException failure) {
            opening.close();
            throw failure;
        }
    }

    private void onReceiverStarted(int start, AirPlayReceiver started, int wantedPort) {
        if (destroyed || start != starts || started != receiver) return;
        startFailures = 0;
        startFailure = null;
        announcedReceiver = started;
        if (started.port() != wantedPort) {
            log.info("Port " + wantedPort + " is held by another app: the receiver listens on"
                    + " port " + started.port() + " instead, and announces that one");
            main.postDelayed(lookAtWantedPort, ControlPort.RETURN_CHECK_MS);
        }
        host.onListening(started);
        host.onCoreChanged();
    }

    private void retryStart() {
        if (!destroyed) startReceiver(options);
    }

    /** Whether a start that failed waits to be tried again by itself. */
    boolean waitsToStartAgain() {
        return main.hasCallbacks(retryStart);
    }

    /** Tries now the start that waits to be tried again; see {@link #waitsToStartAgain}. */
    void startAgainNow() {
        retryStart();
    }

    private void onStartFailed(int start, String why) {
        if (destroyed || start != starts) return;
        startFailures++;
        long wait = RetryDelay.afterFailures(startFailures);
        log.info("The receiver starts again in " + wait / 1000 + " s");
        startFailure = why;
        host.onCoreChanged();
        main.postDelayed(retryStart, wait);
    }

    /**
     * The receiver listens on another port than the one it wants: looks whether that one is
     * free again, and moves back to it. Not while a sender is connected, with or without a
     * session, nor while what one handed over or the code one asked for is on screen: the
     * move would cut it off.
     */
    private void lookAtWantedPort() {
        if (destroyed || announcedReceiver == null) return;
        if (host.servesASender()) {
            main.postDelayed(lookAtWantedPort, ControlPort.RETURN_CHECK_MS);
            return;
        }
        int start = starts;
        int wanted = options.controlPort;
        control.execute(() -> {
            boolean free = ControlPort.isFree(wanted);
            main.post(() -> {
                if (destroyed || start != starts) return;
                if (free && !host.servesASender()) {
                    log.info("Port " + wanted + " is free again: the receiver moves back to it");
                    stop();
                    startReceiver(options);
                } else {
                    main.postDelayed(lookAtWantedPort, ControlPort.RETURN_CHECK_MS);
                }
            });
        });
    }

    /**
     * The user may have renamed the device: the receiver core starts again under the new
     * name, which the announcement and {@code /info} then say. See {@link Rename}.
     */
    void lookAtName() {
        main.removeCallbacks(lookAtName);
        if (destroyed) return;
        String wanted = deviceName.nameUnder(options.name);
        Rename.Step step = rename.onWanted(receiverName, wanted, host.servesASender());
        if (step == Rename.Step.NOW) {
            log.info("The name of the device changed: the receiver starts again");
            stop();
            startReceiver(options);
        } else if (step != Rename.Step.NONE) {
            if (step == Rename.Step.LATER) {
                log.info("The name of the device changed: the receiver starts again"
                        + " once the sender it serves has left");
            }
            main.postDelayed(lookAtName, Rename.LOOK_AGAIN_MS);
        }
    }

    /** The service begins to go away: nothing of the receiver core is started any more. */
    void ending() {
        destroyed = true;
        main.removeCallbacks(retryStart);
        main.removeCallbacks(lookAtWantedPort);
        main.removeCallbacks(lookAtName);
    }

    /** Withdraws the announcement and closes the receiver core, sessions included. */
    void stop() {
        starts++;
        main.removeCallbacks(retryStart);
        main.removeCallbacks(lookAtWantedPort);
        announcedReceiver = null;
        host.onStopping();
        control.execute(() -> {
            AirPlayReceiver stopping = receiver;
            receiver = null;
            if (stopping != null) stopping.close();
        });
    }

    /**
     * Runs {@code last} on the control thread, after the receiver core has closed, and lets
     * that thread end.
     */
    void shutdown(Runnable last) {
        control.execute(last);
        control.shutdown();
    }

    /** The viewer left the screen of a pairing code: the receiver core withdraws that code. */
    void dismissPairingCode(String code) {
        try {
            control.execute(() -> {
                AirPlayReceiver current = receiver;
                if (current != null) current.dismissPairingCode(code);
            });
        } catch (RejectedExecutionException serviceDestroyed) {
            // The receiver core is being closed, and its code with it.
        }
    }

    /**
     * The viewer left the media screen. The receiver core ends what was shown and tells the
     * sender, whose controls then go back to its own screen.
     */
    void stopPlayback(SessionInfo target) {
        String keptDevice = media.keptSenderDevice();
        try {
            control.execute(() -> {
                AirPlayReceiver current = receiver;
                if (current != null) current.stopPlayback(target, keptDevice);
            });
        } catch (RejectedExecutionException serviceDestroyed) {
            // The receiver core is being closed, and what it showed with it.
        }
    }

    /** Another app takes playback: stop and close only the session captured by the caller. */
    void yieldPlayback(SessionInfo target) {
        try {
            control.execute(() -> {
                AirPlayReceiver current = receiver;
                if (current == null) return;
                current.stopPlayback(target);
                current.closeSession(target);
            });
        } catch (RejectedExecutionException serviceDestroyed) {
            // The receiver core is already being closed.
        }
    }

    /** Ends only this session; a replacement arriving before the task runs is left alone. */
    void closeSession(SessionInfo target) {
        try {
            control.execute(() -> {
                AirPlayReceiver current = receiver;
                if (current != null) current.closeSession(target);
            });
        } catch (RejectedExecutionException serviceDestroyed) {
            // The receiver core is being closed, and its sessions with it.
        }
    }

    /** For {@link MemoryRelief}: the photos senders gave ahead of showing them, in bytes. */
    long forgetPhotosKeptAhead() {
        AirPlayReceiver current = receiver;
        return current == null ? 0 : current.forgetPhotosKeptAhead();
    }
}
