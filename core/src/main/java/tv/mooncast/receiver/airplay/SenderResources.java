package tv.mooncast.receiver.airplay;

/**
 * What a host asks the sender of a video for: the resources of that video which only the
 * sender can read. Some applications hand over an address of their own making; the receiver
 * then reads the playlist itself and asks the sender, over the channel of its events, for
 * each resource it cannot fetch. The sender gives it back in a request of its own.
 *
 * <p>One is given with each video ({@link PlaybackSink#onPlay(PlaybackRequest,
 * PlaybackListener, SenderResources)}) and serves that video alone: once the video is
 * stopped, replaced, ended or failed, every wait ends and every later call is refused.
 *
 * <p>Any thread may call it, several at a time; never one that the receiver calls the
 * {@link PlaybackSink} on, since a call waits for the sender.
 *
 * <p>The exchange was measured with one real sender, an iPhone and its application YouTube,
 * for the playlists of a video and for its pieces: see {@code SenderExchange} for the form
 * of its messages, and {@code SenderRequests}, each for what is measured and what is still
 * supposed. That sender gives its playlists, and answers for each piece that it is
 * elsewhere, on the web: the resource then handed over is not there, has the status 302
 * and a header {@code Location}, and going where it says is the host's to do.
 */
public interface SenderResources {
    /** The longest a call waits for its turn, and then for its resource, whatever it asks. */
    long LONGEST_WAIT_MS = 30_000;

    /**
     * Asks the sender for what is at {@code address} and waits for it, for {@code waitMs}
     * at the most (and never more than {@link #LONGEST_WAIT_MS}).
     *
     * <p>A sender is asked for one resource at a time. A call made while another waits
     * for its resource waits for its turn first, behind the calls made before it, and its
     * request leaves when the one before it is over. The {@code waitMs} of the resource
     * count from that moment; the turn itself is waited for no longer than {@code waitMs}
     * either, after which the call ends as for a sender that gives nothing.
     *
     * @return what the sender gave: it may be an answer that says no, or that the resource
     *         is elsewhere, with a status that is not a success
     * @throws SenderRefusalException when nothing came: see its reason
     * @throws InterruptedException when the calling thread is interrupted; the request is
     *         then forgotten
     */
    SenderResource fetch(String address, long waitMs)
            throws SenderRefusalException, InterruptedException;

    /** The same request for an address supplied in a redirect from the sender. */
    default SenderResource fetchWhereSent(String address, long waitMs)
            throws SenderRefusalException, InterruptedException {
        return fetch(address, waitMs);
    }
}
