package tv.mooncast.receiver.airplay;

import static org.junit.Assert.*;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.Test;
import tv.mooncast.receiver.protocol.BplistCodec;
import tv.mooncast.receiver.protocol.BplistException;

public final class EventCommandMessageTest {
    @Test public void theRequestHasTheExactNativeHeaderAndOneUnchangedBody() throws Exception {
        byte[] body = BplistCodec.write(Map.of("success", true));
        byte[] wire = EventCommandMessage.request(41, body);
        byte[] header = ("POST /command RTSP/1.0\r\n"
                + "CSeq: 41\r\n"
                + "Content-Type: application/x-apple-binary-plist\r\n"
                + "Content-Length: " + body.length + "\r\n\r\n")
                .getBytes(StandardCharsets.US_ASCII);
        assertEquals(header.length + body.length, wire.length);
        assertArrayEquals(header, Arrays.copyOf(wire, header.length));
        assertArrayEquals(body, Arrays.copyOfRange(wire, header.length, wire.length));
    }

    @Test public void aPositionHasExactlyTheNativeKeysAndAbsoluteDoubleSeconds() throws Exception {
        long[] milliseconds = {0, 52_625, 52_599};
        double[] seconds = {0.0, 52.625, 52.599};
        for (int i = 0; i < milliseconds.length; i++) {
            byte[] encoded = EventCommandMessage.position(milliseconds[i]);
            assertEquals("bplist00", new String(encoded, 0, 8, StandardCharsets.US_ASCII));
            Map<String, Object> message = BplistCodec.readTreeDictionary(encoded);
            assertEquals(4, message.size());
            assertEquals(Set.of("type", "modernMediaRemoteCommand", "value", "params"),
                    message.keySet());
            assertEquals("sendMediaRemoteCommand", message.get("type"));
            assertEquals("24", message.get("modernMediaRemoteCommand"));
            assertEquals("spos", message.get("value"));
            Map<?, ?> params = (Map<?, ?>) message.get("params");
            assertEquals(3, params.size());
            assertEquals(Set.of("kMRMediaRemoteOptionPlaybackPosition",
                    "kMRMediaRemoteOptionCommandID", "kMRMediaRemoteOptionSendOptionsNumber"),
                    params.keySet());
            assertEquals(seconds[i],
                    (Double) params.get("kMRMediaRemoteOptionPlaybackPosition"), 0.0);
            assertEquals(0L, params.get("kMRMediaRemoteOptionSendOptionsNumber"));
        }
    }

    @Test public void everyPositionHasAFreshCanonicalVersionFourCommandUuid() throws Exception {
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < 8; i++) {
            Map<?, ?> params = (Map<?, ?>) BplistCodec.readTreeDictionary(
                    EventCommandMessage.position(52_625)).get("params");
            String commandId = (String) params.get("kMRMediaRemoteOptionCommandID");
            UUID uuid = UUID.fromString(commandId);
            assertEquals(commandId, uuid.toString());
            assertEquals(4, uuid.version());
            assertEquals(2, uuid.variant());
            assertTrue("every request needs a new command identifier", seen.add(commandId));
        }
    }

    @Test public void updateInfoContainsExactlyTheExistingInfoAndAirPlayTxt() throws Exception {
        ReceiverInfo info = new ReceiverInfo(ReceiverConfig.builder("fixture",
                ReceiverIdentity.generate()).mediaPlayback(true).trackInfo(true).build());
        Map<String, Object> envelope = BplistCodec.readTreeDictionary(
                EventCommandMessage.updateInfo(info));
        assertEquals(2, envelope.size());
        assertEquals(Set.of("type", "value"), envelope.keySet());
        assertEquals("updateInfo", envelope.get("type"));
        Map<?, ?> value = (Map<?, ?>) envelope.get("value");
        Map<String, Object> expected = BplistCodec.readTreeDictionary(info.infoDocument(true));
        assertEquals(expected.keySet(), value.keySet());
        for (String key : expected.keySet()) {
            if (expected.get(key) instanceof byte[] data) {
                assertArrayEquals(key, data, (byte[]) value.get(key));
            } else assertEquals(key, expected.get(key), value.get(key));
        }
        assertEquals(0x803C293L, value.get("features"));
        assertArrayEquals(ReceiverInfo.encodeTxt(info.airPlayTxt()), (byte[]) value.get("txtAirPlay"));
    }

    @Test public void requestAndPositionLimitsRejectInvalidLocallyConstructedCommands() {
        assertThrows(IllegalArgumentException.class, () -> EventCommandMessage.position(-1));
        assertThrows(IllegalArgumentException.class,
                () -> EventCommandMessage.request(0, new byte[1]));
        assertThrows(IllegalArgumentException.class,
                () -> EventCommandMessage.request(1, new byte[EventMessage.MAX_BODY + 1]));
    }

    @Test public void explicitPlistRefusalsCannotTurnIntoAcknowledgements() throws Exception {
        assertFalse(EventCommandMessage.refuses(new byte[0]));
        assertFalse(EventCommandMessage.refuses(BplistCodec.write(Map.of("error", 0L,
                "errorCode", 0.0, "success", true))));
        for (Object body : List.of(Map.of("error", 1L), Map.of("errorCode", -2L),
                Map.of("error", 0.5), Map.of("success", false),
                Map.of("params", Map.of("errorCode", 7L)),
                Map.of("params", Map.of("params", Map.of("success", false))))) {
            assertTrue(EventCommandMessage.refuses(BplistCodec.write(body)));
        }
        assertThrows(BplistException.class, () -> EventCommandMessage.refuses(new byte[] {1}));
    }

    @Test public void explicitRefusalsAreReadThroughThreeDictionaryLevelsOnly() throws Exception {
        Map<String, Object> refusal = Map.of("success", false);
        assertTrue(EventCommandMessage.refuses(BplistCodec.write(Map.of("params",
                Map.of("params", refusal)))));
        assertFalse(EventCommandMessage.refuses(BplistCodec.write(Map.of("params",
                Map.of("params", Map.of("params", refusal))))));
    }
}
