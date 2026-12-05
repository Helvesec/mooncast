package tv.mooncast.receiver;

import static org.junit.Assert.*;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.airplay.DacpDiscovery;

public class AndroidDacpDiscoveryTest {
    private static final String NAME = "iTunes_Ctrl_A1B2";

    @Test public void browsingAndCallbacksAreMarshalledAndOnlyTheNamedServiceIsResolved()
            throws Exception {
        Fixture f = new Fixture();
        List<InetSocketAddress> result = new ArrayList<>();
        f.discovery.find(NAME, result::add);
        assertEquals(0, f.backend.browses);
        f.loop.flush();
        assertEquals(1, f.backend.browses);
        f.found("other", DacpDiscovery.SERVICE_TYPE);
        f.found(NAME, "_http._tcp.");
        f.found("iTunes_Ctrl_A1B20", DacpDiscovery.SERVICE_TYPE);
        assertEquals(0, f.backend.resolves);
        f.found("itunes_ctrl_0000A1B2", "_dacp._tcp");
        assertEquals(1, f.backend.resolves);
        f.found(NAME, DacpDiscovery.SERVICE_TYPE);
        assertEquals(1, f.backend.resolves);
        InetSocketAddress peer = new InetSocketAddress(InetAddress.getLoopbackAddress(), 3000);
        f.backend.answer.accept(peer);
        assertTrue(result.isEmpty());
        f.loop.flush();
        assertEquals(List.of(peer), result);
        assertEquals(1, f.backend.closes);
        assertTrue(f.loop.timers.isEmpty());
    }

    @Test public void theLookupExpiresAfterTenSecondsAndIgnoresLateResolution() {
        Fixture f = new Fixture();
        List<InetSocketAddress> result = new ArrayList<>();
        f.discovery.find(NAME, result::add);
        f.loop.flush();
        assertEquals(10_000, f.loop.delay);
        f.found(NAME, DacpDiscovery.SERVICE_TYPE);
        f.loop.expire();
        assertEquals(1, result.size());
        assertNull(result.get(0));
        assertEquals(1, f.backend.closes);
        f.backend.answer.accept(new InetSocketAddress(3000));
        f.loop.flush();
        assertEquals(1, result.size());
    }

    @Test public void closingBeforeStartupDoesNotEvenBeginDiscovery() {
        Fixture f = new Fixture();
        DacpDiscovery.Registration registration = f.discovery.find(NAME,
                result -> fail("A closed search cannot answer"));
        registration.close();
        f.loop.flush();
        assertEquals(0, f.backend.browses);
        assertTrue(f.loop.timers.isEmpty());
    }

    @Test public void closingWhileResolvingStopsDiscoveryAndDiscardsTheLateAnswer() {
        Fixture f = new Fixture();
        DacpDiscovery.Registration registration = f.discovery.find(NAME,
                result -> fail("A closed search cannot answer"));
        f.loop.flush();
        f.found(NAME, DacpDiscovery.SERVICE_TYPE);
        registration.close();
        f.backend.answer.accept(new InetSocketAddress(3000));
        f.loop.flush();
        assertEquals(1, f.backend.closes);
        assertTrue(f.loop.timers.isEmpty());
    }

    @Test public void startAndResolveRefusalsBecomeOneUnavailableAnswer() {
        for (boolean atStart : new boolean[] {true, false}) {
            Fixture f = new Fixture();
            f.backend.refuseStart = atStart;
            f.backend.refuseResolve = !atStart;
            List<InetSocketAddress> result = new ArrayList<>();
            f.discovery.find(NAME, result::add);
            f.loop.flush();
            if (!atStart) f.found(NAME, DacpDiscovery.SERVICE_TYPE);
            assertEquals(1, result.size());
            assertNull(result.get(0));
            assertTrue(f.loop.timers.isEmpty());
        }
    }

    @Test public void resolutionRechecksTheExactServiceTypeNameAndPort() {
        AndroidDacpDiscovery.Service asked = new AndroidDacpDiscovery.Service(NAME,
                DacpDiscovery.SERVICE_TYPE, null);
        assertEquals(3000, AndroidDacpDiscovery.endpoint(asked,
                "itunes_ctrl_000A1B2", "_dacp._tcp.", 3000).getPort());
        assertEquals(3000, AndroidDacpDiscovery.endpoint(asked,
                "itunes_ctrl_000A1B2", "._dacp._tcp", 3000).getPort());
        assertNull(AndroidDacpDiscovery.endpoint(asked, NAME, "_http._tcp.", 3000));
        assertNull(AndroidDacpDiscovery.endpoint(asked, "iTunes_Ctrl_ABC", "_dacp._tcp.", 3000));
        assertNull(AndroidDacpDiscovery.endpoint(asked, NAME, "_dacp._tcp.", -1));
        assertNull(AndroidDacpDiscovery.endpoint(asked, NAME, "_dacp._tcp.", 0));
        assertNull(AndroidDacpDiscovery.endpoint(asked, NAME, "_dacp._tcp.", 65536));
        for (int port : new int[] {1, 65535}) {
            assertEquals(port, AndroidDacpDiscovery.endpoint(asked, NAME, "_dacp._tcp.",
                    port).getPort());
        }
    }

