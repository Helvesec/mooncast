package tv.mooncast.receiver.media;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.CookieHandler;
import java.net.CookieManager;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.Timeout;

/**
 * The cookies of a video, against a server that gives one with the list of the qualities
 * and refuses everything else to whoever does not give it back. The connections are those
 * of the platform, which read the same store as the clients of the player: those are
 * checked in PlayerWebTest.
 */
public class PlayerCookiesTest {
    @Rule public final Timeout limit = Timeout.seconds(30);

    private CookieHandler before;
    private ServerSocket server;
    private String origin;

    @Before public void serve() throws IOException {
        before = CookieHandler.getDefault();
        CookieHandler.setDefault(null);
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
                    String asked = head.toString();
                    String answer;
                    if (asked.startsWith("GET /master.m3u8 ")) {
                        answer = "HTTP/1.1 200 OK\r\nSet-Cookie: bench=granted; Path=/\r\n";
                    } else if (asked.contains("\r\nCookie: bench=granted\r\n")) {
                        answer = "HTTP/1.1 200 OK\r\n";
                    } else {
                        answer = "HTTP/1.1 403 Forbidden\r\n";
                    }
                    OutputStream out = socket.getOutputStream();
                    out.write((answer + "Content-Length: 0\r\nConnection: close\r\n\r\n")
                            .getBytes(StandardCharsets.ISO_8859_1));
                    out.flush();
                } catch (IOException | RuntimeException over) {
                    if (server.isClosed()) return;
                }
            }
        }, "test-cookies");
        serving.setDaemon(true);
        serving.start();
    }

    @After public void stop() throws IOException {
        server.close();
        CookieHandler.setDefault(before);
    }

    private int status(String path) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL(origin + path).openConnection();
        try {
            return connection.getResponseCode();
        } finally {
            connection.disconnect();
        }
    }

    /** What media3 did before: the list is given, the rest is refused. */
    @Test public void aProcessThatKeepsNoCookiesIsRefusedWhatTheListNames() throws IOException {
        assertEquals(200, status("/master.m3u8"));
        assertEquals(403, status("/video.m3u8"));
    }

    @Test public void theCookieGivenWithTheListIsGivenBackForWhatItNames() throws IOException {
        PlayerCookies.keep();
        assertEquals(200, status("/master.m3u8"));
        assertEquals(200, status("/video.m3u8"));
        assertEquals(200, status("/piece-0.ts"));
    }

    @Test public void whatKeepsTheCookiesOfTheProcessAlreadyIsLeftInPlace() {
        CookieManager already = new CookieManager();
        CookieHandler.setDefault(already);
        PlayerCookies.keep();
        assertSame(already, CookieHandler.getDefault());

        CookieHandler.setDefault(null);
        PlayerCookies.keep();
        assertNotNull(CookieHandler.getDefault());
    }
}
