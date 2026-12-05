package tv.mooncast.receiver.net;

import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.net.ProtocolException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.LongSupplier;

/**
 * The memory that the bodies being received or handled may take together, over all the
 * connections of a receiver.
 *
 * <p>A body is read into an array of the length its sender announces, and the announcement
 * costs the sender one line: a limit by body bounds nothing when any device of the network
 * can open as many connections as it likes and announce the largest body on each. So room
 * is taken here before the array is made, for the whole of what was announced, and given
 * back once the request is answered; a body there is no room for is not read. Small bodies
 * are not counted: there are as many as connections at the most, and a control message
 * must never be refused for the photos of someone else.
 *
 * <p>Room is for bodies that arrive. Held for whatever was announced, it was kept by two
 * connections that announced the largest body and then sent a byte now and then: no other
 * sender could show a photo for as long as they stayed. So an announcement takes nothing:
 * a body gets its room once its first {@link #UNCOUNTED_BYTES} are there, and from then on
 * it pays for it by arriving, {@link #BYTES_PER_SECOND} at the least. A body that is
 * behind keeps its room while nobody else wants it; when another body finds none, the room
 * of those behind is taken away and their connections are cut ({@link #take}). What a
 * device holds of this room it therefore holds by sending, as a sender of photos does.
 */
public final class BodyBudget {
    /** A body up to this length takes no room: every control message is far below. */
    public static final int UNCOUNTED_BYTES = 64 * 1024;
    /** The pace below which a body does not keep its room from another: 2 Mbit/s. */
    static final long BYTES_PER_SECOND = 256 * 1024;
    /** How far ahead of that pace a body may be counted: the pause it may then make. */
    static final long AHEAD_NS = 2_000_000_000L;

    private final long limitBytes;
    private final LongSupplier clock;
    /** The rooms taken and not given back, oldest first. */
    private final List<Room> rooms = new ArrayList<>();
    private long takenBytes;

    public BodyBudget(long limitBytes) {
        this(limitBytes, System::nanoTime);
    }

    /** A budget that reads the time, in nanoseconds, from {@code clock}. */
    BodyBudget(long limitBytes, LongSupplier clock) {
        this.limitBytes = limitBytes;
        this.clock = clock;
    }

    /** The room of one body, from the moment it is taken until it is given back. */
    public final class Room {
        private final int bytes;
        /** Run once if the room is taken away: cuts the connection the body comes on. */
        private final Runnable cut;
        private long arrived;
        /** Until when what has arrived pays for the room. */
        private long paidUntilNs;
        /** True once the room went back, given or taken away. */
        private boolean gone;
        private boolean takenAway;

        private Room(int bytes, int arrived, Runnable cut, long nowNs) {
            this.bytes = bytes;
            this.cut = cut;
            this.paidUntilNs = nowNs;
            pay(arrived, nowNs);
        }

        private void pay(int more, long nowNs) {
            arrived += more;
            paidUntilNs = Math.min(nowNs + AHEAD_NS, Math.max(paidUntilNs, nowNs)
                    + more * 1_000_000_000L / BYTES_PER_SECOND);
        }

        /** True for a body still arriving, later than its pace, whose connection can be cut. */
        private boolean behind(long nowNs) {
            return cut != null && arrived < bytes && nowNs - paidUntilNs > 0;
        }

        /**
         * {@code more} bytes of the body have arrived. False when the room was taken away
         * meanwhile: the body has none any more, and must not be kept.
         */
        public boolean arrived(int more) {
            synchronized (BodyBudget.this) {
                if (!gone) pay(more, clock.getAsLong());
                return !takenAway;
            }
        }

        /** Gives the room back; a room that is gone already is not given twice. */
        public void giveBack() {
            synchronized (BodyBudget.this) {
                if (gone) return;
                gone = true;
                if (rooms.remove(this)) takenBytes -= bytes;
            }
        }
    }

