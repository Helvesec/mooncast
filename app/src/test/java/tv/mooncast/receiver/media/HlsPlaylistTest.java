package tv.mooncast.receiver.media;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

/** What the relay of a video read through its sender makes of a playlist. */
public class HlsPlaylistTest {
    private static final String BASE = "mlhls://localhost/a1/master.m3u8?token=t";

    /** Names each resource by its rank, as the relay does, and notes what it was asked. */
    private static final class Ranks implements HlsPlaylist.Names {
        final List<String> asked = new ArrayList<>();

        @Override public String local(String address, HlsPlaylist.Kind kind) {
            asked.add(kind + " " + address);
            return asked.size() + (kind == HlsPlaylist.Kind.PLAYLIST ? ".m3u8" : ".bin");
        }
    }

    @Test public void aMasterPlaylistSendsThePlayerToTheRelayForEveryPlaylistItNames()
            throws Exception {
        Ranks names = new Ranks();
        String given = HlsPlaylist.rewrite("#EXTM3U\n"
                + "#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID=\"a\",NAME=\"fr\",URI=\"audio/fr.m3u8\"\n"
                + "#EXT-X-MEDIA:TYPE=CLOSED-CAPTIONS,GROUP-ID=\"c\",NAME=\"cc\"\n"
                + "#EXT-X-STREAM-INF:BANDWIDTH=800000,AUDIO=\"a\"\n"
                + "low/media.m3u8\n"
                + "#EXT-X-STREAM-INF:BANDWIDTH=2000000,AUDIO=\"a\"\n"
                + "https://cdn.example/high/media.m3u8?sig=a|b\n"
                + "#EXT-X-I-FRAME-STREAM-INF:BANDWIDTH=90000,URI=\"/iframes.m3u8\"\n", BASE, names);
        assertEquals("#EXTM3U\n"
                + "#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID=\"a\",NAME=\"fr\",URI=\"1.m3u8\"\n"
                + "#EXT-X-MEDIA:TYPE=CLOSED-CAPTIONS,GROUP-ID=\"c\",NAME=\"cc\"\n"
                + "#EXT-X-STREAM-INF:BANDWIDTH=800000,AUDIO=\"a\"\n"
                + "2.m3u8\n"
                + "#EXT-X-STREAM-INF:BANDWIDTH=2000000,AUDIO=\"a\"\n"
                + "3.m3u8\n"
                + "#EXT-X-I-FRAME-STREAM-INF:BANDWIDTH=90000,URI=\"4.m3u8\"\n", given);
        // A playlist of the web is read by the relay as well: it may name in its turn
        // what only the sender reads.
        assertEquals(List.of("PLAYLIST mlhls://localhost/a1/audio/fr.m3u8",
                "PLAYLIST mlhls://localhost/a1/low/media.m3u8",
                "PLAYLIST https://cdn.example/high/media.m3u8?sig=a|b",
                "PLAYLIST mlhls://localhost/iframes.m3u8"), names.asked);
    }

