package tv.mooncast.receiver.harness;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.sun.net.httpserver.HttpServer;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.Timeout;

/** What the test sender of the bench holds under addresses only it can read. */
public final class SenderOriginTest {
    @Rule public final Timeout limit = Timeout.seconds(30);

    private HttpServer web;

    @After public void stop() {
        if (web != null) web.stop(0);
    }

    private static byte[] bytes(String text) { return text.getBytes(StandardCharsets.UTF_8); }

    /**
     * The origin the bench hands over: a master of its own making, the real media playlist
     * read from the web when it is asked for, its segments left on the web or kept.
     */
    @Test public void theBenchOriginGivesARealPlaylistUnderAddressesOfItsOwn() throws Exception {
        web = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        byte[] real = bytes("#EXTM3U\n#EXT-X-TARGETDURATION:4\n#EXTINF:4.0,\nclip-000.ts\n"
                + "#EXTINF:4.0,\nclip-001.ts\n#EXT-X-ENDLIST\n");
        web.createContext("/hls/clip.m3u8", exchange -> {
            exchange.sendResponseHeaders(200, real.length);
            exchange.getResponseBody().write(real);
            exchange.close();
        });
        web.createContext("/hls/clip-001.ts", exchange -> {
            exchange.sendResponseHeaders(200, 3);
            exchange.getResponseBody().write(new byte[] {0x47, 1, 2});
            exchange.close();
        });
        web.start();
        String origin = "http://127.0.0.1:" + web.getAddress().getPort() + "/hls/";

        SenderOrigin direct = new SenderOrigin(origin + "clip.m3u8", false,
                SenderOrigin.Says.PLAYLIST);
        assertTrue(direct.address().startsWith("mlhls://localhost/"));
        assertTrue(direct.address().endsWith("/master.m3u8"));
        String base = direct.address().substring(0, direct.address().lastIndexOf('/') + 1);
        assertEquals("#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-STREAM-INF:BANDWIDTH=2000000\n"
                + "media.m3u8\n", text(direct.get(direct.address())));
        assertEquals("#EXTM3U\n#EXT-X-TARGETDURATION:4\n#EXTINF:4.0,\n" + origin
                + "clip-000.ts\n#EXTINF:4.0,\n" + origin + "clip-001.ts\n#EXT-X-ENDLIST\n",
                text(direct.get(base + "media.m3u8")));
        assertEquals(404, direct.get(base + "other.m3u8").status);
        // What it gives, it gives as the real sender that was measured: with the status 0.
        assertEquals(0, direct.get(direct.address()).status);
        assertEquals(0, direct.get(base + "media.m3u8").status);

        SenderOrigin kept = new SenderOrigin(origin + "clip.m3u8", true,
                SenderOrigin.Says.PLAYLIST);
        base = kept.address().substring(0, kept.address().lastIndexOf('/') + 1);
        assertEquals("#EXTM3U\n#EXT-X-TARGETDURATION:4\n#EXTINF:4.0,\nsegment-0.ts\n"
                + "#EXTINF:4.0,\nsegment-1.ts\n#EXT-X-ENDLIST\n",
                text(kept.get(base + "media.m3u8")));
        assertArrayEquals(new byte[] {0x47, 1, 2}, kept.get(base + "segment-1.ts").data);

        SenderOrigin locked = new SenderOrigin(origin + "clip.m3u8", false,
                SenderOrigin.Says.PROTECTED);
        base = locked.address().substring(0, locked.address().lastIndexOf('/') + 1);
        assertTrue(text(locked.get(base + "media.m3u8")).contains(
                "#EXT-X-KEY:METHOD=SAMPLE-AES,URI=\"skd://bench-key\","
                        + "KEYFORMAT=\"com.apple.streamingkeydelivery\""));
        SenderOrigin no = new SenderOrigin(origin + "clip.m3u8", false, SenderOrigin.Says.NO);
        base = no.address().substring(0, no.address().lastIndexOf('/') + 1);
        assertEquals(403, no.get(base + "media.m3u8").status);
        SenderOrigin nothing = new SenderOrigin(origin + "clip.m3u8", false,
                SenderOrigin.Says.NOTHING);
        base = nothing.address().substring(0, nothing.address().lastIndexOf('/') + 1);
        assertNull(nothing.get(base + "media.m3u8"));

        // What tries the bounds of a receiver: a playlist as large as a request, and one
        // of the largest size the app reads, which is still the real one.
        SenderOrigin huge = new SenderOrigin(origin + "clip.m3u8", false,
                SenderOrigin.Says.HUGE);
        base = huge.address().substring(0, huge.address().lastIndexOf('/') + 1);
        byte[] given = huge.get(base + "media.m3u8").data;
        assertEquals(31 * 1024 * 1024, given.length);
        assertEquals("#EXTM3U\na\na\n", new String(given, 0, 12, StandardCharsets.UTF_8));
        SenderOrigin full = new SenderOrigin(origin + "clip.m3u8", false,
                SenderOrigin.Says.FULL);
        base = full.address().substring(0, full.address().lastIndexOf('/') + 1);
        String padded = text(full.get(base + "media.m3u8"));
        assertEquals(4 * 1024 * 1024, padded.length());
        assertTrue(padded.startsWith("#EXTM3U\n#"));
        assertEquals("#EXTM3U\n#EXT-X-TARGETDURATION:4\n#EXTINF:4.0,\n" + origin
                + "clip-000.ts\n#EXTINF:4.0,\n" + origin + "clip-001.ts\n#EXT-X-ENDLIST\n",
                padded.replaceAll("(?m)^#+\n", ""));
    }

