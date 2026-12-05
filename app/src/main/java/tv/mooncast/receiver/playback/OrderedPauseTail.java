package tv.mooncast.receiver.playback;

import java.util.Deque;
import java.util.List;
import tv.mooncast.receiver.airplay.SenderClock;

/** The original stream's P + A boundary; neither output latency nor a reopened RTP origin. */
final class OrderedPauseTail {
    private final int rate;
    private long cutNs = Long.MIN_VALUE;
    private long localOffsetNs;
    private boolean accepted;
    private String unavailable;

    OrderedPauseTail(int rate) { this.rate = rate; }

    void capture(long pauseNs, SenderClock clock, List<SoundPiece> cut) {
        accepted = pauseNs != Long.MIN_VALUE;
        cutNs = Long.MIN_VALUE;
        unavailable = accepted ? "no packet" : null;
        if (!accepted) return;
        if (!clock.known()) { unavailable = "clock unknown"; return; }
        localOffsetNs = clock.toLocalNanoTime(0);
        long lead = Long.MIN_VALUE;
        for (SoundPiece piece : cut) {
            if (piece.senderTimeNs == Long.MIN_VALUE || piece.deliveredNs == Long.MIN_VALUE
                    || piece.deliveredNs > pauseNs || piece.held) continue;
            // Packets in a burst have different leads. Keep its least delayed observation.
            lead = Math.max(lead, piece.senderTimeNs + localOffsetNs - piece.deliveredNs);
        }
        if (lead > 0 && lead <= AudioQueue.HELD_NS) {
            cutNs = pauseNs + lead;
            unavailable = null;
        } else if (lead != Long.MIN_VALUE) unavailable = "advance outside bounds";
    }

    boolean accepted() { return accepted; }
    String unavailable() { return unavailable; }

    int frames(Deque<SoundPiece> held, long end) {
        if (cutNs == Long.MIN_VALUE) return -1;
        for (java.util.Iterator<SoundPiece> it = held.descendingIterator(); it.hasNext();) {
            SoundPiece piece = it.next();
            if (piece.position >= end || piece.senderTimeNs == Long.MIN_VALUE) continue;
            long endNs = piece.senderTimeNs + localOffsetNs + (end - piece.position) * 1_000_000_000L / rate;
            unavailable = null;
            return (int) Math.round((endNs - cutNs) * (double) rate / 1e9);
        }
        unavailable = "no packet end time";
        return -1;
    }
}
