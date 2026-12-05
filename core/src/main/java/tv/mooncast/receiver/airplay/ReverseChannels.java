package tv.mooncast.receiver.airplay;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The connections senders turned around, by the session each names and by what it is for. A
 * sender may open two for one session: one for the events of what it shows, one over which
 * the receiver asks for the photos of a slide show. They are told apart by their purpose,
 * and one does not stand for the other while the other is open.
 *
 * <p>Any device of the network can open a channel, and each holds a connection and two
 * threads for as long as it stays open. So their number is bounded: a second channel of the
 * same session and purpose replaces the first, and past {@link #MAX_CHANNELS} the oldest
 * goes, one whose session shows nothing if there is one.
 *
 * <p>Nothing here calls out: what {@link #add} drops is returned for the caller to hang up
 * once it holds no lock.
 */
final class ReverseChannels {
    /** A handful of senders with two channels each; a household has no more at a time. */
    static final int MAX_CHANNELS = 8;
    /** The purpose of the channel events are sent on, and of one that states none. */
    static final String EVENT = "event";
    /** The purpose of the channel the photos of a slide show are asked over. */
    static final String SLIDESHOW = "slideshow";

    /** Oldest first. */
    private final List<Entry> entries = new ArrayList<>();

    /** The purpose a sender stated, in the one spelling channels are compared by. */
    static String purpose(String header) {
        String purpose = header == null ? "" : header.trim().toLowerCase(Locale.ROOT);
        return purpose.isEmpty() ? EVENT : purpose;
    }

    /**
     * Adds {@code channel} and returns those that leave for it: the one of the same session
     * and purpose, and the oldest when there are too many, chosen among the sessions other
     * than {@code onScreen} (null when nothing is shown) if any has one.
     */
    synchronized List<ReverseChannel> add(ReverseChannel channel, String onScreen, long nowNs) {
        List<ReverseChannel> dropped = new ArrayList<>();
        for (int i = 0; i < entries.size(); i++) {
            ReverseChannel other = entries.get(i).channel;
            if (other.sessionId().equals(channel.sessionId())
                    && other.purpose().equals(channel.purpose())) {
                dropped.add(entries.remove(i).channel);
                break;
            }
        }
        entries.add(new Entry(channel, nowNs));
        while (entries.size() > MAX_CHANNELS) {
            int oldest = 0;
            for (int i = 0; i < entries.size() - 1; i++) {
                if (!entries.get(i).channel.sessionId().equals(onScreen)) {
                    oldest = i;
                    break;
                }
            }
            dropped.add(entries.remove(oldest).channel);
        }
        return dropped;
    }

    /** Returns true when {@code channel} was among the channels, which it then no longer is. */
    synchronized boolean remove(ReverseChannel channel) {
        for (int i = 0; i < entries.size(); i++) {
            if (entries.get(i).channel == channel) {
                entries.remove(i);
                return true;
            }
        }
        return false;
    }

    synchronized boolean has(String session) {
        for (Entry entry : entries) {
            if (entry.channel.sessionId().equals(session)) return true;
        }
        return false;
    }

    /**
     * The channel of {@code session} for the first of {@code purposes} it has one for; when
     * it has none for any of them, its oldest channel, which is better than silence: a
     * sender that opened one channel expects everything on it. Null without any channel.
     */
    synchronized ReverseChannel find(String session, String... purposes) {
        return find(session, null, purposes);
    }

    /**
     * The same among the channels of the session of {@code ended} other than itself, which
     * may still be among them: where what was asked on it can be asked now that it is
     * over. Null when its session has no other channel.
     */
    synchronized ReverseChannel findBeside(ReverseChannel ended, String... purposes) {
        return find(ended.sessionId(), ended, purposes);
    }

    private ReverseChannel find(String session, ReverseChannel except, String... purposes) {
        for (String purpose : purposes) {
            for (Entry entry : entries) {
                if (entry.channel != except && entry.channel.sessionId().equals(session)
                        && entry.channel.purpose().equals(purpose)) {
                    return entry.channel;
                }
            }
        }
        for (Entry entry : entries) {
            if (entry.channel != except && entry.channel.sessionId().equals(session)) {
                return entry.channel;
            }
        }
        return null;
    }

    /** The sender of {@code session} asked for something: its channels are not idle. */
    synchronized void touch(String session, long nowNs) {
        for (Entry entry : entries) {
            if (entry.channel.sessionId().equals(session)) entry.lastAskedNs = nowNs;
        }
    }

    /** True when the session of {@code channel} asked for something within {@code limitNs}. */
    synchronized boolean askedWithin(ReverseChannel channel, long limitNs, long nowNs) {
        for (Entry entry : entries) {
            if (entry.channel == channel) return nowNs - entry.lastAskedNs < limitNs;
        }
        return false;
    }

    synchronized int size() { return entries.size(); }

    private static final class Entry {
        final ReverseChannel channel;
        long lastAskedNs;

        Entry(ReverseChannel channel, long nowNs) {
            this.channel = channel;
            this.lastAskedNs = nowNs;
        }
    }
}
