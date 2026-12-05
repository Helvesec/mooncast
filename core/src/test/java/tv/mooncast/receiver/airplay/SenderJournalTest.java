package tv.mooncast.receiver.airplay;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.Test;
import tv.mooncast.receiver.net.HttpRequest;
import tv.mooncast.receiver.net.HttpRequestReader;
import tv.mooncast.receiver.protocol.BplistCodec;
import tv.mooncast.receiver.protocol.CraftedPlist;

public final class SenderJournalTest {
    private final List<String> lines = new ArrayList<>();
    private final SenderJournal journal = new SenderJournal(new ReceiverLog() {
        @Override public void info(String message) { lines.add(message); }
        @Override public void warn(String message, Throwable cause) { lines.add("! " + message); }
    });

    @Test public void aVolumeIsToldWithItsTypeItsSizeAndItsValue() throws Exception {
        HttpRequest request = request("SET_PARAMETER rtsp://host/1 RTSP/1.0",
                "text/parameters", ascii("volume: -11.123877\r\n"));

        journal.setParameter(request, SenderJournal.describeBody(request));

        assertEquals(List.of("SET_PARAMETER text/parameters, 20 bytes: volume -11.123877 dB"),
                lines);
    }

    @Test public void aProgressIsToldWithItsThreeStamps() {
        assertEquals("progress 1146221540/1146549156/1195701740", SenderJournal
                .describeTextParameters(ascii("progress: 1146221540/1146549156/1195701740\r\n")));
    }

    @Test public void aValueThatIsNoNumberIsNotCopiedIntoTheLog() {
        assertEquals("volume unreadable, progress unreadable", SenderJournal
                .describeTextParameters(ascii("volume: loud\r\nprogress: 1/2\r\n")));
    }

    @Test public void anUnknownParameterIsToldByTheLengthOfItsValue() {
        String told = SenderJournal.describeTextParameters(ascii("nowplaying: A Private Title\r\n"));

        assertEquals("other parameter (15 characters)", told);
        assertFalse(told.contains("Private"));
    }

    @Test public void theStreamPositionOfWhatIsSaidIsTold() throws Exception {
        HttpRequest request = request("SET_PARAMETER rtsp://host/1 RTSP/1.0\r\n"
                + "RTP-Info: rtptime=1146549156", "image/jpeg", new byte[34616]);

        journal.setParameter(request, "artwork");

        assertEquals(List.of("SET_PARAMETER image/jpeg, 34616 bytes, RTP-Info "
                + "rtptime=1146549156: artwork"), lines);
    }

    @Test public void aBodyWithoutATypeIsToldBySizeAlone() throws Exception {
        HttpRequest request = request("SET_PARAMETER rtsp://host/1 RTSP/1.0", null,
                new byte[] {1, 2, 3});

        journal.setParameter(request, SenderJournal.describeBody(request));

        assertEquals(List.of("SET_PARAMETER without a type, 3 bytes: not read"), lines);
    }

    @Test public void aCommandIsToldByTheShapeOfItsListNotByItsTexts() throws Exception {
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("title", "A Private Title");
        params.put("data", new byte[40]);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("type", "updateMRSupportedCommands");
        body.put("params", params);
        body.put("count", 3L);

        journal.command(request("POST /command RTSP/1.0", "application/x-apple-binary-plist",
                BplistCodec.write(body)));

        assertEquals(1, lines.size());
        assertEquals("POST /command (application/x-apple-binary-plist, "
                + BplistCodec.write(body).length + " bytes): {type=updateMRSupportedCommands, "
                + "params={title=<text of 15>, data=<40 bytes>}, count=<integer of 1 digit>}",
                lines.get(0));
    }

    /**
     * A number may name a track in a shop or a device as well as a text does: it is told
     * by its kind and its length, except under the few keys that name a volume, a rate, a
     * place in time or a kind of stream.
     */
    @Test public void aNumberIsToldByItsKindUnlessItsKeySaysItIsNobodys() {
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("storeIdentifier", 1440857781L);
        params.put("elapsed", 12.5);
        params.put("negative", -42L);
        params.put("explicit", true);
        Map<String, Object> stream = new LinkedHashMap<>();
        stream.put("type", 96L);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("type", "updateInfo");
        body.put("params", params);
        body.put("volume", -8.5);
        body.put("rate", 1L);
        body.put("position", 12.5);
        body.put("duration", 215.0);
        body.put("streams", List.of(stream, 1440857781L));

        String told = SenderJournal.shape(null, body, 0);

        assertEquals("{type=updateInfo, params={storeIdentifier=<integer of 10 digits>, "
                + "elapsed=<real number>, ?=<integer of 2 digits>, explicit=true}, "
                + "volume=-8.5, rate=1, position=12.5, duration=215.0, "
                + "streams=[{type=96}, <integer of 10 digits>]}", told);
        assertFalse(told.contains("1440857781"));
    }