    /**
     * Takes room for a body of {@code bytes} of which {@code arrived} are there; null, and
     * nothing taken, when there is none. A body of {@link #UNCOUNTED_BYTES} at the most
     * always gets a room, which counts for nothing.
     *
     * <p>When there is no room and the bodies that are behind their pace hold enough of
     * it, theirs is taken away, the one longest behind first and no more of them than
     * needed, and {@code cut} of each is run: it closes the connection, whose thread then
     * lets go of what it had read. A room taken with a null {@code cut} is never taken
     * away.
     */
    public Room take(int bytes, int arrived, Runnable cut) {
        List<Room> late = new ArrayList<>();
        Room room;
        synchronized (this) {
            long now = clock.getAsLong();
            room = new Room(bytes, arrived, cut, now);
            if (bytes <= UNCOUNTED_BYTES) {
                room.gone = true;
                return room;
            }
            long missing = bytes - (limitBytes - takenBytes);
            if (missing > 0) {
                long behind = 0;
                for (Room held : rooms) {
                    if (held.behind(now)) {
                        late.add(held);
                        behind += held.bytes;
                    }
                }
                if (behind < missing) return null;
                late.sort((one, other) -> Long.compare(one.paidUntilNs - now,
                        other.paidUntilNs - now));
                int needed = 0;
                for (long freed = 0; freed < missing; needed++) freed += late.get(needed).bytes;
                late.subList(needed, late.size()).clear();
                for (Room taken : late) {
                    taken.gone = true;
                    taken.takenAway = true;
                    rooms.remove(taken);
                    takenBytes -= taken.bytes;
                }
            }
            rooms.add(room);
            takenBytes += bytes;
        }
        // Outside the lock: cutting a connection is the business of whoever holds it.
        for (Room taken : late) taken.cut.run();
        return room;
    }

    /** What {@link #receive} read: the body, and the room it holds until it is given back. */
    public static final class Received {
        public final byte[] body;
        public final Room room;

        private Received(byte[] body, Room room) {
            this.body = body;
            this.room = room;
        }
    }

    /**
     * Reads from {@code in} a body announced as {@code length} bytes. Nothing is made for
     * an announcement: the first {@link #UNCOUNTED_BYTES} are read as a small body is, then
     * the room of the whole is taken and its array made. {@code cut} closes the connection
     * if the room is taken away while the body arrives: see {@link #take}.
     *
     * @throws ProtocolException when there is no room or no memory for the body, or its
     *     room was taken away
     * @throws EOFException when the stream ends inside the body
     */
    public Received receive(InputStream in, int length, Runnable cut) throws IOException {
        byte[] start = new byte[Math.min(length, UNCOUNTED_BYTES)];
        fill(in, start, 0, null);
        Room room = take(length, start.length, cut);
        if (room == null) {
            throw new ProtocolException("No room for a body of " + length
                    + " bytes: too many are being received");
        }
        if (length == start.length) return new Received(start, room);
        boolean read = false;
        try {
            byte[] body;
            try {
                body = new byte[length];
            } catch (OutOfMemoryError full) {
                // The room counted here is what bodies were planned to take; what the
                // runtime has left is the business of everything else it holds, and this
                // array is the largest thing a sender has it make. Without memory for it
                // the body is refused as one there is no room for: the error, which
                // nothing catches, ended the thread of the connection, and on a host that
                // ends with any of its threads, the receiver.
                throw new ProtocolException("No memory for a body of " + length + " bytes");
            }
            System.arraycopy(start, 0, body, 0, start.length);
            fill(in, body, start.length, room);
            read = true;
            return new Received(body, room);
        } finally {
            if (!read) room.giveBack();
        }
    }

    /** Fills {@code body} from {@code filled} on, telling {@code room} what arrives. */
    private static void fill(InputStream in, byte[] body, int filled, Room room)
            throws IOException {
        // Read piece by piece: InputStream.readNBytes does not exist before Android 13.
        while (filled < body.length) {
            int count = in.read(body, filled, body.length - filled);
            if (count < 0) throw new EOFException("Connection closed inside a body");
            filled += count;
            if (room != null && !room.arrived(count)) {
                throw new ProtocolException("A body of " + body.length + " bytes came too "
                        + "slowly to keep its room from another");
            }
        }
    }

    /** How much room is taken now. */
    public synchronized long takenBytes() { return takenBytes; }
}
