package tv.mooncast.receiver;

import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.os.Handler;
import java.net.InetSocketAddress;
import java.util.ArrayDeque;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import tv.mooncast.receiver.airplay.DacpDiscovery;

/** A short DNS-SD lookup, begun only after the core has received both DACP headers. */
final class AndroidDacpDiscovery implements DacpDiscovery {
    static final long LIMIT_MS = 10_000;
    static final long RETRY_MS = 250;
    private final Backend backend;
    private final Loop main;
    private final Consumer<String> log;
    private final ArrayDeque<Search> waiting = new ArrayDeque<>();
    private Resolution active;

    AndroidDacpDiscovery(NsdManager nsd, Handler main) {
        this(new AndroidBackend(nsd), new Loop() {
            @Override public void post(Runnable task) { main.post(task); }
            @Override public void later(Runnable task, long millis) { main.postDelayed(task, millis); }
            @Override public void remove(Runnable task) { main.removeCallbacks(task); }
        }, new LogcatLog()::info);
    }

    AndroidDacpDiscovery(Backend backend, Loop main) {
        this(backend, main, message -> { });
    }

    AndroidDacpDiscovery(Backend backend, Loop main, Consumer<String> log) {
        this.backend = Objects.requireNonNull(backend);
        this.main = Objects.requireNonNull(main);
        this.log = Objects.requireNonNull(log);
    }

    @Override public Registration find(String instance, Answer answer) {
        Search search = new Search(instance, answer);
        main.post(search::start);
        return search;
    }

    interface Loop {
        void post(Runnable task);
        void later(Runnable task, long millis);
        void remove(Runnable task);
    }

    interface Backend {
        Registration browse(Listener listener);
        void resolve(Service service, ResolveAnswer answer);
    }

    interface ResolveAnswer extends Answer {
        void platformFailed(int error);
    }

    interface Listener {
        void found(Service service);
        void failed(int error);
    }

    static final class Service {
        final String name;
        final String type;
        final Object nativeInfo;
        Service(String name, String type, Object nativeInfo) {
            this.name = name;
            this.type = type;
            this.nativeInfo = nativeInfo;
        }
    }

    private final class Search implements Registration, Listener {
        private final String instance;
        private final Answer answer;
        private final AtomicBoolean stopped = new AtomicBoolean();
        private Service service;
        private boolean busyReported;
        private final Runnable expired = () -> fail(service == null
                ? Failure.NOT_SEEN : Failure.RESOLUTION_FAILED);
        private Registration browsing;
        private final Runnable retry = () -> enqueue(this);

        Search(String instance, Answer answer) {
            this.instance = instance;
            this.answer = Objects.requireNonNull(answer);
        }

        void start() {
            if (stopped.get()) return;
            if (!DacpDiscovery.sameInstance(instance, instance)) {
                fail(Failure.NAME_MISMATCH);
                return;
            }
            main.later(expired, LIMIT_MS);
            try {
                Registration started = backend.browse(this);
                if (stopped.get()) started.close();
                else browsing = started;
            } catch (RuntimeException unavailable) {
                fail(Failure.DISCOVERY_FAILED);
            }
        }

        @Override public void found(Service service) {
            main.post(() -> {
                if (stopped.get() || this.service != null || service == null
                        || !DacpDiscovery.sameType(service.type)
                        || !DacpDiscovery.sameInstance(instance, service.name)) return;
                this.service = service;
                enqueue(this);
            });
        }

        @Override public void failed(int error) {
            main.post(() -> {
                if (stopped.get()) return;
                log.accept("Music remote: DACP discovery failed (Android error " + error + ")");
                fail(Failure.DISCOVERY_FAILED);
            });
        }

        private void fail(Failure reason) {
            if (!stopped.compareAndSet(false, true)) return;
            stop();
            answer.failed(reason);
        }

        private void finish(InetSocketAddress endpoint) {
            if (!stopped.compareAndSet(false, true)) return;
            stop();
            answer.accept(endpoint);
        }

        @Override public void close() {
            if (stopped.compareAndSet(false, true)) main.post(this::stop);
        }

