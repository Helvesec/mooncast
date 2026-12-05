package tv.mooncast.receiver.airplay;

import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PushbackInputStream;
import java.net.ProtocolException;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.function.BooleanSupplier;
import tv.mooncast.receiver.net.BodyBudget;
import tv.mooncast.receiver.net.ServingThreads;

/**
 * A connection turned around: the sender opened it and asked, with {@code POST /reverse}, to
 * become the one that answers. From then on the receiver sends the requests, each an event
 * about what it plays, and the sender replies to each.
 *
 * <p>It may also ask the sender for something, the photos of a slide show or a resource of
 * a video, and hands each reply to whoever asked. Events and requests are queued and written by a thread of their own, so that whoever reports one,
 * a player thread as a rule, never waits for a sender that reads slowly. That thread
 * writes one at a time, each once the sender began to answer the one before
 * ({@link ReplyPace}). The thread of the connection reads the replies, and with them
 * learns that the sender closed.
 */
final class ReverseChannel implements Closeable {
    /** What a request of the receiver came to: its status and body, or -1 without a reply. */
    interface ReplyHandler {
        void onReply(int status, byte[] body);
    }

    static final String EVENT_TYPE = "text/x-apple-plist+xml";
    /** A reply may carry a photo; no larger than a photo sent the other way may be. */
    static final int MAX_REPLY_BODY_BYTES = 32 * 1024 * 1024;
    private static final int MAX_QUEUED = 64;
    private static final int MAX_HEAD_BYTES = 16 * 1024;
    private static final ReplyHandler IGNORED = (status, body) -> { };

    private final String sessionId;
    private final String purpose;
    private final ReceiverLog log;
    /** Cuts the connection; the reading thread then ends. */
    private final Runnable hangUp;
    /** True once the sender has closed the channel itself, as opposed to a channel that broke. */
    private volatile boolean leftBySender;
    private final LinkedBlockingQueue<Outgoing> outgoing = new LinkedBlockingQueue<>(MAX_QUEUED);
    /** The handlers of the requests written and not answered yet, oldest first. */
    private final ArrayDeque<ReplyHandler> awaiting = new ArrayDeque<>();
    /**
     * The handler of the request taken to be written next while it waits for its turn, so
     * that a close sees it; guarded by {@link #awaiting}.
     */
    private ReplyHandler nextInLine;
    private Thread writer;
    /** When the next request may be written: one exchange at a time. */
    private final ReplyPace pace;
    private volatile boolean closed;
    /** Where room for the body of a reply is taken before it is read. */
    private final BodyBudget bodies;
    /**
     * The close of the channel after a fault, and where the fault of that close is told.
     * Made with the channel: a thread that failed for want of memory makes nothing.
     */
    private final ServingThreads.Journal faults;
    private final Runnable closeAfterAFault = this::close;
    /**
     * What the journal names the end of a channel by. The text of a literal is made the first
     * time it is read: read here, it is made with the first channel and not by a thread that
     * failed for want of memory.
     */
    private final String ending = "Event channel end";

    /** A channel that shares the room for its replies with nobody: one reply at a time. */
    ReverseChannel(String sessionId, String purpose, ReceiverLog log, Runnable hangUp) {
        this(sessionId, purpose, log, hangUp, new BodyBudget(MAX_REPLY_BODY_BYTES));
    }

    /**
     * {@code sessionId} is empty for a sender that names no session. The bodies of the
     * replies take their room in {@code bodies}, with those of every other connection.
     */
    ReverseChannel(String sessionId, String purpose, ReceiverLog log, Runnable hangUp,
            BodyBudget bodies) {
        this(sessionId, purpose, log, hangUp, bodies, ReplyPace.ANSWER_BEGUN_WITHIN_MS);
    }

