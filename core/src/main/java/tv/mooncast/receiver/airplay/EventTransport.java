package tv.mooncast.receiver.airplay;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.channels.SocketChannel;

/** Full duplex access without the shared blocking lock in Android's socket adaptor. */
final class EventTransport {
    private EventTransport() {}

    static InputStream input(Socket socket) throws IOException {
        SocketChannel channel = socket.getChannel();
        if (channel == null) return socket.getInputStream();
        return new InputStream() {
            @Override public int read() throws IOException {
                byte[] one = new byte[1];
                return read(one, 0, 1) < 0 ? -1 : one[0] & 255;
            }

            @Override public int read(byte[] bytes, int offset, int length) throws IOException {
                ByteBuffer target = ByteBuffer.wrap(bytes, offset, length);
                if (!target.hasRemaining()) return 0;
                int count;
                do { count = channel.read(target); } while (count == 0);
                return count;
            }

            @Override public void close() throws IOException { channel.close(); }
        };
    }

    static OutputStream output(Socket socket) throws IOException {
        SocketChannel channel = socket.getChannel();
        if (channel == null) return socket.getOutputStream();
        return new OutputStream() {
            @Override public void write(int value) throws IOException {
                write(new byte[] {(byte) value});
            }

            @Override public void write(byte[] bytes, int offset, int length) throws IOException {
                ByteBuffer source = ByteBuffer.wrap(bytes, offset, length);
                while (source.hasRemaining()) channel.write(source);
            }

            @Override public void close() throws IOException { channel.close(); }
        };
    }
}
