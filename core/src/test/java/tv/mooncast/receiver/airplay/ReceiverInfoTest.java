package tv.mooncast.receiver.airplay;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.Test;
import tv.mooncast.receiver.protocol.BplistCodec;
import tv.mooncast.receiver.protocol.XmlPlist;

/** A sender compares what it browsed with what it fetched; the two must tell one story. */
public final class ReceiverInfoTest {
    private final ReceiverIdentity identity = ReceiverIdentity.generate();

    @Test public void infoDocumentAgreesWithTheAirPlayRecord() throws Exception {
        ReceiverInfo info = info(ReceiverConfig.DEFAULT_FEATURES);
        Map<String, String> txt = info.airPlayTxt();
        Map<String, Object> document = BplistCodec.readDictionary(info.infoDocument(false));

        assertEquals(txt.get("deviceid"), document.get("deviceID"));
        assertEquals(txt.get("deviceid"), document.get("macAddress"));
        assertEquals(txt.get("model"), document.get("model"));
        assertEquals(txt.get("srcvers"), document.get("sourceVersion"));
        assertEquals(txt.get("pi"), document.get("pi"));
        assertTrue("pk " + txt.get("pk"),
                txt.get("pk").equalsIgnoreCase(hex((byte[]) document.get("pk"))));
        assertEquals(Long.decode(txt.get("flags")), document.get("statusFlags"));
        assertEquals(document.get("features"), (Long) features(txt.get("features")));
        assertEquals("Salon", document.get("name"));
        assertEquals("Salon", info.airPlayInstanceName());
        assertEquals("false", txt.get("pw"));
    }

    @Test public void featuresAboveThirtyTwoBitsAreWrittenAsTwoWords() throws Exception {
        long features = 0x1e_5a7f_fff7L;
        ReceiverInfo info = info(features);
        assertEquals("0x5A7FFFF7,0x1E", info.airPlayTxt().get("features"));
        assertEquals("0x5A7FFFF7,0x1E", info.raopTxt().get("ft"));
        assertEquals(features, features(info.airPlayTxt().get("features")));
        assertEquals(features, BplistCodec.readDictionary(info.infoDocument(false)).get("features"));
        assertEquals("0x8004280", info(ReceiverConfig.DEFAULT_FEATURES).airPlayTxt().get("features"));
    }

    @Test public void audioRecordAgreesWithTheAirPlayRecord() {
        ReceiverInfo info = info(ReceiverConfig.DEFAULT_FEATURES);
        Map<String, String> airPlay = info.airPlayTxt();
        Map<String, String> raop = info.raopTxt();

        assertEquals(airPlay.get("features"), raop.get("ft"));
        assertEquals(airPlay.get("pk"), raop.get("pk"));
        assertEquals(airPlay.get("pi"), raop.get("pi"));
        assertEquals(airPlay.get("model"), raop.get("am"));
        assertEquals(airPlay.get("srcvers"), raop.get("vs"));
        assertEquals(airPlay.get("flags"), raop.get("sf"));
        assertEquals(airPlay.get("pw"), raop.get("pw"));
        assertEquals(airPlay.get("deviceid").replace(":", "") + "@Salon", info.raopInstanceName());
        assertTrue(airPlay.get("deviceid").matches("([0-9A-Fa-f]{2}:){5}[0-9A-Fa-f]{2}"));
    }

    @Test public void theRecordInsideTheDocumentIsTheRecordAnnounced() throws Exception {
        ReceiverInfo info = info(ReceiverConfig.DEFAULT_FEATURES);
        assertFalse(BplistCodec.readDictionary(info.infoDocument(false)).containsKey("txtAirPlay"));
        byte[] embedded = (byte[]) BplistCodec.readDictionary(info.infoDocument(true))
                .get("txtAirPlay");

        Map<String, String> decoded = new LinkedHashMap<>();
        int offset = 0;
        while (offset < embedded.length) {
            int length = embedded[offset++] & 0xff;
            String entry = new String(embedded, offset, length, StandardCharsets.UTF_8);
            decoded.put(entry.substring(0, entry.indexOf('=')),
                    entry.substring(entry.indexOf('=') + 1));
            offset += length;
        }
        assertEquals(info.airPlayTxt(), decoded);
    }

