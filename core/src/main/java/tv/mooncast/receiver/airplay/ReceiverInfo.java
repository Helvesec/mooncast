package tv.mooncast.receiver.airplay;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import tv.mooncast.receiver.protocol.BplistCodec;
import tv.mooncast.receiver.protocol.BplistException;
import tv.mooncast.receiver.protocol.XmlPlist;

/**
 * What the receiver says about itself: the two DNS-SD records a sender browses for, and the
 * {@code GET /info} document it fetches before connecting, or {@code GET /server-info} when
 * it comes to send a media address. They must all agree, so they are all derived here from
 * one {@link ReceiverConfig}.
 */
public final class ReceiverInfo {
    public static final String AIRPLAY_SERVICE_TYPE = "_airplay._tcp";
    public static final String RAOP_SERVICE_TYPE = "_raop._tcp";

    private final ReceiverConfig config;

    public ReceiverInfo(ReceiverConfig config) {
        this.config = config;
    }

    /** DNS-SD instance name of the AirPlay service. */
    public String airPlayInstanceName() { return config.name; }

    /** DNS-SD instance name of the audio service: the device identifier, an at sign, the name. */
    public String raopInstanceName() {
        return config.identity.deviceId().replace(":", "") + '@' + config.name;
    }

    public Map<String, String> airPlayTxt() {
        Map<String, String> txt = new LinkedHashMap<>();
        txt.put("deviceid", config.identity.deviceId());
        txt.put("features", featuresText());
        txt.put("model", config.model);
        txt.put("srcvers", config.sourceVersion);
        txt.put("flags", statusFlagsText());
        txt.put("pw", "false");
        txt.put("pi", config.identity.pairingId());
        txt.put("pk", config.identity.publicKeyHex());
        return txt;
    }

    public Map<String, String> raopTxt() {
        Map<String, String> txt = new LinkedHashMap<>();
        txt.put("txtvers", "1");
        txt.put("vn", "65537");
        txt.put("ch", "2");
        txt.put("cn", "0,1,2,3");
        txt.put("et", "0,3,5");
        txt.put("da", "true");
        txt.put("md", "0,1,2");
        txt.put("pw", "false");
        txt.put("sr", "44100");
        txt.put("ss", "16");
        txt.put("sv", "false");
        txt.put("tp", "UDP");
        txt.put("vs", config.sourceVersion);
        txt.put("am", config.model);
        txt.put("sf", statusFlagsText());
        txt.put("ft", featuresText());
        txt.put("pi", config.identity.pairingId());
        txt.put("pk", config.identity.publicKeyHex());
        return txt;
    }

    /** The {@code GET /info} body. {@code withTxtRecord} adds the AirPlay TXT record a sender may ask for. */
    public byte[] infoDocument(boolean withTxtRecord) throws BplistException {
        Map<String, Object> info = new LinkedHashMap<>();
        info.put("deviceID", config.identity.deviceId());
        info.put("macAddress", config.identity.deviceId());
        info.put("features", config.announcedFeatures());
        info.put("model", config.model);
        info.put("name", config.name);
        info.put("sourceVersion", config.sourceVersion);
        info.put("statusFlags", config.statusFlags());
        info.put("pi", config.identity.pairingId());
        info.put("pk", config.identity.publicKey());
        info.put("vv", 2L);
        info.put("keepAliveLowPower", Boolean.TRUE);
        info.put("keepAliveSendStatsAsBody", Boolean.TRUE);
        info.put("supportedFormats", supportedFormats());
        info.put("audioFormats", audioFormats());
        info.put("audioLatencies", audioLatencies());
        info.put("displays", displays());
        if (withTxtRecord) info.put("txtAirPlay", encodeTxt(airPlayTxt()));
        return BplistCodec.write(info);
    }

    /**
     * The {@code GET /server-info} body: the short XML description a sender of media
     * requests fetches, where a mirroring sender fetches {@code /info}.
     */
    public byte[] serverInfoDocument() throws BplistException {
        Map<String, Object> info = new LinkedHashMap<>();
        info.put("deviceid", config.identity.deviceId());
        info.put("features", config.announcedFeatures());
        info.put("model", config.model);
        info.put("protovers", "1.0");
        info.put("srcvers", config.sourceVersion);
        return XmlPlist.write(info);
    }

    private String statusFlagsText() {
        return "0x" + Long.toHexString(config.statusFlags()).toUpperCase(Locale.ROOT);
    }

    private String featuresText() {
        long low = config.announcedFeatures() & 0xffffffffL;
        long high = config.announcedFeatures() >>> 32;
        String text = "0x" + Long.toHexString(low).toUpperCase(Locale.ROOT);
        return high == 0 ? text : text + ",0x" + Long.toHexString(high).toUpperCase(Locale.ROOT);
    }

    /**
     * The formats accepted for each kind of stream. A Mac builds its sound output for the
     * receiver from this list: without it the output cannot be created, the session never
     * finishes activating its audio, and the Mac ends it after about a minute.
     */
    private static Map<String, Object> supportedFormats() {
        Map<String, Object> formats = new LinkedHashMap<>();
        formats.put("audioStream", AudioFormats.STREAMED);
        formats.put("screenStream", AudioFormats.STREAMED);
        return formats;
    }

    private static List<Object> audioFormats() {
        List<Object> formats = new ArrayList<>();
        for (long type : new long[] {100, 101}) {
            Map<String, Object> format = new LinkedHashMap<>();
            format.put("type", type);
            format.put("audioInputFormats", AudioFormats.DECODED);
            format.put("audioOutputFormats", AudioFormats.DECODED);
            formats.add(format);
        }
        return formats;
    }

    private static List<Object> audioLatencies() {
        List<Object> latencies = new ArrayList<>();
        for (long type : new long[] {100, 101}) {
            Map<String, Object> latency = new LinkedHashMap<>();
            latency.put("type", type);
            latency.put("audioType", "default");
            latency.put("inputLatencyMicros", 0L);
            latency.put("outputLatencyMicros", 0L);
            latencies.add(latency);
        }
        return latencies;
    }

    private List<Object> displays() {
        Map<String, Object> display = new LinkedHashMap<>();
        display.put("uuid", UUID.nameUUIDFromBytes(("MoonCast display " + config.identity.deviceId())
                .getBytes(StandardCharsets.UTF_8)).toString());
        display.put("width", (long) config.displayWidth);
        display.put("height", (long) config.displayHeight);
        display.put("widthPixels", (long) config.displayWidth);
        display.put("heightPixels", (long) config.displayHeight);
        display.put("widthPhysical", Boolean.FALSE);
        display.put("heightPhysical", Boolean.FALSE);
        display.put("refreshRate", 1.0 / config.displayRefreshRate);
        display.put("maxFPS", (long) config.displayMaxFps);
        display.put("overscanned", Boolean.FALSE);
        display.put("rotation", Boolean.FALSE);
        display.put("features", 14L);
        List<Object> displays = new ArrayList<>();
        displays.add(display);
        return displays;
    }

    /** DNS TXT wire form: each entry is one length byte followed by {@code key=value}. */
    static byte[] encodeTxt(Map<String, String> txt) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (Map.Entry<String, String> entry : txt.entrySet()) {
            byte[] item = (entry.getKey() + '=' + entry.getValue())
                    .getBytes(StandardCharsets.UTF_8);
            if (item.length > 255) throw new IllegalArgumentException("TXT entry too long");
            out.write(item.length);
            out.write(item, 0, item.length);
        }
        return out.toByteArray();
    }
}
