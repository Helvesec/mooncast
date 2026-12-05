package tv.mooncast.receiver.airplay;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;
import tv.mooncast.receiver.protocol.BplistCodec;
import tv.mooncast.receiver.protocol.BplistException;

/** Plain event requests. Position values are seconds on the wire. */
final class EventCommandMessage {
    private EventCommandMessage() {}

    static byte[] updateInfo(ReceiverInfo info) throws BplistException {
        return BplistCodec.write(Map.of("type", "updateInfo", "value",
                BplistCodec.readTreeDictionary(info.infoDocument(true))));
    }

    static byte[] position(long positionMs) throws BplistException {
        if (positionMs < 0) throw new IllegalArgumentException("Negative track position");
        return BplistCodec.write(Map.of("type", "sendMediaRemoteCommand",
                "modernMediaRemoteCommand", "24", "value", "spos", "params",
                Map.of("kMRMediaRemoteOptionPlaybackPosition", positionMs / 1000.0,
                        "kMRMediaRemoteOptionCommandID", UUID.randomUUID().toString(),
                        "kMRMediaRemoteOptionSendOptionsNumber", 0L)));
    }

    static byte[] request(int sequence, byte[] body) {
        if (sequence < 1 || body.length > EventMessage.MAX_BODY) {
            throw new IllegalArgumentException("Event request limit");
        }
        byte[] header = ("POST /command RTSP/1.0\r\nCSeq: " + sequence
                + "\r\nContent-Type: application/x-apple-binary-plist\r\nContent-Length: "
                + body.length + "\r\n\r\n").getBytes(StandardCharsets.US_ASCII);
        byte[] message = new byte[header.length + body.length];
        System.arraycopy(header, 0, message, 0, header.length);
        System.arraycopy(body, 0, message, header.length, body.length);
        return message;
    }

    /** A successful RTSP status does not override an explicit plist refusal. */
    static boolean refuses(byte[] body) throws BplistException {
        return body.length != 0 && refuses(BplistCodec.readTreeDictionary(body), 0);
    }

    private static boolean refuses(Map<?, ?> body, int depth) {
        for (String key : new String[] {"error", "errorCode"}) {
            Object value = body.get(key);
            if (value instanceof Number number && number.doubleValue() != 0) return true;
        }
        if (Boolean.FALSE.equals(body.get("success"))) return true;
        Object params = body.get("params");
        return depth < 2 && params instanceof Map<?, ?> nested && refuses(nested, depth + 1);
    }

}
