package tv.mooncast.receiver.airplay;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import org.junit.Test;
import tv.mooncast.receiver.protocol.BplistCodec;
import tv.mooncast.receiver.protocol.PairingCodeListener;

public final class ControlJournalPrivacyTest {
    private static final String NAME = "fixture-display-name";
    private static final String MODEL = "fixture-model";
    private static final String IDENTIFIER = "02:00:5e:00:00:01";
    private static final String ADDRESS = "192.0.2.42";
    private static final String HOST = "fixture-host.test";
    private static final String PAIRING_FIELD = "FixturePrivateName";
    private static final String TARGET = "rtsp://" + HOST + '/';
    private static final String PLIST = "Content-Type: application/x-apple-binary-plist\r\n";
    private static final byte[] EMPTY = new byte[0];

    @Test public void setupDoesNotLogTheDeviceOffer() throws Exception {
        try (TestReceiver receiver = new TestReceiver(); Socket sender = receiver.connect(5_000)) {
            setup(sender);
            assertPrivate(receiver, "SETUP ");
        }
    }

    @Test public void sessionOpeningDoesNotLogTheSenderNameOrModel() throws Exception {
        try (TestReceiver receiver = new TestReceiver(); Socket sender = receiver.connect(5_000)) {
            setup(sender);
            assertPrivate(receiver, "Session opened");
            assertTrue("The name still reaches the session", NAME.equals(receiver.session.senderName));
            assertTrue("The identifier still reaches the session", receiver.session.isOf("02005e000001"));
        }
    }

    @Test public void rejectedSetupDoesNotLogItsTarget() throws Exception {
        try (TestReceiver receiver = new TestReceiver(); Socket sender = receiver.connect(5_000)) {
            assertEquals(400, TestReceiver.exchange(sender,
                    "SETUP " + TARGET + NAME + " RTSP/1.0\r\nCSeq: 1\r\n" + PLIST, EMPTY));
            assertPrivate(receiver, "Request refused");
            assertPrivate(receiver, " -> 400");
        }
    }

    @Test public void oversizedSetupDoesNotLogItsTarget() throws Exception {
        try (TestReceiver receiver = new TestReceiver(); Socket sender = receiver.connect(5_000)) {
            String head = "SETUP " + TARGET + IDENTIFIER + " RTSP/1.0\r\nCSeq: 1\r\n"
                    + PLIST + "Content-Length: 33554433\r\n\r\n";
            sender.getOutputStream().write(head.getBytes(StandardCharsets.US_ASCII));
            assertEquals(413, TestReceiver.answer(sender));
            assertPrivate(receiver, " -> 413");
        }
    }

    @Test public void unknownRequestDoesNotLogItsHead() throws Exception {
        try (TestReceiver receiver = new TestReceiver(); Socket sender = receiver.connect(5_000)) {
            assertEquals(501, TestReceiver.exchange(sender, NAME + " " + TARGET + IDENTIFIER
                    + "?device=" + ADDRESS + " HTTP/1.1\r\nContent-Type: text/plain; host="
                    + HOST + "\r\n", EMPTY));
            assertPrivate(receiver, "Not served");
            assertPrivate(receiver, " -> 501");
        }
    }

    @Test public void pairingRefusalDoesNotLogTheRequestTarget() throws Exception {
        try (TestReceiver receiver = new TestReceiver(ControlJournalPrivacyTest::requirePairing);
                Socket sender = receiver.connect(5_000)) {
            assertEquals(470, TestReceiver.exchange(sender,
                    "SETUP " + TARGET + NAME + " RTSP/1.0\r\nCSeq: 1\r\n" + PLIST, EMPTY));
            assertPrivate(receiver, "Refused to a sender");
            assertPrivate(receiver, " -> 470");
        }
    }

    @Test public void pairingRequestJournalOmitsUnrecognizedFieldNames() throws Exception {
        assertPairingIsPrivate("Code pairing request");
    }

    @Test public void pairingRefusalJournalOmitsUnrecognizedFieldNames() throws Exception {
        assertPairingIsPrivate("Code pairing refused");
    }

    private static void assertPairingIsPrivate(String event) throws Exception {
        try (TestReceiver receiver = new TestReceiver(ControlJournalPrivacyTest::requirePairing);
                Socket sender = receiver.connect(5_000)) {
            assertEquals(400, TestReceiver.exchange(sender, "POST /pair-setup-pin RTSP/1.0\r\n"
                    + "CSeq: 1\r\n" + PLIST, BplistCodec.write(Map.of(PAIRING_FIELD, true))));
            assertPrivate(receiver, event);
        }
    }