        private void stop() {
            main.remove(expired);
            main.remove(retry);
            waiting.remove(this);
            // API 30 cannot cancel a native resolve. Let the next search retry if it is still busy.
            if (active != null && active.search == this) active = null;
            resolveNext();
            if (browsing != null) {
                try { browsing.close(); } catch (RuntimeException alreadyStopped) { }
                browsing = null;
            }
        }
    }

    /** All queue changes and native callbacks are serialized on the main loop. */
    private void enqueue(Search search) {
        if (search.stopped.get()) return;
        waiting.add(search);
        resolveNext();
    }

    private void resolveNext() {
        if (active != null) return;
        while (!waiting.isEmpty()) {
            Search search = waiting.remove();
            if (search.stopped.get()) continue;
            Resolution attempt = new Resolution(search);
            active = attempt;
            try {
                backend.resolve(search.service, attempt);
            } catch (RuntimeException unavailable) {
                attempt.failed(Failure.RESOLUTION_FAILED);
            }
            return;
        }
    }

    private final class Resolution implements ResolveAnswer {
        final Search search;
        Resolution(Search search) { this.search = search; }

        @Override public void accept(InetSocketAddress value) {
            main.post(() -> {
                if (!release()) return;
                if (value == null) search.fail(Failure.RESOLUTION_FAILED);
                else search.finish(value);
                resolveNext();
            });
        }

        @Override public void failed(Failure reason) {
            main.post(() -> {
                if (!release()) return;
                search.fail(reason);
                resolveNext();
            });
        }

        @Override public void platformFailed(int error) {
            main.post(() -> {
                if (!release()) return;
                boolean busy = error == NsdManager.FAILURE_ALREADY_ACTIVE;
                if (!busy || !search.busyReported) {
                    log.accept("Music remote: DACP resolution failed (Android error " + error + ")");
                }
                if (busy) {
                    search.busyReported = true;
                    main.later(search.retry, RETRY_MS);
                } else search.fail(Failure.RESOLUTION_FAILED);
                resolveNext();
            });
        }

        private boolean release() {
            if (active != this || search.stopped.get()) return false;
            active = null;
            return true;
        }
    }

    /** The control connection supplies the peer; DNS-SD supplies only its port. */
    static InetSocketAddress endpoint(Service requested, String name, String type, int port) {
        if (resolutionFailure(requested, name, type, port) != null) return null;
        return new InetSocketAddress(port);
    }

    static Failure resolutionFailure(Service requested, String name, String type, int port) {
        if (!DacpDiscovery.sameType(type)) return Failure.TYPE_MISMATCH;
        if (!DacpDiscovery.sameInstance(requested.name, name)) return Failure.NAME_MISMATCH;
        if (port <= 0 || port > 65535) return Failure.INVALID_PORT;
        return null;
    }

    private static final class AndroidBackend implements Backend {
        private final NsdManager nsd;
        AndroidBackend(NsdManager nsd) { this.nsd = nsd; }

        @Override public Registration browse(Listener target) {
            NsdManager.DiscoveryListener listener = new NsdManager.DiscoveryListener() {
                @Override public void onDiscoveryStarted(String type) { }
                @Override public void onServiceFound(NsdServiceInfo service) {
                    target.found(new Service(service.getServiceName(), service.getServiceType(),
                            service));
                }
                @Override public void onServiceLost(NsdServiceInfo service) { }
                @Override public void onDiscoveryStopped(String type) { }
                @Override public void onStartDiscoveryFailed(String type, int error) {
                    target.failed(error);
                }
                @Override public void onStopDiscoveryFailed(String type, int error) { }
            };
            nsd.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener);
            return () -> nsd.stopServiceDiscovery(listener);
        }

        @Override public void resolve(Service service, ResolveAnswer answer) {
            nsd.resolveService((NsdServiceInfo) service.nativeInfo, new NsdManager.ResolveListener() {
                @Override public void onResolveFailed(NsdServiceInfo failed, int error) {
                    answer.platformFailed(error);
                }
                @Override public void onServiceResolved(NsdServiceInfo found) {
                    Failure failure = resolutionFailure(service, found.getServiceName(),
                            found.getServiceType(), found.getPort());
                    if (failure != null) answer.failed(failure);
                    else answer.accept(endpoint(service, found.getServiceName(),
                            found.getServiceType(), found.getPort()));
                }
            });
        }
    }
}
