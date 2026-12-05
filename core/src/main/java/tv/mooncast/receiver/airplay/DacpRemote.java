package tv.mooncast.receiver.airplay;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import tv.mooncast.receiver.net.HttpRequest;

/** Music commands authorized by the sender's two headers and matching DNS-SD instance. */
final class DacpRemote implements AutoCloseable {
    private final DacpDiscovery discovery;
    private final ReceiverLog log;
    private final InetAddress sender;
    private final ScheduledExecutorService deadlines = Executors.newSingleThreadScheduledExecutor(
            task -> daemon(task, "mooncast-dacp-deadline"));
    private String identifier;
    private String token;
    private boolean looking;
    private boolean finding;
    private boolean lookedAgain;
    private long lookupGeneration;
    private boolean closed;
    private boolean busy;
    /** A 400 rejects the playing-time property for this session, not playback controls. */
    private boolean positionRefused;
    private DacpDiscovery.Registration lookup;
    private InetSocketAddress endpoint;
    /** The port that failed before a second lookup; kept when that lookup finds nothing. */
    private InetSocketAddress beforeLookingAgain;
    private Socket inFlight;

    DacpRemote(ReceiverConfig config, InetAddress sender, ReceiverLog log) {
        this.discovery = config.dacpDiscovery;
        this.sender = Objects.requireNonNull(sender);
        this.log = Objects.requireNonNull(log);
    }

    /** Captures headers before SETUP too; a connection cannot continually replace its authority. */
    void accept(HttpRequest request) {
        String instance;
        long generation;
        synchronized (this) {
            if (closed || looking) return;
            String named = request.header("DACP-ID");
            String remote = request.header("Active-Remote");
            if (named != null && DacpDiscovery.hex(named)) identifier = named;
            if (remote != null && validToken(remote)) token = remote;
            if (identifier == null || token == null) return;
            looking = true;
            finding = true;
            generation = ++lookupGeneration;
            instance = "iTunes_Ctrl_" + identifier.toUpperCase(Locale.ROOT);
        }
        log.info("Music remote: DACP headers present; looking for the sender's service");
        find(instance, generation);
    }

    private void find(String instance, long generation) {
        synchronized (this) {
            if (closed || generation != lookupGeneration) return;
        }
        DacpDiscovery.Registration started;
        try {
            started = discovery.find(instance, new DacpDiscovery.Answer() {
                @Override public void accept(InetSocketAddress value) { found(generation, value); }
                @Override public void failed(DacpDiscovery.Failure reason) {
                    unavailable(generation, reason);
                }
            });
        } catch (RuntimeException unavailable) {
            unavailable(generation, DacpDiscovery.Failure.DISCOVERY_FAILED);
            return;
        }
        boolean stopped;
        synchronized (this) {
            stopped = closed || generation != lookupGeneration;
            if (!stopped) lookup = started;
        }
        if (stopped && started != null) started.close();
    }

