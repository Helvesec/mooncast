package tv.mooncast.receiver;

import static org.junit.Assert.*;

import android.net.nsd.NsdManager;
import java.net.InetSocketAddress;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.airplay.DacpDiscovery;

public class AndroidDacpQueueTest {
    @Test public void searchesResolveInOrderWithoutOverlappingOnAndroid11() {
        Fixture f = new Fixture();
        Search first = f.search("A1");
        Search second = f.search("B2");
        f.found(first);
        f.found(second);
        assertEquals(1, f.backend.resolutions.size());
        f.backend.resolutions.get(0).accept(new InetSocketAddress(3100));
        f.loop.flush();
        assertEquals(List.of(new InetSocketAddress(3100)), first.endpoints);
        assertEquals(2, f.backend.resolutions.size());
        f.backend.resolutions.get(1).accept(new InetSocketAddress(3200));
        f.loop.flush();
        assertEquals(List.of(new InetSocketAddress(3200)), second.endpoints);
        assertTrue(f.loop.timers.isEmpty());
        assertEquals(2, f.backend.closes);
    }

    @Test public void anAlreadyActiveResolutionRetriesWithinTheOriginalWindow() {
        Fixture f = new Fixture();
        Search search = f.search("A1");
        f.found(search);
        f.busy(0);
        assertTrue(search.failures.isEmpty());
        f.loop.to(249);
        assertEquals(1, f.backend.resolutions.size());
        f.loop.to(250);
        assertEquals(2, f.backend.resolutions.size());
        f.backend.resolutions.get(1).accept(new InetSocketAddress(3100));
        f.loop.flush();
        assertEquals(1, search.endpoints.size());
        assertEquals(List.of("Music remote: DACP resolution failed (Android error "
                + NsdManager.FAILURE_ALREADY_ACTIVE + ")"), f.log);
        assertTrue(f.loop.timers.isEmpty());
    }

    @Test public void aBusyPlatformNeverExtendsTheTenSecondDeadline() {
        Fixture f = new Fixture();
        Search search = f.search("A1");
        f.found(search);
        for (int i = 0; i < 40; i++) {
            f.busy(i);
            f.loop.to((i + 1) * 250L);
        }
        assertEquals(40, f.backend.resolutions.size());
        assertEquals(List.of("Music remote: DACP resolution failed (Android error "
                + NsdManager.FAILURE_ALREADY_ACTIVE + ")"), f.log);
        assertEquals(1, search.failures.size());
        assertTrue(f.loop.timers.isEmpty());
        f.loop.to(20_000);
        assertEquals(40, f.backend.resolutions.size());
    }

    @Test public void aNewSearchReportsBusyAgainAndOtherErrorsStillEndTheSearch() {
        Fixture f = new Fixture();
        for (int lookup = 0; lookup < 2; lookup++) {
            Search search = f.search("A1");
            f.found(search);
            f.busy(f.backend.resolutions.size() - 1);
            f.loop.to(f.loop.now + 250);
            f.busy(f.backend.resolutions.size() - 1);
            f.loop.to(f.loop.now + 250);
            f.backend.resolutions.get(f.backend.resolutions.size() - 1)
                    .platformFailed(NsdManager.FAILURE_INTERNAL_ERROR);
            f.loop.flush();
            assertEquals(List.of(DacpDiscovery.Failure.RESOLUTION_FAILED), search.failures);
            assertTrue(f.loop.timers.isEmpty());
        }
        String busy = "Music remote: DACP resolution failed (Android error "
                + NsdManager.FAILURE_ALREADY_ACTIVE + ")";
        String terminal = "Music remote: DACP resolution failed (Android error "
                + NsdManager.FAILURE_INTERNAL_ERROR + ")";
        assertEquals(List.of(busy, terminal, busy, terminal), f.log);
    }

    @Test public void aClosedResolveDoesNotBlockTheNextSessionOrAcceptItsLateReply() {
        for (boolean expire : new boolean[] {false, true}) {
            Fixture f = new Fixture();
            Search first = f.search("A1");
            f.found(first);
            AndroidDacpDiscovery.ResolveAnswer late = f.backend.resolutions.get(0);
            if (expire) f.loop.to(10_000);
            else { first.registration.close(); f.loop.flush(); }
            Search second = f.search("B2");
            f.found(second);
            assertEquals(2, f.backend.resolutions.size());
            // A third session must stay queued when the obsolete platform callback arrives.
            Search third = f.search("C3");
            f.found(third);
            late.accept(new InetSocketAddress(3100));
            late.platformFailed(NsdManager.FAILURE_ALREADY_ACTIVE);
            f.loop.flush();
            assertTrue(first.endpoints.isEmpty());
            assertTrue(second.endpoints.isEmpty());
            assertEquals(2, f.backend.resolutions.size());
            f.busy(1);
            assertEquals(3, f.backend.resolutions.size());
            f.backend.resolutions.get(2).accept(new InetSocketAddress(3300));
            f.loop.flush();
            f.loop.to(f.loop.now + 250);
            assertEquals(4, f.backend.resolutions.size());
            f.backend.resolutions.get(3).accept(new InetSocketAddress(3200));
            f.loop.flush();
            assertEquals(List.of(new InetSocketAddress(3200)), second.endpoints);
            assertEquals(List.of(new InetSocketAddress(3300)), third.endpoints);
            assertTrue(f.loop.timers.isEmpty());
        }
    }