    /** An iPhone's {@code /audioMode} was measured at 64 bytes: the size of this list. */
    @Test public void theAudioModeIsToldWithItsValue() throws Exception {
        byte[] body = BplistCodec.write(Map.of("audioMode", "default"));
        assertEquals(64, body.length);

        journal.command(request("POST /audioMode RTSP/1.0", "application/x-apple-binary-plist",
                body));

        assertEquals(List.of("POST /audioMode (application/x-apple-binary-plist, 64 bytes): "
                + "{audioMode=default}"), lines);
    }

    @Test public void aFlushIsToldWithTheStreamPositionItNames() throws Exception {
        journal.command(request("FLUSH rtsp://host/1 RTSP/1.0\r\n"
                + "RTP-Info: seq=25009;rtptime=1148010660", null, null));

        assertEquals(List.of("FLUSH, RTP-Info seq=25009;rtptime=1148010660"), lines);
    }

    @Test public void whatASenderAsksForIsTold() throws Exception {
        journal.command(request("GET_PARAMETER rtsp://host/1 RTSP/1.0", "text/parameters",
                ascii("volume\r\n")));

        assertEquals(List.of("GET_PARAMETER (text/parameters, 8 bytes): volume"), lines);
    }

    @Test public void whatASenderAsksForInMegabytesIsToldBySize() throws Exception {
        journal.command(request("GET_PARAMETER rtsp://host/1 RTSP/1.0", "text/parameters",
                ascii("x".repeat(1 << 20))));

        assertEquals(List.of("GET_PARAMETER (text/parameters, 1048576 bytes): other parameter"),
                lines);
    }

    /** A command may carry parameters as text too: the same limit holds for its line. */
    @Test public void aCommandOfParametersOverTheLimitIsToldBySizeAlone() throws Exception {
        journal.command(request("POST /command RTSP/1.0", "text/parameters",
                ascii("a:\n".repeat(1 << 18))));

        assertEquals(List.of("POST /command (text/parameters, 786432 bytes): "
                + "parameters not read: over 4096 bytes"), lines);
    }

    /**
     * A binary property list names one object as often as it likes: three lists that each
     * name the next twenty-four times are a few hundred bytes of a command and, as a tree,
     * 13 824 texts, which made a line of 194 806 characters; with names beside the values,
     * several times that. The line of a command is bounded as the description of any other
     * request is, whatever its body unfolds into; and a body that unfolds further than the
     * body of a request may is not walked through at all.
     */
    @Test public void aCommandThatUnfoldsIsToldInOneShortLine() throws Exception {
        CraftedPlist wide = new CraftedPlist();
        int texts = wide.unfolding(wide.text("A Private Title"), 3, 24);
        journal.command(request("POST /command RTSP/1.0", "application/x-apple-binary-plist",
                wide.build(wide.dictionary(wide.text("params"), texts))));

        assertEquals(1, lines.size());
        assertTrue("a line of " + lines.get(0).length() + " characters",
                lines.get(0).length() <= SenderJournal.MAX_SHAPE_CHARS + 200);
        assertTrue(lines.get(0), lines.get(0).contains("{params=[[[<text of 15>, <text of 15>, "));
        assertTrue(lines.get(0), lines.get(0).endsWith(", …], …], …]}"));
        assertFalse(lines.get(0).contains("Private"));

        CraftedPlist deep = new CraftedPlist();
        int unfolds = deep.unfolding(deep.text("x"), 28, 4);
        assertEquals("a property list that cannot be read", SenderJournal.describeBody(
                request("POST /command RTSP/1.0", "application/x-apple-binary-plist",
                        deep.build(deep.dictionary(deep.text("params"), unfolds)))));
    }

    @Test public void theFeedbackOfEveryTwoSecondsIsToldOnlyWhenItCarriesSomethingNew()
            throws Exception {
        HttpRequest empty = request("POST /feedback RTSP/1.0", null, null);
        HttpRequest full = request("POST /feedback RTSP/1.0", "application/x-apple-binary-plist",
                BplistCodec.write(Map.of("streams", List.of())));

        journal.command(empty);
        journal.command(empty);
        journal.command(full);
        journal.command(full);
        journal.command(empty);

        assertEquals(List.of("POST /feedback (application/x-apple-binary-plist, "
                + full.body().length + " bytes): {streams=[]}", "POST /feedback"), lines);
    }

    static HttpRequest request(String head, String contentType, byte[] body) throws Exception {
        ByteArrayOutputStream wire = new ByteArrayOutputStream();
        StringBuilder text = new StringBuilder(head).append("\r\n");
        if (contentType != null) text.append("Content-Type: ").append(contentType).append("\r\n");
        if (body != null) text.append("Content-Length: ").append(body.length).append("\r\n");
        wire.write(ascii(text.append("\r\n").toString()));
        if (body != null) wire.write(body);
        return new HttpRequestReader(new ByteArrayInputStream(wire.toByteArray()), 8 << 20).read();
    }

    private static byte[] ascii(String text) {
        return text.getBytes(StandardCharsets.US_ASCII);
    }
}