    /**
     * In a YouTube handoff the playlist is
     * given, with the status 0; each piece it names is under an address only the sender
     * reads, and is answered 302 with the address of the web where it is, and no bytes.
     */
    @Test public void theOriginMaySayWhereItsSegmentsAreAsTheMeasuredSenderDoes()
            throws Exception {
        web = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        byte[] real = bytes("#EXTM3U\n#EXTINF:4.0,\nclip-000.ts\n#EXTINF:4.0,\nclip-001.ts\n"
                + "#EXT-X-ENDLIST\n");
        java.util.List<String> fetched = new java.util.ArrayList<>();
        web.createContext("/", exchange -> {
            synchronized (fetched) {
                fetched.add(exchange.getRequestURI().getPath());
            }
            exchange.sendResponseHeaders(200, real.length);
            exchange.getResponseBody().write(real);
            exchange.close();
        });
        web.start();
        String origin = "http://127.0.0.1:" + web.getAddress().getPort() + "/hls/";

        SenderOrigin sent = new SenderOrigin(origin + "clip.m3u8",
                SenderOrigin.Pieces.ELSEWHERE, SenderOrigin.Says.PLAYLIST);
        String base = sent.address().substring(0, sent.address().lastIndexOf('/') + 1);
        PlaybackSender.Resource media = sent.get(base + "media.m3u8");
        assertEquals(0, media.status);
        assertEquals("#EXTM3U\n#EXTINF:4.0,\nsegment-0.ts\n#EXTINF:4.0,\nsegment-1.ts\n"
                + "#EXT-X-ENDLIST\n", text(media));
        PlaybackSender.Resource piece = sent.get(base + "segment-1.ts");
        assertEquals(302, piece.status);
        assertEquals(0, piece.data.length);
        assertEquals(origin + "clip-001.ts", piece.location);
        assertTrue(piece.saysElsewhere());
        // The sender fetched its playlist, and no segment: that is left to the player.
        assertEquals(java.util.List.of("/hls/clip.m3u8"), fetched);

        // A trial: the playlist itself said to be on the web, which fetches nothing here.
        SenderOrigin moved = new SenderOrigin(origin + "clip.m3u8",
                SenderOrigin.Pieces.ON_THE_WEB, SenderOrigin.Says.ELSEWHERE);
        base = moved.address().substring(0, moved.address().lastIndexOf('/') + 1);
        PlaybackSender.Resource list = moved.get(base + "media.m3u8");
        assertEquals(302, list.status);
        assertEquals(origin + "clip.m3u8", list.location);
        assertEquals(java.util.List.of("/hls/clip.m3u8"), fetched);
        assertEquals(0, moved.get(moved.address()).status);

        // What is given is not elsewhere, and what is refused is not either.
        assertFalse(media.saysElsewhere());
        assertNull(media.location);
        assertFalse(sent.get(base + "other.m3u8").saysElsewhere());
    }