    @Test public void closingAQueuedSearchSkipsItAndClosingARetryRemovesItsTimer() {
        Fixture f = new Fixture();
        Search first = f.search("A1");
        Search second = f.search("B2");
        f.found(first);
        f.found(second);
        second.registration.close();
        f.loop.flush();
        f.busy(0);
        first.registration.close();
        f.loop.flush();
        f.loop.to(10_000);
        assertEquals(1, f.backend.resolutions.size());
        assertTrue(first.failures.isEmpty());
        assertTrue(second.failures.isEmpty());
        assertTrue(f.loop.timers.isEmpty());
    }

    @Test public void aDifferentAndroidErrorIsLoggedAndNotRetried() {
        Fixture f = new Fixture();
        Search first = f.search("A1");
        f.found(first);
        f.backend.resolutions.get(0).platformFailed(NsdManager.FAILURE_INTERNAL_ERROR);
        f.loop.flush();
        f.loop.to(10_000);
        assertEquals(List.of(DacpDiscovery.Failure.RESOLUTION_FAILED), first.failures);
        assertEquals(1, f.backend.resolutions.size());
        assertEquals(List.of("Music remote: DACP resolution failed (Android error "
                + NsdManager.FAILURE_INTERNAL_ERROR + ")"), f.log);
        Search next = f.search("A1");
        f.found(next);
        assertEquals(2, f.backend.resolutions.size());
    }

    @Test public void theAndroidAdapterPreservesItsNumericResolutionError() throws Exception {
        String source = new String(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get(
                "src/main/java/tv/mooncast/receiver/AndroidDacpDiscovery.java")),
                java.nio.charset.StandardCharsets.UTF_8);
        int start = source.indexOf("void onResolveFailed(");
        int end = source.indexOf("void onServiceResolved(", start);
        assertTrue(source.substring(start, end).contains("answer.platformFailed(error);"));
    }

    static final class Fixture {
        final Loop loop = new Loop();
        final Backend backend = new Backend();
        final List<String> log = new ArrayList<>();
        final AndroidDacpDiscovery discovery = new AndroidDacpDiscovery(backend, loop, log::add);
        Search search(String id) {
            Search search = new Search("iTunes_Ctrl_" + id);
            search.registration = discovery.find(search.name, search);
            loop.flush();
            search.listener = backend.listeners.get(backend.listeners.size() - 1);
            return search;
        }
        void found(Search search) {
            search.listener.found(new AndroidDacpDiscovery.Service(
                    search.name, "._dacp._tcp", null));
            loop.flush();
        }
        void busy(int index) {
            backend.resolutions.get(index).platformFailed(NsdManager.FAILURE_ALREADY_ACTIVE);
            loop.flush();
        }
    }

    static final class Search implements DacpDiscovery.Answer {
        final String name;
        final List<InetSocketAddress> endpoints = new ArrayList<>();
        final List<DacpDiscovery.Failure> failures = new ArrayList<>();
        DacpDiscovery.Registration registration;
        AndroidDacpDiscovery.Listener listener;
        Search(String name) { this.name = name; }
        @Override public void accept(InetSocketAddress endpoint) { endpoints.add(endpoint); }
        @Override public void failed(DacpDiscovery.Failure reason) { failures.add(reason); }
    }

    static final class Loop implements AndroidDacpDiscovery.Loop {
        final ArrayDeque<Runnable> posted = new ArrayDeque<>();
        final List<Timer> timers = new ArrayList<>();
        long now;
        @Override public void post(Runnable task) { posted.add(task); }
        @Override public void later(Runnable task, long millis) {
            timers.add(new Timer(now + millis, task));
        }
        @Override public void remove(Runnable task) {
            timers.removeIf(timer -> timer.task == task);
        }
        void flush() { while (!posted.isEmpty()) posted.remove().run(); }
        void to(long time) {
            flush();
            while (true) {
                Timer next = timers.stream()
                        .min(Comparator.comparingLong(t -> t.when)).orElse(null);
                if (next == null || next.when > time) break;
                timers.remove(next);
                now = next.when;
                next.task.run();
                flush();
            }
            now = time;
        }
        record Timer(long when, Runnable task) { }
    }

    static final class Backend implements AndroidDacpDiscovery.Backend {
        final List<AndroidDacpDiscovery.Listener> listeners = new ArrayList<>();
        final List<AndroidDacpDiscovery.ResolveAnswer> resolutions = new ArrayList<>();
        int closes;
        @Override public DacpDiscovery.Registration browse(AndroidDacpDiscovery.Listener listener) {
            listeners.add(listener);
            return () -> closes++;
        }
        @Override public void resolve(AndroidDacpDiscovery.Service service,
                AndroidDacpDiscovery.ResolveAnswer answer) { resolutions.add(answer); }
    }
}
