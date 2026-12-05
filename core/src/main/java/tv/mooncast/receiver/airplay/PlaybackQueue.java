package tv.mooncast.receiver.airplay;

import java.util.Objects;

/** One queue slot, and the removed current item which its sender may replace. */
final class PlaybackQueue {
    private String queuedBy;
    private Object queuedItem;
    private Show removed;
    private Double removedRate;

    void put(String session, Object item) { queuedBy = session; queuedItem = item; }

    boolean unqueue(String session, Object item) {
        if (item == null || !item.equals(queuedItem) || !Objects.equals(session, queuedBy))
            return false;
        queuedBy = null;
        queuedItem = null;
        return true;
    }

    void removed(Show show) { removed = show; removedRate = null; }

    /** A rate received in the gap belongs to this item's replacement, including pause. */
    boolean rate(String session, double rate) {
        if (removed == null || !removed.session.equals(session)) return false;
        removedRate = rate;
        return true;
    }

    PlaybackRequest atRate(PlaybackRequest request) {
        return removedRate == null ? request : new PlaybackRequest(request.location,
                request.startFraction, request.startSeconds, removedRate, request.parameters)
                .selected(request.selection);
    }

    Object replacement(String session, String device, PlaybackRequest request) {
        return request != null && !PlaylistVideo.staysQueued(request) && removed != null
                && removed.session.equals(session) && Objects.equals(removed.device, device)
                ? removed : null;
    }

    boolean still(Object item) { return item != null && item == removed; }

    void started() { removed = null; removedRate = null; }

    void forget(String session) {
        if (removed != null && removed.session.equals(session)) started();
        if (Objects.equals(queuedBy, session)) { queuedBy = null; queuedItem = null; }
    }
}
