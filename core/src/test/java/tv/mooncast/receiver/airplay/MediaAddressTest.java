package tv.mooncast.receiver.airplay;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import org.junit.Test;

public final class MediaAddressTest {
    @Test public void onlyHttpAndHttpsPass() {
        assertNull(MediaAddress.refusal("http://media.example/film.mp4"));
        assertNull(MediaAddress.refusal("https://media.example:8443/live/master.m3u8"));
        assertNull(MediaAddress.refusal("HtTpS://media.example/film.mp4"));
        assertEquals("scheme \"file\"", MediaAddress.refusal("file:///sdcard/film.mp4"));
        assertEquals("scheme \"content\"", MediaAddress.refusal("content://media/external/1"));
        assertEquals("scheme \"rtsp\"", MediaAddress.refusal("RTSP://10.0.0.1/x"));
        assertEquals("an address with another scheme", MediaAddress.refusal("javascript:alert(1)"));
        assertEquals("an address with another scheme", MediaAddress.refusal("data:video/mp4;base64,AAAA"));
        assertEquals("an address without a scheme", MediaAddress.refusal("../relative"));
        assertEquals("an address without a scheme", MediaAddress.refusal("//media.example/x"));
        assertEquals("an address that cannot be parsed", MediaAddress.refusal("http://a b/x"));
    }

    @Test public void theReceiverItselfIsNotAnAddressToPlay() {
        String[] refused = {
            "http://localhost/x", "http://LOCALHOST:8080/x", "http://localhost./x",
            "http://adb.localhost/x", "http://127.0.0.1/x", "http://127.8.9.10:5555/x",
            "http://[::1]/x", "http://[0:0:0:0:0:0:0:1]/x", "http://[::ffff:127.0.0.1]/x",
            "http://0.0.0.0/x", "http://[::]/x", "http://169.254.1.1/x", "http://[fe80::1]/x",
            // Forms a lenient parser reads as 127.0.0.1.
            "http://127.1/x", "http://2130706433/x", "http://0x7f.0.0.1/x", "http://0177.0.0.1/x",
            "http://017700000001/x",
            // The host is what follows the user information, whatever precedes it looks like.
            "http://media.example@127.0.0.1/x", "http://media.example:80@localhost/x",
            "http://127.0.0.1#@media.example/x", "http://127.0.0.1?@media.example/x",
            "http://media.example\\@127.0.0.1/x",
            "http:///x", "http://", "http:media.example/x", "https://:443/x",
        };
        for (String address : refused) assertNotNull(address, MediaAddress.refusal(address));
    }

    @Test public void machinesOfTheLocalNetworkPass() {
        String[] played = {
            "http://192.168.7.20:7000/film.mp4", "http://10.0.0.7/x", "http://172.16.4.4/x",
            "http://[fd00::20]:7000/film.mp4", "http://macbook.local:7000/film.mp4",
            "http://localhost.example/x", "http://notlocalhost/x",
            // A query is the player's business: tokens hold what a strict parser refuses.
            "https://media.example/master.m3u8?token=a|b&sig={c}&next=http://127.0.0.1/",
        };
        for (String address : played) assertNull(address, MediaAddress.refusal(address));
    }

    @Test public void anAddressOnlyItsSenderReadsIsToldFromOneNobodyReads() {
        // A scheme of an application's own making, with a host that names where a
        // playlist's relative names resolve: the one a published trace shows, and others.
        String[] sender = {
            "mlhls://localhost/a1/master.m3u8", "MLHLS://localhost/a1/master.m3u8?x=a|b",
            "custom-scheme://app/video/1", "app.loader+hls://cdn.example/v/master.m3u8",
        };
        for (String address : sender) {
            assertEquals(address, MediaAddress.Reach.SENDER, MediaAddress.reach(address));
            assertNotNull("never for the player: " + address, MediaAddress.refusal(address));
        }
        String[] nobody = {
            "file:///sdcard/film.mp4", "javascript:alert(1)", "data:video/mp4;base64,AAAA",
            "mlhls:master.m3u8", "../relative", "//media.example/x", "http://a b/x",
            "http://0.0.0.0/x", "http://[::]/x", "http://169.254.1.1/x", "http://[fe80::1]/x",
            "http://127.1/x", "http://0177.0.0.1/x", "http://user@127.0.0.1/x", "http:///x",
            // The web address of "this machine": nothing measured says a sender gives what
            // is there, and the receiver must not open it. Refused, as it always was.
            "http://localhost/x", "https://LocalHost.:8443/x", "http://127.0.0.1:5555/x",
            "http://[::1]/x", "http://[::ffff:127.0.0.1]/x", "http://media.localhost/x",
            // A scheme of another protocol, or of a place of the device: not an
            // application's own, with a host or not.
            "rtsp://10.0.0.1/x", "RTSP://camera.example/live", "rtmp://live.example/app/key",
            "content://com.android.contacts/contacts/1", "file://nas.example/films/a.mp4",
            "ftp://files.example/a.mp4", "smb://nas.example/films/a.mp4",
            "android.resource://tv.mooncast.receiver/raw/x", "ws://media.example/socket",
            "skd://key-1",
        };
        for (String address : nobody) {
            assertEquals(address, MediaAddress.Reach.NOBODY, MediaAddress.reach(address));
            assertNotNull(address, MediaAddress.refusal(address));
        }
        String[] player = {
            "http://media.example/film.mp4", "HTTPS://Media.Example/live/master.m3u8?t=a|b",
            "http://192.168.7.20:7000/film.mp4", "http://[fd00::20]:7000/film.mp4",
        };
        for (String address : player) {
            assertEquals(address, MediaAddress.Reach.PLAYER, MediaAddress.reach(address));
        }
    }

    @Test public void theRefusalSaysNothingOfThePathOrTheQuery() {
        String refusal = MediaAddress.refusal("ftp://files.example/private/name?token=secret");
        assertEquals("scheme \"ftp\"", refusal);
        refusal = MediaAddress.refusal("http://127.0.0.1/private/name?token=secret");
        assertEquals("http address of the receiver itself", refusal);
    }

    @Test public void theJournalDescribesAnAddressByItsLength() {
        assertEquals("an address of 62 characters",
                MediaAddress.start("https://cdn.example:8443/videoplayback/token/a/b?sig=token&x=y"));
        assertEquals("an address of 27 characters",
                MediaAddress.start("mlhls://localhost/s?t=token"));
        assertEquals("an address of 24 characters",
                MediaAddress.start("https://cdn.example#name"));
        // User information and subcomponents of the URL do not affect the description.
        assertEquals("an address of 43 characters",
                MediaAddress.start("https://user:password@cdn.example/a/b/c/d/e"));
        assertEquals("an address of 34 characters",
                MediaAddress.start("https://a@b:password@cdn.example/?"));
        // Relative and malformed addresses can be described the same way.
        assertEquals("an address of 21 characters",
                MediaAddress.start("../token/segment-1.ts"));
        assertEquals("an address of 27 characters",
                MediaAddress.start("/a?next=https://cdn.example"));
        assertEquals("an address of 13 characters",
                MediaAddress.start("://host/token"));
        assertEquals("an address of 25 characters",
                MediaAddress.start("https://cdn\nexample/a\rb/c"));
        assertEquals("an address of 0 characters",
                MediaAddress.start(""));
    }
}
