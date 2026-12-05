package tv.mooncast.receiver.airplay;

import static org.junit.Assert.*;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.channels.ServerSocketChannel;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.Timeout;
import tv.mooncast.receiver.net.PeerGate;
import tv.mooncast.receiver.net.PeerRule;
import tv.mooncast.receiver.protocol.BplistCodec;

public final class EventCommandsTest {
    @Rule public final Timeout limit = Timeout.seconds(15);
    private static final byte[] EMPTY = new byte[0];
    private static final String PRIVATE = "untrusted-fixture-value";

    @Test public void noConnectionDeclinesOwnershipWithoutCallingBack() throws Exception {
        try (Rig rig = new Rig(3_000)) {
            AtomicInteger calls = new AtomicInteger();
            assertFalse(rig.commands.position(1_000, ignored -> calls.incrementAndGet()));
            try (EventCommandPeer peer = rig.connect()) { peer.silent(); }
            assertEquals(0, calls.get());
        }
    }

    @Test public void updateOnceThenPlainPositionsAcknowledgeWithoutClaimingPlaybackMoved()
            throws Exception {
        try (Rig rig = new Rig(3_000); EventCommandPeer peer = rig.connect()) {
            peer.silent();
            CompletableFuture<MusicCommand.Result> first = rig.position(52_599);
            EventCommandPeer.Request update = peer.request();
            assertEquals("1", update.sequence());
            assertEquals("updateInfo", update.body().get("type"));
            Map<?, ?> value = (Map<?, ?>) update.body().get("value");
            assertTrue(value.get("txtAirPlay") instanceof byte[]);
            assertEquals(0, ((Number) value.get("features")).longValue() & (1L << 50));
            peer.silent();
            assertFalse(first.isDone());
            peer.reply();
            EventCommandPeer.Request one = peer.request();
            assertEquals("2", one.sequence());
            assertPosition(one, 52.599);
            // Like a player that ignores a seek: only the transport reply ever arrives.
            peer.reply(200, null, BplistCodec.write(Map.of("success", true, "name", PRIVATE)));
            assertEquals(MusicCommand.Result.ACKNOWLEDGED, first.get(1, TimeUnit.SECONDS));
            CompletableFuture<MusicCommand.Result> second = rig.position(0);
            EventCommandPeer.Request two = peer.request();
            assertEquals("3", two.sequence());
            assertPosition(two, 0.0);
            assertNotEquals(((Map<?, ?>) one.body().get("params")).get("kMRMediaRemoteOptionCommandID"),
                    ((Map<?, ?>) two.body().get("params")).get("kMRMediaRemoteOptionCommandID"));
            peer.reply(204, two.sequence(), EMPTY, PRIVATE);
            assertEquals(MusicCommand.Result.ACKNOWLEDGED, second.get(1, TimeUnit.SECONDS));
            assertEquals(1, rig.log.count("event=sent kind=updateInfo"));
            assertFalse(rig.log.text().contains(PRIVATE));
            assertFalse(rig.log.text().contains("plist"));
            assertFalse(rig.log.text().contains("bytes"));
            assertFalse(rig.log.text().contains("ACCEPTED"));
            assertEquals(1, rig.log.count("event=position target_ms=52599 sent=true"
                    + " status=200 result=ACKNOWLEDGED delay_ms="));
        }
    }

    @Test public void latestTargetReplacesOlderTargetsDuringTheHandshake() throws Exception {
        try (Rig rig = new Rig(3_000); EventCommandPeer peer = rig.connect()) {
            CompletableFuture<MusicCommand.Result> first = rig.position(10_001);
            EventCommandPeer.Request update = peer.request();
            CompletableFuture<MusicCommand.Result> second = rig.position(20_002);
            CompletableFuture<MusicCommand.Result> third = rig.position(30_003);
            assertEquals(MusicCommand.Result.SUPERSEDED, first.get(1, TimeUnit.SECONDS));
            assertEquals(MusicCommand.Result.SUPERSEDED, second.get(1, TimeUnit.SECONDS));
            peer.silent();
            peer.reply();
            EventCommandPeer.Request position = peer.request();
            assertPosition(position, 30.003);
            peer.reply();
            assertEquals(MusicCommand.Result.ACKNOWLEDGED, third.get(1, TimeUnit.SECONDS));
            peer.silent();
        }
    }