    private static boolean validToken(String value) {
        if (value.isEmpty() || value.length() > 10) return false;
        long number = 0;
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c < '0' || c > '9') return false;
            number = number * 10 + c - '0';
        }
        return number <= 0xffff_ffffL;
    }

    private void found(long generation, InetSocketAddress found) {
        boolean accepted;
        synchronized (this) {
            if (closed || generation != lookupGeneration || !finding) return;
            accepted = found != null && found.getPort() > 0 && found.getPort() <= 65535;
            // DNS-SD supplies the port; the control connection supplies the authenticated peer
            // and the IPv6 scope that Android 11 may omit from its DNS-SD answer.
            if (accepted) {
                endpoint = new InetSocketAddress(sender, found.getPort());
                beforeLookingAgain = null;
                finding = false;
            }
        }
        if (accepted) log.info("Music remote: DACP sender service ready for play, pause, "
                + "next and previous");
        else unavailable(generation, found == null ? DacpDiscovery.Failure.NOT_SEEN
                : DacpDiscovery.Failure.INVALID_PORT);
    }

    private void unavailable(long generation, DacpDiscovery.Failure reason) {
        synchronized (this) {
            if (closed || generation != lookupGeneration || !finding) return;
            // A session is never left worse off by its second lookup: the old port may answer again.
            endpoint = beforeLookingAgain;
            beforeLookingAgain = null;
            finding = false;
        }
        log.info(switch (reason) {
            case NOT_SEEN -> "Music remote: DACP sender service not seen within 10 seconds";
            case DISCOVERY_FAILED -> "Music remote: DACP discovery failed";
            case RESOLUTION_FAILED -> "Music remote: DACP resolution failed";
            case TYPE_MISMATCH -> "Music remote: DACP resolved service type differs";
            case NAME_MISMATCH -> "Music remote: DACP resolved service name differs";
            case INVALID_PORT -> "Music remote: DACP resolved service port is invalid";
        });
    }

    /** One changed port can be recovered; only a later viewer command uses the new answer. */
    private void lookAgain(InetSocketAddress failed) {
        DacpDiscovery.Registration retired;
        String instance;
        long generation;
        synchronized (this) {
            if (closed || lookedAgain || endpoint != failed) return;
            lookedAgain = true;
            beforeLookingAgain = failed;
            endpoint = null;
            finding = true;
            generation = ++lookupGeneration;
            retired = lookup;
            lookup = null;
            instance = "iTunes_Ctrl_" + identifier.toUpperCase(Locale.ROOT);
        }
        if (retired != null) retired.close();
        log.info("Music remote: DACP connection failed; "
                + "looking for the sender's service once more");
        find(instance, generation);
    }

    /** Never queues or repeats a command, or predicts playback; the caller owns fallback policy. */
    void submit(MusicCommand command, Consumer<MusicCommand.Result> completion) {
        Objects.requireNonNull(completion);
        Objects.requireNonNull(command);
        InetSocketAddress target;
        String credential;
        Socket socket;
        MusicCommand.Result immediate = null;
        String cause = null;
        boolean positionStopped = false;
        synchronized (this) {
            if (closed) immediate = MusicCommand.Result.CLOSED;
            else if (command.movesPosition() && positionRefused) {
                immediate = MusicCommand.Result.REJECTED;
                positionStopped = true;
            }
            else if (endpoint == null) immediate = MusicCommand.Result.UNAVAILABLE;
            else if (busy) immediate = MusicCommand.Result.BUSY;
            if (immediate == MusicCommand.Result.UNAVAILABLE) {
                if (identifier == null || token == null) {
                    cause = "Music remote: DACP headers absent";
                } else if (finding) {
                    cause = "Music remote: DACP sender service lookup is still in progress";
                }
            }
            if (immediate != null) {
                target = null;
                credential = null;
                socket = null;
            } else {
                target = endpoint;
                credential = token;
                socket = new Socket();
                inFlight = socket;
                busy = true;
            }
        }
        if (immediate != null) {
            if (positionStopped) {
                log.info("Music remote: DACP " + command + " skipped reason=position_stopped");
            } else {
                if (cause != null) log.info(cause);
                log.info("Music remote: DACP " + command + " " + immediate);
            }
            completion.accept(immediate);
            return;
        }
        daemon(() -> exchange(command, completion, target, credential, socket),
                "mooncast-dacp-command").start();
    }

    private void exchange(MusicCommand command, Consumer<MusicCommand.Result> completion,
            InetSocketAddress target, String credential, Socket socket) {
        MusicCommand.Result result = MusicCommand.Result.CLOSED;
        int status = -1;
        ScheduledFuture<?> deadline = null;
        try {
            synchronized (this) {
                if (!closed) {
                    deadline = deadlines.schedule(() -> closeSocket(socket),
                            DacpExchange.DEADLINE_MS, TimeUnit.MILLISECONDS);
                }
            }
            if (deadline != null) {
                status = DacpExchange.send(socket, target, credential, command,
                        () -> log.info("Music remote: DACP sent " + command));
                log.info("Music remote: DACP response " + status);
                result = status >= 300 ? MusicCommand.Result.REJECTED
                        : command.movesPosition() ? MusicCommand.Result.ACKNOWLEDGED
                        : MusicCommand.Result.ACCEPTED;
            }
        } catch (IOException unavailable) {
            // A closed socket remembers a successful connection: bytes may then have arrived.
            result = socket.isConnected() ? MusicCommand.Result.TIMED_OUT
                    : MusicCommand.Result.UNAVAILABLE;
        } finally {
            if (deadline != null) deadline.cancel(false);
            closeSocket(socket);
        }
        synchronized (this) {
            if (command.movesPosition() && status == 400) positionRefused = true;
            busy = false;
            inFlight = null;
            if (closed) result = MusicCommand.Result.CLOSED;
        }
        if (command.movesPosition() && status == 400) {
            log.info("Music remote: DACP position stopped reason=status_400");
        }
        if (result == MusicCommand.Result.UNAVAILABLE) {
            log.info("Music remote: DACP connection failed before sending");
            lookAgain(target);
        } else if (result == MusicCommand.Result.TIMED_OUT) {
            log.info("Music remote: DACP response timed out or incomplete");
        }
        synchronized (this) {
            if (closed) result = MusicCommand.Result.CLOSED;
        }
        log.info("Music remote: DACP " + command + " " + result);
        completion.accept(result);
    }

    @Override public void close() {
        DacpDiscovery.Registration stop;
        Socket socket;
        synchronized (this) {
            if (closed) return;
            closed = true;
            identifier = null;
            token = null;
            endpoint = null;
            beforeLookingAgain = null;
            stop = lookup;
            lookup = null;
            socket = inFlight;
        }
        try {
            if (stop != null) stop.close();
        } finally {
            try { closeSocket(socket); } finally { deadlines.shutdownNow(); }
        }
    }

    private static void closeSocket(Socket socket) {
        if (socket == null) return;
        try { socket.close(); } catch (IOException ignored) { }
    }

    private static Thread daemon(Runnable task, String name) {
        Thread thread = new Thread(task, name);
        thread.setDaemon(true);
        return thread;
    }
}
