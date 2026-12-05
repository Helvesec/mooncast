package tv.mooncast.receiver.media;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.Timeout;

/** The fetch of a playlist of the web, against a server that answers what the test says. */
public class WebFetchTest {
    @Rule public final Timeout limit = Timeout.seconds(30);

    private final List<String> asked = new ArrayList<>();
    private ServerSocket server;
    private String origin;

    @Before public void serve() throws IOException {
        server = new ServerSocket(0, 8, InetAddress.getByAddress(new byte[] {127, 0, 0, 1}));
        origin = "http://127.0.0.1:" + server.getLocalPort();
        Thread serving = new Thread(() -> {
            while (true) {
                try (Socket socket = server.accept()) {
                    InputStream in = socket.getInputStream();
                    StringBuilder head = new StringBuilder();
                    while (!head.toString().endsWith("\r\n\r\n")) {
                        int next = in.read();
                        if (next < 0) break;
                        head.append((char) next);
                    }
                    String path = head.toString().split(" ")[1];
                    synchronized (asked) {
                        asked.add(path);
                    }
                    OutputStream out = socket.getOutputStream();
                    out.write(answer(path).getBytes(StandardCharsets.ISO_8859_1));
                    out.flush();
                } catch (IOException | RuntimeException over) {
                    if (server.isClosed()) return;
                }
            }
        }, "test-web");
        serving.setDaemon(true);
        serving.start();
    }

    @After public void stop() throws IOException {
        server.close();
    }

    private String answer(String path) {
        if (path.equals("/list.m3u8")) return ok("#EXTM3U\n#EXTINF:4,\ns0.ts\n");
        if (path.equals("/moved")) return "HTTP/1.1 302 Found\r\nLocation: /list.m3u8\r\n"
                + "Content-Length: 0\r\nConnection: close\r\n\r\n";
        if (path.equals("/link/7")) return "HTTP/1.1 302 Found\r\nLocation: ../moved\r\n"
                + "Content-Length: 0\r\nConnection: close\r\n\r\n";
        if (path.equals("/away")) return "HTTP/1.1 302 Found\r\nLocation: http://127.0.0.2:1/x\r\n"
                + "Content-Length: 0\r\nConnection: close\r\n\r\n";
        if (path.equals("/round")) return "HTTP/1.1 301 Moved\r\nLocation: /round\r\n"
                + "Content-Length: 0\r\nConnection: close\r\n\r\n";
        if (path.equals("/large")) return ok("#EXTM3U\n" + "x".repeat(5000));
        if (path.equals("/film")) return ok("\u0000\u0000\u0000 ftypisom" + "x".repeat(100_000));
        if (path.equals("/short")) return ok("ID3");
        return "HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n";
    }

    private static String ok(String body) {
        return "HTTP/1.1 200 OK\r\nContent-Length: " + body.length()
                + "\r\nConnection: close\r\n\r\n" + body;
    }

    @Test public void aPlaylistIsFetchedWhereItIsOrWhereItsServerSends() throws Exception {
        WebFetch web = new WebFetch.OverHttp(address -> address.startsWith(origin));
        WebFetch.Fetched there = web.get(origin + "/list.m3u8", 4096);
        assertEquals("#EXTM3U\n#EXTINF:4,\ns0.ts\n", new String(there.body,
                StandardCharsets.UTF_8));
        assertEquals(origin + "/list.m3u8", there.address);
        // Sent elsewhere, and once more from there: it says where it read the playlist,
        // beside which the playlist names its pieces.
        WebFetch.Fetched sent = web.get(origin + "/link/7", 4096);
        assertEquals("#EXTM3U\n#EXTINF:4,\ns0.ts\n", new String(sent.body,
                StandardCharsets.UTF_8));
        assertEquals(origin + "/list.m3u8", sent.address);
        assertEquals(List.of("/list.m3u8", "/link/7", "/moved", "/list.m3u8"), asked);
    }

    @Test public void whatCannotBeHadIsAnErrorAndNeverAnEndlessWait() {
        WebFetch web = new WebFetch.OverHttp(address -> address.startsWith(origin));
        assertEquals("Answered 404", assertThrows(IOException.class,
                () -> web.get(origin + "/none", 4096)).getMessage());
        assertEquals("Larger than 4096 bytes", assertThrows(IOException.class,
                () -> web.get(origin + "/large", 4096)).getMessage());
        // A file that is no playlist is known by its start, and not read further.
        assertEquals("Not a playlist", assertThrows(IOException.class,
                () -> web.get(origin + "/film", 4096)).getMessage());
        assertEquals("Not a playlist", assertThrows(IOException.class,
                () -> web.get(origin + "/short", 4096)).getMessage());
        assertEquals("Sent elsewhere more than 5 times", assertThrows(IOException.class,
                () -> web.get(origin + "/round", 4096)).getMessage());
        assertEquals(6, asked.stream().filter("/round"::equals).count());
    }

    @Test public void onlyWhatAPlayerMayOpenIsFetchedAlsoWhereAServerSends() {
        // A server may not send the fetch to an address that was not allowed at first.
        WebFetch web = new WebFetch.OverHttp(address -> address.startsWith(origin));
        assertEquals("Not an address of the web", assertThrows(IOException.class,
                () -> web.get(origin + "/away", 4096)).getMessage());
        // The fetch of the app opens nothing of this device, nor what is not of the web.
        WebFetch app = new WebFetch.OverHttp();
        for (String address : new String[] {origin + "/list.m3u8", "http://localhost/x",
                "file:///etc/hosts", "mlhls://localhost/a.m3u8", "http://169.254.169.254/x"}) {
            assertEquals(address, "Not an address of the web", assertThrows(IOException.class,
                    () -> app.get(address, 4096)).getMessage());
        }
        assertTrue(asked.toString(), asked.equals(List.of("/away")));
    }
}