    @Test public void theDisplayIsTheOneConfigured() throws Exception {
        ReceiverConfig config = ReceiverConfig.builder("Salon", identity)
                .display(3840, 2160, 50, 30).build();
        Map<String, Object> document = BplistCodec.readDictionary(
                new ReceiverInfo(config).infoDocument(false));
        List<?> displays = (List<?>) document.get("displays");
        assertEquals(1, displays.size());
        Map<?, ?> display = (Map<?, ?>) displays.get(0);
        assertEquals(UUID.nameUUIDFromBytes(("MoonCast display " + identity.deviceId())
                .getBytes(StandardCharsets.UTF_8)).toString(), display.get("uuid"));
        assertEquals(3840L, display.get("width"));
        assertEquals(2160L, display.get("height"));
        assertEquals(3840L, display.get("widthPixels"));
        assertEquals(2160L, display.get("heightPixels"));
        assertEquals(30L, display.get("maxFPS"));
        assertEquals(1.0 / 50, (Double) display.get("refreshRate"), 1e-12);
    }

    @Test public void everyFormatAnnouncedIsOneTheReceiverDecodes() throws Exception {
        Map<String, Object> document = BplistCodec.readDictionary(
                info(ReceiverConfig.DEFAULT_FEATURES).infoDocument(false));
        List<?> formats = (List<?>) document.get("audioFormats");
        assertEquals(2, formats.size());
        for (Object entry : formats) {
            assertEquals(AudioFormats.DECODED, ((Map<?, ?>) entry).get("audioInputFormats"));
        }
    }

    @Test public void theFormatsOfASessionStreamAreListedPerStream() throws Exception {
        Map<String, Object> document = BplistCodec.readDictionary(
                info(ReceiverConfig.DEFAULT_FEATURES).infoDocument(false));
        // A Mac cannot create its sound output, and ends the session after a minute, unless
        // this list exists and holds 16-bit PCM at 44.1 kHz next to the coded formats.
        Map<?, ?> formats = (Map<?, ?>) document.get("supportedFormats");
        long expected = AudioFormats.PCM_44100_16_2 | AudioFormats.ALAC_44100_16_2
                | AudioFormats.AAC_LC_44100_2 | AudioFormats.AAC_ELD_44100_2;
        assertEquals(expected, formats.get("audioStream"));
        assertEquals(expected, formats.get("screenStream"));
        assertEquals(0L, expected & ~AudioFormats.DECODED);
    }

    @Test public void mirroringAloneAnnouncesNoMediaPlayback() throws Exception {
        ReceiverConfig config = ReceiverConfig.builder("Salon", identity).build();
        ReceiverInfo info = new ReceiverInfo(config);
        assertFalse(config.mediaPlayback);
        assertEquals(0x8004280L, config.announcedFeatures());
        assertEquals("0x8004280", info.airPlayTxt().get("features"));
        assertEquals("0x8004280", info.raopTxt().get("ft"));
        assertEquals(0x8004280L, BplistCodec.readDictionary(info.infoDocument(false))
                .get("features"));
        assertEquals(0x8004280L, XmlPlist.readDictionary(info.serverInfoDocument())
                .get("features"));
    }

    @Test public void mediaPlaybackAddsItsBitsToEveryPlaceThatTellsTheFeatures()
            throws Exception {
        ReceiverConfig config = ReceiverConfig.builder("Salon", identity)
                .mediaPlayback(true).build();
        ReceiverInfo info = new ReceiverInfo(config);
        // Video, photo and live streams, on top of what mirroring announces.
        assertEquals(0x13L, ReceiverConfig.PLAYBACK_FEATURES);
        assertEquals(0x8004293L, config.announcedFeatures());
        assertEquals(ReceiverConfig.DEFAULT_FEATURES, config.features);
        assertEquals("0x8004293", info.airPlayTxt().get("features"));
        assertEquals("0x8004293", info.raopTxt().get("ft"));
        assertEquals(0x8004293L, BplistCodec.readDictionary(info.infoDocument(false))
                .get("features"));
        String embedded = new String((byte[]) BplistCodec.readDictionary(info.infoDocument(true))
                .get("txtAirPlay"), StandardCharsets.UTF_8);
        assertTrue(embedded, embedded.contains("features=0x8004293"));
        assertEquals(0x8004293L, XmlPlist.readDictionary(info.serverInfoDocument())
                .get("features"));
    }

    @Test public void aHostThatShowsTheTrackAsksSendersForItInEveryPlace() throws Exception {
        ReceiverConfig config = ReceiverConfig.builder("Salon", identity)
                .mediaPlayback(true).trackInfo(true).build();
        ReceiverInfo info = new ReceiverInfo(config);
        // The cover (bit 15), the progress (16) and the texts (17) of the track that plays.
        assertEquals(1L << 15 | 1L << 16 | 1L << 17, ReceiverConfig.TRACK_FEATURES);
        assertEquals(0x803C293L, config.announcedFeatures());
        assertEquals(ReceiverConfig.DEFAULT_FEATURES, config.features);
        assertEquals("0x803C293", info.airPlayTxt().get("features"));
        assertEquals("0x803C293", info.raopTxt().get("ft"));
        assertEquals("0,1,2", info.raopTxt().get("md"));
        assertEquals(0x803C293L, BplistCodec.readDictionary(info.infoDocument(false))
                .get("features"));
        assertEquals(0x803C293L, XmlPlist.readDictionary(info.serverInfoDocument())
                .get("features"));
    }