    @Test public void oneInflightRequestKeepsOnlyTheLatestWaitingTarget() throws Exception {
        try (Rig rig = new Rig(3_000); EventCommandPeer peer = rig.connect()) {
            CompletableFuture<MusicCommand.Result> first = rig.position(10_001);
            EventCommandPeer.Request update = peer.request();
            peer.reply();
            EventCommandPeer.Request active = peer.request();
            assertPosition(active, 10.001);
            CompletableFuture<MusicCommand.Result> second = rig.position(20_002);
            CompletableFuture<MusicCommand.Result> third = rig.position(30_003);
            assertEquals(MusicCommand.Result.SUPERSEDED, second.get(1, TimeUnit.SECONDS));
            peer.silent();
            assertFalse(first.isDone());
            assertFalse(third.isDone());
            peer.reply();
            assertEquals(MusicCommand.Result.ACKNOWLEDGED, first.get(1, TimeUnit.SECONDS));
            EventCommandPeer.Request last = peer.request();
            assertPosition(last, 30.003);
            peer.reply();
            assertEquals(MusicCommand.Result.ACKNOWLEDGED, third.get(1, TimeUnit.SECONDS));
            peer.silent();
        }
    }

    @Test public void theRealDeadlineTimesOutASilentPeer() throws Exception {
        try (Rig rig = new Rig(200); EventCommandPeer peer = rig.connect()) {
            CompletableFuture<MusicCommand.Result> first = rig.position(10_000);
            // The deadline is valid before, during or after the writer's socket access.
            assertEquals(MusicCommand.Result.TIMED_OUT, first.get(2, TimeUnit.SECONDS));
        }
    }

    @Test public void silenceAtEitherStageEndsTheSessionTransportAndCompletesTargetsOnce()
            throws Exception {
        assertEquals(5_000, EventCommands.DEADLINE_MS);
        for (boolean positionStage : new boolean[] {false, true}) {
            ManualEventDeadlines deadlines = new ManualEventDeadlines();
            try (Rig rig = new Rig(deadlines); EventCommandPeer peer = rig.connect()) {
                peer.responseDelayMs = 300;
                CompletableFuture<MusicCommand.Result> first = rig.position(10_000);
                EventCommandPeer.Request request = peer.request();
                if (positionStage) {
                    peer.reply(200, request.sequence(), EMPTY);
                    request = peer.request();
                }
                // Receiving bytes does not prove the writer has cleared its writing flag.
                rig.log.await("event=sent kind=" + (positionStage ? "position" : "updateInfo"), 1);
                deadlines.expire(positionStage ? 2 : 1);
                assertEquals(MusicCommand.Result.TIMED_OUT, first.get(2, TimeUnit.SECONDS));
                assertTrue(rig.log.text().contains("event=stopped reason=deadline"));
                assertEquals(1, rig.log.count("event_socket=kept"));
                peer.reply(200, request.sequence(), EMPTY);
                assertEquals(MusicCommand.Result.CLOSED, rig.position(20_000).get(1, TimeUnit.SECONDS));
                peer.silent();
                assertEquals(1, rig.log.count("target_ms=10000 sent="));
            }
        }
    }

    @Test public void wrongSequenceAndRefusalsStopBeforeTheNextTarget() throws Exception {
        for (String failure : new String[] {"sequence", "status", "plist"}) {
            try (Rig rig = new Rig(3_000); EventCommandPeer peer = rig.connect()) {
                CompletableFuture<MusicCommand.Result> result = rig.position(12_000);
                EventCommandPeer.Request update = peer.request();
                peer.reply();
                EventCommandPeer.Request active = peer.request();
                CompletableFuture<MusicCommand.Result> waiting = rig.position(22_000);
                byte[] body = failure.equals("plist")
                        ? BplistCodec.write(Map.of("success", false, "reason", PRIVATE)) : EMPTY;
                // A mismatched response cannot prove receipt of this position.
                rig.log.await("event=sent kind=position", 1);
                peer.reply(failure.equals("status") ? 400 : 200,
                        failure.equals("sequence") ? "999" : active.sequence(), body, PRIVATE);
                assertEquals(MusicCommand.Result.REJECTED, result.get(1, TimeUnit.SECONDS));
                assertEquals(MusicCommand.Result.REJECTED, waiting.get(1, TimeUnit.SECONDS));
                assertEquals(MusicCommand.Result.CLOSED, rig.position(32_000).get(1, TimeUnit.SECONDS));
                peer.reply();
                peer.silent();
                assertFalse(rig.log.text().contains(PRIVATE));
                assertEquals(1, rig.log.count("event=position target_ms=12000 sent=true status="));
            }
        }
    }

