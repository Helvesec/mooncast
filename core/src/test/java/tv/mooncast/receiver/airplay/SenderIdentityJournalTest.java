package tv.mooncast.receiver.airplay;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.Test;
import tv.mooncast.receiver.protocol.BplistCodec;

public final class SenderIdentityJournalTest {
    private static final String NAME = "setup redaction fixture";
    private static final String DEVICE = "02:00:5e:00:00:01";
    private static final String NORMALIZED = "02005e000001";

    @Test public void setupDoesNotLogDeviceIdentity() throws Exception {
        try (TestReceiver receiver = new TestReceiver(); Socket sender = receiver.connect(5_000)) {
            setup(receiver, sender);
            String line = receiver.log.stream().filter(message -> message.startsWith("SETUP "))
                    .findFirst().orElseThrow();
            assertNoIdentity(line);
        }
    }

    @Test public void sessionOpeningDoesNotLogDeviceIdentity() throws Exception {
        try (TestReceiver receiver = new TestReceiver(); Socket sender = receiver.connect(5_000)) {
            setup(receiver, sender);
            String line = receiver.log.stream()
                    .filter(message -> message.startsWith("Session opened"))
                    .findFirst().orElseThrow();
            assertNoIdentity(line);
        }
    }

    @Test public void mediaRequestsDoNotLogDeviceHeaders() throws Exception {
        try (TestReceiver receiver = new TestReceiver(); Socket sender = receiver.connect(5_000)) {
            String headers = " HTTP/1.1\r\nX-Apple-Session-ID: clip\r\nX-Apple-Device-ID: 0x"
                    + NORMALIZED + "\r\nX-Apple-Device-Name: " + NAME + "\r\n";
            byte[] parameters = ("Content-Location: https://example.test/clip.mp4\r\n")
                    .getBytes(StandardCharsets.US_ASCII);
            assertEquals(200, TestReceiver.exchange(sender, "POST /play" + headers, parameters));
            assertEquals(200, TestReceiver.exchange(sender, "POST /stop" + headers, new byte[0]));
            List<String> requests = receiver.log.stream()
                    .filter(message -> message.startsWith("Media request POST /")).toList();
            assertEquals(2, requests.size());
            requests.forEach(SenderIdentityJournalTest::assertNoIdentity);
        }
    }

    private static void assertNoIdentity(String line) {
        List<String> fields = new ArrayList<>();
        if (line.contains(NAME)) fields.add("name");
        if (line.contains(DEVICE) || line.contains(NORMALIZED)) fields.add("identifier");
        assertTrue("Logged private fields " + fields, fields.isEmpty());
    }

    private static void setup(TestReceiver receiver, Socket sender) throws Exception {
        byte[] offer = BplistCodec.write(Map.of("name", NAME, "deviceID", DEVICE,
                "streams", List.of()));
        assertEquals(200, TestReceiver.exchange(sender, "SETUP /1 RTSP/1.0\r\nCSeq: 1\r\n"
                + "Content-Type: application/x-apple-binary-plist\r\n", offer));
        assertEquals(NAME, receiver.session.senderName);
        assertTrue(receiver.session.isOf(NORMALIZED));
    }
}