    /** With the bound of the wait for an answer given: a test does not wait the receiver's. */
    ReverseChannel(String sessionId, String purpose, ReceiverLog log, Runnable hangUp,
            BodyBudget bodies, long answerWithinMs) {
        this.sessionId = sessionId;
        this.purpose = purpose;
        this.log = log;
        this.hangUp = hangUp;
        this.bodies = bodies;
        this.faults = log::warn;
        this.pace = new ReplyPace(log, answerWithinMs);
    }

    String sessionId() { return sessionId; }

    String purpose() { return purpose; }

    /** Queues one {@code POST /event}; {@code document} is its property list in XML. */
    void postEvent(byte[] document) {
        // A sender that stopped reading must not hold memory without end, nor the reporter.
        if (!post(document, IGNORED)) {
            log.info("Event not sent: the event channel is " + (closed ? "closed" : "full"));
        }
    }

    /**
     * Queues one {@code POST /event} whose reply matters to whoever sends it: an event that
     * asks the sender for something. {@code handler} is called once, on the thread of the
     * connection, with the status the sender answered the event with; or with -1 when the
     * channel ended first, on the thread that ends it or on the one that writes its
     * requests, whichever comes to it first: {@link #close} may return before the writer
     * has made that call. False, and no call, when the channel cannot carry the event.
     */
    boolean post(byte[] document, ReplyHandler handler) {
        StringBuilder head = new StringBuilder(160);
        head.append("POST /event HTTP/1.1\r\n");
        head.append("Content-Type: ").append(EVENT_TYPE).append("\r\n");
        head.append("Content-Length: ").append(document.length).append("\r\n");
        if (!sessionId.isEmpty()) {
            head.append("X-Apple-Session-ID: ").append(sessionId).append("\r\n");
        }
        head.append("\r\n");
        byte[] encodedHead = head.toString().getBytes(StandardCharsets.ISO_8859_1);
        byte[] request = new byte[encodedHead.length + document.length];
        System.arraycopy(encodedHead, 0, request, 0, encodedHead.length);
        System.arraycopy(document, 0, request, encodedHead.length, document.length);
        return queue(new Outgoing(request, handler));
    }

    /**
     * Queues a {@code GET} for something the sender holds, such as the next photo of a slide
     * show. {@code handler} is called once, on the thread of the connection, with the reply;
     * or at once, with status -1, when the channel cannot carry the request.
     */
    void get(String path, String accept, ReplyHandler handler) {
        StringBuilder head = new StringBuilder(160);
        head.append("GET ").append(path).append(" HTTP/1.1\r\n");
        head.append("Accept: ").append(accept).append("\r\n");
        head.append("Content-Length: 0\r\n");
        if (!sessionId.isEmpty()) {
            head.append("X-Apple-Session-ID: ").append(sessionId).append("\r\n");
        }
        head.append("\r\n");
        byte[] request = head.toString().getBytes(StandardCharsets.ISO_8859_1);
        if (!queue(new Outgoing(request, handler))) handler.onReply(-1, new byte[0]);
    }

    /**
     * Queues {@code request}; false when the channel cannot carry it, and then nobody tells
     * its handler. A close may empty the queue between the look at {@link #closed} and the
     * offer: a request then found alone in the queue after the close is taken back, while
     * one the close or the writer took first is told by them.
     */
    private boolean queue(Outgoing request) {
        if (closed || !outgoing.offer(request)) return false;
        return !closed || !outgoing.remove(request);
    }

    /** Runs the channel for as long as its sender keeps it open: see the other form. */
    void serve(InputStream in, OutputStream out) {
        serve(in, out, () -> true);
    }