    /**
     * A real master is handed over as it is, each playlist it names under a name of the
     * sender: the variant, and the sound that has a playlist of its own. In a media
     * playlist the header of the segments and their key are named like the segments: by
     * their web addresses, or kept by the sender with them.
     */
    @Test public void aRealMasterIsGivenWithEveryPlaylistItNamesUnderANameOfTheSender()
            throws Exception {
        web = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        serve("/hls/master.m3u8", "#EXTM3U\n"
                + "#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID=\"snd\",NAME=\"en\",URI=\"sound.m3u8\"\n"
                + "#EXT-X-STREAM-INF:BANDWIDTH=2000000,CODECS=\"avc1.4d401f,mp4a.40.2\","
                + "AUDIO=\"snd\"\nvideo/index.m3u8\n");
        serve("/hls/video/index.m3u8", "#EXTM3U\n#EXT-X-TARGETDURATION:2\n"
                + "#EXT-X-MAP:URI=\"init.mp4\"\n"
                + "#EXT-X-KEY:METHOD=AES-128,URI=\"../key.bin\",IV=0x01\n"
                + "#EXTINF:2.0,\nseg-0.m4s\n#EXT-X-ENDLIST\n");
        serve("/hls/sound.m3u8", "#EXTM3U\n#EXT-X-TARGETDURATION:2\n#EXTINF:2.0,\n"
                + "sound-0.aac\n#EXT-X-ENDLIST\n");
        serve("/hls/key.bin", "0123456789abcdef");
        web.start();
        String origin = "http://127.0.0.1:" + web.getAddress().getPort() + "/hls/";

        SenderOrigin direct = new SenderOrigin(origin + "master.m3u8", false,
                SenderOrigin.Says.PLAYLIST);
        String base = direct.address().substring(0, direct.address().lastIndexOf('/') + 1);
        assertEquals("#EXTM3U\n"
                + "#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID=\"snd\",NAME=\"en\",URI=\"playlist-0.m3u8\"\n"
                + "#EXT-X-STREAM-INF:BANDWIDTH=2000000,CODECS=\"avc1.4d401f,mp4a.40.2\","
                + "AUDIO=\"snd\"\nplaylist-1.m3u8\n", text(direct.get(direct.address())));
        assertEquals("#EXTM3U\n#EXT-X-TARGETDURATION:2\n#EXTINF:2.0,\n" + origin
                + "sound-0.aac\n#EXT-X-ENDLIST\n", text(direct.get(base + "playlist-0.m3u8")));
        assertEquals("#EXTM3U\n#EXT-X-TARGETDURATION:2\n"
                + "#EXT-X-MAP:URI=\"" + origin + "video/init.mp4\"\n"
                + "#EXT-X-KEY:METHOD=AES-128,URI=\"" + origin + "key.bin\",IV=0x01\n"
                + "#EXTINF:2.0,\n" + origin + "video/seg-0.m4s\n#EXT-X-ENDLIST\n",
                text(direct.get(base + "playlist-1.m3u8")));
        assertEquals(404, direct.get(base + "playlist-2.m3u8").status);
        assertEquals(404, direct.get(base + "media.m3u8").status);

        SenderOrigin kept = new SenderOrigin(origin + "master.m3u8", true,
                SenderOrigin.Says.PLAYLIST);
        base = kept.address().substring(0, kept.address().lastIndexOf('/') + 1);
        kept.get(kept.address());
        assertEquals("#EXTM3U\n#EXT-X-TARGETDURATION:2\n"
                + "#EXT-X-MAP:URI=\"segment-0.mp4\"\n"
                + "#EXT-X-KEY:METHOD=AES-128,URI=\"segment-1.bin\",IV=0x01\n"
                + "#EXTINF:2.0,\nsegment-2.m4s\n#EXT-X-ENDLIST\n",
                text(kept.get(base + "playlist-1.m3u8")));
        // Asked again, as a player asks for the playlist of a stream: the same names.
        assertTrue(text(kept.get(base + "playlist-1.m3u8")).contains("segment-2.m4s"));
        assertEquals("0123456789abcdef", text(kept.get(base + "segment-1.bin")));
        // Given as the measured sender gives a resource: a status of 0 and no header.
        assertEquals(PlaybackSender.Resource.GIVEN, kept.get(base + "segment-1.bin").status);
        assertEquals(404, kept.get(base + "segment-9.ts").status);
    }

    private void serve(String path, String body) {
        byte[] bytes = bytes(body);
        web.createContext(path, exchange -> {
            exchange.sendResponseHeaders(200, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
    }

    @Test public void aPlaylistIsPaddedToTheByteWhateverItsSize() {
        for (int size : new int[] {40, 41, 42, 43}) {
            String given = new String(SenderOrigin.padded(bytes("#EXTM3U\n#EXTINF:4,\na.ts\n"),
                    size), StandardCharsets.UTF_8);
            assertEquals(size, given.length());
            assertEquals("#EXTM3U\n#EXTINF:4,\na.ts\n", given.replaceAll("(?m)^#+\n", ""));
        }
        // No room for a line: as it is.
        assertEquals(24, SenderOrigin.padded(bytes("#EXTM3U\n#EXTINF:4,\na.ts\n"), 25).length);
    }

    private static String text(PlaybackSender.Resource resource) {
        return new String(resource.data, StandardCharsets.UTF_8);
    }
}