    @Test public void theResolvedHostIsNeverRead() throws Exception {
        String source = new String(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get(
                "src/main/java/tv/mooncast/receiver/AndroidDacpDiscovery.java")),
                java.nio.charset.StandardCharsets.UTF_8);
        assertFalse(source.contains("getHost()"));
        AndroidDacpDiscovery.Service asked = new AndroidDacpDiscovery.Service(NAME,
                DacpDiscovery.SERVICE_TYPE, null);
        assertTrue(AndroidDacpDiscovery.endpoint(asked, NAME, "._dacp._tcp", 3000)
                .getAddress().isAnyLocalAddress());
    }

    @Test public void invalidInstancesNeverReachThePlatform() {
        Fixture f = new Fixture();
        List<InetSocketAddress> result = new ArrayList<>();
        f.discovery.find("any-service", result::add);
        f.loop.flush();
        assertEquals(0, f.backend.browses);
        assertEquals(1, result.size());
        assertNull(result.get(0));
    }

    @Test public void failuresKeepTheirCategoryWithoutPeerDetails() throws Exception {
        for (DacpDiscovery.Failure reason : DacpDiscovery.Failure.values()) {
            Fixture f = new Fixture();
            List<DacpDiscovery.Failure> failures = new ArrayList<>();
            f.discovery.find(NAME, new DacpDiscovery.Answer() {
                @Override public void accept(InetSocketAddress value) { fail("No endpoint expected"); }
                @Override public void failed(DacpDiscovery.Failure value) { failures.add(value); }
            });
            f.loop.flush();
            if (reason == DacpDiscovery.Failure.NOT_SEEN) f.loop.expire();
            else if (reason == DacpDiscovery.Failure.DISCOVERY_FAILED) {
                f.backend.listener.failed(1);
                f.loop.flush();
            } else {
                f.found(NAME, "._dacp._tcp");
                f.backend.answer.failed(reason);
                f.loop.flush();
            }
            assertEquals(List.of(reason), failures);
            f.loop.expire();
            assertEquals(1, failures.size());
        }
    }

    @Test public void browseErrorsKeepTheirAndroidCodeAndLateErrorsStaySilent() {
        for (int error : new int[] {1, 4}) {
            AndroidDacpQueueTest.Fixture f = new AndroidDacpQueueTest.Fixture();
            AndroidDacpQueueTest.Search search = f.search("A1");
            search.listener.failed(error);
            assertTrue(f.log.isEmpty());
            f.loop.flush();
            assertEquals(List.of(DacpDiscovery.Failure.DISCOVERY_FAILED), search.failures);
            assertEquals(List.of("Music remote: DACP discovery failed (Android error "
                    + error + ")"), f.log);
            search.listener.failed(error + 1);
            f.loop.flush();
            assertEquals(1, f.log.size());
            assertEquals(1, search.failures.size());
            assertEquals(1, f.backend.closes);
            assertTrue(f.loop.timers.isEmpty());
        }
        AndroidDacpQueueTest.Fixture f = new AndroidDacpQueueTest.Fixture();
        AndroidDacpQueueTest.Search closed = f.search("A1");
        closed.registration.close();
        closed.listener.failed(4);
        f.loop.flush();
        assertTrue(f.log.isEmpty());
        assertTrue(closed.failures.isEmpty());
    }

    @Test public void theAndroidAdapterKeepsTheBrowseErrorCode() throws Exception {
        String source = new String(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get(
                "src/main/java/tv/mooncast/receiver/AndroidDacpDiscovery.java")),
                java.nio.charset.StandardCharsets.UTF_8);
        int start = source.indexOf("void onStartDiscoveryFailed(");
        int end = source.indexOf("void onStopDiscoveryFailed(", start);
        assertTrue(source.substring(start, end).contains("target.failed(error);"));
    }

    @Test public void rejectedResolutionReportsTypeNameOrPortSeparately() {
        AndroidDacpDiscovery.Service asked = new AndroidDacpDiscovery.Service(NAME,
                DacpDiscovery.SERVICE_TYPE, null);
        assertEquals(DacpDiscovery.Failure.TYPE_MISMATCH,
                AndroidDacpDiscovery.resolutionFailure(asked, NAME, "_http._tcp", 3000));
        assertEquals(DacpDiscovery.Failure.NAME_MISMATCH,
                AndroidDacpDiscovery.resolutionFailure(asked, "other", "._dacp._tcp", 3000));
        assertEquals(DacpDiscovery.Failure.INVALID_PORT,
                AndroidDacpDiscovery.resolutionFailure(asked, NAME, "._dacp._tcp", 0));
    }

    private static final class Fixture {
        final Loop loop = new Loop();
        final Backend backend = new Backend();
        final AndroidDacpDiscovery discovery = new AndroidDacpDiscovery(backend, loop);
        void found(String name, String type) {
            backend.listener.found(new AndroidDacpDiscovery.Service(name, type, null));
            loop.flush();
        }
    }

    private static final class Loop implements AndroidDacpDiscovery.Loop {
        final ArrayDeque<Runnable> posted = new ArrayDeque<>();
        final List<Runnable> timers = new ArrayList<>();
        long delay;
        @Override public void post(Runnable task) { posted.add(task); }
        @Override public void later(Runnable task, long millis) { timers.add(task); delay = millis; }
        @Override public void remove(Runnable task) { timers.remove(task); }
        void flush() { while (!posted.isEmpty()) posted.remove().run(); }
        void expire() { new ArrayList<>(timers).forEach(Runnable::run); flush(); }
    }

    private static final class Backend implements AndroidDacpDiscovery.Backend {
        int browses;
        int resolves;
        int closes;
        boolean refuseStart;
        boolean refuseResolve;
        AndroidDacpDiscovery.Listener listener;
        DacpDiscovery.Answer answer;
        @Override public DacpDiscovery.Registration browse(AndroidDacpDiscovery.Listener target) {
            browses++;
            if (refuseStart) throw new IllegalStateException();
            listener = target;
            return () -> closes++;
        }
        @Override public void resolve(AndroidDacpDiscovery.Service service,
                AndroidDacpDiscovery.ResolveAnswer target) {
            resolves++;
            if (refuseResolve) throw new IllegalStateException();
            answer = target;
        }
    }
}
