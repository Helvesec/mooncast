package tv.mooncast.receiver.harness;

import java.util.ArrayList;
import java.util.List;

/**
 * When a sender deals with each event it reads on a channel: at once as a rule, or one
 * event late from the moment two requests for a resource waited together, or a request
 * for a resource came before the answer to the event before it, as the one real sender
 * that was seen with either.
 *
 * <p>In a YouTube handoff, when asked for two playlists by events written within a millisecond,
 * it acknowledged one event and gave its playlist. The other it acknowledged only when
 * the next event reached it, 453 ms later, within a millisecond of that one, and gave its
 * playlist 183 ms after. Every event after it had the same fate, acknowledged and
 * answered when the next arrived, 4 to 5 ms after it for a piece that is elsewhere, eight
 * seconds after its own when the receiver had nothing else to say: ten events had left
 * when the video failed, nine were acknowledged.
 *
 * <p>In a handoff from screen mirroring to a YouTube video, the loading event and the request
 * for its first playlist left 2 ms apart, the request before the event was answered, at
 * the moment the iPhone closed the stream of its screen. It gave that playlist only when
 * the next event reached it, ten seconds later, 132 ms after that event.
 *
 * <p><b>Supposed</b>: what makes a real sender fall behind. Here it is a request read while
 * an earlier one is not given yet, which the two of 16 November were as well; or a request
 * read before the answer to the event before it was written, as on 17 November. Two
 * events one behind the other are not always enough: on 16 November the event that told
 * the loading and the first request left within a millisecond, and the iPhone
 * acknowledged both 9 ms later. Whether an event that tells a state just behind a request
 * does anything to a real sender was not seen; it does nothing here.
 *
 * @param <E> what the sender keeps of an event it has read
 */
final class EventPace<E> {
    /** The requests for a resource dealt with and not given yet. */
    private int owed;
    private boolean behind;
    /** The event read last, when the sender is behind: not dealt with yet. */
    private E held;

    /**
     * {@code event} was read; returns the events to deal with now, oldest first: that
     * one, or the one read before it, or none. {@code owesResource} says that it asks for
     * a resource this sender will give, of a sender that may fall behind; it is false for
     * every event of one that does not. {@code beforeTheAnswer} says that it came before
     * the answer to the event read before it was written.
     */
    synchronized List<E> read(E event, boolean owesResource, boolean beforeTheAnswer) {
        List<E> due = new ArrayList<>();
        if (!behind && owesResource && (owed > 0 || beforeTheAnswer)) behind = true;
        if (behind) {
            if (held != null) due.add(held);
            held = event;
        } else {
            if (owesResource) owed++;
            due.add(event);
        }
        return due;
    }

    /** The resource of a request that was counted as owed leaves. */
    synchronized void given() {
        if (owed > 0) owed--;
    }

    /** True once the sender deals with each event when the next arrives. */
    synchronized boolean behind() { return behind; }
}