    /**
     * Runs the channel on the calling thread, which is the one of the connection, until the
     * sender closes it or {@link #close} is called. The reply to the upgrade request must
     * already be written.
     *
     * <p>{@code stillWanted} is asked each time a read of {@code in} times out between two
     * replies; the channel ends when it says no. A sender that is there may say nothing for
     * hours, so silence alone ends nothing: whoever keeps the channels knows whether this
     * one still serves a purpose. A stream that never times out never asks.
     */
    void serve(InputStream in, OutputStream out, BooleanSupplier stillWanted) {
        PushbackInputStream replies = new PushbackInputStream(in, 1);
        synchronized (this) {
            if (closed) return;
            // A fault of the writer hangs up: the reading thread then ends the channel.
            writer = new ServingThreads(log::warn, this::hangUp)
                    .daemon("airplay-reverse", () -> write(out));
            writer.start();
        }
        try {
            try {
                while (!closed) {
                    if (!awaitReply(replies, stillWanted)) break;
                    pace.answerBegins();
                    Reply reply = readReply(replies);
                    if (reply == null) break;
                    try {
                        hand(reply);
                    } finally {
                        // Handed over, or dropped: its room is for the next body.
                        reply.room.giveBack();
                    }
                }
            } catch (IOException failure) {
                if (!closed) log.info("Event channel ended: " + failure.getMessage());
            }
        } catch (Throwable fault) {
            // The channel ends all the same, and whoever waits for a reply learns that
            // none will come. A fault of one of them, thrown from here, would take the
            // place of the one that ends the channel: it is told apart, the first goes on.
            ServingThreads.step(faults, ending, closeAfterAFault);
            throw fault;
        }
        close();
    }

    /** Hands a reply to whoever asked what it answers, the oldest request first. */
    private void hand(Reply reply) {
        ReplyHandler handler;
        synchronized (awaiting) {
            handler = awaiting.pollFirst();
        }
        if (handler == null) {
            log.info("The sender answered " + reply.status + " to nothing asked");
        } else if (handler == IGNORED) {
            if (reply.status != 200) log.info("The sender answered an event with " + reply.status);
        } else {
            handler.onReply(reply.status, reply.body);
        }
    }

    private void write(OutputStream out) {
        try {
            try {
                while (!closed) {
                    Outgoing next = outgoing.take();
                    synchronized (awaiting) {
                        nextInLine = next.handler;
                    }
                    boolean mayWrite = pace.awaitTurn(next.queuedNs);
                    // Before the bytes leave: the reply cannot come before its handler
                    // waits. A close during the wait told it already that none will.
                    synchronized (awaiting) {
                        if (nextInLine == null) break;
                        nextInLine = null;
                        awaiting.addLast(next.handler);
                    }
                    if (!mayWrite) break;
                    pace.writing();
                    out.write(next.request);
                    out.flush();
                }
            } catch (InterruptedException stopped) {
                Thread.currentThread().interrupt();
            } catch (IOException failure) {
                if (!closed) {
                    log.info("Event channel broke: " + failure.getMessage());
                    hangUp.run();
                }
            }
        } catch (Throwable fault) {
            // Whoever waits for a reply learns that none will come all the same. A fault
            // of one of them, thrown from here, would take the place of the one that
            // ends the thread: it is told apart, and the first goes on.
            if (closed) ServingThreads.step(log::warn, ending, this::failUnanswered);
            throw fault;
        }
        // A request taken as the channel closed has a handler that close() did not see.
        if (closed) failUnanswered();
    }

    /**
     * Waits for the first byte of the next reply and leaves it to be read; false when the
     * sender closed, or when the channel is no longer wanted after a time of silence.
     */
    private boolean awaitReply(PushbackInputStream in, BooleanSupplier stillWanted)
            throws IOException {
        while (true) {
            try {
                int first = in.read();
                if (first < 0) {
                    leftBySender = true;
                    return false;
                }
                in.unread(first);
                return true;
            } catch (SocketTimeoutException silent) {
                // Nothing was read: the wait can start again without losing a byte. A
                // reply that is due and late ends nothing either: whether a sender answers
                // every event is known from descriptions only.
                if (!stillWanted.getAsBoolean()) {
                    log.info("Channel of a sender that shows and asks nothing hung up");
                    return false;
                }
            }
        }
    }