    @Test public void refusalsAtUpdateInfoRejectTheWaitingTargetWithoutSendingAPosition()
            throws Exception {
        for (String failure : new String[] {"sequence", "status", "plist"}) {
            try (Rig rig = new Rig(5_000); EventCommandPeer peer = rig.connect()) {
                CompletableFuture<MusicCommand.Result> result = rig.position(12_000);
                EventCommandPeer.Request update = peer.request();
                assertEquals("updateInfo", update.body().get("type"));
                byte[] body = failure.equals("plist")
                        ? BplistCodec.write(Map.of("success", false, "reason", PRIVATE)) : EMPTY;
                peer.reply(failure.equals("status") ? 400 : 200,
                        failure.equals("sequence") ? "999" : null, body, PRIVATE);
                assertEquals(MusicCommand.Result.REJECTED, result.get(2, TimeUnit.SECONDS));
                assertEquals(MusicCommand.Result.CLOSED, rig.position(22_000).get(2, TimeUnit.SECONDS));
                peer.silent();
                assertFalse(rig.log.text().contains(PRIVATE));
            }
        }
    }

    @Test public void aResetClosesTheTargetAndPermanentlyDisarmsReconnections() throws Exception {
        try (ServerSocketChannel listener = ServerSocketChannel.open()) {
            listener.bind(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 2);
            assertResetDisarmsReconnections(listener.socket());
        }
    }

    private void assertResetDisarmsReconnections(ServerSocket listener) throws Exception {
        try (Rig rig = new Rig(5_000, null, listener)) {
            assertNotNull("reset must exercise the production channel transport", rig.listener.getChannel());
            CompletableFuture<MusicCommand.Result> result;
            try (EventCommandPeer peer = rig.connect()) {
                result = rig.position(12_000);
                peer.request();
                peer.reply();
                assertPosition(peer.request(), 12.0);
                peer.socket.setSoLinger(true, 0);
            }
            rig.log.await("event=stopped reason=read_socket", 1);
            assertEquals(MusicCommand.Result.CLOSED, result.get(2, TimeUnit.SECONDS));
            try (EventCommandPeer second = new EventCommandPeer(
                    new Socket(rig.listener.getInetAddress(), rig.channel.port()))) {
                rig.log.await("event=connection_ignored reason=already_used", 1);
                assertEquals(MusicCommand.Result.CLOSED, rig.position(22_000).get(2, TimeUnit.SECONDS));
                second.silent();
            }
        }
    }

    @Test public void peerClosingBeforeOrDuringARequestDisarmsAcrossReconnection() throws Exception {
        for (boolean send : new boolean[] {false, true}) {
            try (Rig rig = new Rig(3_000)) {
                CompletableFuture<MusicCommand.Result> result = null;
                try (EventCommandPeer peer = rig.connect()) {
                    if (send) { result = rig.position(12_000); peer.request(); }
                }
                rig.log.await("event=stopped reason=peer_eof", 1);
                if (result != null) assertEquals(MusicCommand.Result.CLOSED, result.get());
                try (EventCommandPeer second = new EventCommandPeer(
                        new Socket(rig.listener.getInetAddress(), rig.channel.port()))) {
                    rig.log.await("event=connection_ignored", 1);
                    assertEquals(MusicCommand.Result.CLOSED, rig.position(22_000).get());
                    second.silent();
                }
            }
        }
    }

    @Test public void brokenCallbackCannotStopTheNextPositionOrEscapeTheCaller() throws Exception {
        try (Rig rig = new Rig(3_000); EventCommandPeer peer = rig.connect()) {
            assertTrue(rig.commands.position(10_000, ignored -> { throw new AssertionError(PRIVATE); }));
            EventCommandPeer.Request update = peer.request();
            CompletableFuture<MusicCommand.Result> result = rig.position(20_000);
            peer.reply();
            EventCommandPeer.Request position = peer.request();
            assertPosition(position, 20.0);
            peer.reply();
            assertEquals(MusicCommand.Result.ACKNOWLEDGED, result.get(1, TimeUnit.SECONDS));
            assertFalse(rig.log.text().contains(PRIVATE));
        }
    }