    @Test public void aHostThatShowsNoTrackAsksForNone() {
        ReceiverConfig config = ReceiverConfig.builder("Salon", identity)
                .mediaPlayback(true).build();
        assertFalse(config.trackInfo);
        assertEquals(0L, config.announcedFeatures() & ReceiverConfig.TRACK_FEATURES);
    }

    @Test public void theServerInfoDocumentAgreesWithTheAirPlayRecord() throws Exception {
        ReceiverInfo info = info(ReceiverConfig.DEFAULT_FEATURES);
        Map<String, String> txt = info.airPlayTxt();
        byte[] encoded = info.serverInfoDocument();
        assertTrue(XmlPlist.looksLikeXml(encoded));
        Map<String, Object> document = XmlPlist.readDictionary(encoded);
        assertEquals(txt.get("deviceid"), document.get("deviceid"));
        assertEquals(txt.get("model"), document.get("model"));
        assertEquals(txt.get("srcvers"), document.get("srcvers"));
        assertEquals(features(txt.get("features")), document.get("features"));
        assertEquals("1.0", document.get("protovers"));
    }

    @Test public void withoutARequiredCodeTheStatusFlagsAreWhatTheyAlwaysWere()
            throws Exception {
        ReceiverInfo info = new ReceiverInfo(ReceiverConfig.builder("Salon", identity)
                .pairingCodes(NO_SCREEN).build());
        assertEquals("0x4", info.airPlayTxt().get("flags"));
        assertEquals("0x4", info.raopTxt().get("sf"));
        assertEquals(4L, BplistCodec.readDictionary(info.infoDocument(false))
                .get("statusFlags"));
    }

    @Test public void aRequiredCodeIsToldInEveryPlaceThatTellsTheStatusFlags()
            throws Exception {
        ReceiverInfo info = new ReceiverInfo(ReceiverConfig.builder("Salon", identity)
                .pairingCodes(NO_SCREEN).requirePairingCode(true).build());
        // Bit 2 as always, and bit 9: OneTimePairingRequired.
        assertEquals("0x204", info.airPlayTxt().get("flags"));
        assertEquals("0x204", info.raopTxt().get("sf"));
        Map<String, Object> document = BplistCodec.readDictionary(info.infoDocument(true));
        assertEquals(0x204L, document.get("statusFlags"));
        assertTrue(new String((byte[]) document.get("txtAirPlay"), StandardCharsets.UTF_8)
                .contains("flags=0x204"));
        assertEquals("a code is not a password", "false", info.airPlayTxt().get("pw"));
        assertEquals("false", info.raopTxt().get("pw"));
    }

    @Test public void aCodeCannotBeRequiredWhereNoneCanBeShown() {
        assertThrows(IllegalArgumentException.class, () -> ReceiverConfig
                .builder("Salon", identity).requirePairingCode(true).build());
    }

    private static final tv.mooncast.receiver.protocol.PairingCodeListener NO_SCREEN =
            new tv.mooncast.receiver.protocol.PairingCodeListener() {
                @Override public void onCodeShown(String code) {}
                @Override public void onCodeHidden() {}
            };

    @Test public void anEntryTooLongForATxtRecordIsRefused() {
        Map<String, String> txt = new LinkedHashMap<>();
        txt.put("k", "v".repeat(253));
        assertArrayEquals(new byte[] {(byte) 255, 'k', '='},
                java.util.Arrays.copyOf(ReceiverInfo.encodeTxt(txt), 3));
        txt.put("k", "v".repeat(254));
        assertThrows(IllegalArgumentException.class, () -> ReceiverInfo.encodeTxt(txt));
    }

    private ReceiverInfo info(long features) {
        return new ReceiverInfo(ReceiverConfig.builder("Salon", identity)
                .features(features).model("AppleTV-Test").sourceVersion("123.4").build());
    }

    /** {@code 0xLOW} or {@code 0xLOW,0xHIGH}, as the records carry the feature bits. */
    private static long features(String text) {
        String[] words = text.split(",");
        long value = Long.decode(words[0]);
        return words.length == 1 ? value : value | Long.decode(words[1]) << 32;
    }

    private static String hex(byte[] bytes) {
        StringBuilder text = new StringBuilder();
        for (byte value : bytes) text.append(String.format("%02x", value));
        return text.toString();
    }
}