    /** Reads one reply; null when the sender closed between two. */
    private Reply readReply(InputStream in) throws IOException {
        String start = readLine(in);
        if (start == null) return null;
        String[] parts = start.split(" ", 3);
        int status;
        try {
            status = parts.length < 2 ? -1 : Integer.parseInt(parts[1]);
        } catch (NumberFormatException malformed) {
            status = -1;
        }
        if (status < 0 || !parts[0].startsWith("HTTP/")) {
            throw new ProtocolException("Malformed status line on the event channel");
        }
        long length = 0;
        for (String line = readLine(in); line != null && !line.isEmpty(); line = readLine(in)) {
            int colon = line.indexOf(':');
            if (colon > 0 && line.substring(0, colon).trim().toLowerCase(Locale.ROOT)
                    .equals("content-length")) {
                try {
                    length = Long.parseLong(line.substring(colon + 1).trim());
                } catch (NumberFormatException malformed) {
                    throw new ProtocolException("Malformed Content-Length on the event channel");
                }
            }
        }
        if (length < 0 || length > MAX_REPLY_BODY_BYTES) {
            throw new ProtocolException("Reply body too large on the event channel");
        }
        // A reply costs its sender a line to announce, asked for or not: its room is taken
        // before its array is made, as for the body of a request, and kept as one keeps it.
        try {
            BodyBudget.Received received = bodies.receive(in, (int) length, this::tooSlow);
            return new Reply(status, received.body, received.room);
        } catch (EOFException ended) {
            throw new ProtocolException("Event channel closed inside a reply");
        }
    }

    /** The room of a reply this sender is slow to send went to the body of another. */
    private void tooSlow() {
        log.info("Channel hung up: its reply came too slowly to keep its room from another");
        hangUp();
    }

    /** One line without its end, or null at the end of the stream before any byte. */
    private static String readLine(InputStream in) throws IOException {
        ByteArrayOutputStream line = new ByteArrayOutputStream(64);
        while (true) {
            int next = in.read();
            if (next < 0) {
                if (line.size() == 0) return null;
                throw new ProtocolException("Event channel closed inside a reply");
            }
            if (next == '\n') {
                // Through String: ByteArrayOutputStream.toString(Charset) is of Android 13.
                return new String(line.toByteArray(), StandardCharsets.ISO_8859_1).trim();
            }
            line.write(next);
            if (line.size() > MAX_HEAD_BYTES) {
                throw new ProtocolException("Reply head too large on the event channel");
            }
        }
    }

    /** Ends the channel and cuts its connection: the sender sees it close. */
    /**
     * True when the channel ended because the sender closed it. A channel that broke, timed
     * out or was hung up by the receiver says nothing about what the sender wants.
     */
    boolean leftBySender() { return leftBySender; }

    void hangUp() {
        close();
        hangUp.run();
    }

    @Override public void close() {
        synchronized (this) {
            if (closed) return;
            closed = true;
            if (writer != null) writer.interrupt();
        }
        pace.ended();
        failUnanswered();
    }

    /** Whoever waits for a reply learns that none will come. */
    private void failUnanswered() {
        List<ReplyHandler> unanswered = new ArrayList<>();
        synchronized (awaiting) {
            unanswered.addAll(awaiting);
            awaiting.clear();
            if (nextInLine != null) unanswered.add(nextInLine);
            nextInLine = null;
        }
        for (Outgoing unsent = outgoing.poll(); unsent != null; unsent = outgoing.poll()) {
            unanswered.add(unsent.handler);
        }
        for (ReplyHandler handler : unanswered) handler.onReply(-1, new byte[0]);
    }

    private static final class Outgoing {
        final byte[] request;
        final ReplyHandler handler;
        /** When it was queued, of {@link System#nanoTime}. */
        final long queuedNs = System.nanoTime();

        Outgoing(byte[] request, ReplyHandler handler) {
            this.request = request;
            this.handler = handler;
        }
    }

    private static final class Reply {
        final int status;
        final byte[] body;
        /** The room the body holds until it is handed over. */
        final BodyBudget.Room room;

        Reply(int status, byte[] body, BodyBudget.Room room) {
            this.status = status;
            this.body = body;
            this.room = room;
        }
    }
}