    @Test public void sessionCloseCompletesActiveAndWaitingCallbacksOnceOutsideTheStateLock()
            throws Exception {
        try (Rig rig = new Rig(3_000); EventCommandPeer peer = rig.connect()) {
            AtomicInteger calls = new AtomicInteger();
            java.util.concurrent.atomic.AtomicBoolean held = new java.util.concurrent.atomic.AtomicBoolean();
            List<MusicCommand.Result> results = new java.util.concurrent.CopyOnWriteArrayList<>();
            java.util.function.Consumer<MusicCommand.Result> completion = result -> {
                if (Thread.holdsLock(rig.commands)) held.set(true);
                results.add(result);
                calls.incrementAndGet();
            };
            assertTrue(rig.commands.position(10_000, completion));
            EventCommandPeer.Request update = peer.request();
            peer.reply();
            EventCommandPeer.Request position = peer.request();
            assertTrue(rig.commands.position(20_000, completion));
            rig.commands.close();
            assertEquals(List.of(MusicCommand.Result.CLOSED, MusicCommand.Result.CLOSED), results);
            assertFalse(held.get());
            peer.reply();
            rig.commands.close();
            peer.silent();
            assertEquals(2, calls.get());
        }
    }

    @Test public void callbackFailureOnTheReaderAndJournalFailureCannotBreakLaterOrders()
            throws Exception {
        try (Rig rig = new Rig(3_000); EventCommandPeer peer = rig.connect()) {
            java.util.concurrent.CountDownLatch callback = new java.util.concurrent.CountDownLatch(1);
            assertTrue(rig.commands.position(10_000, ignored -> {
                callback.countDown();
                throw new AssertionError(PRIVATE);
            }));
            EventCommandPeer.Request update = peer.request();
            peer.reply();
            EventCommandPeer.Request position = peer.request();
            peer.reply();
            assertTrue(callback.await(1, TimeUnit.SECONDS));
            rig.log.fail = true;
            CompletableFuture<MusicCommand.Result> later = rig.position(20_000);
            EventCommandPeer.Request next = peer.request();
            assertPosition(next, 20.0);
            peer.reply();
            assertEquals(MusicCommand.Result.ACKNOWLEDGED, later.get(1, TimeUnit.SECONDS));
        }
    }

    @Test public void journalRuntimeFailuresCannotSkipAnyTargetCallback() throws Exception {
        assertJournalFailuresCannotSkipAnyTargetCallback(false);
    }

    @Test public void journalErrorsCannotSkipAnyTargetCallback() throws Exception {
        assertJournalFailuresCannotSkipAnyTargetCallback(true);
    }

    private void assertJournalFailuresCannotSkipAnyTargetCallback(boolean failWithError) throws Exception {
        try (Rig rig = new Rig(5_000); EventCommandPeer peer = rig.connect()) {
            CompletableFuture<MusicCommand.Result> replaced = rig.position(10_000);
            EventCommandPeer.Request update = peer.request();
            rig.log.failWithError = failWithError;
            rig.log.fail = true;
            CompletableFuture<MusicCommand.Result> active = rig.position(20_000);
            assertEquals(MusicCommand.Result.SUPERSEDED, replaced.get(2, TimeUnit.SECONDS));
            peer.reply();
            EventCommandPeer.Request position = peer.request();
            peer.reply();
            assertEquals(MusicCommand.Result.ACKNOWLEDGED, active.get(2, TimeUnit.SECONDS));
            CompletableFuture<MusicCommand.Result> stopped = rig.position(30_000);
            peer.request();
            CompletableFuture<MusicCommand.Result> waiting = rig.position(40_000);
            rig.commands.close();
            assertEquals(MusicCommand.Result.CLOSED, stopped.get(2, TimeUnit.SECONDS));
            assertEquals(MusicCommand.Result.CLOSED, waiting.get(2, TimeUnit.SECONDS));
            assertEquals(MusicCommand.Result.CLOSED, rig.position(50_000).get(2, TimeUnit.SECONDS));
            peer.silent();
        }
    }

    @Test public void senderCommandsDuringEitherExchangeCannotAnswerOrRejectTheTarget()
            throws Exception {
        for (boolean positionStage : new boolean[] {true, false}) {
            try (Rig rig = new Rig(5_000); EventCommandPeer peer = rig.connect()) {
                CompletableFuture<MusicCommand.Result> result = rig.position(12_000);
                peer.request();
                if (positionStage) {
                    peer.reply();
                    assertPosition(peer.request(), 12.0);
                }
                byte[] body = BplistCodec.write(Map.of("type", "fixture"));
                peer.send(("POST /command RTSP/1.0\r\nCSeq: 999\r\n"
                        + "Content-Type: application/x-apple-binary-plist\r\n"
                        + "Content-Length: " + body.length + "\r\n\r\n")
                        .getBytes(StandardCharsets.US_ASCII));
                peer.send(body);
                peer.silent();
                assertFalse("a sender request is not our acknowledgement", result.isDone());
                peer.reply();
                if (!positionStage) {
                    assertPosition(peer.request(), 12.0);
                    assertFalse(result.isDone());
                    peer.reply();
                }
                assertEquals(MusicCommand.Result.ACKNOWLEDGED, result.get(2, TimeUnit.SECONDS));
                assertEquals(0, rig.log.count("event=stopped"));
            }
        }
    }

