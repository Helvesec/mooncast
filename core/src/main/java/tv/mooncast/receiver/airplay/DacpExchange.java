package tv.mooncast.receiver.airplay;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

/** One bounded HTTP command. Only its numeric status is exposed, never peer text or credentials. */
final class DacpExchange {
    static final int DEADLINE_MS = 1_500;
    static final int CONNECT_MS = 750;
    static final int READ_MS = 750;
    private static final int MAX_STATUS_BYTES = 512;

    private DacpExchange() { }

    static int send(Socket socket, InetSocketAddress endpoint, String token,
            MusicCommand command, Runnable sent) throws IOException {
        socket.connect(endpoint, CONNECT_MS);
        socket.setSoTimeout(READ_MS);
        String address = endpoint.getAddress().getHostAddress();
        int zone = address.indexOf('%');
        if (zone >= 0) address = address.substring(0, zone);
        if (address.indexOf(':') >= 0) address = "[" + address + "]";
        String request = "GET /ctrl-int/1/" + command.request() + " HTTP/1.1\r\nHost: " + address
                + ":" + endpoint.getPort() + "\r\nActive-Remote: " + token
                + "\r\nConnection: close\r\n\r\n";
        socket.getOutputStream().write(request.getBytes(StandardCharsets.US_ASCII));
        socket.getOutputStream().flush();
        sent.run();
        return status(socket.getInputStream());
    }

    private static int status(InputStream in) throws IOException {
        byte[] line = new byte[MAX_STATUS_BYTES];
        int used = 0;
        while (used < line.length) {
            int next = in.read();
            if (next < 0) throw new IOException("DACP status incomplete");
            line[used++] = (byte) next;
            if (next != '\n') continue;
            int length = used - 1;
            if (length > 0 && line[length - 1] == '\r') length--;
            if (length < 12 || (length > 12 && line[12] != ' ')) break;
            String prefix = new String(line, 0, 9, StandardCharsets.US_ASCII);
            if (!(prefix.equals("HTTP/1.1 ") || prefix.equals("HTTP/1.0 "))) break;
            int code = 0;
            for (int i = 9; i < 12; i++) {
                if (line[i] < '0' || line[i] > '9') throw new IOException("DACP status invalid");
                code = code * 10 + line[i] - '0';
            }
            if (code >= 200 && code < 600) return code;
            break;
        }
        throw new IOException("DACP status invalid");
    }
}
