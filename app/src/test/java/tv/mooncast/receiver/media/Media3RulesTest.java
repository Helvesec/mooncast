package tv.mooncast.receiver.media;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import org.junit.Test;

/** The small rules beside the media3 player: what an address is, what is protected, what an error says. */
public class Media3RulesTest {
    @Test public void anAddressIsAPlaylistByTheNameAtTheEndOfItsPath() {
        assertEquals(LinkKind.PLAYLIST, LinkKind.of("http://192.0.2.1/hls/clip.m3u8"));
        assertEquals(LinkKind.PLAYLIST, LinkKind.of("https://example.org/a/MASTER.M3U8?token=abc"));
        assertEquals(LinkKind.PLAYLIST, LinkKind.of("http://127.0.0.1:40000/t0k3n/0.m3u8#t=4"));
        assertEquals(LinkKind.PLAYLIST, LinkKind.of("http://192.0.2.1/radio.m3u"));
        assertEquals(LinkKind.FILE, LinkKind.of("http://192.0.2.1/clip.mp4"));
        assertEquals(LinkKind.FILE, LinkKind.of("http://192.0.2.1/tone.mp3"));
        // What the query holds says nothing of what the address is.
        assertEquals(LinkKind.FILE, LinkKind.of("http://192.0.2.1/watch?list=a.m3u8"));
        // An address that says nothing is read as a file first.
        assertEquals(LinkKind.FILE, LinkKind.of("https://example.org/api/manifest/hls_variant"));
    }

    @Test public void aPlaylistInClearOrPlainlyEncryptedIsNotProtected() {
        assertNull(PlaylistGuard.protection("#EXTM3U\n#EXT-X-TARGETDURATION:4\n"
                + "#EXTINF:4.0,\nseg0.ts\n#EXT-X-ENDLIST\n"));
        assertNull(PlaylistGuard.protection("#EXTM3U\r\n#EXT-X-KEY:METHOD=NONE\r\n"
                + "#EXTINF:4.0,\r\nseg0.ts\r\n"));
        assertNull(PlaylistGuard.protection("#EXTM3U\n"
                + "#EXT-X-KEY:METHOD=AES-128,URI=\"key.bin\",IV=0x00000000000000000000000000000001\n"
                + "#EXTINF:4.0,\nseg0.ts\n"));
    }

    /** What an iPhone's applications name for a film that is sold or rented. */
    @Test public void aPlaylistThatNamesAKeyOfProtectedContentIsProtected() {
        String sampleAes = PlaylistGuard.protection("#EXTM3U\n#EXT-X-TARGETDURATION:4\n"
                + "#EXT-X-KEY:METHOD=SAMPLE-AES,URI=\"skd://key-1\","
                + "KEYFORMAT=\"com.apple.streamingkeydelivery\",KEYFORMATVERSIONS=\"1\"\n"
                + "#EXTINF:4.0,\nseg0.ts\n");
        assertNotNull(sampleAes);
        assertTrue(sampleAes, sampleAes.contains("SAMPLE-AES"));
        assertTrue(sampleAes, sampleAes.contains("com.apple.streamingkeydelivery"));

        // In the list of the qualities as well, and after a carriage return.
        assertNotNull(PlaylistGuard.protection("#EXTM3U\r\n"
                + "#EXT-X-SESSION-KEY:METHOD=SAMPLE-AES-CTR,URI=\"data:text/plain;base64,AAAA\","
                + "KEYFORMAT=\"urn:uuid:edef8ba9-79d6-4ace-a3c8-27dcd51d21ed\"\r\n"
                + "#EXT-X-STREAM-INF:BANDWIDTH=800000\r\nlow.m3u8\r\n"));
        // SAMPLE-AES with a key given as it is: still not the plain encryption of a stream.
        assertNotNull(PlaylistGuard.protection("#EXTM3U\n"
                + "#EXT-X-KEY:METHOD=SAMPLE-AES,URI=\"key.bin\"\n#EXTINF:4.0,\nseg0.ts\n"));
        // The first key line that protects decides, wherever it is.
        assertNotNull(PlaylistGuard.protection("#EXTM3U\n#EXT-X-KEY:METHOD=NONE\n"
                + "#EXTINF:4.0,\nseg0.ts\n   #EXT-X-KEY:METHOD=SAMPLE-AES,URI=\"skd://k\"\n"
                + "#EXTINF:4.0,\nseg1.ts"));
    }

    @Test public void anErrorSaysItsNumberItsNameAndTheTypesOfTheCauses() {
        assertEquals("media3 error 4001 (ERROR_CODE_DECODER_INIT_FAILED)",
                PlayerWords.error(4001, "ERROR_CODE_DECODER_INIT_FAILED", null));
        assertEquals("media3 error 2004 (ERROR_CODE_IO_BAD_HTTP_STATUS): IOException",
                PlayerWords.error(2004, "ERROR_CODE_IO_BAD_HTTP_STATUS",
                        new IOException("Response code: 404")));
        Throwable chain = new IOException("Unable to connect",
                new IllegalStateException("in between",
                        new java.net.ConnectException("Failed to connect to /192.0.2.1:8642")));
        assertEquals("media3 error 2001 (ERROR_CODE_IO_NETWORK_CONNECTION_FAILED): "
                + "IOException, from ConnectException",
                PlayerWords.error(2001, "ERROR_CODE_IO_NETWORK_CONNECTION_FAILED", chain));
        // No message, and a message that would fill the log.
        assertEquals("media3 error 1000 (ERROR_CODE_UNSPECIFIED): RuntimeException",
                PlayerWords.error(1000, "ERROR_CODE_UNSPECIFIED", new RuntimeException()));
        String wordy = PlayerWords.error(1000, "ERROR_CODE_UNSPECIFIED",
                new RuntimeException("x".repeat(5000)));
        assertTrue(wordy.length() + " characters", wordy.length() < 400);
    }
}