    private static void requirePairing(ReceiverConfig.Builder config) {
        config.pairingCodes(new PairingCodeListener() {
            @Override public void onCodeShown(String code) {}
            @Override public void onCodeHidden() {}
        }).requirePairingCode(true);
    }

    @Test public void flushDoesNotLogTheRtpStreamUrl() throws Exception {
        try (TestReceiver receiver = new TestReceiver(); Socket sender = receiver.connect(5_000)) {
            assertEquals(200, TestReceiver.exchange(sender,
                    "FLUSH /1 RTSP/1.0\r\nCSeq: 1\r\nRTP-Info: url=" + TARGET
                            + "1;seq=123;rtptime=456\r\n", EMPTY));
            assertPrivate(receiver, "FLUSH");
        }
    }

    @Test public void parameterQueryDoesNotLogUnrecognizedText() throws Exception {
        try (TestReceiver receiver = new TestReceiver(); Socket sender = receiver.connect(5_000)) {
            byte[] body = HOST.getBytes(StandardCharsets.US_ASCII);
            assertEquals(200, TestReceiver.exchange(sender,
                    "GET_PARAMETER /1 RTSP/1.0\r\nCSeq: 1\r\n", body));
            assertPrivate(receiver, "GET_PARAMETER");
        }
    }

    @Test public void parameterLogOmitsContentTypeAttributes() throws Exception {
        try (TestReceiver receiver = new TestReceiver(); Socket sender = receiver.connect(5_000)) {
            assertEquals(200, TestReceiver.exchange(sender,
                    "SET_PARAMETER /1 RTSP/1.0\r\nCSeq: 1\r\nContent-Type: text/parameters; host="
                            + HOST + "\r\n", EMPTY));
            assertPrivate(receiver, "SET_PARAMETER");
        }
    }

    @Test public void parameterLogOmitsUnrecognizedNames() throws Exception {
        try (TestReceiver receiver = new TestReceiver(); Socket sender = receiver.connect(5_000)) {
            byte[] body = (HOST + ": 1\r\n").getBytes(StandardCharsets.US_ASCII);
            assertEquals(200, TestReceiver.exchange(sender,
                    "SET_PARAMETER /1 RTSP/1.0\r\nCSeq: 1\r\nContent-Type: text/parameters\r\n",
                    body));
            assertPrivate(receiver, "SET_PARAMETER");
        }
    }

    @Test public void commandLogOmitsUnrecognizedDictionaryKeys() throws Exception {
        try (TestReceiver receiver = new TestReceiver(); Socket sender = receiver.connect(5_000)) {
            assertEquals(200, TestReceiver.exchange(sender, "POST /command RTSP/1.0\r\n"
                    + "CSeq: 1\r\n" + PLIST, BplistCodec.write(Map.of(HOST, true))));
            assertPrivate(receiver, "POST /command");
        }
    }

    @Test public void commandLogOmitsUnrecognizedCommandTypes() throws Exception {
        try (TestReceiver receiver = new TestReceiver(); Socket sender = receiver.connect(5_000)) {
            assertEquals(200, TestReceiver.exchange(sender, "POST /command RTSP/1.0\r\n"
                    + "CSeq: 1\r\n" + PLIST, BplistCodec.write(Map.of("type", HOST))));
            assertPrivate(receiver, "POST /command");
        }
    }

    private static void setup(Socket sender) throws Exception {
        byte[] offer = BplistCodec.write(Map.of("name", NAME, "model", MODEL,
                "deviceID", IDENTIFIER, "address", ADDRESS, "host", HOST, "streams", List.of()));
        assertEquals(200, TestReceiver.exchange(sender,
                "SETUP " + TARGET + "1 RTSP/1.0\r\nCSeq: 1\r\n" + PLIST, offer));
    }

    private static void assertPrivate(TestReceiver receiver, String event) {
        List<String> entries = receiver.log.stream().filter(line -> line.contains(event)).toList();
        assertFalse("Missing control event " + event, entries.isEmpty());
        for (String value : List.of(NAME, MODEL, IDENTIFIER, ADDRESS, HOST, PAIRING_FIELD)) {
            assertFalse("Control event exposed sender data " + event,
                    entries.stream().anyMatch(line -> line.contains(value)));
        }
    }
}
