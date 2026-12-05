package tv.mooncast.receiver.harness;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.net.Socket;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.Timeout;

/**
 * Any device of the network may turn a connection around, and each one holds a connection
 * and two threads of the receiver: what a device that asks for nothing, or left without a
 * word, may hold is bounded in number and in time.
 */
public final class ChannelLimitsTest {
    private static final int IDLE_MS = 300;
    /** The most channels the receiver keeps, and how many idle limits a quiet one lasts. */
    private static final int MAX_CHANNELS = 8;
    private static final int QUIET_LIMITS = 10;

    @Rule public final Timeout limit = Timeout.seconds(60);

    private ReceiverFixture fixture;
    private final List<Socket> sockets = new ArrayList<>();

    @After public void stop() throws IOException {
        for (Socket socket : sockets) socket.close();
        if (fixture != null) fixture.close();
    }

    private void start() throws IOException {
        fixture = new ReceiverFixture(
                builder -> builder.idleLimitMs(IDLE_MS).mediaPlayback(true), true);
    }

    /** One more connection to the receiver, which only the end of the test closes. */
    private HttpClient connection() throws IOException {
        Socket socket = new Socket(fixture.host(), fixture.receiver.port());
        socket.setTcpNoDelay(true);
        sockets.add(socket);
        return new HttpClient(socket, "ChannelLimitsTest");
    }

    private Socket reverse(String session, String purpose) throws IOException {
        HttpClient client = connection();
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("X-Apple-Session-ID", session);
        headers.put("Upgrade", "PTTH/1.0");
        headers.put("Connection", "Upgrade");
        if (purpose != null) headers.put("X-Apple-Purpose", purpose);
        assertEquals(101, client.exchange("POST", "/reverse", headers, null, null).status());
        return sockets.get(sockets.size() - 1);
    }

    /** True when the receiver closed {@code socket} within {@code timeoutMs}. */
    private static boolean closedByReceiver(Socket socket, int timeoutMs) throws IOException {
        socket.setSoTimeout(timeoutMs);
        try {
            return socket.getInputStream().read() < 0;
        } catch (java.net.SocketTimeoutException open) {
            return false;
        } catch (IOException reset) {
            return true;
        }
    }

    @Test public void channelsAndQuietConnectionsAreBoundedInNumberAndInTime() throws Exception {
        start();
        Socket first = reverse("same", "event");
        for (int i = 1; i < 40; i++) reverse("same", "event");
        // A second channel of the same session and purpose takes the place of the first,
        // which is hung up: one is left of the forty.
        assertTrue(fixture.log(), closedByReceiver(first, 5_000));
        assertTrue("channels of one session: " + ReceiverFixture.threadCount("airplay-reverse"),
                Await.until(() -> ReceiverFixture.threadCount("airplay-reverse") == 1, 5_000));

        Socket oldest = reverse("session-0", null);
        for (int i = 1; i < 40; i++) reverse("session-" + i, null);
        assertTrue(fixture.log(), closedByReceiver(oldest, 5_000));
        assertTrue("channels of forty sessions: " + ReceiverFixture.threadCount("airplay-reverse"),
                Await.until(() -> ReceiverFixture.threadCount("airplay-reverse") <= MAX_CHANNELS,
                        5_000));

        // Connections that name a session with a channel, ask once and fall silent.
        for (int i = 0; i < 20; i++) {
            Map<String, String> headers = new LinkedHashMap<>();
            headers.put("X-Apple-Session-ID", "session-39");
            assertEquals(200, connection().exchange("GET", "/server-info", headers, null, null)
                    .status());
        }

        // Nothing is shown and nothing more is asked: every thread is given back, the
        // silent connections after one idle limit, the channels after a few.
        assertEquals("threads held by devices that show and ask nothing", new TreeSet<>(),
                ReceiverFixture.awaitOnlyThreads((QUIET_LIMITS + 15) * IDLE_MS,
                        "airplay-accept"));
        assertEquals(20, fixture.log().split("Control connection closed: no request", -1).length
                - 1);
    }