    @Test public void thePiecesOfTheWebAreLeftToThePlayerAndTheOthersComeThroughTheRelay()
            throws Exception {
        Ranks names = new Ranks();
        String given = HlsPlaylist.rewrite("#EXTM3U\r\n#EXT-X-TARGETDURATION:4\r\n"
                + "#EXT-X-MAP:URI=\"init.mp4\",BYTERANGE=\"720@0\"\r\n"
                + "#EXT-X-KEY:METHOD=AES-128,URI=\"https://keys.example/k1\",IV=0x01\r\n"
                + "#EXTINF:4.0,\r\n"
                + "https://cdn.example/v/s0.ts?sig=a|b\r\n"
                + "#EXTINF:4.0,\r\n"
                + "../v/s1.ts\r\n"
                + "#EXTINF:4.0,\r\n"
                + "http://127.0.0.1:8080/s2.ts\r\n"
                + "#EXTINF:4.0,\r\n"
                + "file:///data/local/s3.ts\r\n"
                + "# a comment\r\n\r\n#EXT-X-ENDLIST\r\n",
                "https://cdn.example/list/media.m3u8", names);
        // The names of the web are written whole, where the playlist had them relative
        // to an address the player is never given; an address of this device itself, and
        // one of no machine, are never for the player to open.
        assertEquals("#EXTM3U\n#EXT-X-TARGETDURATION:4\n"
                + "#EXT-X-MAP:URI=\"https://cdn.example/list/init.mp4\",BYTERANGE=\"720@0\"\n"
                + "#EXT-X-KEY:METHOD=AES-128,URI=\"https://keys.example/k1\",IV=0x01\n"
                + "#EXTINF:4.0,\n"
                + "https://cdn.example/v/s0.ts?sig=a|b\n"
                + "#EXTINF:4.0,\n"
                + "https://cdn.example/v/s1.ts\n"
                + "#EXTINF:4.0,\n"
                + "1.bin\n"
                + "#EXTINF:4.0,\n"
                + "2.bin\n"
                + "# a comment\n\n#EXT-X-ENDLIST\n", given);
        assertEquals(List.of("PART http://127.0.0.1:8080/s2.ts", "PART file:///data/local/s3.ts"),
                names.asked);

        // Under an address of its sender every piece is the sender's, unless it says
        // otherwise.
        names.asked.clear();
        assertEquals("#EXTM3U\n#EXT-X-MAP:URI=\"1.bin\"\n#EXTINF:4,\n2.bin\n#EXTINF:4,\n"
                + "http://192.168.7.20/s1.ts",
                HlsPlaylist.rewrite("#EXTM3U\n#EXT-X-MAP:URI=\"init.mp4\"\n#EXTINF:4,\ns0.ts\n"
                        + "#EXTINF:4,\nhttp://192.168.7.20/s1.ts", BASE, names));
        assertEquals(List.of("PART mlhls://localhost/a1/init.mp4",
                "PART mlhls://localhost/a1/s0.ts"), names.asked);
    }

    @Test public void aKeyOfProtectedContentIsToldFromThePlainEncryptionOfAStream() {
        assertNull(HlsPlaylist.protection("#EXT-X-KEY:METHOD=NONE"));
        assertNull(HlsPlaylist.protection("#EXT-X-KEY:METHOD=AES-128,URI=\"https://k.example/1\""));
        assertNull(HlsPlaylist.protection(
                "#EXT-X-KEY:METHOD=AES-128,URI=\"k,1\",KEYFORMAT=\"identity\",IV=0x1"));
        assertEquals("METHOD=SAMPLE-AES, KEYFORMAT=com.apple.streamingkeydelivery",
                HlsPlaylist.protection("#EXT-X-KEY:METHOD=SAMPLE-AES,URI=\"skd://key-1\","
                        + "KEYFORMAT=\"com.apple.streamingkeydelivery\",KEYFORMATVERSIONS=\"1\""));
        assertEquals("METHOD=SAMPLE-AES", HlsPlaylist.protection(
                "#EXT-X-KEY:METHOD=SAMPLE-AES,URI=\"https://k.example/1\""));
        assertEquals("METHOD=SAMPLE-AES-CTR, KEYFORMAT=urn:uuid:edef8ba9-79d6-4ace-a3c8-27dcd51d21ed",
                HlsPlaylist.protection("#EXT-X-SESSION-KEY:METHOD=SAMPLE-AES-CTR,"
                        + "KEYFORMAT=\"urn:uuid:edef8ba9-79d6-4ace-a3c8-27dcd51d21ed\","
                        + "URI=\"data:text/plain;base64,AAAA\""));
        assertEquals("METHOD=AES-128", HlsPlaylist.protection(
                "#EXT-X-KEY:METHOD=AES-128,URI=\"SKD://key-1\""));
        assertEquals("METHOD=AES-128, KEYFORMAT=unknown", HlsPlaylist.protection(
                "#EXT-X-KEY:METHOD=AES-128,URI=\"https://k.example/1\",KEYFORMAT=\"com.example.drm\""));

        // Nothing of a playlist that names one is given to the player, whichever line it is on.
        Ranks names = new Ranks();
        HlsPlaylist.ProtectedException locked = assertThrows(
                HlsPlaylist.ProtectedException.class, () -> HlsPlaylist.rewrite("#EXTM3U\n"
                        + "#EXT-X-KEY:METHOD=SAMPLE-AES,URI=\"skd://key-1\","
                        + "KEYFORMAT=\"com.apple.streamingkeydelivery\"\n#EXTINF:4,\ns0.ts\n",
                        BASE, names));
        assertEquals("METHOD=SAMPLE-AES, KEYFORMAT=com.apple.streamingkeydelivery",
                locked.getMessage());
        assertThrows(HlsPlaylist.ProtectedException.class, () -> HlsPlaylist.rewrite("#EXTM3U\n"
                + "#EXT-X-SESSION-KEY:METHOD=SAMPLE-AES,URI=\"skd://key-1\"\n"
                + "#EXT-X-STREAM-INF:BANDWIDTH=1\nmedia.m3u8\n", BASE, names));
        // The key itself was never named for anyone to ask.
        for (String asked : names.asked) assertFalse(asked, asked.contains("skd"));
    }