    @Test public void malformedInputStopsAndStillDrainsWithoutForwardingPrivateText() throws Exception {
        try (Rig rig = new Rig(3_000); EventCommandPeer peer = rig.connect()) {
            peer.send((PRIVATE + "\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
            rig.log.await("event=stopped reason=read_status_line", 1);
            peer.send(new byte[16_384]);
            assertEquals(MusicCommand.Result.CLOSED, rig.position(12_000).get());
            peer.silent();
            assertFalse(rig.log.text().contains(PRIVATE));
        }
    }

    static void assertPosition(EventCommandPeer.Request request, double seconds) {
        Map<String, Object> body = request.body();
        assertEquals("sendMediaRemoteCommand", body.get("type"));
        assertEquals("24", body.get("modernMediaRemoteCommand"));
        assertEquals("spos", body.get("value"));
        Map<?, ?> params = (Map<?, ?>) body.get("params");
        assertEquals(seconds, (Double) params.get("kMRMediaRemoteOptionPlaybackPosition"), 0.000001);
        assertEquals(0L, params.get("kMRMediaRemoteOptionSendOptionsNumber"));
        UUID.fromString((String) params.get("kMRMediaRemoteOptionCommandID"));
    }

    private static final class Rig implements AutoCloseable {
        final Journal log = new Journal();
        final EventCommands commands;
        final EventChannel channel;
        final ServerSocket listener;
        Rig(int deadlineMs) throws Exception { this(deadlineMs, null); }
        Rig(ManualEventDeadlines deadlines) throws Exception {
            this(EventCommands.DEADLINE_MS, deadlines);
        }
        Rig(int deadlineMs, ManualEventDeadlines deadlines) throws Exception {
            this(deadlineMs, deadlines, new ServerSocket(0, 2, InetAddress.getLoopbackAddress()));
        }
        Rig(int deadlineMs, ManualEventDeadlines deadlines, ServerSocket listener) throws Exception {
            ReceiverInfo info = new ReceiverInfo(ReceiverConfig.builder(PRIVATE,
                    ReceiverIdentity.generate()).build());
            commands = new EventCommands(info, log, deadlineMs, deadlines);
            this.listener = listener;
            channel = new EventChannel(listener, new PeerGate(PeerRule.ANYONE, line -> {}),
                    TestThreads.printing(), listener.getInetAddress(), commands);
            channel.start();
        }
        EventCommandPeer connect() throws Exception {
            EventCommandPeer peer = new EventCommandPeer(
                    new Socket(listener.getInetAddress(), channel.port()));
            log.await("event=connected", 1);
            return peer;
        }
        CompletableFuture<MusicCommand.Result> position(long target) {
            CompletableFuture<MusicCommand.Result> result = new CompletableFuture<>();
            assertTrue(commands.position(target, result::complete));
            return result;
        }
        @Override public void close() { channel.close(); }
    }

    static final class Journal implements ReceiverLog {
        private final List<String> lines = new ArrayList<>();
        volatile boolean fail;
        volatile boolean failWithError;
        @Override public synchronized void info(String line) {
            if (fail) {
                if (failWithError) throw new AssertionError(PRIVATE);
                throw new RuntimeException(PRIVATE);
            }
            lines.add(line);
            notifyAll();
        }
        @Override public void warn(String line, Throwable failure) {
            throw new AssertionError("Event transport must not forward exceptions", failure);
        }
        synchronized int count(String fragment) {
            return (int) lines.stream().filter(line -> line.contains(fragment)).count();
        }
        synchronized String text() { return String.join("\n", lines); }
        synchronized void await(String fragment, int count) throws InterruptedException {
            long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
            while (count(fragment) < count) {
                long left = until - System.nanoTime();
                assertTrue("Missing event " + fragment, left > 0);
                TimeUnit.NANOSECONDS.timedWait(this, left);
            }
        }
    }
}