    @Test public void aChannelThatLosesItsPlaceIsHungUpAtOnce() throws Exception {
        // With the idle limit of a real receiver, 30 s: a channel left to that limit
        // would not be closed within this test.
        fixture = ReceiverFixture.withPlayback();
        Socket replaced = reverse("same", "event");
        Socket oldest = reverse("same", "Event");
        assertTrue(fixture.log(), closedByReceiver(replaced, 5_000));

        for (int i = 0; i < MAX_CHANNELS; i++) reverse("crowd-" + i, "event");
        assertTrue(fixture.log(), closedByReceiver(oldest, 5_000));
        assertTrue(fixture.log(), Await.until(
                () -> ReceiverFixture.threadCount("airplay-reverse") == MAX_CHANNELS, 5_000));
        assertTrue(fixture.log(), fixture.log().contains(
                "Channel of session (present) (event) hung up: its sender opened another"));
        assertTrue(fixture.log(), fixture.log().contains(
                "Channel of session (present) (event) hung up: too many channels are open"));
    }

    @Test public void theChannelOfWhatIsOnScreenOutlastsTheOthers() throws Exception {
        start();
        PlaybackSender showing = fixture.sender(new FakeSender.Options()).playback();
        showing.openEvents();
        showing.photo(new byte[] {(byte) 0xff, (byte) 0xd8, 1}, "shown", null);
        PlaybackSender waiting = fixture.sender(new FakeSender.Options()).playback();
        waiting.openEvents();
        // More channels than the receiver keeps: the one of the photo is the oldest of all
        // and is not the one that goes; the next oldest is.
        for (int i = 0; i < MAX_CHANNELS + 2; i++) reverse("crowd-" + i, "event");
        assertTrue(fixture.log(), waiting.awaitEventsClosed(5_000));
        assertTrue(fixture.log(), Await.until(
                () -> ReceiverFixture.threadCount("airplay-reverse") == MAX_CHANNELS, 5_000));

        // Long after the quiet limit the devices that show nothing lost their channels;
        // the one whose photo is on screen is still told what happens to it.
        assertTrue(fixture.log(), Await.until(
                () -> ReceiverFixture.threadCount("airplay-reverse") == 1,
                (QUIET_LIMITS + 15) * IDLE_MS));
        Thread.sleep(3L * IDLE_MS);
        assertEquals(fixture.log(), 1, ReceiverFixture.threadCount("airplay-reverse"));
        fixture.receiver.stopPlayback();
        assertNotNull(fixture.log(), showing.awaitEvent(PlaybackTest.state("stopped"), 5_000));
    }

    @Test public void onlyTheConnectionThatPutSomethingOnScreenIsSparedTheIdleLimit()
            throws Exception {
        start();
        PlaybackSender showing = fixture.sender(new FakeSender.Options()).playback();
        showing.openEvents();
        showing.photo(new byte[] {(byte) 0xff, (byte) 0xd8, 1}, "shown", null);
        // Others say the name of that session, ask once and fall silent.
        for (int i = 0; i < 5; i++) {
            Map<String, String> headers = new LinkedHashMap<>();
            headers.put("X-Apple-Session-ID", showing.sessionId());
            assertEquals(200, connection().exchange("GET", "/server-info", headers, null, null)
                    .status());
        }
        // Two connections are left: the one the photo came on, and its channel.
        assertTrue(fixture.log(), Await.until(
                () -> ReceiverFixture.threadCount("airplay-control") == 2, 20 * IDLE_MS));
        assertEquals(5, fixture.log().split("Control connection closed: no request", -1).length
                - 1);
        Thread.sleep(3L * IDLE_MS);
        showing.photo(new byte[] {(byte) 0xff, (byte) 0xd8, 2}, "next", null);
        assertEquals(List.of("playback photo shown", "playback photo next"),
                fixture.sink.events());
    }
}