    @Test public void aKeyLineThatIsNotWrittenAsOneIsHeldForAKeyOfProtectedContent() {
        // Read before this as no key of protected content, each of them, and the address
        // of the key named to the relay as a piece its sender may be asked for: a line
        // without METHOD, or with a harmless METHOD first and another after it.
        String key = "URI=\"mlhls://localhost/a1/key\"";
        String[] lines = {
            "#EXT-X-KEY:KEYFORMAT=\"com.apple.streamingkeydelivery\"," + key,
            "#EXT-X-KEY:" + key,
            "#EXT-X-KEY:",
            "#EXT-X-KEY:method=SAMPLE-AES," + key,
            "#EXT-X-KEY:X=\"a\",METHOD=NONE,METHOD=SAMPLE-AES," + key,
            "#EXT-X-KEY:METHOD=AES-128," + key + ",METHOD=SAMPLE-AES",
            "#EXT-X-SESSION-KEY:METHOD=AES-128,KEYFORMAT=\"identity\","
                    + "KEYFORMAT=\"com.example.drm\"," + key,
            "#EXT-X-KEY:METHOD=AES-128," + key + ",URI=\"skd://key-1\"",
            // No encryption, said with what only a key of protected content has.
            "#EXT-X-KEY:METHOD=NONE,KEYFORMAT=\"com.apple.streamingkeydelivery\"," + key,
            "#EXT-X-KEY:METHOD=NONE,URI=\"skd://key-1\"",
            // Lines that two readers may read in two ways.
            "#EXT-X-KEY:METHOD=NONE,X=\"a,METHOD=SAMPLE-AES," + key.replace("\"", ""),
            "#EXT-X-KEY:METHOD=NONE,X=\"a\"b,METHOD=SAMPLE-AES\"," + key,
            "#EXT-X-KEY:METHOD=NONE,X=a\"b,METHOD=SAMPLE-AES\"," + key,
            "#EXT-X-KEY:METHOD=AES-128,X=a\",Y=\"b,KEYFORMAT=com.example.drm\"," + key,
            "#EXT-X-KEY:METHOD=NONE,SAMPLE-AES," + key,
            "#EXT-X-KEY:METHOD=NONE,=SAMPLE-AES," + key,
            "#EXT-X-KEY:METHOD= AES-128," + key,
        };
        for (String line : lines) {
            assertNotNull(line, HlsPlaylist.protection(line));
            Ranks names = new Ranks();
            assertThrows(line, HlsPlaylist.ProtectedException.class,
                    () -> HlsPlaylist.rewrite("#EXTM3U\n" + line + "\n#EXTINF:4,\ns0.ts\n",
                            BASE, names));
            assertEquals(line, List.of(), names.asked);
            assertEquals(line, List.of(), HlsPlaylist.named("#EXTM3U\n" + line
                    + "\n#EXTINF:4,\ns0.ts\n", BASE));
        }
        assertEquals("no METHOD, KEYFORMAT=com.apple.streamingkeydelivery",
                HlsPlaylist.protection(lines[0]));
        assertEquals("no METHOD", HlsPlaylist.protection(lines[1]));
        assertEquals("METHOD written more than once", HlsPlaylist.protection(lines[4]));
        assertEquals("KEYFORMAT written more than once", HlsPlaylist.protection(lines[6]));
        assertEquals("URI written more than once", HlsPlaylist.protection(lines[7]));
        assertEquals("METHOD=NONE, KEYFORMAT=com.apple.streamingkeydelivery",
                HlsPlaylist.protection(lines[8]));
        assertEquals("a key line that cannot be read", HlsPlaylist.protection(lines[10]));

        // What a playlist writes for no encryption, or for the plain one, is still read so.
        for (String line : new String[] {"#EXT-X-KEY:METHOD=NONE", "#EXT-X-KEY:METHOD=NONE,",
            "#EXT-X-KEY:METHOD=AES-128," + key + ",IV=0x00000000000000000000000000000001",
            "#EXT-X-KEY:IV=0x1,KEYFORMATVERSIONS=\"1\",KEYFORMAT=\"identity\"," + key
                    + ",METHOD=AES-128",
            "#EXT-X-SESSION-KEY:METHOD=AES-128,URI=\"https://k.example/a,b=c\""}) {
            assertNull(line, HlsPlaylist.protection(line));
        }
    }

