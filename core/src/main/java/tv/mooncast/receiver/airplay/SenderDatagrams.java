package tv.mooncast.receiver.airplay;

import java.net.InetAddress;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import tv.mooncast.receiver.net.DeviceAddresses;

/**
 * Which datagrams of an audio stream are its sender's, by the address they come from: that
 * of its connection, or another that may be of the same device ({@link DeviceAddresses}).
 * The others are dropped and counted: a stream none of whose sound is taken is then told
 * from one to which nothing is sent. No address goes to the log.
 */
final class SenderDatagrams {
    private final InetAddress connection;
    private final ReceiverLog log;
    private final AtomicBoolean otherAddressTold = new AtomicBoolean();
    private final AtomicLong dropped = new AtomicLong();

    /** {@code connection} is the address of the sender's connection; null takes any address. */
    SenderDatagrams(InetAddress connection, ReceiverLog log) {
        this.connection = connection;
        this.log = log;
    }

    boolean takes(InetAddress source) {
        if (connection == null || connection.equals(source)) return true;
        if (!DeviceAddresses.mayBeOfOneDevice(connection, source)) {
            dropped.incrementAndGet();
            return false;
        }
        if (otherAddressTold.compareAndSet(false, true)) {
            log.info("Audio stream: its datagrams come from another address of the sender "
                    + "than its connection does");
        }
        return true;
    }

    /** What the statistics of the stream end with: nothing when no datagram was dropped. */
    String statistics() {
        long count = dropped.get();
        return count == 0 ? "" : ", " + count + " datagrams from elsewhere dropped";
    }
}