    @Test public void aNameIsResolvedInTheTextOfTheAddressItIsReadAt() {
        assertEquals("mlhls://localhost/a1/media.m3u8", HlsPlaylist.resolve(BASE, "media.m3u8"));
        assertEquals("mlhls://localhost/a1/v/s.ts?x=1|2",
                HlsPlaylist.resolve(BASE, "v/s.ts?x=1|2"));
        assertEquals("mlhls://localhost/s.ts", HlsPlaylist.resolve(BASE, "/s.ts"));
        assertEquals("mlhls://localhost/s.ts", HlsPlaylist.resolve(BASE, "../../../s.ts"));
        assertEquals("mlhls://localhost/a1/s.ts", HlsPlaylist.resolve(BASE, "./b/../s.ts"));
        assertEquals("mlhls://other/s.ts", HlsPlaylist.resolve(BASE, "//other/s.ts"));
        assertEquals("mlhls://localhost/a1/master.m3u8?next", HlsPlaylist.resolve(BASE, "?next"));
        assertEquals("https://cdn.example/s.ts", HlsPlaylist.resolve(BASE,
                "https://cdn.example/s.ts"));
        assertEquals("skd://key", HlsPlaylist.resolve(BASE, "skd://key"));
        assertEquals("http://host/s.ts", HlsPlaylist.resolve("http://host", "s.ts"));
        assertEquals("http://host/d/", HlsPlaylist.resolve("http://host/d/list.m3u8?q#f", "."));
    }

    @Test public void aPlaylistIsToldByItsFirstLine() {
        assertTrue(HlsPlaylist.looksLikeOne("#EXTM3U\n".getBytes(StandardCharsets.UTF_8)));
        assertTrue(HlsPlaylist.looksLikeOne("﻿\r\n #EXTM3U".getBytes(StandardCharsets.UTF_8)));
        assertFalse(HlsPlaylist.looksLikeOne("#EXTM3".getBytes(StandardCharsets.UTF_8)));
        assertFalse(HlsPlaylist.looksLikeOne(new byte[] {0x47, 0x40, 0x00}));
        assertFalse(HlsPlaylist.looksLikeOne(new byte[0]));
    }
}
